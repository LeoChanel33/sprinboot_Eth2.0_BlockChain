# ETH 2.0 Blockchain Backend API

以 Java 17、Spring Boot 4.0.3 與 Maven Wrapper 建立的後端示範專案，提供 JPA 使用者資料、節點登錄與外部平台帳號關聯功能。

REST API 統一回傳 `{code, message, data}`；`ResponseCodes` 啟動時註冊為共用 Bean。業務碼分區、Service／Controller 注入方式與前端處理請見 [回應碼契約](docs/response-codes.md)。

## 快速啟動

1. 安裝 Java 17，啟動 MySQL 與 Redis（`docker compose up -d redis`）。
2. 設定資料庫密碼，例如在 PowerShell 執行 `$env:DB_PASSWORD = '你的資料庫密碼'`。
3. 在專案根目錄執行：

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local'
```

也可在 VS Code 選擇 **Spring Boot: Local** 並按 **F5**。詳細設定請見 [VSCODE.md](VSCODE.md)。

若要一次啟動本後端與旁邊的 `nuxt_Vue3_BlockChain` 前端，直接雙擊根目錄的 `start-servers.bat`，或在 PowerShell 執行：

```powershell
.\start-servers.bat
```

批次檔會啟動 Compose 的 MySQL、Redis，再以背景程序啟動 Spring Boot `local` profile（8080）及 Nuxt 開發服務（3000），等待 HTTP 回應正常後顯示網址。重複執行會沿用已啟動的服務；若連接埠被其他服務占用，會顯示錯誤而不停止該程序。Docker Desktop 須已啟動，前端須已安裝 npm 相依套件。
前端位置預設為本專案旁的 `nuxt_Vue3_BlockChain`；可用 `start-servers.bat -FrontendPath "其他前端路徑"` 指定。
啟動日誌及背景 runner 的 PID 保存在 `.local/servers/`。前端網址為 `http://localhost:3000/blockMain`，後端 Swagger 為 `http://localhost:8080/swagger-ui/index.html`。

