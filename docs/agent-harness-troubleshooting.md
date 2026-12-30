# Harness 模型服務故障檢查

2026-12-16 01:04～01:05 的請求在 `CLASSIFYING` 後立即出現 `MODEL_ERROR cause=ResourceAccessException`。當時設定的本機 Ollama `http://localhost:11434` 無法連線，因此尚未進行合約呼叫或取得分類結果。原本通用的「LLM 判別失敗或輸出格式錯誤」訊息沒有區分連線問題。

目前已將錯誤分類為：

| log status | 原因與處理 |
| --- | --- |
| `MODEL_UNAVAILABLE` | 無法連線至 Ollama。啟動 Ollama，確認 `chat.ollama-url`／`CHAT_OLLAMA_URL`。 |
| `MODEL_TIMEOUT` | 模型服務未在期限內回應。確認模型載入狀態與服務負載。 |
| `MODEL_NOT_FOUND` | 服務正常，但指定模型未安裝。依回應提示執行 `ollama pull`。 |
| `FORBIDDEN` | 分流角色不允許此功能。合約測試屬於 Admin 功能。 |
| `MODEL_ERROR` | 其他模型服務或分類輸出錯誤。 |

log 同時記錄 `requestId` 與 `rootCause` 類型，例如 `ConnectException`。不輸出完整模型請求、原始上游錯誤或連線憑證。

模型服務連線、逾時與缺少模型的錯誤透過 HTTP 回傳 502；聊天室則回傳含 `message` 與 `code=502` 的 `error` 訊息。錯誤後可在同一個聊天室連線重新送出請求。

## 本機檢查

```powershell
Invoke-RestMethod http://localhost:11434/api/version
Invoke-RestMethod http://localhost:11434/api/tags
ollama pull hf.co/prism-ml/Bonsai-27B-gguf:Q1_0
```

Windows 可從開始選單啟動 Ollama；也可在終端使用 `ollama serve`。若顯示埠已被使用，先確認是否已有 Ollama 背景服務。安裝與 log 位置可參考 [Ollama Windows 官方文件](https://docs.ollama.com/windows)。

## 合約測試需求

```json
{
  "role": "Admin",
  "message": "我想呼叫智能合約的測試功能"
}
```

送至 `POST /api/agent/route`；預期 `operation=contract_admin_test`、`path=/eth/admin/api/contract/admin/test`、`executed=false`。`nodeId` 可省略。

聊天室使用已開啟對話的 profile level：數字 `0` 對應 Admin，其他值對應 Client；單則訊息的 `role` 不會覆寫此判斷。這沿用現有示範身分流程，不代表正式管理員驗證。

實際取得鏈上結果需呼叫 `GET /eth/admin/api/contract/admin/test`，詳見 [合約 API 說明](contract-api.md)。

## 恢復與驗證結果（2026-12-16）

- 使用官方 Windows 安裝程式安裝 Ollama `0.40.22`，安裝前已驗證有效的 Ollama Inc. 簽章。執行檔位於 `C:\Users\Leo\AppData\Local\Programs\Ollama\ollama.exe`。
- 本機服務 `http://localhost:11434` 已啟動；下載完成 `hf.co/prism-ml/Bonsai-27B-gguf:Q1_0`，保留既有 `bge-m3:latest`。
- 真實模型：上述原始問題以 Admin 呼叫 HTTP 200、`ROUTED`、`contract_admin_test`，首次回應約 5.9 秒；相同需求以 Client 呼叫 HTTP 403。
- 真實聊天室：獨立示範帳號 `codex-harness-verification` 收到 `agent.result → delta → done`，文字含正確 API 路徑。
- 真實合約 API：HTTP 200，預設 `node-1` 回傳 `result=test`。
- `OllamaAgentModelTests`、`AgentHarnessHttpTests`、`AgentHarnessLimitTests`、`ChatAgentSocketTests` 共 62 項測試通過，包含服務離線、逾時、錯誤後恢復及原始中文需求。

模型恢復後，Harness 仍沿用既有路由計畫模式，不會自動執行業務 API。
