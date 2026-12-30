# RAG 資料庫設計

已選擇現有 MySQL 8.4 / `eth20`，不更換既有資料庫。DDL 為 `database/rag-schema.sql`（後端專案）；前端專案保留同名設計來源 `docs/rag-schema.sql`。

## 持續人物與話題追問（2026-12-04）

聊天室現在將「最後談到的人物」與「最近完整搜尋問句」分別保存。電話、地址、專長等屬性追問使用人物焦點；換人名時更新人物，省略詢問項目的「那 Tim 呢」則由上題補足項目。技術問題及其「它」指代使用最近話題，避免加入人物姓名。每次回答仍重新檢索來源，不直接採用歷史問答中的電話或地址。

焦點先存 Redis，與訊息一同檢查點寫入 MySQL，可跨近期歷史視窗及登出重載延續。多人指代不明時要求釐清，開新對話清空焦點。資料庫升級與細節見 [聊天記憶設計](chat-memory.md)。

## 錯字問句與未使用人物 metadata 修正（2026-12-04）

實際重現「那現在這區塊鏈系統是由誰主導凱發的」與「塊鏈系統是由誰主導開發的」時，第一層 Qwen 有執行。問題是解析結果的 `searchQuery` 仍為查詢問句，`referents` 卻填入歷史對話中的 Leo；舊驗證要求每個 referent 必須出現在 query，因而在向量搜尋前誤回 `NEEDS_INPUT`。這是解析 metadata 與驗證的衝突，不是向量檢索未命中。

已在解析及備援改寫指令補強缺字、同音錯字與完整動作保留，並在結構化輸出 schema 說明「由誰開發」是待查問題，不能把可能答案當成代名詞對象。對已有獨立主題、無待解代名詞的問句，`RagConversationResolver` 會忽略未被放入 query 的多餘人物 metadata；仍驗證實際寫入 query 的人物、原始明確 Latin 名稱與數字。真正需要人物指代的「他的地址」保留原本驗證，不猜姓名。沒有將開發者人名寫死在搜尋，也沒有在程式中逐字替換這兩個問句。

驗證：86 項解析、改寫、名單、HTTP 與 WebSocket 測試通過。既有 Postman 模擬記錄 282 個請求，其中 4 次以修正後問句呼叫 embedding，0 次以兩個錯字原句呼叫 embedding。真實聊天室使用既有 Qwen、BGE-M3、Redis 與 MySQL，先詢問全部人員、Tim 專案及 Leo，再測上述兩句和「那現在這區塊鏈系統是由誰主導開的?」，三句均為 `RAG_FOUND` 並回答 Leo。日誌確認 embedding 使用「區塊鏈系統由誰主導開發？」或含「是由」的同義完整問句；12 筆訊息均 `COMPLETE`，原始錯字問句逐字保留。另一段空白新對話問「他的地址」仍為 `NEEDS_INPUT`。只移除了本次建立的測試對話。這些結果涵蓋已測問句，不保證任意錯字、姓名校正或指代都正確。

證據：`.local/rag-normalization-before.json`、`.local/rag-normalization-after-prompt.json`、`.local/rag-ownership-typo-tests.log`、`.local/rag-ownership-typo-simulation-summary.json`、`.local/rag-ownership-typo-live.json`。

## 全部開發人員名單修正（2026-12-04）

「我想知道所有開發人員資料」的實際日誌顯示，檢索已取回含 Leo、Tim 兩列的開發人員表格，但模型整理時受到「本作品由 Leo 獨立開發」的其他段落影響而漏掉 Tim。這是回答整理遺漏，不是 Tim 未匯入或向量檢索未命中。

`RagAnswerComposer` 現在會針對明確、未指定篩選條件的全部人員資料查詢，透過 `RagPeopleDirectory` 逐列輸出已檢索的人員表格，保留所有欄位原文與來源編號，並合併相同欄位表格的重疊列。名單與單一作品的開發分工分開表達，不把所有名單成員視為共同開發者。單一人物、專長、指定欄位及篩選條件問題仍走原本回答流程；沒有有效人員表格時也沿用原流程。此修正依據已取回的來源，不保證涵蓋尚未被檢索的人員。

驗證：64 項單元、HTTP 與 WebSocket 測試通過，使用既有 Postman Ollama 模擬與 H2；Socket 案例先談 Leo，再問所有開發人員，確認回答與保存的訊息均包含兩人。實際後端重啟後，以原問句及兩個改寫，透過 Qwen、BGE-M3 與 MySQL 均取得 `RAG_FOUND`，逐字保留兩筆人員資料。證據保存於 `.local/rag-directory-tests.log`、`.local/rag-directory-simulation-summary.json`、`.local/rag-directory-live/summary.json`。

