# sql_data 資料表與 CRUD API

依照根目錄 sql_data.txt 建立四組獨立 Entity、Repository、Service、Controller。
既有 user_accounts、blockchain_nodes、platform_accounts 與原 API 保留；本次沒有搬移舊資料。

## 建立 MySQL 資料表

確認連線目標後，在專案根目錄執行：

```powershell
Get-Content -Raw database/eth-schema.sql | docker exec -i mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE"'
```

容器使用 .local/docker-mysql.env 的本機密碼。首次初始化空的 MySQL volume 時會自動建立資料庫及執行建表腳本；Spring Boot 啟動本身不會建表。MySQL DDL 不具整批交易回滾效果，腳本不包含 DROP。
資料表已存在時腳本會失敗；請先比較既有 schema，勿直接重複執行。
Spring Boot 仍使用 DB_URL、DB_USERNAME、DB_PASSWORD 或既有 .local/database.properties。
不會將 sql_data.txt 的資料庫密碼複製到程式碼。

## 資料型別與約束

- eth_admin、eth_client：id 使用 MySQL INTEGER AUTO_INCREMENT；account 必填且唯一，保留大小寫；password 必填。
- eth_client：`certification TINYINT NULL` 取代 `create_account`，以 `Boolean certification` 與 `AttributeConverter<Boolean, Byte>` 映射；`wallet_account VARCHAR(255)` 取代 `main_account`，JSON 使用 `walletAccount`。新帳號由 service 固定設為未認證，請求可省略 certification；更新省略時保留既有狀態（含舊資料的 null）。eth_admin 的 create_account 保持原定義。
- password 僅接受寫入，使用 PBKDF2-HMAC-SHA256（600000 次、隨機 16-byte salt、256-bit hash）儲存，查詢不回傳密碼或 hash。本次不新增登入驗證功能。
- eth_log：原檔未指定主鍵，補上 INTEGER IDENTITY id；六個 log 欄位使用 TEXT。
- eth_client_detail：hash_key 使用 VARCHAR(255) 主鍵；不額外假設與 eth_client 的外鍵關係。
- 其他字串使用 VARCHAR(255)，date 使用 DATE / LocalDate（yyyy-MM-dd），cash 依原規格使用 DOUBLE / Double。
- createDate 未提供時預設當天；更新未提供時保留原值。detail.modifyDate 由伺服器設定為當天。
- cash 使用浮點數，若後續需要精確金額運算，需另外確認並改成 NUMERIC / BigDecimal。

## HTTP 合約

Swagger UI：/swagger-ui/index.html；由 Controller 與 Entity 產生的 OpenAPI：/v3/api-docs。

| 資源 | 路徑 | 單筆主鍵 |
| --- | --- | --- |
| 管理員 | /api/eth/admins | Integer id |
| 客戶 | /api/eth/clients | Integer id |
| 操作紀錄 | /api/eth/logs | Integer id |
| 客戶明細 | /api/eth/client-details | String hashKey |

每組支援：

| 方法 | 路徑 | 回應 |
| --- | --- | --- |
| GET | 資源路徑?page=0&size=20 | 200，data 為 Spring Page，data.content 為資料陣列 |
| GET | 資源路徑/{id} | 200；不存在為 404 |
| POST | 資源路徑 | 201，建立後資料 |
| PUT | 資源路徑/{id} | 200，更新後資料；不存在為 404 |
| DELETE | 資源路徑/{id} | 200，data 為 null；不存在為 404 |

所有回應統一為 `{code, message, data}`，詳見 [回應碼與前端契約](response-codes.md)。page 從 0 開始，size 為 1..100，依主鍵排序。錯誤參數為 400；唯一約束衝突為 409。
POST 的流水號 id 不可指定；detail POST 必須提供 hashKey。
PUT 的主鍵以 URL 為準；其他欄位採完整取代，未提供的選填欄位清空。
例外：password 省略時保留原 hash，createDate 省略時保留原日期；客戶 certification 省略時保留原認證狀態。
PUT 的 account 仍必填。password 空白視為錯誤，最長 1024 字元。
目前沿用專案現有存取方式，未新增身分驗證與角色授權；level 是儲存欄位。

JSON 使用 camelCase，資料庫使用 sql_data.txt 的 snake_case 名稱。

新增客戶：

```json
{
  "account": "client001",
  "password": "example-password",
  "level": 1,
  "mail": "client@example.com",
  "phone": "0912345678",
  "address": "Taipei",
  "hashKey": "wallet001",
  "mainCompany": "Example",
  "walletAccount": "wallet001"
}
```

新增客戶不需傳遞 `certification`，回應會包含 `certification: false`；資料庫儲存為 0。更新客戶時可使用 JSON boolean 更新認證狀態，省略則保留原值。

新增明細：

```json
{"hashKey":"wallet001","cash":100.5,"agreedAccount":"admin001"}
```

新增紀錄：

```json
{"registerLog":"client001 registered","modifyLog":"profile updated"}
```

## 驗證

