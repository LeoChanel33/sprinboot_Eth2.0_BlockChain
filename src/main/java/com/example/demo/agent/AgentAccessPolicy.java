package com.example.demo.agent;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import com.example.demo.common.response.BusinessException;
import com.example.demo.common.response.ResponseCode;
import org.springframework.web.server.ResponseStatusException;

/** Server-owned catalog permissions. Model output and prompt instructions cannot grant access. */
public final class AgentAccessPolicy {
    public static final String DENIED_MESSAGE = "權限不足，無法查詢或調用此功能。";
    private static final Map<String, String> ADMIN_HINTS = Map.of(
            "emergency_stop", "緊急(?:停權|停止|停機)|(?:暫停|停止|關閉).{0,12}(?:所有|全部|系統).{0,8}交易",
            "approve_withdrawal", "(?:核准|批准|駁回|拒絕|審核).{0,16}(?:提款|提領)|(?:提款|提領).{0,16}(?:核准|批准|駁回|拒絕|審核)",
            "gas_multiplier", "(?=.*(?:gas|手續費))(?=.*(?:倍率|乘數))(?=.*(?:調|改|設|變更|提高|降低)).*",
            "sync_blacklist", "同步.{0,16}黑名單|黑名單.{0,16}同步",
            "keystore_audit", "key\\s*store|金鑰庫",
            "node_validators", "validator|驗證者",
            "trigger_error_500", "(?=.*(?:模擬|測試|觸發))(?=.*500).*",
            "list_logs", "(?:eth|系統|操作|稽核).{0,12}(?:日誌|日志)|(?:日誌|日志).{0,12}(?:eth|系統|操作|稽核)");

    private record Rule(AgentApiCatalog.Operation operation, Pattern explicit, Pattern hints) { }
    private final List<Rule> rules;

    public AgentAccessPolicy(AgentApiCatalog catalog) {
        rules = catalog.operations().stream().map(operation -> {
            String pathPrefix = operation.path().split("\\{", 2)[0];
            var explicit = Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(operation.operation())
                    + "(?![a-z0-9_])|" + Pattern.quote(pathPrefix), Pattern.CASE_INSENSITIVE);
            var hint = ADMIN_HINTS.get(operation.operation());
            return new Rule(operation, explicit, hint == null ? null : Pattern.compile(hint, Pattern.CASE_INSENSITIVE | Pattern.DOTALL));
        }).toList();
    }

    public void checkMessage(AgentRole role, String message) {
        if (role == AgentRole.CLIENT && message.toLowerCase(java.util.Locale.ROOT).contains("/eth/admin/api/")) throw denied();
        for (var rule : rules) {
            if (rule.operation().roles().contains(role.label())) continue;
            if (rule.explicit().matcher(message).find() || rule.hints() != null && rule.hints().matcher(message).find()) throw denied();
        }
    }

    public static void requireAllowed(AgentRole role, AgentApiCatalog.Operation operation) {
        var audience = role == null ? AgentRole.CLIENT : role;
        if (!operation.roles().contains(audience.label())) throw denied();
    }

    private static ResponseStatusException denied() {
        return new BusinessException(ResponseCode.ACCESS_DENIED, DENIED_MESSAGE);
    }
}
