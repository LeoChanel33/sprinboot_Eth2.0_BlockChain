# 聊天長期記憶與 Redis 短期記憶

## 人物與話題焦點（2026-12-04）

每段對話另外保存 `RagConversationFocus`：目前談論的人員名單，以及最近一次解析完成的獨立搜尋問句。這份狀態與原始問答分開，不將歷史電話、地址或其他答案事實當作新問題的證據。

- 已確認單一人物時，「他的電話／地址／專長」會先帶入此人物，再交給 LLM 整理搜尋問句；連續個人屬性追問直接保留這個人物，不再讓額外的模型判斷任意清空焦點。
- 明確改問另一個人時更新人物；「Leo 的專案有哪些？」之後問「那 Tim 呢」，由解析模型保留專案這個詢問項目並換成 Tim。
- 完整的新主題優先依本次問句搜尋，例如改問 Gas 不會把之前的人名加進去；最近完整問句則供「那它的實際消耗呢」等技術追問延續。最後一位人物另外保留，直到出現新人物，因此之後再問「他的電話」仍可回到最後談到的人。
- 多人名單或比較會保存多個候選；單數「他」不能唯一判定時要求釐清。建立新對話會清空焦點，選回舊對話則恢復該段的焦點。

其他 RAG 回合由 `RagFocusTracker` 從本輪問題與回答抽取人名，驗證姓名確實出現，再更新人物。已知姓名的中英文對照僅依回答或已檢索來源標題中的明確別名關係對應；不寫死 Leo、Tim 等名字。焦點解析失敗時保留完整問答與新的搜尋主題，清空不確定的人物，下一輪仍可依近期原始對話重新判斷。

已知人物的直接屬性問句（例如「Leo 的專案有哪些？」）同樣直接保留此人物；中英文別名與職稱會合併為同一個候選，避免把一人誤判成多人。焦點模型先輸出動作、再輸出人名，並禁止把專案或技能清單當作人名。解析輸入最後放置本次問句，降低模型將舊問題當成當前問題的機會。含明確 Latin 對象且沒有代名詞或延續語氣的新問句不傳舊問答與焦點；「那 Tim 呢」「它的…」等追問仍帶入上下文。這是保守的上下文選擇，其他語意關係仍由模型判斷。

完整人員名單由已驗證的人員表格直接設定多人焦點，不再讓模型重新抽取表格姓名。若模型將實際新姓名錯標為 `keep`，仍須通過與 `replace` 相同的姓名出處、別名及重複檢查後才能更新。

焦點先隨回覆存入 Redis，再與訊息檢查點一同寫入 MySQL `chat_memory_conversation.focus_json`。因此焦點不受傳給模型的近期 8 則歷史視窗影響，登出、重新連線與重新載入也可恢復。它只提供對象與話題，不作為權限或登入身分，也不擴大 RAG 知識庫範圍。

新安裝使用更新後的 `database/chat-memory-schema.sql`。升級既有資料庫先套用可重複執行、只新增 nullable JSON 欄位的 `database/chat-memory-focus-migration.sql`：

```powershell
Get-Content -Raw database/chat-memory-focus-migration.sql | docker compose exec -T mysql sh -c 'export MYSQL_PWD=$MYSQL_PASSWORD; exec mysql -u$MYSQL_USER $MYSQL_DATABASE'
```

舊對話的空白焦點會從後續對話逐步建立，不會修改既有訊息正文。

驗證：47 項人物焦點、解析、人員名單及 WebSocket 測試通過，另有 3 項真實 Redis 整合測試通過。實際 Qwen、BGE-M3、Redis、MySQL 連續 19 輪驗證包含 Leo 屬性追問、改問 Tim 專案、五輪 Gas 新話題、技術「它」的追問、超過近期歷史視窗後的 Tim 電話、登出重載、多人釐清及新對話隔離；電話與地址對照原始人員資料。最後一輪實測為 17 次 `RAG_FOUND` 與 2 次預期的 `NEEDS_INPUT`。證據：`.local/rag-focus-final-tests.log`、`.local/rag-focus-final-redis-tests.log`、`.local/rag-focus-live-results.json`。這些案例驗證記憶與指代機制，不代表任意問法的模型準確率；較早試跑曾出現介紹回答生成失敗及 Tim 專案資料充分但模型回報不足，仍屬一般回答生成品質的限制。

