param(
    [ValidateSet('all', 'backend', 'frontend')]
    [string]$Service = 'all',
    [string]$FrontendPath = '',
    [ValidateRange(10, 300)]
    [int]$StartupTimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'
$backendRoot = Split-Path -Parent $PSScriptRoot
if (-not $FrontendPath) {
    $FrontendPath = [System.IO.Path]::GetFullPath((Join-Path $backendRoot '..\nuxt_Vue3_BlockChain'))
}
$logDirectory = Join-Path $backendRoot '.local\servers'

# Child runners inherit the user's environment and remain alive after this launcher exits.
if ($Service -eq 'backend') {
    Set-Location -LiteralPath $backendRoot
    $mavenRepository = Join-Path $env:USERPROFILE '.m2\repository'
    & (Join-Path $backendRoot 'mvnw.cmd') "-Dmaven.repo.local=$mavenRepository" `
        'spring-boot:run' '-Dspring-boot.run.profiles=local' `
        '-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false'
    exit $LASTEXITCODE
}
if ($Service -eq 'frontend') {
    Set-Location -LiteralPath $FrontendPath
    $env:NUXT_PUBLIC_CHAT_SOCKET_URL = 'ws://localhost:8080/ws/chat'
    & npm.cmd run dev -- --host 127.0.0.1 --port 3000
    exit $LASTEXITCODE
}

function Test-LocalPort([int]$Port) {
    $connection = [System.Net.Sockets.TcpClient]::new()
    try {
        $pending = $connection.ConnectAsync('127.0.0.1', $Port)
        if (-not $pending.Wait(200)) { return $false }
        return $connection.Connected
    } catch { return $false }
    finally { $connection.Dispose() }
}

function Test-ServiceHttp($Definition) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $Definition.CheckUrl -TimeoutSec 4
        return $response.StatusCode -eq 200 -and $response.Content -match $Definition.ContentPattern
    } catch { return $false }
}

try {
    foreach ($command in @('java', 'node', 'npm.cmd', 'docker')) {
        if (-not (Get-Command $command -ErrorAction SilentlyContinue)) { throw "Required command is missing: $command" }
    }
    if (-not (Test-Path -LiteralPath (Join-Path $FrontendPath 'package.json'))) {
        throw "Nuxt project not found: $FrontendPath"
    }
    if (-not (Test-Path -LiteralPath (Join-Path $FrontendPath 'node_modules\nuxt\package.json'))) {
        throw "Nuxt dependencies are missing. Run npm.cmd ci in: $FrontendPath"
    }
    New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
    Set-Location -LiteralPath $backendRoot
    Write-Host 'Checking MySQL and Redis...'
    & docker compose up -d --wait --wait-timeout 60 mysql redis
    if ($LASTEXITCODE -ne 0) { throw 'Could not start MySQL/Redis. Check Docker Desktop and compose.yaml.' }

    $definitions = @(
        @{ Name = 'backend'; Port = 8080; Url = 'http://localhost:8080/swagger-ui/index.html';
           CheckUrl = 'http://127.0.0.1:8080/v3/api-docs'; ContentPattern = 'ETH 2\.0 Blockchain Backend API' },
        @{ Name = 'frontend'; Port = 3000; Url = 'http://localhost:3000/blockMain';
           CheckUrl = 'http://127.0.0.1:3000/blockMain'; ContentPattern = '__nuxt|nuxt' }
    )
    foreach ($definition in $definitions) {
        $definition.Existing = Test-LocalPort $definition.Port
        if ($definition.Existing -and -not (Test-ServiceHttp $definition)) {
            throw "Port $($definition.Port) is occupied, but the expected $($definition.Name) is not responding. No process was stopped."
        }
    }
    foreach ($definition in $definitions) {
        if ($definition.Existing) {
            Write-Host "Using existing $($definition.Name) on port $($definition.Port)."
            continue
        }
        $stdout = Join-Path $logDirectory "$($definition.Name).stdout.log"
        $stderr = Join-Path $logDirectory "$($definition.Name).stderr.log"
        $runnerArguments = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$PSCommandPath`"",
            '-Service', $definition.Name, '-FrontendPath', "`"$FrontendPath`"")
        $definition.Process = Start-Process -FilePath "$PSHOME\powershell.exe" -ArgumentList $runnerArguments `
            -WorkingDirectory $backendRoot -WindowStyle Hidden -RedirectStandardOutput $stdout `
            -RedirectStandardError $stderr -PassThru
        $definition.Process.Id | Set-Content -LiteralPath (Join-Path $logDirectory "$($definition.Name).pid") -Encoding ascii
        Write-Host "Starting $($definition.Name) (runner PID $($definition.Process.Id))..."
    }
    $deadline = [DateTime]::UtcNow.AddSeconds($StartupTimeoutSeconds)
    do {
        $allReady = $true
        foreach ($definition in $definitions) {
            if ($definition.Ready) { continue }
            if ($definition.Process -and $definition.Process.HasExited) {
                $errorLog = Join-Path $logDirectory "$($definition.Name).stderr.log"
                if (Test-Path -LiteralPath $errorLog) { Get-Content -LiteralPath $errorLog -Tail 12 | Write-Host }
                throw "$($definition.Name) exited during startup. See logs in $logDirectory"
            }
            $definition.Ready = Test-ServiceHttp $definition
            if (-not $definition.Ready) { $allReady = $false }
        }
        if ($allReady) { break }
        Start-Sleep -Seconds 1
    } while ([DateTime]::UtcNow -lt $deadline)
    if (-not $allReady) { throw "Startup timed out. Processes were left running; see logs in $logDirectory" }
    Write-Host ''
    foreach ($definition in $definitions) { Write-Host "$($definition.Name): $($definition.Url)" }
    Write-Host "Logs: $logDirectory"
    Write-Host 'Both servers are running in the background. This launcher can be closed.'
    exit 0
} catch {
    Write-Host "Startup failed: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