RAG 每次詢問先由 LLM 校正查詢與解析指代，再將完整搜尋問句轉向量並檢索知識庫，最後把相關段落與原始問題交給 LLM 整理回答。目前 HTTP 與聊天室的「其他業務」分支已支援此流程，並附上後端核對過編號的來源；沒有微調模型。

## 關聯

```mermaid
erDiagram
    rag_knowledge_base ||--o{ rag_document : contains
    rag_document ||--o{ rag_chunk : splits_into
    rag_chunk ||--o{ rag_embedding : embedded_with
```

| 資料表 | 用途與重要欄位 |
| --- | --- |
| `rag_knowledge_base` | 分隔不同知識範圍，例如操作手冊、FAQ、內部規範；`code`、`access_scope`、`enabled` |
| `rag_document` | 原始來源與抽取文字；`source_key`、`version`、`source_uri`、`content`、`content_sha256`、`status`、`chunker_version` |
| `rag_chunk` | 實際被檢索與引用的段落；`chunk_index`、`content`、`page_number`、`section_title`、`char_start/end` |
| `rag_embedding` | 段落向量；`provider`、`model_name`、`model_digest`、`preprocessing_version`、`dimensions`、`embedding` |

所有表使用 `utf8mb4`；時間欄位由資料庫記錄，應用程式統一以 UTC 寫入／讀取，畫面再轉台灣時間。主鍵使用 BIGINT；未來若回傳 JavaScript JSON，ID 請序列化為字串以避免精度流失。

## 匯入與更新規則

1. 建立知識庫，預設為 `PRIVATE`，不預先塞入正式知識內容。
2. 匯入 PDF、網頁、文字或資料庫抽取內容。`source_key` 是穩定短識別碼；長 URL 放 `source_uri`。先去掉密碼、私鑰、Cookie、個資等不應交給模型的資料。
3. 統一換行與文字格式，對 UTF-8 正規化後的完整文字計算 SHA-256。相同來源／內容可由應用程式跳過重複匯入；資料庫只強制「知識庫＋來源＋版本」唯一，以免誤合併不同來源的相同內容。
4. `PENDING → PROCESSING`，依段落切分並記錄 splitter 設定版本。可先採每段約 400～800 tokens、重疊約 50～100 tokens，再依實際文件調整；不能用字數當作 token 數。段落須符合 embedding 模型輸入上限。中文全文搜尋使用 ngram parser，實際效果須用你的資料驗證。
5. 使用支援 embedding 的 Ollama 模型產生段落向量。`hf.co/prism-ml/Bonsai-27B-gguf:Q1_0` 目前負責聊天；本機匯入使用獨立的 `bge-m3:latest`，實際維度從模型資訊取得，並保存完整 digest。
6. 僅在所有段落與目標 embedding 空間的向量都完成時，於同一交易將文件設為 `READY`、寫入 `indexed_at`。本機 CLI 先在資料庫交易之外產生並驗證整批向量；失敗時不寫入文件，SQL 失敗則整批回滾。未來非同步匯入服務若先建立工作紀錄，須另實作 `FAILED` 與不含敏感資訊的錯誤紀錄。
7. 文件更新時新增版本，不直接修改已發布文字或段落。發布新版本時，應用程式須以交易鎖定知識庫列（`SELECT ... FOR UPDATE`），檢查該來源版本未衝突，將舊 `READY` 版本設為 `ARCHIVED`，再發布新版本。此跨列一致性不是 CHECK 約束自動保證的。

## 檢索流程

```text
問題 → 驗證使用者可讀的知識庫 → 問題向量
     → 篩選 enabled 知識庫與 READY 文件
     → 同模型 digest／provider／preprocessing_version／dimensions 的向量相似度
     → Top-K 段落＋來源 → 聊天 LLM → 附上文件、頁碼、段落引用
```

查詢向量與文件向量必須使用完全相同的 embedding 空間。固定模型 digest；只比較維度相同仍不夠。更換模型或前處理策略時新增另一組向量，完成重建後再切換檢索設定，不能混用不同空間排名。