## 現在的流程

1. 登入後建立 WebSocket，前端送出 `memory.open`。後端辨認記憶擁有者，先嘗試寫回同一擁有者先前連線的待存資料，再載入歷史主題清單，並將最近一段對話的近期內容存入 Redis。沒有歷史時建立空白短期記憶，不寫入空對話。WebSocket Session attributes 只保存伺服器產生的 Redis key。
2. 前端呈現歷史主題、詢問類別、主要索引與更新時間。可搜尋、分類、分頁、選取舊對話或建立新主題。最新一段對話預先恢復，其他對話按需拉回。
3. 前端只送本次問題。Socket 依 Redis 中初始化的 `userContext.level` 固定選擇分流範圍，再由 Harness 使用本輪 `message` 與 `context` 判別功能；辨識到功能時回傳建議 API 或缺少參數，不執行業務 API。無法對應功能時再走一般聊天串流，其上下文由後端讀取 Redis 組裝，包含系統規則、登入背景、近期完整對話和本次問題。
4. 問題與完成的回覆先寫入 Redis。每 30 秒將待存訊息以交易寫回 MySQL；切換主題、查歷史清單或較早訊息時也會先寫回，讓 SQL 歷史查詢包含本輪內容。分類與儲存由程式保證，不依賴 LLM 呼叫工具。
5. 登出按鈕呼叫後端 `memory.logout`。若推論中，先停止並保存已收到的回覆片段，標記為 `INTERRUPTED`；沒有片段則標記 `FAILED`。MySQL 交易提交後才刪除 Redis 記憶與 Session 的 key，再回應 `saved:true`；前端收到確認後才清除登入狀態與畫面。
6. MySQL 儲存失敗時保留 Redis 中待儲存資料，讓排程或使用者重試。重試以訊息 UUID 去重，避免重複寫入；Redis 以 Lua compare-and-set 避免排程與聊天更新互相覆蓋。MySQL 已提交但 Redis 確認失敗時，重試仍不重複新增訊息。
7. 一般斷線會停止推論並嘗試寫回／清理記憶。後端突然終止時，Redis 中的待存資料可由重啟後的排程繼續寫回；同一擁有者重新登入也會先嘗試寫回。串流中的片段仍在推論工作中，完成或中止前未逐片寫入 Redis，突然終止時可能遺失。重新連線不自動重送問題。

短期記憶現在保存在 **Redis**，包含登入背景、近期訊息、待存訊息與生成狀態；後端 WebSocket Session attributes 只保留不透明的記憶 key。每個連線有獨立 key：`chat:memory:{chat-memory}:<UUID>`，不接受前端指定 key。`chat:memory:{chat-memory}:index` 記錄待排程處理的 key；建立／刪除記憶與更新索引由 Lua 原子完成。MySQL 保存長期歷史；Ollama 模型權重沒有被修改。

## Redis 部署與寫回

