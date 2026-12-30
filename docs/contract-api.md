# 合約 API 串接與檢查

目前可呼叫的真實合約 API 是 `GET /eth/admin/api/contract/admin/test`：

`Admin_APIController → AdminApiService → AdminContractApi → EthereumNodeRegistry → EthereumRpcClient → eth_call`

- 設定 `ethereum.contracts.admin-address` 為已部署且包含 `test()` 的 Admin 合約地址。一般設定可透過 `ETH_ADMIN_CONTRACT_ADDRESS` 提供；`local` profile 另有自己的地址設定。
- `nodeId` 可省略，空白亦使用 `ethereum.default-node`；指定未知節點會回應 400。
- 呼叫前會驗證所選節點的 chain ID。成功回傳 `{code:15100,message,data}`，`data` 含 `nodeId`、`contract`、`result`，其中 `result` 應為 `test`。
- 缺少合約設定、空回傳、錯誤 ABI、RPC 錯誤皆不會回報成功，回應 HTTP 502、業務碼 `15101`，`data` 為 null。完整契約見 [回應碼說明](response-codes.md)。
- 單一合約地址設定適用於同一條鏈上的節點；不同鏈需要分開管理合約地址。

Harness 已登錄 `contract_admin_test`，僅允許 Admin 分流，並接受可選的 `nodeId`。它沿用現有路由計畫模式，回傳 `executed=false`；要取得鏈上字串需呼叫上述合約 API。`role=Admin` 是 Harness 分流條件，並非原始 HTTP API 的管理員身分驗證。

## 合約尚未實作的部分

- `Admin.admin_approve()` 只發出 `AdminApproveLog` 並回傳 `true`；沒有管理員權限檢查，任何呼叫者都能傳入任意 `admin_account`、`admin_address`，因此事件不能當作可信的管理員核准證明。正式使用前需定義管理員地址的授權與撤銷機制，並將事件身分綁定至經驗證的呼叫者。目前 Java 未提供此函式的交易 API。
- `Admin_Employee` 僅宣告 struct，尚無儲存或存取函式，未同步資料庫。其 `password`、`hash_key` 等欄位不應直接用來儲存秘密；鏈上資料具有公開可見性（參考 [Solidity 安全說明](https://docs.soliditylang.org/en/latest/security-considerations.html#private-information-and-randomness)）。
- `Client.sol` 是空合約；既有 `approveWithdrawal()`、`deployContract()` 等示範方法沒有因此變成真正的鏈上交易。
- `client_acount` 的拼字同時存在於事件與函式參數，目前不影響 positional ABI 呼叫。未先確認外部事件消費者前，保留此名稱。

ABI 解碼依據 [Solidity ABI 規格](https://docs.soliditylang.org/en/latest/abi-spec.html)：單一動態字串的 offset 為 32 bytes，接著為 byte 長度與補齊至 32 bytes 的 UTF-8 內容。解碼器會檢查 offset、長度及資料邊界，避免不合法回傳與整數溢位。

## 本次驗證（2026-12-16）

- `AdminContractApiTests`、`EthereumNodeConfigTests`、`AgentHarnessHttpTests` 共 51 項通過，包含 Spring 元件注入、預設節點、ABI 異常資料、HTTP 分流與 Admin/Client 權限。
- 使用 Solidity 0.8.20 編譯 `Admin.sol`、`Client.sol` 成功；編譯器產出的 `test()` selector 為 `f8a8fd6d`，與 Java 一致。
- 唯讀呼叫本機 RPC `8545`、`8546`，兩者 chain ID 均為 `32382`；對 local profile 設定的 `0x819020b326F3af73F08F58319bfBBe4Fe45b3CA8` 呼叫 `test()` 均取得 ABI 編碼的 `test`。
- Harness HTTP 測試使用固定模型回應，驗證分流與後端檢查；未驗證實際 LLM 的自然語言分類準確率。本次未部署或發送鏈上交易。
