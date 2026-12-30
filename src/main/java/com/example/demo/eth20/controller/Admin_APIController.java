package com.example.demo.eth20.controller;

import com.example.demo.common.CommonFunctions;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.common.response.ResponseScenario;
import org.springframework.beans.factory.annotation.Autowired;

import com.example.demo.eth20.service.api.AdminApiService;
import com.example.demo.eth20.service.jpa.EthClientService;
import com.example.demo.eth20.dto.PendingClientView;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * ETH 2.0 系統管理端 (Admin API)
 * Responsible for node monitoring, access control management, and security auditing
 * Integrate Swagger OpenAPI 3 specification
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("eth/admin/api")
@Tag(name = "ETH 系統管理介面", description = "供管理員進行節點認證、權限審核與參數調優")
public class Admin_APIController {
    @Autowired
    private CommonFunctions commonFunctions;


    private final AdminApiService adminService;
    private final EthClientService ethClients;
    private final com.example.demo.auth.AdminAuthorizationService adminAuthorization;

    @Operation(summary = "驗證管理員帳號密碼並建立15分鐘登入憑證")
    @PostMapping("/auth/login")
    @ResponseScenario(ResponseCode.ADMIN_AUTHENTICATED)
    public com.example.demo.auth.AdminAuthorizationService.Session adminLogin(
            @RequestBody com.example.demo.auth.AdminAuthorizationService.Login request) {
        return adminAuthorization.login(request);
    }

    @GetMapping("/auth/session")
    @ResponseScenario(ResponseCode.ADMIN_AUTHENTICATED)
    public com.example.demo.auth.AdminAuthorizationService.Identity adminSession(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        return adminAuthorization.session(authorization);
    }

    @PostMapping("/auth/logout")
    public Object adminLogout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        adminAuthorization.logout(authorization);
        return null;
    }

    @Operation(summary = "查詢全部待審核客戶帳號", description = "僅帶出 eth_client.certification=0，依 create_date 由舊到新、同日依 id 排序，無日期的舊資料置後。省略 date 查全部；date 使用 yyyy-MM-dd 篩選單日。無資料回空陣列。")
    @GetMapping("/clients/pending")
    @ResponseScenario(ResponseCode.CLIENT_PENDING_LISTED)
    public List<PendingClientView> pendingClients(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ethClients.listPending(date).stream().map(PendingClientView::from).toList();
    }

    @Operation(summary = "查詢節點帳戶 ETH 餘額", description = "未指定 nodeId 時查全部節點；可指定 address，否則查 eth_accounts 公開帳戶")
    @GetMapping("/node/balance")
    public Map<String, Object> getNodeBalances(@RequestParam(required = false) String nodeId,
            @RequestParam(required = false) String address) {
        return adminService.queryNodes(nodeId, AdminApiService.NodeQuery.BALANCE, address);
    }

    @Operation(summary = "查詢執行層與 Beacon 同步狀態")
    @GetMapping("/node/sync")
    public Map<String, Object> getNodeSync(@RequestParam(required = false) String nodeId) {
        return adminService.queryNodes(nodeId, AdminApiService.NodeQuery.SYNC, null);
    }

    @Operation(summary = "查詢節點版本與身分資訊")
    @GetMapping("/node/identity")
    public Map<String, Object> getNodeIdentity(@RequestParam(required = false) String nodeId) {
        return adminService.queryNodes(nodeId, AdminApiService.NodeQuery.IDENTITY, null);
    }

    @Operation(summary = "查詢 Validator 鏈上狀態", description = "validatorId 可為索引或公鑰；未指定時列出 Beacon 鏈驗證者，非本機 Validator 程序健康狀態")
    @GetMapping("/node/validators")
    public Map<String, Object> getValidators(@RequestParam(required = false) String nodeId,
            @RequestParam(required = false) String validatorId) {
        return adminService.queryNodes(nodeId, AdminApiService.NodeQuery.VALIDATORS, validatorId);
    }

    @Operation(summary = "查詢執行層與 Beacon Peer 數量")
    @GetMapping("/node/peers")
    public Map<String, Object> getPeers(@RequestParam(required = false) String nodeId) {
        return adminService.queryNodes(nodeId, AdminApiService.NodeQuery.PEERS, null);
    }

    @Operation(summary = "1. 遠端節點狀態認證", description = "檢查 AWS EKS 上的 Geth 或 Erigon 節點連線是否正常")
    @GetMapping("/node/status")
    public Map<String, Object> checkNodeStatus(@RequestParam(required = false) String nodeId) {
        return adminService.checkNodeStatus(nodeId);
    }

    @Operation(summary = "呼叫 Admin 合約 test()", description = "透過 contract_api 對已部署的 Admin.sol 做 eth_call，回傳 test 字串；省略 nodeId 時使用 ethereum.default-node")
    @GetMapping("/contract/admin/test")
    @ResponseScenario(ResponseCode.CONTRACT_QUERIED)
    public Map<String, Object> contractTest(@RequestParam(required = false) String nodeId) {
        return adminService.contractTest(nodeId);
    }

    // 2. 提款權限審核 (Withdrawal Approval)
    @Operation(summary = "2. 大額提款權限審核", description = "針對超過閾值的 ETH 提款請求進行二次人工審核")
    @PostMapping("/audit/approve")
    public String approveWithdrawal(@RequestParam String txHash, @RequestParam boolean isApproved) {
        return adminService.approveWithdrawal(txHash, isApproved);
    }

    // 3. 系統緊急停權 (Circuit Breaker)
    @Operation(summary = "3. 系統緊急停權 (緊急狀況)", description = "當偵測到駭客攻擊或智能合約漏洞時，暫停所有對外交易 API")
    @PutMapping("/system/emergency-stop")
    public String emergencyStop() {
        return adminService.emergencyStop();
    }

    // 4. 手續費與 Gas 策略調整 (Gas Strategy)
    @Operation(summary = "4. Gas 策略動態調整", description = "調整系統內部預設的 Gas Price 倍率以確保交易快速上鏈")
    @PostMapping("/config/gas-multiplier")
    @ResponseScenario(ResponseCode.ADMIN_CONFIG_UPDATED)
    public Map<String, Object> updateGasMultiplier(@RequestBody Map<String, Double> config) {
        return adminService.updateGasMultiplier(config);
    }

    // 5. [觸發 500 錯誤測試] 節點連線崩潰模擬
    @Operation(summary = "5. 模擬伺服器異常 (500)", description = "手動拋出異常，用來測試 GlobalExceptionHandler 的 500 錯誤處理")
    @GetMapping("/test/error-500")
    public String triggerError() {
        return adminService.triggerError();
    }

    // 6. [補充] 黑名單地址同步 (Sync Blacklist)
    @Operation(summary = "6. 同步黑名單至智能合約", description = "將本地資料庫的黑名單地址同步至智能合約的 RejectList")
    @PostMapping("/security/sync-blacklist")
    public String syncBlacklist() {
        return adminService.syncBlacklist();
    }

    // 7. [補充] 金鑰庫 (KeyStore) 健康檢查
    @Operation(summary = "7. 金鑰庫安全檢查", description = "檢查 AWS Secrets Manager 中的私鑰讀取權限是否正常")
    @GetMapping("/security/keystore-audit")
    public boolean checkKeyStore() {
        return adminService.checkKeyStore();
    }
}
