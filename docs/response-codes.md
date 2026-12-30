# 前端回應格式與業務碼

本文件適用於本 Spring Boot 專案的 REST Controller。所有成功與失敗回應統一為 `{code, message, data}`。Swagger、靜態檔案、Actuator 與 WebSocket 不使用 REST 包裝。

```json
{"code":12000,"message":"使用者註冊成功","data":{"id":1,"username":"leo","email":"leo@example.com"}}
```

```json
{"code":14002,"message":"客戶帳號已存在","data":null}
```

`code` 是穩定的業務碼，`message` 是可顯示的訊息，`data` 是原本 API 的資料。HTTP 201、400、401、403、404、409、500 等狀態仍保留。四組 CRUD 刪除成功從 HTTP 204 改為 HTTP 200，回傳 `{"code":0,"message":"操作成功","data":null}`；分頁陣列改從 `data.content` 讀取。

不要只用 `code === 0` 判斷是否成功：使用者註冊為 `12000`；RAG 無符合資料為 `17101`，仍屬 HTTP 200 的正常查詢結果。前端先依 HTTP 狀態處理錯誤，再依業務碼呈現情境。既有示範交易與管理操作仍是示範，回應碼不代表新增了真實簽署、轉帳或部署能力。

## 啟動註冊與注入

`ResponseCodes` 標記為 `@Component("responseCodes")`，啟動時由 `Application` 的 component scan 註冊成 singleton Bean，建構子會檢查數字是否重複。Service、Controller 均以建構子注入同一實例，不需要手動註冊每一個 enum 常數。

```java
@Service
@RequiredArgsConstructor
public class ExampleService {
    private final ResponseCodes responseCodes;

    public User find(Long id) {
        return repository.findById(id)
            .orElseThrow(() -> responseCodes.exception(ResponseCode.USER_NOT_FOUND));
    }
}
```

現有 JPA Service 已接入專屬錯誤碼；驗證憑證、Agent、RAG 與合約呼叫錯誤使用 `BusinessException` 攜帶業務碼。`BusinessException` 保留 `ResponseStatusException` 的 HTTP 語意。未指定業務碼的舊例外依 HTTP 狀態提供保底碼；未預期例外不回傳內部錯誤內容。

Controller 原本回傳的 DTO、Map、List、boolean 與 String 由 `ApiResponseAdvice` 統一包裝。已回傳 `ApiResponse` 時不重複包裝。指定成功情境可使用：

```java
@PostMapping("/users/register")
@ResponseStatus(HttpStatus.CREATED)
@ResponseScenario(ResponseCode.USER_REGISTERED)
public UserView register(@RequestBody Registration request) {
    return service.registerUser(request);
}
```

若需要直接產生回應，可注入 Bean 後呼叫 `responseCodes.success(ResponseCode.USER_REGISTERED, data)`；HTTP 狀態仍由 Controller 的 `@ResponseStatus` 或 `ResponseEntity` 設定。

## 前端與 WebSocket

相鄰 Nuxt 專案的 `app/plugins/apiGateway.ts` 會取出 Spring 回應的 `data`，讓現有功能模組維持原本的資料型別。失敗會拋出 `ApiResponseError`，包含 `code`、`statusCode`、`message`、原始 envelope 與 cause。本站 `/api/demo`、`/api/registration` 保留自己的原格式，共用處理器同時相容這兩種資料來源。

WebSocket 保留 `id`、`type`、`content`、`message`、`data` 等串流欄位，增加 `responseCode` 表示業務碼。原有錯誤事件的 `code` 仍保留 HTTP 語意；例如 Agent 權限拒絕是 `code:403`、`responseCode:11002`。Agent 結果依 `status` 對應 17000／17001／17002／17100／17101／17102。`done` 表示串流完成，業務碼為 16000，回答是否找到資料仍看前面的 `agent.result`。

## 業務碼目錄

完整註解以 `ResponseCode.java` 為準；`GET /api/response-codes` 可取得所有數字、名稱、預設訊息及建議 HTTP 狀態。目錄列出可使用的情境，實際回應由 Controller annotation、Service 例外及統一處理器決定；新增功能時請明確選擇相應代碼。

| 區段 | 功能 |
| --- | --- |
| 0 | 通用成功 |
| 10xxx | 參數、JSON、資料衝突與系統錯誤 |
| 11xxx | 登入驗證與權限 |
| 12xxx | 使用者、跨平台帳號 |
| 13xxx | 節點登錄與查詢 |
| 14xxx | 客戶、管理員、明細與日誌 CRUD |
| 15xxx | ETH 錢包、交易、合約與管理設定 |
| 16xxx | 聊天與歷史紀錄 |
| 17xxx | Agent 與 RAG |
| 18xxx | Redis、Kafka 與其他上游服務 |

發布後勿修改或重用既有數字。新增 enum 項目時，必須附上情境註解及 HTTP 狀態；Bean 在啟動時會拒絕重複碼。

