package com.example.demo.common.response;

import org.springframework.http.HttpStatus;

/**
 * 前端業務回應碼目錄。數字一經發布不可更換或重複使用。
 * 0 為通用成功；其餘五碼依功能分區，與 HTTP status 分開判斷。
 * 每項同時定義預設訊息與建議 HTTP status，避免 Controller 與 Service 各自硬編碼。
 */
public enum ResponseCode {
    /** 通用操作成功。 */
    SUCCESS(0, "操作成功", HttpStatus.OK),

    // 10xxx：共用請求與系統錯誤。
    /** 必填值、長度、分頁或參數格式不合法。 */
    INVALID_ARGUMENT(10001, "請求參數錯誤", HttpStatus.BAD_REQUEST),
    /** JSON 無法解析，或欄位無法轉成指定型別。 */
    INVALID_JSON(10002, "JSON 格式或欄位值錯誤", HttpStatus.BAD_REQUEST),
    /** 通用資源不存在；已知業務應優先使用專屬代碼。 */
    RESOURCE_NOT_FOUND(10003, "找不到指定資料", HttpStatus.NOT_FOUND),
    /** 唯一鍵、外鍵或樂觀鎖衝突；包含併發寫入衝突。 */
    DATA_CONFLICT(10004, "資料衝突，請確認是否重複登錄或重新讀取後再試", HttpStatus.CONFLICT),
    /** HTTP 方法不受支援。 */
    METHOD_NOT_ALLOWED(10005, "不支援此請求方法", HttpStatus.METHOD_NOT_ALLOWED),
    /** 請求 Content-Type 不受支援。 */
    UNSUPPORTED_MEDIA_TYPE(10006, "不支援此內容格式", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    /** 未分類的非預期錯誤；回應不得暴露內部例外內容。 */
    INTERNAL_ERROR(10999, "系統發生異常，請聯繫管理員", HttpStatus.INTERNAL_SERVER_ERROR),

    // 11xxx：登入驗證與權限。
    /** 缺少、無效或過期的登入憑證。 */
    AUTH_TOKEN_INVALID(11001, "登入憑證無效或已過期，請重新登入", HttpStatus.UNAUTHORIZED),
    /** 使用者無權存取指定功能。 */
    ACCESS_DENIED(11002, "權限不足，無法查詢或調用此功能", HttpStatus.FORBIDDEN),

    // 12xxx：使用者註冊與跨平台帳號。
    /** 使用者註冊完成。 */
    USER_REGISTERED(12000, "使用者註冊成功", HttpStatus.CREATED),
    /** 依 userId 查無使用者。 */
    USER_NOT_FOUND(12001, "找不到使用者", HttpStatus.NOT_FOUND),
    /** username 或 email 已被使用。 */
    USER_ALREADY_REGISTERED(12002, "使用者名稱或電子郵件已註冊", HttpStatus.CONFLICT),
    /** 平台帳號綁定完成。 */
    PLATFORM_LINKED(12100, "平台帳號綁定成功", HttpStatus.CREATED),
    /** 同一平台重複綁定，或外部帳號已綁定其他使用者。 */
    PLATFORM_ALREADY_LINKED(12101, "平台帳號已綁定", HttpStatus.CONFLICT),

    // 13xxx：節點註冊、狀態與鏈上查詢。
    /** 資料庫節點登錄完成。 */
    NODE_REGISTERED(13000, "節點註冊成功", HttpStatus.CREATED),
    /** 資料庫查無指定 nodeId。 */
    NODE_NOT_FOUND(13001, "找不到節點", HttpStatus.NOT_FOUND),
    /** nodeId 已登錄。 */
    NODE_ALREADY_REGISTERED(13002, "節點已註冊", HttpStatus.CONFLICT),
    /** RPC 或 Beacon 上游服務無法連線。 */
    NODE_UNAVAILABLE(13003, "區塊鏈節點暫時無法使用", HttpStatus.SERVICE_UNAVAILABLE),
    /** 節點狀態查詢完成，但一個或多個節點無法使用；詳情見 data。 */
    NODE_QUERY_DEGRADED(13004, "部分節點無法使用，請查看各節點狀態", HttpStatus.OK),

    // 14xxx：目前四組 ETH 資料 CRUD。
    /** eth_client 查無指定 ID。 */
    CLIENT_NOT_FOUND(14001, "找不到客戶資料", HttpStatus.NOT_FOUND),
    /** eth_client 帳號重複。 */
    CLIENT_ACCOUNT_EXISTS(14002, "客戶帳號已存在", HttpStatus.CONFLICT),
    /** eth_client 的 Mail 已由其他帳號使用，大小寫視為相同。 */
    CLIENT_MAIL_EXISTS(14003, "此電子郵件已註冊，請使用其他 Mail", HttpStatus.CONFLICT),
    /** certification=0 的待審核帳號查詢完成，無資料時 data 為空陣列。 */
    CLIENT_PENDING_LISTED(14010, "待審核帳號查詢成功", HttpStatus.OK),
    /** eth_admin 查無指定 ID。 */
    ADMIN_AUTHENTICATED(14100, "管理員驗證成功", HttpStatus.OK),
    ADMIN_NOT_FOUND(14101, "找不到管理員資料", HttpStatus.NOT_FOUND),
    /** 帳號不存在或密碼不符，使用相同錯誤避免帳號探測。 */
    ADMIN_CREDENTIALS_INVALID(14103, "管理員帳號或密碼不正確", HttpStatus.UNAUTHORIZED),
    /** eth_admin 帳號重複。 */
    ADMIN_ACCOUNT_EXISTS(14102, "管理員帳號已存在", HttpStatus.CONFLICT),
    /** eth_client_detail 查無指定 hashKey。 */
    CLIENT_DETAIL_NOT_FOUND(14201, "找不到客戶明細", HttpStatus.NOT_FOUND),
    /** eth_client_detail 的 hashKey 重複。 */
    CLIENT_DETAIL_EXISTS(14202, "客戶明細已存在", HttpStatus.CONFLICT),
    /** eth_log 查無指定 ID。 */
    LOG_NOT_FOUND(14301, "找不到操作紀錄", HttpStatus.NOT_FOUND),

    // 15xxx：ETH 錢包、交易、合約與管理功能；部分既有 API 為示範實作。
    /** 查詢錢包餘額完成。 */
    BALANCE_QUERIED(15000, "餘額查詢完成", HttpStatus.OK),
    /** 交易送出成功，尚不代表鏈上確認。 */
    TRANSACTION_SUBMITTED(15001, "交易已送出，等待確認", HttpStatus.OK),
    /** 合約唯讀呼叫完成。 */
    CONTRACT_QUERIED(15100, "合約查詢完成", HttpStatus.OK),
    /** 合約呼叫或回傳資料解析失敗。 */
    CONTRACT_CALL_FAILED(15101, "合約呼叫失敗", HttpStatus.BAD_GATEWAY),
    /** 管理設定更新完成。 */
    ADMIN_CONFIG_UPDATED(15200, "管理設定更新完成", HttpStatus.OK),

    // 16xxx：聊天與歷史紀錄。WebSocket 既有 code 為 HTTP 語意，勿直接覆寫。
    /** 聊天回覆完成。 */
    CHAT_COMPLETED(16000, "回覆完成", HttpStatus.OK),
    /** 查無目前使用者可讀取的對話。 */
    CHAT_NOT_FOUND(16001, "找不到對話", HttpStatus.NOT_FOUND),
    /** 回覆生成中，不允許切換對話。 */
    CHAT_BUSY(16002, "請等待回覆完成後再操作", HttpStatus.CONFLICT),
    /** 模型暫時無法回覆。 */
    CHAT_UNAVAILABLE(16003, "聊天服務暫時無法使用", HttpStatus.SERVICE_UNAVAILABLE),
    /** 回覆生成超過聊天時間限制。 */
    CHAT_TIMEOUT(16004, "回覆逾時，請稍後再試", HttpStatus.GATEWAY_TIMEOUT),
    /** 聊天記憶操作或儲存失敗，尚不能確認保存成功。 */
    CHAT_MEMORY_ERROR(16005, "聊天記憶操作失敗，請稍後再試", HttpStatus.SERVICE_UNAVAILABLE),

    // 17xxx：Agent 功能判別與 RAG 檢索。
    /** Agent 已產生建議，尚未執行業務 API。 */
    AGENT_PLANNED(17000, "功能判別完成，尚未執行操作", HttpStatus.OK),
    /** 缺少必要參數或追問對象不明確。 */
    AGENT_NEEDS_INPUT(17001, "請補充必要資訊", HttpStatus.OK),
    /** 目錄中沒有可用功能。 */
    AGENT_UNSUPPORTED(17002, "目前沒有對應功能", HttpStatus.OK),
    /** Agent 工作佇列已滿。 */
    AGENT_BUSY(17003, "需求判別忙碌中，請稍後再試", HttpStatus.TOO_MANY_REQUESTS),
    /** Agent 超過整體執行時間限制。 */
    AGENT_TIMEOUT(17004, "需求判別逾時，請稍後再試", HttpStatus.GATEWAY_TIMEOUT),
    /** LLM 路由錯誤、無法連線或輸出格式不合法。 */
    AGENT_MODEL_ERROR(17005, "模型判別失敗，請稍後再試", HttpStatus.BAD_GATEWAY),
    /** Agent 工作被中斷。 */
    AGENT_INTERRUPTED(17006, "需求判別已中斷", HttpStatus.SERVICE_UNAVAILABLE),
    /** RAG 找到可回答的資料。 */
    RAG_FOUND(17100, "知識檢索完成", HttpStatus.OK),
    /** RAG 查無相關資料，屬正常查詢結果。 */
    RAG_NOT_FOUND(17101, "找不到相關知識資料", HttpStatus.OK),
    /** 有檢索結果，但不足以支持回答。 */
    RAG_INSUFFICIENT(17102, "資料不足以回答問題", HttpStatus.OK),
    /** RAG 未啟用。 */
    RAG_DISABLED(17103, "知識檢索尚未啟用", HttpStatus.SERVICE_UNAVAILABLE),
    /** RAG 資料庫、向量服務或檢索流程失敗。 */
    RAG_FAILED(17104, "知識檢索失敗，請稍後再試", HttpStatus.BAD_GATEWAY),

    // 18xxx：外部基礎服務。
    /** Redis 連線或操作失敗。 */
    REDIS_UNAVAILABLE(18001, "快取服務暫時無法使用", HttpStatus.SERVICE_UNAVAILABLE),
    /** Kafka 連線或訊息發送失敗。 */
    KAFKA_UNAVAILABLE(18002, "訊息服務暫時無法使用", HttpStatus.SERVICE_UNAVAILABLE),
    /** 尚未分類的上游呼叫失敗。 */
    UPSTREAM_ERROR(18003, "外部服務回應異常", HttpStatus.BAD_GATEWAY),
    /** 尚未分類的上游逾時。 */
    UPSTREAM_TIMEOUT(18004, "外部服務回應逾時", HttpStatus.GATEWAY_TIMEOUT),
    /** 尚未分類的服務暫時不可用。 */
    SERVICE_UNAVAILABLE(18005, "服務暫時無法使用", HttpStatus.SERVICE_UNAVAILABLE),
    /** 尚未分類的請求流量限制。 */
    TOO_MANY_REQUESTS(18006, "請求過於頻繁，請稍後再試", HttpStatus.TOO_MANY_REQUESTS);

    private final int code;
    private final String message;
    private final HttpStatus httpStatus;

    ResponseCode(int code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public int getCode() { return code; }
    public String getMessage() { return message; }
    public HttpStatus getHttpStatus() { return httpStatus; }
}