EthCrudIntegrationTests 以 Spring Boot 隨機 HTTP port 和獨立 H2 執行 API 測試。
涵蓋四資源 CRUD、唯一約束、主鍵、密碼雜湊與回應隱藏、分頁限制、404 與缺少密碼。
這些測試不會連線或修改本機 MySQL；H2 相容模式不能代替真實 MySQL 驗證。

## Client_APIController 帳號註冊

POST /eth/client/api/accounts/register 接受 account、password（8–128 字）、mail、phone、address、mainCompany。呼叫 ClientApiService → EthClientService → EthClientRepository.saveAndFlush，寫入 eth_client；與既有 /users/register 的 user_accounts 註冊功能獨立。

新帳號由 server 固定 level=1、certification=false，createDate 預設當天。ClientHashKeyGenerator.generateHashKey() 使用 SecureRandom 產生 32-byte 隨機資料並編成 64 字元十六進位 hash_key；此欄位不是錢包私鑰。密碼交由既有 PasswordHash 雜湊。hash_key、certification、level、walletAccount 都不在公開註冊 DTO 中，更新省略 hashKey 時保留原值。

成功回 HTTP 201 與 {code:12000,message,data:{id,account,certification:false}}；重複帳號回 HTTP 409／code 14002，回應不包含密碼、hash_key 或錢包資料。Nuxt server 透過私有設定 NUXT_CLIENT_API_BASE 轉送這個 API，不再直接連 MySQL。

## 客戶 Mail 唯一性

eth_client.mail 使用具名唯一約束 uq_eth_client_mail，MySQL collation 為 utf8mb4_0900_as_ci（大小寫不敏感、重音敏感）。新增與更新時由 EthClientService 去除前後空白並轉小寫；重複 Mail 回 HTTP 409／業務碼 14003。更新保留同一帳號的 Mail 不會誤判。資料庫約束同時保護併發請求；底層同一具名約束衝突會映射為相同業務碼。公開註冊 Mail 必填，既有 CRUD 仍允許 null（不代表一個 Mail 地址）。

既有資料庫使用 database/eth-client-mail-unique-migration.sql，套用前必須先查重；不自動刪除或合併既有帳號。

## Admin 待審核帳號查詢

GET /eth/admin/api/clients/pending 由 Admin_APIController 呼叫 EthClientService 的唯讀方法，再以 JPA 查詢 eth_client。只包含 certification=0（JSON false），不將 NULL 或已認證資料視為待審核。預設回傳全部符合資料，依 create_date 由舊到新、同日依 id 遞增，沒有日期的舊資料置後；不做隱藏分頁或筆數截斷。

可使用 ?date=2026-12-31 篩選單一建立日期；日期為 yyyy-MM-dd，無效日期回 HTTP 400／code 10001。查詢成功回 HTTP 200 與 {code:14010,message:"待審核帳號查詢成功",data:[...]}，無符合資料時 data=[]，仍為成功。

每筆 data 包含 id、account、level、createDate、certification、mail、phone、address、mainCompany、walletAccount；不包含密碼雜湊或內部 hash_key。前端管理頁驗證管理員後依 data 呈現；既有審核通過與寄信流程未包含在查詢操作中。

## 管理員身分驗證

POST /eth/admin/api/auth/login 提交 account、password。後端從 eth_admin 比對 PBKDF2 密碼，確認 level=0 且 hash_key 有效後，發出綁定 eth_admin:id 的 15 分鐘 Redis Bearer token。成功 HTTP 200 / code 14100，data={admin:{id,account,level,hashKey},accessToken,expiresIn}；帳號或密碼錯誤一律 HTTP 401 / code 14103。

GET /eth/admin/api/auth/session 需 Authorization: Bearer <accessToken>，成功 code 14100、data 為目前資料庫的管理員身分。POST /eth/admin/api/auth/logout 使用相同 Authorization 撤銷 token，成功 code 0。

GET /eth/admin/api/clients/pending 及 /api/eth/admins、/api/eth/clients 全部 CRUD 需同時帶以下 headers：

- Authorization: Bearer <accessToken>
- X-Admin-Account: 已驗證管理員帳號
- X-Admin-Level: 0
- X-Admin-Hash-Key: 該帳號資料庫的 hash_key

AdminAccessConfiguration 在 Controller 執行前呼叫 AdminAuthorizationService。每次重新查 eth_admin，核對 token 綁定 ID、前端帳號、資料庫 level=0、前端 level 與 hash_key。憑證無效或缺少回 HTTP 401 / code 11001；身分、權限或 hash_key 不符回 HTTP 403 / code 11002，data=null。修改資料庫權限或 hash_key 會在下次請求生效。回應禁止快取。

Nuxt 代理把 Bearer token 存在 HttpOnly / SameSite=Strict Cookie，不透過登入 JSON 傳回瀏覽器；查詢身分置於 headers，避免 hash 出現在網址。公開 Client_APIController 註冊不需管理員驗證。

本機原示範管理員 admin_user_001 已以 EthAdminService.create 經 JPA 建立，level=0，沿用原示範資料；hash_key 與客戶註冊共用 ClientHashKeyGenerator.generateHashKey()，密碼以既有 PasswordHash 儲存。此操作不包含正式環境的預設密碼或啟動自動種入流程。
