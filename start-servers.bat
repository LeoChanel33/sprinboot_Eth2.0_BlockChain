@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-servers.ps1" %*
set "SERVER_START_EXIT=%ERRORLEVEL%"
if not "%SERVER_START_EXIT%"=="0" pause
exit /b %SERVER_START_EXIT%