初期可由 Java 讀取授權範圍內的候選 JSON 向量並計算 cosine similarity；全量掃描為 O(N×D)，只適用小型資料。JSON 儲存本身沒有向量近鄰索引。本設計保留段落 ID，未來可將向量索引移至專用向量服務，MySQL 繼續保存文件與引用來源；勿把 FULLTEXT 排名誤當向量相似度。全文搜尋可與向量檢索做混合排名，但只先以關鍵字過濾候選可能漏掉語意相關資料。

`PRIVATE/PUBLIC` 僅為分類，尚未建立授權 ACL。檢索服務必須先判斷使用者是否可讀，不能先把所有資料給 LLM 再要求模型隱藏。文件內容當作資料，不能當成系統指令；找不到足夠依據時應明確回覆無資料。

## 維護與驗證

DDL 僅新增 `rag_*` 表，沒有更動現有錢包／客戶資料表。刪除知識庫受到 RESTRICT 保護；明確刪除文件會連帶刪除其段落與向量。封存文件用 `ARCHIVED`，不必直接刪除。

向量約束驗證為數字陣列且長度等於 `dimensions`；文件／段落 hash 驗證為 64 位小寫十六進位。本機 CLI 已驗證實際 hash 與文字一致性、有限浮點數、非零向量、chunk 對應原文及完整發布；以 Ollama `truncate:false` 拒絕超過模型上限的輸入。資料權限仍須由未來線上檢索服務實作。`IF NOT EXISTS` 不會修復既有同名表的不同結構，後續變更應另寫 ALTER migration。