執行 `docker compose up -d redis`，以 `docker compose exec -T redis redis-cli ping` 驗證 `PONG`。
服務只開放 `127.0.0.1:6379`，使用 `redis:7.4-alpine`，將主機 `D:\docker_volume\radis` 掛載到容器 `/data`（須先建立主機目錄），啟用 AOF `everysec` 與 `noeviction`。
後端透過 `spring.data.redis.*` 連線；環境變數為 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_DATABASE`。
既有 `/ws/chat` 的 `memory.*` 與聊天契約不變，前端不需要直接連線 Redis；`GET /eth/client/api/redis` 使用相同 Redis 設定。

排程間隔為 `CHAT_MEMORY_FLUSH_INTERVAL_MS`（預設 30000 毫秒）。閒置清理為 `CHAT_MEMORY_IDLE_TIMEOUT_MS`（預設 1800000 毫秒，至少 180000 毫秒，避免短於推論時間）。
未存資料不設定 Redis TTL；排程僅在 MySQL 提交成功後清理閒置記憶，失敗保留並重試。遺留的生成狀態在閒置清理時補上一則空白 `FAILED` 回覆。
Redis 不可用時聊天記憶操作回報失敗，不退回程序內 Session，也不回報已儲存成功。
若 Redis 在回覆完成／中止時失聯，推論工作會暫留回覆緩衝，每 3 秒重試保存；使用者重試登出也會先重試保存。保存成功前不接受下一輪聊天。此緩衝仍在目前程序內，若程序也終止，尚未送達 Redis 的回覆仍可能遺失。
AOF 每秒同步仍可能在 Redis 主機故障時遺失最近約一秒寫入；資料保存在主機 `D:\docker_volume\radis`，可跨容器重建保存。Redis 使用 bind mount，`docker compose down -v` 不會刪除此主機目錄，但仍會刪除 Compose 管理的 MySQL named volume。
目前排程與登入恢復會遍歷此應用程式的記憶索引，適用本機示範規模；多連線可載入同一主題，但各連線的近期上下文不會即時同步。

## 身分隔離

目前專案仍採前端模擬錢包登入，沒有真正的伺服器登入驗證。本機 `local` profile 以 `chat.memory.allow-demo=true` 啟用示範：瀏覽器產生隨機 256-bit 識別碼並存於 localStorage，搭配帳號衍生 owner key，只有相同帳號及識別碼能存取那份歷史。資料庫只存 SHA-256 owner key，不存原始識別碼。

這不是正式帳號認證：同一瀏覽器的持有者仍可修改前端帳號，清除瀏覽器資料也會失去該份示範歷史的存取方式；不可將此模式用在多人共用電腦或公開服務。跨裝置不會自動共用紀錄。

正式模式預設 `chat.memory.allow-demo=false`：必須有握手階段由伺服器驗證產生的 Principal，owner key 根據 Principal 的穩定使用者 ID 派生。前端自述帳號、等級、錢包不得作為授權依據。既有 `CHAT_REQUIRE_AUTH=true` 也可要求在握手後拒絕匿名連線，但仍須另外實作真正登入驗證。所有歷史讀取、載入與寫入都用 owner key 限制，不接受前端指定別人的 owner key。

## 資料表與分類

DDL：後端 `database/chat-memory-schema.sql`，對現有 MySQL `eth20` 新增兩張表：

| 表 | 重要欄位 |
| --- | --- |
| `chat_memory_conversation` | 對話 UUID、owner key、帳號、主題、類別、主要索引、建立／更新時間 |
| `chat_memory_message` | 訊息 UUID、全域遞增 sequence、對話 ID、角色、文字、每次詢問類別／主要索引、完成狀態、時間 |

主題可自行填寫；留空則取第一個問題前 80 字。主題主要索引留空時以第一個問題的正規化文字前 120 字建立。每個問題也各自記錄分類和主要索引，對應的 AI 回覆沿用該問題索引。

類別為 `general/account/wallet/transfer/blockchain/preference`。初版以明確關鍵字規則分類，不宣稱是 LLM 語意分類；主題分類可在建立時選擇。列表依類別篩選時也檢查對話內問題分類；文字搜尋涵蓋主題、主題索引及問題索引。索引是可追溯文字鍵與 SQL 索引，不是向量檢索。RAG 表保持獨立，本次沒有把聊天內容自動灌入共用 RAG。

已保存的偏好文字會在恢復該段對話後提供給模型；尚未自動提煉成跨所有主題的使用者偏好檔案或摘要。初版不混合不同主題的全部歷史，以免帶入錯誤背景。過長的舊內容可在畫面分頁查看，但不會全量塞進模型。

## WebSocket 契約

所有請求有唯一 `id`；記憶操作成功回傳 `{id,type:"memory",data:...}`，失敗回傳 `{id,type:"error",message:...}`。

| type | 請求欄位 | 成功資料 |
| --- | --- | --- |
| `memory.open` | `userContext`、本機模式 `deviceKey` | 主題清單、分頁、identityMode、可選的 `current` 最近對話 |
| `memory.list` | `category`、`query`、`offset` | conversations、hasMore |
| `memory.load` | conversationId | 最近 50 則訊息、主題資訊、hasMore |
| `memory.older` | beforeSequence | 目前對話更早的 50 則訊息、hasMore |
| `memory.new` | 可選 title、category、primaryIndex | 新對話 ID 與空訊息清單 |
| `memory.logout` | 無 | saved:true；已寫回 MySQL，並清除 Redis 記憶及後端 Session key |
| `chat` | message（1～4000 字）、選填 context | 先判別功能，回傳 agent.result 與 delta/done；一般聊天沿用 delta/done；失敗回傳 error |
| `agent` | message（1～4000 字）、選填 context | 僅回傳功能判別的 agent.result 與 delta/done，不進一般聊天 |

## 聊天室 Agent 分流

`/ws/chat` 是主要入口。當 Harness 已啟用且 `chat.agent-routing=true`（預設）時，原有 `type:"chat"` 會先進行功能判別；原本的 `memory.open`、歷史載入與登出協定沿用。

前端可送：

```json
{
  "type": "chat",
  "id": "chat-001",
  "message": "我想知道現在的 Gas 費用",
  "context": {}
}
```

Socket 固定以 `memory.open` 存入 Redis 的 `userContext.level` 選擇分流範圍：`1` 對應 `Client`，`0` 對應 `Admin`。缺少、`null` 或其他整數值沿用 `Client` 預設。每則訊息的 `role` 欄位與後續 `userContext.level` 都不覆寫此對應；修改 level 後需重新連線並送出 `memory.open`。未使用聊天記憶服務時，採用本則已驗證格式的 `userContext.level`。這只是功能分流，不是身分授權；REST `/api/agent/route` 仍接受其既有 `role` 參數。`context` 是 API 參數物件，可省略，與登入背景 `userContext` 分開使用。

目前前端登入後先送 `memory.open`，包含 `deviceKey` 與 `userContext` 的 `account`、`level`、`walletAddress`、`isConnected`；聊天再送 `type/id/message/userContext`。前端不會自動送出 `role`、資料庫 `userId`、API `context`、密碼、電話或電子郵件。

當 Harness 選中 `wallet_balance` 時，後端以明確 `context.address`、本輪文字中的地址、`memory.open` 存入 Redis 的錢包地址為優先順序補齊參數。只有在文字未指定地址時才使用 Redis 中的初始化錢包；後續訊息的 `userContext` 不會覆寫已建立的背景。沒有已知地址時回傳 `NEEDS_INPUT/address`，不採用模型臆造或佔位地址。此預設值只用於錢包餘額建議，不會替封鎖、轉帳或其他操作自動填入登入錢包，也不作為授權依據。

辨識到功能或缺少參數時，依序回傳：

1. `{id,type:"agent.result",data:{requestId,role,status,operation,httpMethod,path,parameters,missingFields,expectedOutput,reply,executed:false}}`，供前端呈現功能卡片或參數欄位。
2. `{id,type:"delta",content:"..."}`，內容是可讀的建議 API、已知參數與缺漏提示，既有聊天畫面可繼續顯示。
3. `{id,type:"done",content:""}`，表示文字回覆已完成並保存至既有聊天記憶。

功能建議以文字保存；`agent.result` 結構資料是當次 Socket 通知，不另存為工具執行紀錄。`NEEDS_INPUT` 只提示缺少欄位；前端補齊欄位後以新 `id` 重送原需求及完整 `context`，目前不會把下一則簡短文字自動合併成待處理操作。

若 `chat` 的判別為 `UNSUPPORTED`，會走一般聊天並維持 `delta/done` 串流。若只想做功能判別，改送 `type:"agent"`，此時 `UNSUPPORTED` 也會以 `agent.result/delta/done` 回傳，不進一般聊天。模型失敗會回傳 `error`，不宣稱執行成功；登出與斷線沿用現有工作中止與記憶儲存流程。

若 level 1（Client）要求目錄中僅限 Admin 的功能，會直接回傳 `{id,type:"error",code:403,message:"權限不足，無法查詢或調用此功能。"}`，不回傳該功能的路徑、參數或 `agent.result`，也不轉入一般聊天。已知的管理 API 路徑、功能代號與明確管理提示（例如緊急停權、提款審核、調整 Gas 倍率、同步黑名單）會在模型呼叫前檢查；其他自然語言由模型辨識意圖，再由後端以功能目錄角色規則拒絕越權。一般聊天的 `UNSUPPORTED` 與權限不足分開處理。

模型的內部分類目錄包含所有意圖，以辨識並拒絕越權需求；對外 `operations?role=Client` 仍只列出 Client 目錄。角色不能由提示詞、聊天訊息的 `role` 或後續 `userContext.level` 改變。這是 Harness 分流層的功能權限檢查；目前 `memory.open` 的 level 仍是前端背景資料，並非已驗證的登入身分，直接呼叫原本 Admin REST Controller 的權限仍需由該 API 的身分驗證層保護。

設定 `CHAT_AGENT_ROUTING=false` 可關閉一般 `chat` 的自動判別，`type:"agent"` 仍可明確使用 Harness。若設定 `AGENT_HARNESS_ENABLED=false`，一般聊天直接使用原本串流，`agent` 訊息回傳未啟用錯誤。REST `/api/agent/route` 仍保留供 Swagger 測試；Socket 直接呼叫相同的 `AgentHarness` Bean。

`chat` 或 `agent` 訊息也可傳入頂層 `businessType: "其他業務"`，直接查詢伺服器設定的 RAG 知識庫，無須 API 意圖分類。此明確選擇在 `CHAT_AGENT_ROUTING=false` 時仍有效；Harness 整體停用時會拒絕，不會靜默轉成聊天。結果以 `agent.result` 的 `sources`、`RAG_FOUND/RAG_NOT_FOUND` 與 `delta/done` 傳回，保存可閱讀的段落與來源。無命中時不退回聊天。`executed=false` 仍表示未呼叫業務 API，並不表示沒有讀取向量資料庫。Socket 範例見 [chat-rag-message.json](chat-rag-message.json)。前端現有聊天送出邏輯尚未自動加入此欄位。

驗證：`mvnw.cmd "-Dtest=ChatAgentSocketTests,ChatSocketHandlerTest,ChatMemoryServiceTest" test`。Socket 整合測試以真正 WebSocket、H2 聊天記憶與 HTTP Ollama 替身執行；可設定 `-Dagent.simulation.url=http://localhost:4011/ollama` 改用既有 Postman 模擬服務。