| Code | Name | Message | HTTP |
| --- | --- | --- | --- |
| 0 | `SUCCESS` | 操作成功 | 200 |
| 10001 | `INVALID_ARGUMENT` | 請求參數錯誤 | 400 |
| 10002 | `INVALID_JSON` | JSON 格式或欄位值錯誤 | 400 |
| 10003 | `RESOURCE_NOT_FOUND` | 找不到指定資料 | 404 |
| 10004 | `DATA_CONFLICT` | 資料衝突，請確認是否重複登錄或重新讀取後再試 | 409 |
| 10005 | `METHOD_NOT_ALLOWED` | 不支援此請求方法 | 405 |
| 10006 | `UNSUPPORTED_MEDIA_TYPE` | 不支援此內容格式 | 415 |
| 10999 | `INTERNAL_ERROR` | 系統發生異常，請聯繫管理員 | 500 |
| 11001 | `AUTH_TOKEN_INVALID` | 登入憑證無效或已過期，請重新登入 | 401 |
| 11002 | `ACCESS_DENIED` | 權限不足，無法查詢或調用此功能 | 403 |
| 12000 | `USER_REGISTERED` | 使用者註冊成功 | 201 |
| 12001 | `USER_NOT_FOUND` | 找不到使用者 | 404 |
| 12002 | `USER_ALREADY_REGISTERED` | 使用者名稱或電子郵件已註冊 | 409 |
| 12100 | `PLATFORM_LINKED` | 平台帳號綁定成功 | 201 |
| 12101 | `PLATFORM_ALREADY_LINKED` | 平台帳號已綁定 | 409 |
| 13000 | `NODE_REGISTERED` | 節點註冊成功 | 201 |
| 13001 | `NODE_NOT_FOUND` | 找不到節點 | 404 |
| 13002 | `NODE_ALREADY_REGISTERED` | 節點已註冊 | 409 |
| 13003 | `NODE_UNAVAILABLE` | 區塊鏈節點暫時無法使用 | 503 |
| 13004 | `NODE_QUERY_DEGRADED` | 部分節點無法使用，請查看各節點狀態 | 200 |
| 14001 | `CLIENT_NOT_FOUND` | 找不到客戶資料 | 404 |
| 14002 | `CLIENT_ACCOUNT_EXISTS` | 客戶帳號已存在 | 409 |
| 14003 | `CLIENT_MAIL_EXISTS` | 此電子郵件已註冊，請使用其他 Mail | 409 |
| 14010 | `CLIENT_PENDING_LISTED` | 待審核帳號查詢成功 | 200 |
| 14100 | `ADMIN_AUTHENTICATED` | 管理員驗證成功 | 200 |
| 14101 | `ADMIN_NOT_FOUND` | 找不到管理員資料 | 404 |
| 14102 | `ADMIN_ACCOUNT_EXISTS` | 管理員帳號已存在 | 409 |
| 14103 | `ADMIN_CREDENTIALS_INVALID` | 管理員帳號或密碼不正確 | 401 |
| 14201 | `CLIENT_DETAIL_NOT_FOUND` | 找不到客戶明細 | 404 |
| 14202 | `CLIENT_DETAIL_EXISTS` | 客戶明細已存在 | 409 |
| 14301 | `LOG_NOT_FOUND` | 找不到操作紀錄 | 404 |
| 15000 | `BALANCE_QUERIED` | 餘額查詢完成 | 200 |
| 15001 | `TRANSACTION_SUBMITTED` | 交易已送出，等待確認 | 200 |
| 15100 | `CONTRACT_QUERIED` | 合約查詢完成 | 200 |
| 15101 | `CONTRACT_CALL_FAILED` | 合約呼叫失敗 | 502 |
| 15200 | `ADMIN_CONFIG_UPDATED` | 管理設定更新完成 | 200 |
| 16000 | `CHAT_COMPLETED` | 回覆完成 | 200 |
| 16001 | `CHAT_NOT_FOUND` | 找不到對話 | 404 |
| 16002 | `CHAT_BUSY` | 請等待回覆完成後再操作 | 409 |
| 16003 | `CHAT_UNAVAILABLE` | 聊天服務暫時無法使用 | 503 |
| 16004 | `CHAT_TIMEOUT` | 回覆逾時，請稍後再試 | 504 |
| 16005 | `CHAT_MEMORY_ERROR` | 聊天記憶操作失敗，請稍後再試 | 503 |
| 17000 | `AGENT_PLANNED` | 功能判別完成，尚未執行操作 | 200 |
| 17001 | `AGENT_NEEDS_INPUT` | 請補充必要資訊 | 200 |
| 17002 | `AGENT_UNSUPPORTED` | 目前沒有對應功能 | 200 |
| 17003 | `AGENT_BUSY` | 需求判別忙碌中，請稍後再試 | 429 |
| 17004 | `AGENT_TIMEOUT` | 需求判別逾時，請稍後再試 | 504 |
| 17005 | `AGENT_MODEL_ERROR` | 模型判別失敗，請稍後再試 | 502 |
| 17006 | `AGENT_INTERRUPTED` | 需求判別已中斷 | 503 |
| 17100 | `RAG_FOUND` | 知識檢索完成 | 200 |
| 17101 | `RAG_NOT_FOUND` | 找不到相關知識資料 | 200 |
| 17102 | `RAG_INSUFFICIENT` | 資料不足以回答問題 | 200 |
| 17103 | `RAG_DISABLED` | 知識檢索尚未啟用 | 503 |
| 17104 | `RAG_FAILED` | 知識檢索失敗，請稍後再試 | 502 |
| 18001 | `REDIS_UNAVAILABLE` | 快取服務暫時無法使用 | 503 |
| 18002 | `KAFKA_UNAVAILABLE` | 訊息服務暫時無法使用 | 503 |
| 18003 | `UPSTREAM_ERROR` | 外部服務回應異常 | 502 |
| 18004 | `UPSTREAM_TIMEOUT` | 外部服務回應逾時 | 504 |
| 18005 | `SERVICE_UNAVAILABLE` | 服務暫時無法使用 | 503 |
| 18006 | `TOO_MANY_REQUESTS` | 請求過於頻繁，請稍後再試 | 429 |