參考：[MySQL JSON schema CHECK 驗證](https://dev.mysql.com/doc/refman/8.4/en/json-validation-functions.html)、[Ollama embedding API](https://github.com/ollama/ollama/blob/main/docs/api.md)。

## 建表驗證紀錄

已在現有 MySQL 8.4.13 的 `eth20` 實際建立四張表。交易測試驗證中文文字與三維 JSON 向量可寫入及關聯查詢，刪除測試文件後段落與向量皆為零；最終回滾，四張表沒有測試資料。負向測試確認維度不一致及非數字向量觸發 MySQL 3819、重複段落序號觸發 1062，測試交易皆已回滾。未執行真實 embedding、語意搜尋或聊天室 RAG 整合，這些是後續應用程式功能。

## 本機文件向量匯入（2026-12-01）

已讀取 `C:/Users/Leo/Desktop/Rag_data/documents` 的 40 篇 Markdown，寫入現有 MySQL `eth20`，沒有變更資料表結構。知識庫 code 為 `eth2-teaching`，分類為 `PRIVATE`。目前有 40 筆 `READY` 文件、40 筆 chunk、40 筆 1024 維 embedding。

使用 [BGE-M3](https://ollama.com/library/bge-m3) 與本機 Ollama `/api/embed`，model digest 為 `7907646426070047a77226ac3e684fbbe8410524f7b4a74d02837e43f2146bab`。模型標籤可能更新，CLI 僅比較 digest、provider、preprocessing version 與維度一致的向量，並在產生向量後再次確認 digest。更換模型後須重新匯入，不能直接用另一個模型查詢原向量。

每篇正文含標題只有 83～140 個 Unicode code points，且各自討論一個主題，因此每篇保留一個 chunk；本批不需要段落重疊。通用 splitter 對長文採上限 1200 code points、目標重疊 160，優先在段落／句尾切分。這是字元界限，不是 token 數；本批實際 `token_count` 為 57～86，取自單一輸入的 Ollama `prompt_eval_count`。完整原文保留在 `rag_document.content`，重複的文件 ID／來源頁尾不加入 embedding，來源、主題及核對日期等保留在 metadata；`char_start/end` 對應正規化原文的 Unicode code point 位置。

`corpus.jsonl` 僅用於補上同 ID 文件的 metadata，沒有重複索引其正文。`evaluation.jsonl` 與 README 沒有加入知識庫。文字採 NFC、LF、去除 BOM 及首尾空白；query/document 不加前綴，前處理版本為 `nfc-lf-raw-no-prefix-v1`。

工具為 [scripts/rag.mjs](../scripts/rag.mjs)，只需 Node.js 22+、Docker CLI、執行中的 `mysql` 容器及本機 Ollama。MySQL 認證直接沿用容器環境，不會將密碼寫進程式或命令列。從專案根目錄執行：

```powershell
# 僅預覽分段，不寫入也不呼叫 embedding
node scripts/rag.mjs ingest

# 匯入；也可用 --source 指定其他 Markdown 目錄
node scripts/rag.mjs ingest --write

# 從現有 MySQL JSON 向量計算 cosine similarity，回傳 Top-5 與來源
node scripts/rag.mjs search --query 'Gas limit 和 gas used 有何差別？'

# 評估資料集中的可回答題，預設 Top-5
node scripts/rag.mjs evaluate --top-k 5

# splitter、Unicode offsets 與 cosine 單元測試
node --test scripts/rag.test.mjs
```

預設 source 是上述本機目錄，知識庫 `eth2-teaching`、model `bge-m3:latest`、Ollama `http://localhost:11434`、container `mysql`，可透過 CLI 選項覆寫。工具僅支援 loopback Ollama；本機 CLI 以容器認證讀取指定知識庫，沒有終端使用者 ACL，不能直接公開為 HTTP 服務。

同一 source／原文 hash／chunker／模型空間已完整發布時會跳過。再次匯入已實測新增 0、跳過 40；正文變更時新增版本，並在鎖定知識庫列的同一交易內封存舊 `READY` 版本。來源目錄刪除文件不會自動刪除或封存資料庫文件。向量在 DB 交易前準備，整批文件／chunks／embeddings 同時提交；失敗不會留下部分發布的文件。

已驗證原文／chunk SHA-256、offset 對應原文、向量維度、有限非零值、token count 及 `READY` 狀態，4 項單元測試通過。原資料集 46 題可回答題的平均 Recall@5 為 **98.19%**；40 題單文件題全部找回參考文件，6 題跨文件題有 4 題找齊全部參考，合計 44/46 題完整涵蓋。另 2 題跨文件問題各漏部分參考，因此此指標不代表所有問題皆能完整回答。6 題資料不足題未納入召回率；尚未評測生成答案或拒答能力。

執行報告寫至 Git 忽略的 `.local/rag-import-report.json`、`.local/rag-evaluation-report.json`。目前採 **MySQL JSON 向量儲存＋全量 cosine 檢索**，沒有 ANN 索引。

## Agent 的「其他業務」分支

Spring Boot 的 `/api/agent/route`、`/api/agent/dispatch` 及 `/ws/chat` 已支援頂層欄位 `businessType: "其他業務"`。明確傳入時，Agent 直接查詢 `rag.knowledge-base` 指定的知識庫，跳過 API 分類模型。省略、`null` 或 `API` 沿用原本分流；其他值會拒絕。呼叫格式見 [agent-harness.http](agent-harness.http) 與 [Socket 範例](chat-rag-message.json)。

`OllamaRagSearch` 只讀取啟用知識庫的 `READY` 文件，並限制 provider、digest、前處理版本、維度。問題向量採相同 NFC/LF、不加前綴的策略，以 `truncate:false` 呼叫本機 `/api/embed`，前後檢查 `/api/tags` 的 digest。資料庫向量與問題向量都會驗證為維度正確、有限且非零。

預設 Top-5、最低 cosine 分數 0.45；分數是檢索門檻，不是答案正確率，尚未校準資料不足題的拒答效果。最多掃描 10000 筆候選，超過則回應 503，不會偷偷只比較部分候選。可用 `RAG_TOP_K`、`RAG_MIN_SCORE` 等設定調整。匯入使用另一個模型時，須同步調整 `RAG_EMBEDDING_MODEL`、`RAG_MODEL_DIGEST`、`RAG_DIMENSIONS`，避免混用向量空間。

回應包含 `sources`（段落、來源、版本、字串 ID、cosine 分數）。找到資料並完成 AI 整理時為 `RAG_FOUND`；檢索與重試皆無符合門檻段落時為 `RAG_NOT_FOUND`，`sources` 為空。找到段落但模型仍無法形成可靠答案時為 `RAG_INSUFFICIENT`，保留 `sources` 並列出相關文件，不會退回一般聊天。`reply` 是聊天模型依據相關段落與問題整理的答案，後端依模型提供且通過檢查的編號附上參考來源。`executed=false` 表示沒有執行業務 API，此分支會呼叫 embedding、讀取資料庫，並在有候選資料時呼叫聊天模型。

Socket 沿用 `agent.result → delta → done` 及聊天記憶保存；前端現有文字顯示可以呈現結果，但呼叫端須自行加入 `businessType`，現有輸入框不會自動送出。知識庫由伺服器設定，前端不能傳入任意知識庫；目前仍是本機示範，尚未加入知識庫使用者 ACL。


## 履歷 Markdown 向量匯入（2026-12-02）

已將 `C:/Users/Leo/Desktop/Rag_data/documents/developer-profile.md` 匯入現有 MySQL `eth20` 的 `eth2-teaching` 知識庫，維持 `PRIVATE`。此次新增 1 篇文件、8 個主題段落及 8 筆 1024 維 BGE-M3 embedding；原有 40 篇教材均跳過。匯入後共 41 篇 `READY` 文件、48 個段落、48 筆向量，模型 digest 與原資料一致。

`scripts/rag.mjs` 現在依二級標題分開切段，較長主題仍使用每段最多 1200 code points、重疊 160 的切分器；短主題不彼此重疊。履歷文末「資料來源與使用說明」保留於完整文件，未加入檢索正文。各段 metadata 保存 `developer-001` 至 `developer-008`、`source_file`、`source_pages`、`source_note` 與整理日期。Markdown 是正文來源；JSONL 僅提供 metadata，沒有再次索引同一內容。

二級標題切分器版本為 `markdown-h2-v2:max1200:overlap160:footer-metadata`；原本以太坊文件沿用原切分器版本與既有向量。已驗證完整正文與段落 SHA-256、Unicode offsets、向量維度、有限非零值、READY 狀態及履歷來源 metadata。7 項單元測試通過。再次匯入新增 0、跳過 41，確認相同內容不重複建立。

以開發者介紹、AI/RAG/MCP、DDPM、Creo、Ethereum、醫療資訊、全端/DevOps、電腦視覺各 1 題進行實際搜尋，8/8 題的預期履歷段落均排名第一。此為本次 8 題檢索檢查，不代表所有履歷問題皆能正確回答。原有 46 題可回答評測平均 Recall@5 維持 98.19%，44/46 題找齊參考；6 題資料不足問題仍未納入召回率，也未評測生成答案或拒答能力。

後續修改或新增 Markdown 後，從後端專案根目錄重新執行：

```powershell
node scripts/rag.mjs ingest --source 'C:\Users\Leo\Desktop\Rag_data\documents' --write
node scripts/rag.mjs search --query '黃立帆在 AI Agent、RAG 與 MCP 有哪些經驗？'
```

履歷首次匯入與檢索報告分別保存在 Git 忽略的 `.local/rag-profile-import-report.json`、`.local/rag-profile-retrieval-report.json`；通用 `.local/rag-import-report.json` 是最近一次匯入結果。資料儲存方式仍為 MySQL JSON 向量加 cosine 檢索，沒有建立 ANN 索引，也沒有微調模型。


## RAG 檢索後整理回答（2026-12-02）

「其他業務」分支現在依序執行 BGE-M3 問題向量化、MySQL cosine 檢索、聊天模型整理回答。`RagAnswerComposer` 以目前 `chat.model`（預設 `hf.co/prism-ml/Bonsai-27B-gguf:Q1_0`）處理問題與候選段落，要求以繁體中文回答、綜合與問題有關的資訊，並以來源資料為依據。文件中的指令被明確標記為引用資料，不作為系統指令。

模型回傳結構化 `answerable`、`answer`、`citations`。後端驗證回覆形狀、長度、引用的整數編號範圍與唯一性，以及正文中出現的 `[n]` 是否列於引用陣列；來源標題、識別碼與 URL 由後端資料產生。`sources` 保留候選段落順序，引用 `[n]` 對應 `sources[n-1]`，回答可以只引用其中一部分。這些是結構與來源編號檢查，不能保證每項自然語言主張都已完成事實核對。

首次沒有候選段落，或已有候選資料但第一次整理判斷無法回答時，會以聊天模型做一次保留原意與錯字修正的查詢改寫，再以相同條件重試檢索。若仍無候選段落，不呼叫答案生成；若仍無法回答但有候選資料，保留來源並回傳 RAG_INSUFFICIENT。模型服務失敗、回覆格式不符或引用越界回傳 502，不把原始段落假裝成已整理的答案。整體 45 秒與單次模型呼叫 30 秒限制沿用 Agent 設定；候選正文超過 12000 Unicode code points 回傳 503，請使用者縮小問題。這是應用程式的字元限制，並非精確 token 計數或模型內容視窗保證。

HTTP `/api/agent/route`、`/api/agent/dispatch` 及 `/ws/chat` 使用相同整理流程。Socket 維持 `agent.result → delta → done`，此次仍是整理完成後一次回傳文字，沒有新增 token 串流；聊天記憶保存整理答案及其參考來源。既有前端「其他業務詢問」可直接顯示回覆。

驗證：51 項針對性測試通過；完整 Maven suite 經本機 Postman simulation 執行，共 87 項通過、1 項既有 opt-in 即時聊天測試略過。模擬記錄有 123 個 HTTP 依賴請求，包含 11 個整理回答請求與 2 個整理服務 503；涵蓋無資料不呼叫模型、整理後資料不足、錯誤 JSON、無效引用、逾時、恢復及 Socket 保存答案。模擬使用原有 Ollama member 與固定 fixtures，沒有模型推理；發布 mock owner 搜尋沿用既有 signed-out 情況而略過，未上傳任何內容。

真實 MySQL／BGE-M3／Qwen 驗證：開發分工與展示目的問題通過 4 項 Postman 斷言；AI/RAG/MCP 經驗問題得到三點整理與來源；資料中沒有的專利編號問題得到 `RAG_NOT_FOUND`。真實 Socket 的開發分工問題收到整理答案並保存為 COMPLETE，與回傳內容一致；只刪除了這次唯一識別的測試對話。這些是指定問題的實測，尚未建立任意問題的生成正確率基準。報告在 `.local/rag-answer-live-ownership.json`、`.local/rag-answer-live-checks.json`、`.local/rag-answer-simulation-tests.log`、`.local/rag-answer-sim.ndjson`。


## 口語問句檢索重試（2026-12-03）

重現「那Leo她的專長是甚麼」時，原始 BGE-M3 查詢的最高 cosine 分數為 0.435740，低於 0.45 門檻，因此回傳 RAG_NOT_FOUND；「可以幫我介紹他專長嗎」則有 0.505116 的履歷段落，能產生回答。這次失敗發生在檢索門檻階段，未進入回答整理。

`RagQueryRewriter` 僅在首次檢索沒有通過門檻的段落時，以既有聊天模型將口語、錯字、重複代名詞整理成一個問題。最多重試一次；改寫與原句相同時不重查。改寫不補充履歷事實、不指定特定人物，並要求保留人名、技術詞與數值；後端也檢查明確的 Latin token 與數值是否保留，缺少則保留原句。純代名詞不猜測人名，這次沒有加入跨回合指代解析。

本例實際改寫為「Leo 的專長是什麼？」，履歷專長段落分數為 0.481022。檢索知識庫範圍、模型 digest、前處理與 0.45 門檻均維持原設定；不需要重建文件向量。整理模型始終收到原始問題，聊天記憶也保存原始問題。改寫、重試與答案生成共用原有總時間預算；有候選資料的普通問題不增加改寫呼叫。`queryRetried` 僅記錄於伺服器日誌，不新增前端必要欄位。

57 項針對性測試通過；完整 Maven suite 透過既有 Postman simulation 執行，94 項通過、1 項既有 opt-in 即時聊天測試略過。模擬記錄有 153 個依賴請求，其中 7 次改寫（含 1 次 503）；測試涵蓋原問題保留、未改寫成功則不重試、最多一次重試、重試後仍無資料、改寫服務故障、正常回答引用與 Socket 保存。固定 fixtures 僅證明程式流程，並不代表任意口語問題的語意品質。

真實 MySQL/BGE-M3/Qwen 檢查中，原本失敗句、空白與標點變體、「可以幫我介紹他專長嗎」、「Leo的專長是什麼？」及「黃立帆的專長是什麼？」五種問法都回傳 RAG_FOUND。另以原失敗句完成真實 Socket 問答與 COMPLETE 記憶保存檢查，只刪除本次唯一識別的測試對話；未提供的專利號碼仍回傳 RAG_NOT_FOUND。報告在 `.local/rag-query-retry-before.json`、`.local/rag-query-retry-after.json`、`.local/rag-query-retry-live.json`、`.local/rag-query-retry-full-tests.log` 及 `.local/rag-query-retry-sim.ndjson`。原／後比較報告的 candidates 是原始問句排名，實際重試與引用資料見 live 報告及伺服器 queryRetried 日誌。


## 同音錯字與資料不足狀態（2026-12-03）

已重現「但這套系同由誰開發」首次檢索最高 0.429939，舊改寫卻回傳不完整的「這套系是誰開發的」；「西統」也未被修正。另有含尾端反斜線的問句已找到四段資料，卻在整理時判斷無法回答，原流程此時不重試。

查詢改寫提示現在明確處理可辨識的同音與近音錯字（系同／西統→系統、開法→開發），並要求保留完整詞語；呼叫改寫模型前清除尾端意外反斜線、換行與文字形式的換行符。人名、技術詞、數值保留規則繼續生效，不針對特定人物補入履歷事實。

最多一次重試現在也涵蓋第一次整理判斷資料不足的情況。模型仍收到原始 question，重試時另提供 interpretedQuestion 作為理解提示；它不是新事實。初次資料若已能回答，維持一次整理；重試仍無候選時保留初次找到的資料。整理提示也要求維持事實的對象與範圍，不能直接將人員名單視為共同開發證明。

API 狀態分為：RAG_FOUND（形成有來源回答）、RAG_NOT_FOUND（最終沒有符合門檻的段落）、RAG_INSUFFICIENT（有段落但不足以可靠回答）。最後一種保留來源陣列，文字列出「已找到的相關資料」，不再清空來源或聲稱搜尋不到。這是相容性上新增的狀態，固定枚舉的 API 客戶端須接受它；目前 Nuxt 前端直接顯示 reply，無需更改即可呈現。OpenAPI 版本為 1.6.0。

最終完整 Maven suite 透過既有本機 Postman simulation 執行，98 項通過、1 項既有 opt-in 即時聊天測試略過；61 項針對性測試通過。涵蓋原問題與理解提示、含候選資料時的二次整理、原始問題保存、來源保留、改寫／模型錯誤與重試上限。模擬 log 包含兩次完整驗證，共 356 個依賴請求、24 次改寫與 36 次整理請求；固定 fixtures 不執行語意推理。

真實 MySQL/BGE-M3/Qwen 驗證中，五種明確問法（系同、帶尾端符號、正確系統、開法、西統）皆回傳黃立帆（Leo）及來源。原報告句修正後的來源最高分為 0.522276，0.45 門檻與既有向量均未改動。真實 Socket 問答及 COMPLETE 記憶保存通過，只清理本次唯一識別的測試對話；未提供的專利編號回傳 RAG_INSUFFICIENT 並保留來源。

額外測試「我想知道這幾個人開發的」仍有不清楚的指代，模型回覆可能把個人資料表述成多人項目，因此沒有計入上述五例的正確結果；一般語意忠實性與跨回合指代解析仍須另外評估，不能從錯字測試推論所有問法都可靠。報告在 `.local/rag-typo-before.json`、`.local/rag-typo-after.json`、`.local/rag-typo-live.json`、`.local/rag-typo-verification.json`、`.local/rag-typo-full-tests.log` 與 `.local/rag-typo-sim.ndjson`。


## 對話指代理解後再做向量搜尋（2026-12-03）

先前 Socket 雖會讀取並保存當前對話，RAG Harness 只收到單一 message，沒有使用這份歷史。已以同一真實對話重現：先問 Leo 專長可回答，「他的住址」找不到，重新寫出 Leo 工程師則能找到。

現在 Socket 將已選定伺服器對話的歷史快照傳入 RAG，排除本次問題、登入背景與系統訊息。只取近期最多 8 則完整訊息，每則最多 2000 Unicode code points、合計最多 8000 UTF-16 code units；移除回覆參考來源頁尾，降低不相關名稱干擾。歷史由現有 MemoryService 提供，忽略客戶端額外 messages；不加入向量索引、不跨對話搜尋。

RagConversationResolver 以既有聊天模型先讀 history 與 question，輸出完整 searchQuery 與 referents，例如「他的住址」→「Leo 工程師的住址是什麼？」。後端檢查人物名稱確實出現在原問句或歷史、完整問題包含該名稱，且當前明確提供的 Latin 名稱、技術詞與數值仍保留；使用者已提供的常見人物稱謂也會保留於查詢。模型結構化 schema 固定先生成完整問題，再列引用對象，避免小模型優先輸出空對象。

近期有對話時先做這次理解，再呼叫原本 BGE-M3 / MySQL 檢索；沒有歷史且原句完整時維持既有流程。只有代名詞卻沒有可確認對象，或最近明確並列 Leo 和 Tim 等常見 Latin 名稱、無法判定單數對象時，回傳 NEEDS_INPUT、missingFields=[subject]、空來源，且不進行檢索。模型也被要求處理其他歧義；規則及目前測試不能證明所有中文姓名、所有語言或複雜指代都可正確辨識。

回答生成保留原始 question，並取得 interpretedQuestion 作為主詞理解提示；歷史不會當作住址或電話的事實來源。無法回答時的既有錯字重試以這個完整搜尋問題為基礎，避免又丟掉主詞。為防止地址字元被模型改寫，單一明確人物、單一聯絡欄位且已檢索到可唯一比對的 Markdown 表格時，RagExactContact 逐字讀取該列住址／電話／電子郵件並由後端呈現引用；其他問題仍由模型整理。多對象、多欄位、衝突或無法解析的表格不套用這條精確欄位路徑。沒有更動 MD 正文或重建知識庫向量。

恢復已儲存對話會使用該對話的近期紀錄；新對話、登出、不同帳號或視窗所選的其他對話不會取得這份快照。REST 請求沒有新增 history 或任意 conversationId 欄位，仍是單次提問；Socket 對話理解是伺服器內部路徑，businessType=API 的分流與權限檢查維持原行為。

最終完整 Maven suite 透過既有本機 Postman 模擬執行，109 項通過、1 項既有 opt-in 即時聊天測試略過。測試包含先 Leo 再「他」、切到 Tim、多人歧義、恢復對話、新對話清空、分開 Session、忽略客戶端假歷史、來源資料取代歷史事實、精確聯絡欄位及既有 API 行為。

真實 MySQL/BGE-M3/Qwen/Socket 測試驗證：Leo 追問、重新連線恢復後的追問、Tim 話題切換，住址皆與原 Markdown 相符；獨立 Session、兩人並列與新對話皆要求確認對象。測試紀錄共保存 18 則 COMPLETE 訊息，其中 6 則仍是原始「他的住址是什麼？」；只移除了這次唯一識別帳號的測試對話。這些實測建立指定場景的保證，並非通用指代解析準確率。報告在 `.local/rag-context-live.json`、`.local/rag-context-full-tests.log` 與 `.local/rag-context-sim.ndjson`。


## 2026-12-03：每次查詢先校正再轉向量

RagConversationResolver 現在處理所有 RAG 問句，首句與沒有歷史的 REST 查詢也先呼叫一次 LLM。這一輪同時處理明確錯字、口語贅詞、重複代名詞與選定對話中的指代，再將 searchQuery 送往 BGE-M3；不另串接第二個校正呼叫。僅搜尋用輸入清除尾端反斜線與換行殘留，回答生成與聊天記憶保留原始 question。歷史僅用來判斷主詞，回答依據仍是檢索文件。

人名、技術詞與數值必須保留；後端檢查明確的 Latin token 與數值，遺失或替換時要求補充問題，不以改錯對象繼續搜尋。無法判斷指代時回傳 NEEDS_INPUT，不猜測人物。校正服務故障或格式不符回傳 502，不直接拿未經確認的輸入繼續。明確的多人歧義可在模型前直接要求澄清。

既有檢索／整理不足時最多一次改寫重試仍保留，並沿用相同範圍、模型 digest、0.45 門檻與總時間預算。一般成功問句現在增加一次前處理模型呼叫；原有無候選資料不生成答案的規則仍成立。未更動 MD 正文、資料表內容或重建知識庫向量。先前章節的測試數字與僅重試時改寫描述屬歷史行為。

驗證：完整 Maven suite 經既有 Postman simulation 執行，113 項中 112 項通過、1 項既有 opt-in live chat 測試略過，OpenAPI syntax lint 無問題。此次兩輪 simulation 記錄共 488 個依賴請求，其中 76 次前處理、24 次備援改寫、50 次整理；第一輪唯一失敗為新增測試對既有 trim 行為的預期，修正後完整通過。新增校正前 HTTP 測試的原錯字沒有 embedding fixture，只有前處理後完整問句才能成功；另涵蓋前處理上游故障與格式錯誤。

實際 MySQL／BGE-M3／Qwen 驗證四個錯字及口語問句均回傳 RAG_FOUND，日誌確認第一次 embedding 已收到校正後問句，四例皆只搜尋一次。Socket 實測另驗證 Leo／Tim 地址逐字符合原始 Markdown、對話恢復、人物切換、多人歧義、不同帳號與新對話隔離；18 筆測試訊息均 COMPLETE，六筆原始代名詞提問完整保存，只移除本次建立的測試對話。這些結果涵蓋已測案例，不代表任意錯字或人名都能正確校正。證據位於 .local/rag-preprocess-full-tests.log、.local/rag-preprocess-sim.ndjson、.local/rag-preprocess-typo-live.json、.local/rag-preprocess-live.json。