`userContext` 於 open 複製白名單，排除密碼和 token；Session 期間以初始化背景為準，修改背景須重新連線。每頁 50 個主題／訊息；切換主題時禁止同時推論。訊息 sequence 以字串回傳，避免 JavaScript 整數精度問題。跨分頁插入新主題可能使 offset 分頁出現重複／位移，重新搜尋可刷新列表；訊息使用 sequence 游標。

Redis 的近期上下文上限 200 則、總文字約 100000 Java 字元，推論使用最近至多 20 則已完成訊息並限制歷史加問題約 48000 字元；這是字元限制，不是精確 token 計數，模型輸入窗較小時仍需調整。待存訊息獨立保存，不因近期上下文截短而丟失；寫回後原文完整保存在資料庫。空閒 WebSocket 30 分鐘會關閉並走斷線儲存流程。既有推論上限 120 秒；MySQL 歷史目前沒有自動到期或前端刪除功能。

## 執行與驗證

先將 SQL 套用到已選取的 `eth20`，啟動 Docker Redis，再啟動更新後的 Spring Boot。舊客戶端只送 messages 的協定已被後端記憶管理流程取代；請重新整理 Nuxt 頁面。

前端：`npm.cmd run test:chat`、`npm.cmd run build`。後端：`mvnw.cmd "-Dtest=ChatMemoryServiceTest,ChatSocketHandlerTest" test`。

Redis 實際整合驗證：`mvnw.cmd "-Dredis.integration=true" "-Dtest=RedisChatMemoryStoreTest,ChatMemoryServiceTest,ChatAgentSocketTests,ChatSocketHandlerTest" test`。
`RedisChatMemoryStoreTest` 使用本機 Redis 的 database 15，可用 `-Dredis.test.port=6379` 指定連接埠；只清理測試建立的 key，不執行 `FLUSHDB`。
涵蓋真實 Redis 緩存／寫回、MySQL 故障保留資料、服務重建恢復、重試去重、原子並行更新與登出清理。其他 Socket 測試使用序列化記憶儲存替身與 H2，不需要 Redis。

元件測試涵蓋登入查歷史、選取對話、前端不自帶歷史上下文、串流回覆、登出等待儲存確認、失敗維持登入、再次登入與識別碼持續。後端隔離資料庫測試涵蓋使用者與識別碼隔離、權限拒絕、登出清除 Session、儲存失敗保留資料與重試去重、分類索引、歷史分頁與上下文上限。另已用執行中的 WebSocket → Ollama → MySQL 實測完整往返及不同識別碼的存取拒絕。
