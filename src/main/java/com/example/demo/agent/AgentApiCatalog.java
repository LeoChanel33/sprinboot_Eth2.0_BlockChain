package com.example.demo.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Metadata only. Adding an entry does not grant permission or make its API executable. */
public final class AgentApiCatalog {
    public record Parameter(String type, boolean required, String description) { }
    public record Operation(String operation, String httpMethod, String path, String description,
            Map<String, Parameter> parameters, String expectedOutput, Set<String> roles) { }
    private final Map<String, Operation> operations;
    private final Set<String> contextFields;

    public AgentApiCatalog() {
        var optionalNode = Map.of("nodeId", new Parameter("string", false, "節點 ID；省略時查全部設定節點"));
        var contractNode = Map.of("nodeId", new Parameter("string", false, "Ethereum RPC 節點 ID；省略時使用 ethereum.default-node，不會查全部節點"));
        var requiredNode = Map.of("nodeId", new Parameter("string", true, "已登錄的節點 ID"));
        var userId = Map.of("userId", new Parameter("integer", true, "使用者 ID，正整數"));
        var entries = List.of(
            op("node_status", "GET", "/eth/core/api/node/status", "查詢鏈節點連線狀態、區塊高度與同步情況", optionalNode, "節點狀態物件；未指定 nodeId 時為 nodes 陣列"),
            op("node_balance", "GET", "/eth/admin/api/node/balance", "查詢節點帳戶或指定地址的真實鏈上 ETH 餘額", Map.of(
                "nodeId", optionalNode.get("nodeId"), "address", new Parameter("address", false, "0x 開頭的 20-byte ETH 地址")), "accounts 陣列，包含 balanceWei 與 balanceEth"),
            op("node_sync", "GET", "/eth/admin/api/node/sync", "查詢 Execution 與 Beacon 同步狀態", optionalNode, "execution 與 beacon 同步資訊"),
            op("node_identity", "GET", "/eth/admin/api/node/identity", "查詢節點版本、chain ID 與身分資訊", optionalNode, "chainId、clientVersion 與節點身分資訊"),
            op("node_validators", "GET", "/eth/admin/api/node/validators", "查詢鏈上 Validator 狀態", Map.of(
                "nodeId", optionalNode.get("nodeId"), "validatorId", new Parameter("validator", false, "驗證者索引或 48-byte 公鑰")), "Beacon 鏈上的 Validator 資訊"),
            op("node_peers", "GET", "/eth/admin/api/node/peers", "查詢 Execution 與 Beacon Peer 數量", optionalNode, "executionPeerCount 與 beaconPeers"),
            op("contract_admin_test", "GET", "/eth/admin/api/contract/admin/test", "智能合約／智慧合約的測試功能、合約連線測試：Admin 呼叫已部署 Admin.sol 的 test()，以唯讀 eth_call 取得鏈上字串；Harness 僅回傳路由計畫", contractNode, "nodeId、contract 合約地址與 result 字串，成功時 result 為 test；需先設定 ethereum.contracts.admin-address"),
            op("admin_login", "POST", "/eth/admin/api/auth/login", "管理員登入；帳號密碼只由原登入頁提交，Agent 不接收密碼", Map.of(), "管理員驗證結果；Agent 僅規劃"),
            op("admin_session", "GET", "/eth/admin/api/auth/session", "讀取已驗證管理員的登入狀態；Agent 不接收憑證", Map.of(), "管理員資料；Agent 僅規劃"),
            op("admin_logout", "POST", "/eth/admin/api/auth/logout", "管理員登出；Agent 不接收憑證", Map.of(), "登出結果；Agent 僅規劃"),
            op("list_pending_clients", "GET", "/eth/admin/api/clients/pending", "Admin 查詢 certification=0 的待審核帳號，依建立日期由舊到新，省略 date 查全部；Agent 入口僅規劃", Map.of("date", new Parameter("string", false, "建立日期 yyyy-MM-dd，省略查全部")), "待審核帳號陣列，不含密碼與 hash_key；code 14010，無資料為空陣列"),
            op("admin_node_status", "GET", "/eth/admin/api/node/status", "Admin 查詢節點連線狀態、區塊高度與同步情況", optionalNode, "節點狀態物件；未指定 nodeId 時為 nodes 陣列"),
            op("approve_withdrawal", "POST", "/eth/admin/api/audit/approve", "Admin 核准或駁回大額提款，isApproved=false 表示駁回；此入口只規劃", Map.of(
                "txHash", new Parameter("string", true, "要審核的交易雜湊"),
                "isApproved", new Parameter("boolean", true, "核准 true 或駁回 false，必須使用 JSON 布林值")), "提款審核結果示範文字；此入口不會核准或駁回交易"),
            op("gas_multiplier", "POST", "/eth/admin/api/config/gas-multiplier", "Admin 調整系統 Gas 手續費倍率，非查詢 Gas 預估", Map.of(
                "multiplier", new Parameter("number", true, "Gas 倍率，可為小數，例如 1.25")), "newValue、status 示範資料；此入口不會更新倍率"),
            op("trigger_error_500", "GET", "/eth/admin/api/test/error-500", "Admin 模擬伺服器 500 錯誤以測試錯誤處理；只選擇路由，不觸發錯誤", Map.of(), "原 API 會回傳 HTTP 500 錯誤 JSON；此入口只回傳路由計畫"),
            op("keystore_audit", "GET", "/eth/admin/api/security/keystore-audit", "Admin 檢查 KeyStore 金鑰庫讀取權限與健康狀態，不讀取或回傳私鑰", Map.of(), "布林值示範結果；此入口不執行金鑰庫檢查"),
            op("contract_info", "GET", "/eth/client/api/contract/info", "查詢合約與網路資訊（現有實作為示範資料）", Map.of(), "network、node_status 示範資料"),
            op("gas_estimate", "POST", "/eth/client/api/gas/estimate", "預估 Gas 費用（現有實作為示範資料）", Map.of(), "low、market、fast 的 Gas 預估示範資料"),
            op("wallet_balance", "GET", "/eth/client/api/balance/{address}", "Client 查詢錢包餘額（現有實作為示範資料）", Map.of(
                "address", new Parameter("address", true, "0x 開頭的 20-byte ETH 地址")), "address、balance_eth、status 示範資料"),
            op("transfer_eth", "POST", "/eth/client/api/transfer", "Client 發起 ETH 轉帳；只建議 API，絕不簽署或發送交易。現有實作為示範資料", Map.of(), "txHash、message 示範資料；此入口不會轉帳，正式轉帳參數需依業務契約提供"),
            op("contract_withdraw", "POST", "/eth/client/api/contract/withdraw", "Client 智慧合約提款；此入口只規劃", Map.of(
                "contractAddress", new Parameter("address", true, "合約的 20-byte ETH 地址")), "提款結果示範文字；此入口不會提款"),
            op("emergency_stop", "PUT", "/eth/admin/api/system/emergency-stop", "Admin 系統緊急停權、暫停交易；現有實作為示範資料，此入口不執行", Map.of(), "緊急停權結果示範文字；此入口不修改系統"),
            op("sync_blacklist", "POST", "/eth/admin/api/security/sync-blacklist", "Admin 同步黑名單至合約；此入口只規劃", Map.of(), "黑名單同步結果示範文字；此入口不會同步"),
            op("get_user", "GET", "/eth/client/api/users/{userId}", "查詢已註冊使用者資料", userId, "id、username、email"),
            op("get_platforms", "GET", "/eth/client/api/users/{userId}/platforms", "查詢使用者綁定的平台帳號", userId, "平台帳號清單"),
            op("link_platform", "POST", "/eth/client/api/users/{userId}/platforms", "Client 為使用者綁定外部平台帳號，非查詢既有綁定", Map.of(
                "userId", userId.get("userId"), "platform", new Parameter("string", true, "平台名稱，例如 web"),
                "externalAccountId", new Parameter("string", true, "外部平台帳號 ID")), "id、userId、platform、externalAccountId；此入口不新增綁定"),
            op("redis_test", "GET", "/eth/client/api/redis", "Client 測試 Redis 連線，原 API 會增加測試計數；此入口只規劃", Map.of(), "Redis 連線狀態與測試計數文字；此入口不變更計數"),
            op("kafka_test", "GET", "/eth/client/api/kafka", "Client 測試 Kafka 訊息發送；此入口只規劃", Map.of(), "Kafka 測試訊息發送結果文字；此入口不發送訊息"),
            op("update_password", "PUT", "/eth/client/api/account/password", "Client 修改帳戶密碼；只選擇 API，不接收或要求密碼內容", Map.of(), "密碼更新結果示範文字；密碼透過原 API 提交，此入口不修改密碼"),
            op("verify_location", "POST", "/eth/client/api/verify/location", "Client 驗證 IP 位置與 Web3 錢包認證；此入口只規劃，原 API 接受 locationData 物件", Map.of(), "isVerified、timestamp 示範資料；此入口不進行認證"),
            op("add_trusted_account", "POST", "/eth/client/api/account/trusted", "Client 新增約定收款帳戶或常用錢包地址", Map.of(
                "alias", new Parameter("string", true, "約定帳戶別名"),
                "address", new Parameter("address", true, "0x 開頭的 20-byte ETH 地址")), "約定帳戶新增結果示範文字；此入口不新增帳戶"),
            op("block_account", "DELETE", "/eth/client/api/account/block/{address}", "Client 封鎖錢包地址或加入黑名單，非管理端黑名單同步", Map.of(
                "address", new Parameter("address", true, "0x 開頭的 20-byte ETH 地址")), "封鎖結果示範文字；此入口不封鎖帳戶"),
            op("get_registered_node", "GET", "/eth/client/api/nodes/{nodeId}", "查詢資料庫內登錄的節點資料，非即時鏈狀態", requiredNode, "已登錄節點資料"),
            op("register_client_account", "POST", "/eth/client/api/accounts/register", "註冊 eth_client 帳號；密碼僅由原 API 接收，Agent 入口不接收或要求密碼，只回傳路由計畫", Map.of(), "id、account、certification；此入口不新增帳號"),
            op("register_user", "POST", "/eth/client/api/users/register", "註冊新使用者；此測試只規劃，不新增資料", Map.of(
                "username", new Parameter("string", true, "使用者名稱"), "email", new Parameter("email", true, "電子郵件")), "建立成功時的 id、username、email；此入口不會建立"),
            op("register_node", "POST", "/eth/client/api/nodes", "登錄新節點；此測試只規劃，不新增資料", Map.of(
                "nodeId", requiredNode.get("nodeId"), "rpcUrl", new Parameter("url", true, "HTTP(S) RPC URL"),
                "chainId", new Parameter("integer", true, "鏈 ID，正整數")), "已建立的節點資料；此入口不會建立"),
            op("update_node_status", "PUT", "/eth/client/api/nodes/{nodeId}/status", "更新資料庫內的節點狀態；此測試不修改資料", Map.of(
                "nodeId", requiredNode.get("nodeId"), "status", new Parameter("nodeStatus", true, "REGISTERED、SYNCING、ONLINE 或 OFFLINE")), "更新後的節點資料；此入口不會修改"),
            op("list_logs", "GET", "/api/eth/logs", "查詢 ETH 操作日誌分頁", Map.of(
                "page", new Parameter("page", false, "頁碼，從 0 開始"), "size", new Parameter("size", false, "每頁筆數，1～100")), "日誌分頁物件，包含 content 與分頁資訊"),
            op("get_log", "GET", "/api/eth/logs/{id}", "依 ID 查詢一筆 ETH 日誌", Map.of(
                "id", new Parameter("integer", true, "日誌 ID，正整數")), "單筆 EthLog 日誌資料")
        );
        var index = new LinkedHashMap<String, Operation>();
        entries.forEach(entry -> index.put(entry.operation(), entry));
        operations = java.util.Collections.unmodifiableMap(index);
        contextFields = entries.stream().flatMap(entry -> entry.parameters().keySet().stream())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static Operation op(String id, String method, String path, String description,
            Map<String, Parameter> parameters, String output) {
        Set<String> roles = path.startsWith("/eth/admin/") || path.startsWith("/api/eth/")
                ? Set.of("Admin") : Set.of("Client");
        return new Operation(id, method, path, description, parameters, output, roles);
    }

    public List<Operation> operations() { return List.copyOf(operations.values()); }

    public List<Operation> operations(AgentRole role) {
        return operations.values().stream().filter(operation -> role == null || operation.roles().contains(role.label())).toList();
    }

    public Operation require(String operation) {
        var result = operations.get(operation);
        if (result == null) throw new IllegalArgumentException("Unknown API operation");
        return result;
    }

    public Operation require(String operation, AgentRole role) {
        var selected = require(operation);
        AgentAccessPolicy.requireAllowed(role, selected);
        return selected;
    }

    public void validateContext(Map<String, Object> context) {
        if (context.size() > 16) throw new IllegalArgumentException("context 欄位過多。");
        context.forEach((name, value) -> {
            if (!contextFields.contains(name) || value == null
                    || !(value instanceof String || value instanceof Number || value instanceof Boolean)
                    || value.toString().isBlank() || value.toString().length() > 512)
                throw new IllegalArgumentException("context 僅接受 API 目錄中的參數，值必須為文字、數字或布林值。");
        });
    }

    public List<String> validateParameters(Operation operation, Map<String, Object> parameters) {
        parameters.forEach((name, value) -> {
            var spec = operation.parameters().get(name);
            if (spec == null || value == null || !valid(spec.type(), value))
                throw new IllegalArgumentException("Invalid API parameter");
        });
        return operation.parameters().entrySet().stream().filter(field -> field.getValue().required()
                && !parameters.containsKey(field.getKey())).map(Map.Entry::getKey).sorted().toList();
    }

    private boolean valid(String type, Object value) {
        String text = value.toString();
        if (text.isBlank() || text.length() > 512) return false;
        return switch (type) {
            case "boolean" -> value instanceof Boolean;
            case "number" -> value instanceof Number number && Double.isFinite(number.doubleValue());
            case "integer", "page", "size" -> {
                if (!(value instanceof Number) || !text.matches("[0-9]+")) yield false;
                try {
                    long number = Long.parseLong(text);
                    yield type.equals("page") ? number >= 0 : number > 0 && (!type.equals("size") || number <= 100);
                } catch (NumberFormatException invalid) { yield false; }
            }
            case "address" -> value instanceof String && text.matches("0x[0-9a-fA-F]{40}");
            case "validator" -> value instanceof String && text.matches("(?:[0-9]+|0x[0-9a-fA-F]{96})");
            case "nodeStatus" -> value instanceof String && Set.of("REGISTERED", "SYNCING", "ONLINE", "OFFLINE").contains(text);
            case "email" -> value instanceof String && text.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
            case "url" -> value instanceof String && text.matches("https?://[^\\s]+");
            default -> value instanceof String;
        };
    }

    public Map<String, Object> outputSchema() {
        return outputSchema(null);
    }

    public Map<String, Object> outputSchema(AgentRole role) {
        var variants = new java.util.ArrayList<Map<String, Object>>();
        operations(role).forEach(operation -> variants.add(operationSchema(operation.operation(), operation.parameters())));
        variants.add(operationSchema("unsupported", Map.of()));
        // Each operation has its own parameter schema, so fields from another API cannot be mixed in.
        return Map.of("type", "object", "oneOf", variants);
    }

    private Map<String, Object> operationSchema(String id, Map<String, Parameter> parameters) {
        var fields = new LinkedHashMap<String, Object>();
        parameters.forEach((name, spec) -> fields.put(name, Map.of("type", switch (spec.type()) {
                    case "integer", "page", "size" -> "integer";
                    case "number" -> "number";
                    case "boolean" -> "boolean";
                    default -> "string";
                }, "description", spec.description())));
        var properties = new LinkedHashMap<String, Object>();
        properties.put("operation", Map.of("type", "string", "enum", List.of(id)));
        // Missing arguments remain optional here; the server reports them as NEEDS_INPUT.
        properties.put("parameters", Map.of("type", "object", "properties", fields, "additionalProperties", false));
        properties.put("reply", Map.of("type", "string"));
        return Map.of("type", "object", "required", List.of("operation", "parameters", "reply"),
                "additionalProperties", false, "properties", properties);
    }
}