啟動後開啟 [Swagger UI](http://localhost:8080/swagger-ui/index.html)，OpenAPI 文件位於 `/v3/api-docs`。
`local` profile 停用 Kafka listener；聊天功能需要 MySQL 與 Redis，Kafka 測試端點需要 Kafka 服務。

## Redis 短期記憶

`compose.yaml` 新增 `redis:7.4-alpine`，只綁定本機 `127.0.0.1:6379`，將主機 `D:\docker_volume\radis` 掛載到容器 `/data`。此目錄須先建立。
啟用 AOF（每秒同步磁碟）及 `noeviction`，避免因快取淘汰而刪除尚未寫回的訊息。

```powershell
docker compose up -d redis
docker compose exec -T redis redis-cli ping
```

Spring Boot 預設連線至 `localhost:6379`、database `0`；可透過 `REDIS_HOST`、`REDIS_PORT`、
`REDIS_DATABASE`、`REDIS_PASSWORD` 覆寫。Compose 的 Redis 限本機使用，預設不設密碼；
`REDIS_PASSWORD` 只設定用戶端，連線至需密碼的 Redis 時也須在伺服器端另行設定。
若後端部署在同一 Compose 網路內，使用 `REDIS_HOST=redis`，容器內連接埠固定為 `6379`。
既有 `GET /eth/client/api/redis` 會使用相同連線設定，可用於測試連線。

聊天的近期訊息、初始化背景與待存訊息改存 Redis；WebSocket Session 只保留伺服器產生的記憶 key。
每段對話另保存目前人物與最近完整搜尋問句，支援連問「他的電話／地址／專長」、切換人名與相關話題追問；焦點隨訊息寫回 MySQL，重新載入同一對話可恢復。
每 30 秒將待存訊息寫回 MySQL，登出、切換主題、讀取歷史清單或斷線時也會保存。
交易成功後才清除待存標記；登出成功後才刪除 Redis 記憶。資料庫失敗時保留資料並重試。
詳見 [聊天記憶流程](docs/chat-memory.md)。

升級既有聊天資料庫時，先套用 `database/chat-memory-focus-migration.sql` 新增 `chat_memory_conversation.focus_json`；操作指令見上述聊天記憶文件。新資料庫的建表 SQL 已包含此欄位。

`CHAT_MEMORY_FLUSH_INTERVAL_MS` 可調整寫回間隔（預設 `30000`）；
`CHAT_MEMORY_IDLE_TIMEOUT_MS` 可調整閒置清理時間（預設 `1800000`，至少 `180000`）。
閒置記憶由排程先寫回再刪除，不對未存資料設定自動到期 TTL。

真實 Redis 整合測試（使用 database `15` 的獨立測試 key，測試後清理，不執行 `FLUSHDB`）：

```powershell
.\mvnw.cmd '-Dredis.integration=true' '-Dtest=ChatMemoryServiceTest,ChatAgentSocketTests,ChatSocketHandlerTest,RedisChatMemoryStoreTest' test
```

## 資料庫設定

設定檔為 [application.properties](src/main/resources/application.properties)。

| 項目 | 預設值 | 可覆寫的環境變數 |
| --- | --- | --- |
| JDBC URL | `jdbc:mysql://localhost:3306/eth20` | `DB_URL` |
| 帳號 | `eth20` | `DB_USERNAME` |
| 密碼 | 無 | `DB_PASSWORD` |

也可在根目錄建立 `.local/database.properties`，內容為 `spring.datasource.password=你的資料庫密碼`。
此檔由 Spring 自動匯入，已透過 `.gitignore` 排除；環境變數 `DB_PASSWORD` 可優先覆寫密碼。

`spring.jpa.hibernate.ddl-auto=none`，啟動時不會自動建立或修改資料表。
使用 JPA API 前需先建立 Entity 對應的 `user_accounts`、`blockchain_nodes`、`platform_accounts` 資料表與約束，或加入 migration。
目前沒有附正式環境的建表 migration。僅限本機開發、確認目標資料庫後，可自行使用 `ddl-auto=update` 建表。

測試透過 `src/test/resources/application-local.properties` 使用獨立 H2 記憶體資料庫，不會連線至 MySQL。

## 服務架構

```text
controller/
  Admin_APIController  → service/api/AdminApiService
  Client_APIController → service/api/ClientApiService
  Eth_APIController    → service/api/EthApiService

service/api/ClientApiService（業務流程與交易協調）
  ├─ service/jpa/UserJpaService → UserAccountRepository → UserAccount
  ├─ service/jpa/NodeJpaService → BlockchainNodeRepository → BlockchainNode
  └─ service/jpa/CrossPlatformJpaService → PlatformAccountRepository → PlatformAccount

dto/（獨立的請求與回應資料型別）
```

Controller 使用 Lombok `@RequiredArgsConstructor` 與 `private final` 欄位，直接注入對應的 API Service，僅處理 HTTP 參數及回應。
`service/api` 負責業務流程；`service/jpa` 封裝資料驗證與持久化操作；`repository` 負責 JPA 資料存取。
已移除原本的 `Services`／`Sevices` 中轉層，請求與回應型別獨立放在 `dto`，不再依附 Service 類別。
Kafka listener 位於 `ClientApiService`，與 HTTP Controller 分離。
各服務透過 Spring Data `JpaRepository` 存取資料；Entity 使用 Lombok `@Getter` 與 JPA 必要的 protected 無參數建構子，保留指定業務欄位的建構子。

主要流程 `ClientApiService.registerUser(...)` 以 `@Transactional` 在同一筆交易中建立使用者與選填的平台關聯；綁定失敗時註冊也會回滾。
帳號名稱與 email 會去除前後空白並轉小寫，另有重複檢查與資料庫唯一約束。節點狀態更新使用 `@Version` 處理並行寫入衝突。

## 雙節點 Config 與啟動載入

`eth20/config/EthereumNodeConfig` 透過 `@ConfigurationProperties` 載入設定，
建立可注入的 `EthereumNodeRegistry` 與兩個 HTTP RPC client；`ApplicationRunner`
在 Spring Boot 啟動時檢查各節點的 chain ID。設定錯誤會阻止啟動；連線或鏈識別檢查失敗預設記錄警告，
後續呼叫時重新連線與檢查，可設 `ETH_FAIL_FAST=true` 改為檢查失敗就停止啟動。

設定依據為 `C:/eth-sepolia-node/docker-compose.yml` 與
`C:/eth-sepolia-node2/docker-compose.yml`，兩邊 genesis 的 chain ID 均為 `32382`。
雖然目錄名稱包含 sepolia，這兩份主要 Compose 實際設定的是私有 PoS 鏈。

| 節點 | Execution HTTP RPC | Beacon REST | Chain ID | Validator |
| --- | --- | --- | --- | --- |
| node-1 | `http://localhost:8545` | `http://localhost:3500` | 32382 | 有 |
| node-2 | `http://localhost:8546` | `http://localhost:3501` | 32382 | 無，跟隨同步 |

設定集中在 `src/main/resources/application.properties`；Spring 不會在執行時讀取外部 Compose，
也不會建立 Docker 容器、初始化 genesis、匯入私鑰或自動部署合約。
Beacon REST 用於同步、身分、版本、Validator 與 Peer 查詢；validator 欄位表示設定角色，不代表程序健康。啟動檢查使用 Execution HTTP RPC。
`8546` 是第二個節點的 HTTP 映射埠，並非 WebSocket。

可使用環境變數覆寫：

- `ETH_DEFAULT_NODE`：預設 `node-1`，可選 `node-2`。
- `ETH_NODE1_RPC_URL`、`ETH_NODE2_RPC_URL`：Execution HTTP RPC。
- `ETH_NODE1_BEACON_URL`、`ETH_NODE2_BEACON_URL`：Beacon REST。
- `ETH_NODE1_CHAIN_ID`、`ETH_NODE2_CHAIN_ID`：各節點預期的 chain ID。
- `ETH_CHECK_ON_STARTUP`：預設 `true`；測試設定為 `false`，不連實際節點。
- `ETH_FAIL_FAST`：預設 `false`；連線與讀取 timeout 分別為 2 秒、5 秒，可修改 `ethereum.connect-timeout`、`ethereum.request-timeout`。

Spring Boot 在 Windows 主機執行時可使用上表預設值；若部署至 Docker，需依網路環境覆寫 RPC URL，
例如同一個 `eth-private` 網路內使用 `http://geth:8545`、`http://geth-2:8545`，
Beacon 則使用 `http://beacon-chain:3500`、`http://beacon-chain-2:3500`。
另一份 `docker-compose.sepolia.yml` 不在本次預設設定範圍，切換網路時應同步調整 URL 與預期 chain ID。

業務服務可透過建構子注入 `EthereumNodeRegistry`，使用：

```java
nodes.defaultClient().info();
nodes.client("node-2").info();
nodes.client("node-1").callContract(contractAddress, encodedCalldata);
```

`callContract` 以 `eth_call` 唯讀呼叫合約，需自行提供 ABI 編碼後的 calldata，回傳原始 hex；
呼叫前會確認 chain ID。這裡尚未包含 ABI 編解碼、私鑰管理、交易簽名、部署或交易廣播。
`GET /eth/core/api/node/info` 與 `/eth/core/api/node/status` 由 `EthApiService` 獨立查詢，未指定 `nodeId` 時回傳全部設定節點。
此 registry 與 JPA 的節點登錄資料獨立；JPA 登錄不會自動增加 RPC client。

## JPA API

所有下列端點的前綴為 `/eth/client/api`：

| 方法 | 路徑 | 功能 |
| --- | --- | --- |
| POST | `/users/register` | 註冊，可一併綁定平台 |
| GET | `/users/{userId}` | 查詢使用者 |
| POST | `/nodes` | 登錄節點 |
| GET | `/nodes/{nodeId}` | 查詢節點 |
| PUT | `/nodes/{nodeId}/status` | 更新節點狀態 |
| POST | `/users/{userId}/platforms` | 綁定平台 |
| GET | `/users/{userId}/platforms` | 查詢平台關聯 |

註冊請求（不需要平台時省略 `platform`）：

```json
{
  "username": "leo",
  "email": "leo@example.com",
  "platform": { "platform": "web", "externalAccountId": "web-user-001" }
}
```

節點登錄請求：

```json
{ "nodeId": "sepolia-1", "rpcUrl": "http://localhost:8545", "chainId": 11155111 }
```

狀態更新請求：

```json
{ "status": "ONLINE" }
```

可用狀態為 `REGISTERED`、`SYNCING`、`ONLINE`、`OFFLINE`。
單獨綁定平台的請求為 `{"platform":"web","externalAccountId":"web-user-001"}`。
每個使用者於同一平台只能綁定一個帳號，同一平台的外部帳號也只能綁定一名使用者。

成功建立回傳 201；業務輸入驗證與 JSON 格式錯誤為 400、資料不存在為 404、重複資料或寫入衝突為 409。
例外回應透過 `GlobalExceptionHandler` 統一為 JSON，包含 `status`、`message`、`timestamp`。

## 其他測試端點

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| GET | `/eth/client/api/redis` | Redis 計數測試，預設 `localhost:6379` |
| GET | `/eth/client/api/kafka` | 發送訊息至 `test-topic`，預設 broker `localhost:9092` |
| GET | `/eth/client/api/contract/info` | 合約與網路資訊示範回傳 |
| GET | `/eth/admin/api/test/error-500` | 刻意拋出例外，驗證 JSON 500 回應 |

## 可注入的 Logger Bean

專案已透過 Spring Boot Web starter 引入 SLF4J 與 Logback，不需另加 logging provider。
`config/LoggingConfig` 提供 prototype scope 的 `org.slf4j.Logger` Bean，依注入位置取得類別名稱，
避免所有 Component 的日誌都顯示同一個 logger 名稱。

```java
@Service
@RequiredArgsConstructor
public class ExampleService {
    private final Logger log; // import org.slf4j.Logger

    public void execute() {
        log.info("Processing node: {}", "node-1");
    }
}
```

可使用 `trace`、`debug`、`info`、`warn`、`error`，以 `{}` 帶入參數，
也可使用 `log.error("Operation failed", exception)` 記錄堆疊。
`AdminApiService`、`ClientApiService` 已改為建構子注入 Logger；既有 `@Slf4j` 也可繼續使用，兩者共用同一套 Logback 設定。
避免將私鑰、密碼等敏感資料寫入 log。

日誌設定沿用 `application.properties`：預設 INFO、輸出至 console 與 `logs/eth2.0-app.log`，
單檔 10MB、保留 7 個歷史期間；可用 `logging.level.完整套件名稱=DEBUG` 調整指定套件。

## 測試與打包

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
```

測試涵蓋應用程式啟動、三組 API 路由與服務注入、400 與 JSON 500 回應、註冊與平台綁定、交易回滾、重複帳號與不存在的使用者、節點狀態持久化與輸入驗證。
另有雙節點 Config 綁定、預設節點選擇、啟動檢查、chain ID 不符、RPC 錯誤與合約唯讀呼叫測試，使用本機模擬 RPC 伺服器，不依賴 Docker 節點。

## 實作範圍

- 使用者註冊目前建立帳號資料，尚未實作密碼、登入、JWT、RBAC 或錢包簽名驗證。
- 跨平台功能目前儲存外部帳號關聯，尚未驗證帳號所有權或串接平台 API。
- JPA 節點功能維護登錄與狀態資料；RPC Config 另有啟動 chain ID 檢查及真實節點資訊查詢。其他區塊鏈 API 多數仍使用示範回傳值。
- 公開部署前需加入身分驗證與存取權限。Web3j、跨鏈、合約部署、WebSocket 與 Kubernetes 自動化屬後續整合方向。
- `compose.yaml` 定義 MySQL 8.4 與 Redis 7.4。Redis 資料掛載至 `D:\docker_volume\radis`；MySQL 使用 named volume，透過 .local/docker-mysql.env 載入密碼。Kafka 需另行啟動。
- `ai_springagent/` 為另一個獨立 Gradle 專案。

## 2026-10-28 更新

- 分開 API 業務服務與 JPA 資料服務，整理獨立 DTO，移除多餘中轉層。
- 三個 Controller 直接以建構子注入 `AdminApiService`、`ClientApiService`、`EthApiService`，業務方法集中於 `service/api`。
- 資料操作封裝於 `service/jpa`，請求與回應型別放入 `dto`；移除 `Services`／`Sevices`，避免名稱與職責混淆。
- 註冊與平台綁定的交易由 `ClientApiService.registerUser(...)` 協調，失敗時一起回滾；Kafka listener 移至 Client 業務服務。
- 執行 Maven `clean test`，7 項測試全部通過，涵蓋三組 HTTP API、錯誤回應與 JPA 交易。
- 新增使用者、節點、平台關聯 API，以及交易與衝突處理。
- 啟用 MySQL JDBC 連線，測試保留獨立 H2；本機密碼移至 Git 忽略的設定檔。
- 更新 README，使啟動流程、功能範圍與專案現況一致。

## sql_data 四張資料表

已新增 eth_admin、eth_client、eth_log、eth_client_detail 的 Entity、Repository、Service 與 CRUD API。
建表腳本為 [database/eth-schema.sql](database/eth-schema.sql)，在全新 MySQL volume 初始化時會自動執行。
完整欄位決策、API 路徑、JSON 範例與更新規則請見 [docs/sql-data-api.md](docs/sql-data-api.md)。
這組 API 與既有三張表的 API 分開，未搬移既有資料。

## 節點監控 API

下列 API 依注入的 `EthereumNodeRegistry` 查詢，不依賴 JPA 登錄資料。未指定 `nodeId` 時逐一查詢所有設定節點，回傳 `{"nodes":[...]}`；指定 `?nodeId=node-1` 或 `?nodeId=node-2` 則回傳單一節點物件。Core 與 Admin 各使用自己的 API Service。

| GET 路徑 | 功能 | 選填參數 |
| --- | --- | --- |
| `/eth/admin/api/node/status` | 區塊、同步、Peer 與連線狀態 | `nodeId` |
| `/eth/core/api/node/status` | Core 節點狀態 | `nodeId` |
| `/eth/core/api/node/info` | Core 節點狀態的另一個路徑 | `nodeId` |
| `/eth/admin/api/node/balance` | 精確 Wei 與 ETH 餘額字串 | `nodeId`、`address` |
| `/eth/admin/api/node/sync` | Execution 與 Beacon 同步資訊 | `nodeId` |
| `/eth/admin/api/node/identity` | Chain ID、版本與節點身分 | `nodeId` |
| `/eth/admin/api/node/validators` | Beacon 鏈上 Validator 狀態與餘額 | `nodeId`、`validatorId` |
| `/eth/admin/api/node/peers` | Execution 與 Beacon Peer 數量 | `nodeId` |

```powershell
Invoke-RestMethod 'http://localhost:8080/eth/admin/api/node/status'
Invoke-RestMethod 'http://localhost:8080/eth/admin/api/node/sync?nodeId=node-2'
Invoke-RestMethod 'http://localhost:8080/eth/admin/api/node/balance?address=0x0000000000000000000000000000000000000000'
Invoke-RestMethod 'http://localhost:8080/eth/admin/api/node/validators?validatorId=0'
```

ETH 餘額屬於帳戶地址。省略 `address` 時查詢 `eth_accounts` 公開的帳戶；空清單回傳 `NO_ACCOUNTS`，不代表鏈上沒有 ETH。指定地址時讀取各節點 `latest` 狀態下的餘額。

Execution 的 `eth_syncing=false` 不足以證明整條 PoS 鏈健康。請同時檢查 Beacon 的 `is_syncing`、`sync_distance`、`is_optimistic` 與 `el_offline`。`ONLINE` 表示 Execution RPC 查詢成功且未回報同步中，不表示持續出塊。

`validatorId` 接受索引或 48-byte 公鑰，省略時列出 Beacon 鏈上的 Validator。兩個節點可能回傳相同鏈上資料；這不是各節點持有的 Validator 金鑰清單，也不是本機 Validator 程序健康檢查。原始 Beacon 餘額單位為 Gwei。

身分查詢中的 `admin_nodeInfo` 需要上游支援，Beacon 身分也可能回傳錯誤。選填查詢失敗會標示 `UNAVAILABLE`，並保留已取得的版本等資料。五組新增監控查詢會分別處理各節點的上游錯誤；無效的節點名稱、地址或 Validator ID 回傳 400。

## 啟動與查詢日誌

Console 與 `logs/eth2.0-app.log` 的時間格式為 `yyyy-MM-dd HH:mm:ss.SSS`，使用執行主機時區。
`StartupLogging` 記錄應用程式 Bean 初始化及依賴注入完成，以及應用程式啟動完成耗時。節點查詢也會記錄完成或失敗。

## 常見問題

- MySQL `Connection refused`：確認資料庫已啟動，以及 `DB_URL` 的主機與連接埠；後續 Dialect 錯誤可能是連線失敗的連帶結果。
- 節點 `UNAVAILABLE`：檢查容器、主機連接埠映射與 RPC URL；容器運作不表示 RPC 已準備完成。
- Beacon `el_offline=true`：檢查 Beacon 與 Execution 的 Engine API、JWT 設定與容器網路。
- 資料表不存在：`ddl-auto=none`，四張 eth 資料表需先執行 `database/eth-schema.sql`，既有三張表則需另外準備。

## MySQL Docker（2026-10-29）

- 啟動：docker compose up -d mysql
- 容器：mysql，映像 mysql:8.4，僅對本機公開 127.0.0.1:3306。
- 資料庫：eth20；應用帳號：eth20；密碼由本機 .local/docker-mysql.env 管理，不提交至 Git。
- Workbench：Standard TCP/IP、Hostname 127.0.0.1、Port 3306、Username eth20、Default Schema eth20。
- 本機密碼檔：.local/docker-mysql.env、.local/database.properties，皆由 Git 忽略。
- 首次啟動會建立四張 eth 資料表；資料保存在 Compose 的 mysql_data volume。
- 停止容器可使用 docker compose down；請保留 volume 以保留資料。
- 原 PostgreSQL 備份：.local/postgres-before-mysql.sql；原資料目錄 D:/PostgreSQL/data 保留。
- MySQL 資料庫採 utf8mb4_bin，保留 account 大小寫區別。

## 2026-11-12 更新：Ollama 聊天與長期記憶

前端專案：[nuxt_Vue3_BlockChain](https://github.com/LeoChanel33/nuxt_Vue3_BlockChain)，本機入口為 <http://localhost:3000/blockMain>。本後端以 `/ws/chat` 提供 WebSocket 聊天、記憶操作與 Ollama 串流。

### 已實作

- 預設使用本機 Ollama `http://localhost:11434` 的 Bonsai 27B 1-bit：`hf.co/prism-ml/Bonsai-27B-gguf:Q1_0`。可用 `CHAT_OLLAMA_URL`、`CHAT_MODEL` 覆寫。
- 聊天初始化接受帳號、level、錢包地址與連線狀態白名單，不轉送密碼或 Token。前端自述資料不提供授權能力。
- 短期資料存在 Redis，WebSocket Session attributes 只保留記憶 key；登入載入主題清單並恢復最近一段對話，其他主題可由前端選取。
- MySQL `chat_memory_conversation`、`chat_memory_message` 保存長期歷史；每次詢問記錄類別與主要索引。分類採關鍵字規則，不是 AI 語意分類。
- 每輪問題與回覆先存 Redis，每 30 秒寫回 MySQL。登出先停止推論、完成資料庫交易、清除 Redis 記憶與 Session key，再回傳 `saved:true`；失敗保留待存資料，重試以訊息 UUID 去重。
- 歷史讀寫依 owner key 隔離；分頁、類別篩選與主題／索引搜尋均已實作。失敗及中斷回覆獨立標記，不當成完整問答送入模型。
- RAG 四表已匯入 40 篇教材與 BGE-M3 向量；`scripts/rag.mjs` 支援匯入及語意搜尋。Agent HTTP／Socket 傳入 `businessType: "其他業務"` 可查詢知識庫並回傳段落及來源，詳見 [RAG 說明](docs/rag-design.md)。目前直接引用段落，尚未讓聊天模型生成綜合答案。

### Bonsai 27B 模型安裝與驗證

預設模型為 [PrismML Bonsai 27B GGUF 1-bit](https://huggingface.co/prism-ml/Bonsai-27B-gguf)。先在提供 Ollama 的電腦安裝模型，再啟動或重啟 Spring Boot：

```powershell
ollama pull hf.co/prism-ml/Bonsai-27B-gguf:Q1_0
```

`CHAT_MODEL` 環境變數優先於專案預設值；若先前設成 Qwen，請更新為 `hf.co/prism-ml/Bonsai-27B-gguf:Q1_0`。聊天、Agent 分流及 RAG 文字生成共用此設定。Ollama 呼叫使用 `think: false`，避免思考內容耗盡 Agent 的輸出額度。RAG embedding 仍使用 `bge-m3:latest`，不用重建向量資料。

可重跑真實模型 JSON／中文串流檢查，以及 Spring Boot HTTP／WebSocket 檢查（會使用本機模型推論，不會執行業務 API）：

```powershell
postman collection run postman/collections/bonsai-smoke --timeout-request 120000
.\mvnw.cmd '-Dchat.live=true' '-Dtest=ChatSocketHandlerTest#liveWebSocketToInstalledOllama' test
```

### 資料庫與啟動

目前應用設定與建表腳本使用 MySQL 8.4。`compose.yaml` 從 Git 忽略的 `.local/docker-mysql.env` 取得 `MYSQL_DATABASE`、`MYSQL_USER`、`MYSQL_PASSWORD`、`MYSQL_ROOT_PASSWORD`；請自行建立，不要將真實密碼提交。Spring Boot 的密碼另以 `DB_PASSWORD` 或 `.local/database.properties` 提供。

首次初始化空的 MySQL volume 時會套用 `database/eth-schema.sql`；聊天與 RAG 表須另外套用，Spring Boot 的 `ddl-auto=none` 不會自動建表。

```powershell
docker compose up -d mysql redis
# 先確認目標資料庫；以下沿用容器設定且不將密碼放入命令列。
Get-Content -Raw database/chat-memory-schema.sql | docker exec -i mysql sh -c 'export MYSQL_PWD=$MYSQL_PASSWORD; exec mysql --default-character-set=utf8mb4 -u$MYSQL_USER $MYSQL_DATABASE'
Get-Content -Raw database/rag-schema.sql | docker exec -i mysql sh -c 'export MYSQL_PWD=$MYSQL_PASSWORD; exec mysql --default-character-set=utf8mb4 -u$MYSQL_USER $MYSQL_DATABASE'
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local'
```

兩份新增 SQL 不包含 DROP；`IF NOT EXISTS` 不會自動修復不同版本的同名表，升級既有結構須另寫 migration。一般 JPA API 需要的其他資料表仍依原有說明準備。

### 身分與容量限制

`local` profile 明確啟用 `chat.memory.allow-demo=true`，以帳號＋瀏覽器隨機識別碼隔離本機示範歷史。此模式不是正式帳號認證，不適用公開服務或共用電腦，也不支援跨裝置自動共用紀錄。正式模式預設停用 demo，須由伺服器驗證並提供穩定使用者 Principal；`CHAT_REQUIRE_AUTH=true` 也可拒絕匿名連線，但不會自動建立登入機制。

Redis 近期上下文正常截短至最多 200 則、約 100000 字元；待存訊息獨立保留至寫回成功。每次模型上下文最多 20 則完整訊息、歷史加問題約 48000 字元。這是字元限制，並非 token 或整個 JVM 的記憶體上限。WebSocket 閒置 30 分鐘關閉，推論上限 120 秒；工作池 4 個 worker，等待佇列 16 個工作。

Redis 已接入聊天短期記憶，MySQL 保存長期歷史。Kafka 尚未接入聊天事件、摘要或偏好整理；local profile 停用既有 Kafka listener。現階段尚未自動產生跨主題的使用者偏好摘要。

### 驗證與詳細設計

```powershell
.\mvnw.cmd '-Dtest=ChatMemoryServiceTest,ChatSocketHandlerTest' test
```

測試涵蓋儲存與恢復、不同 owner 隔離、未驗證身分拒絕、交易失敗保留 Redis 資料、重試去重、分類索引、分頁與上下文上限。真實 Redis 驗證另涵蓋排程自動寫回與原子並行更新；預設測試不依賴本機 Ollama。

- [Redis 聊天記憶、歷史與 WebSocket 契約](docs/chat-memory.md)
- [RAG 資料設計](docs/rag-design.md)
- [聊天建表 SQL](database/chat-memory-schema.sql)／[RAG 建表 SQL](database/rag-schema.sql)

## 2026-12-31 更新：註冊、管理員授權與 API 契約

近期功能已整合進主 Spring Boot 專案。前端對應 [Nuxt 更新日誌](https://github.com/LeoChanel33/nuxt_Vue3_BlockChain)，註冊與待審核查詢均使用真實 MySQL／JPA；錢包操作、審核通過與郵件通知尚未形成完整正式流程。

### 客戶註冊與資料庫欄位

- 公開 POST /eth/client/api/accounts/register 由 Client_APIController → ClientApiService → EthClientService → Repository 分工，寫入 eth_client；既有 /users/register 保留 user_accounts 用途。
- 註冊僅接受 account、password、mail、phone、address、mainCompany。新帳號固定 level=1、certification=false，create_date 由後端設定，hash_key 以既有 ClientHashKeyGenerator.generateHashKey() 產生，密碼以 PBKDF2-HMAC-SHA256 儲存。
- EthClient 與建表 SQL 同步：certification TINYINT 以 Boolean／AttributeConverter 對應，取代 create_account；wallet_account 取代 main_account。公開註冊不接受這些系統欄位，回應也不揭露密碼或 hash_key。
- 成功 HTTP 201 / code 12000，data={id,account,certification:false}。帳號重複回 409 / 14002；Mail 去除前後空白、轉小寫並使用唯一約束 uq_eth_client_mail，重複回 409 / 14003。
- 既有資料庫的 Mail 升級使用 [唯一約束 migration](database/eth-client-mail-unique-migration.sql)，套用前須查重，不自動刪除或合併帳號。其他企業及綁定關係建表與範例資料位於 database/，既有資料庫須依實際結構選用 migration。

### 管理員登入與查詢授權

- POST /eth/admin/api/auth/login 比對 eth_admin 的帳密與 level 0，成功回 200 / 14100，發出綁定資料庫管理員 ID 的 15 分鐘 Redis Bearer token；帳號或密碼錯誤一律回 401 / 14103。
- GET /eth/admin/api/auth/session 還原目前身分；POST /eth/admin/api/auth/logout 撤銷憑證。Nuxt 代理使用 HttpOnly／SameSite=Strict Cookie，避免把 accessToken 放入瀏覽器的登入 JSON。
- AdminAccessConfiguration 與 AdminAuthorizationService 在讀取待審核資料及管理員／客戶 CRUD 前，驗證 Authorization 和 X-Admin-Account、X-Admin-Level、X-Admin-Hash-Key。每次重查 eth_admin，要求帳號、level 0、hash_key 及 token 綁定 ID 一致。
- 未登入或憑證失效回 401 / 11001；帳號、權限、hash_key 不符回 403 / 11002，data=null。公開客戶註冊不受管理員攔截器限制。
- 原本的本機示範管理員已透過 EthAdminService.create／JPA 建立，hash_key 共用既有 function，密碼使用 PBKDF2；未加入啟動時自動建立預設密碼的流程，Git 不包含本機帳密或資料庫內容。

### 待審核帳號 API

- GET /eth/admin/api/clients/pending 僅查 certification=0，排除 NULL 及已認證帳號。預設回傳全部符合資料，依 create_date 由舊到新、同日依 id 排序，NULL 日期置後。
- 可用 ?date=yyyy-MM-dd 篩選申請日；日期無效回 400 / 10001。成功回 200 / 14010 與 data 陣列；無結果為 data=[]。
- DTO 包含帳號與聯絡、企業、日期等必要欄位，不回傳客戶密碼或 hash_key。前端管理頁已接上真實查詢與日期篩選；審核通過、拒絕及寄信仍是後續工作。

### 統一回應與相關整合

- API 成功與錯誤統一為 {code,message,data}，業務碼由 ResponseCode／ResponseScenario 與全域 handler 管理，OpenAPI 一併補充，前端可據此顯示 Success 或 Error。
- 新增 Agent Harness 意圖分類及 API 目錄，分類結果只提供建議，不自動執行業務 API；管理員登入、Session 與登出也納入目錄。
- 補上 RAG 語意查詢、主題焦點及人員資訊的查詢處理，以及 Redis 聊天短期記憶、排程寫回與其他業務助手整合。模型可由 CHAT_MODEL 覆寫；預設 Bonsai 27B，embedding 使用 BGE-M3。
- 新增 Admin.sol／Client.sol 原始碼及 contract_api 的管理員唯讀檢查，並補充雙節點資訊載入、統一啟動腳本與 Postman 模擬／模型檢查資料。詳見 [合約 API](docs/contract-api.md)、[Harness 排錯](docs/agent-harness-troubleshooting.md)、[RAG 設計](docs/rag-design.md)。

### 本機啟動與驗證

本機資料庫密碼放在 Git 忽略的 .local/database.properties、.local/docker-mysql.env，或使用環境變數提供。第一次啟動先建立資料庫及所需表，詳細順序見前文與 [資料表 API 文件](docs/sql-data-api.md)。

~~~powershell
# 啟動 MySQL、Redis 與後端；需要本機 Docker 與已建立的設定。
docker compose up -d mysql redis
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local'

# 執行預設測試（即時模型、Redis 等外部測試另以各測試的開關啟用）。
.\mvnw.cmd test

# 只驗證此次註冊、查詢、授權與 API 目錄。
.\mvnw.cmd '-Dtest=AdminAuthorizationIntegrationTests,AdminPendingClientsIntegrationTests,EthCrudIntegrationTests,ClientRegistrationIntegrationTests,AgentApiCatalogTests,AuthTokenServiceTests' test
~~~

完整 Maven 測試共 176 項，172 項通過、4 項需要外部環境的測試依條件跳過，沒有失敗或錯誤；同時修正 API 目錄筆數及 Controller 測試依賴，讓測試契約符合新增路由。上述重點測試共 25 項已通過，並已使用真實 MySQL／Redis 與前端瀏覽器驗證登入、待審核查詢、日期篩選、帳號／level／hash_key 不符拒絕及登出撤銷。完整業務碼見 [回應碼表](docs/response-codes.md)。
