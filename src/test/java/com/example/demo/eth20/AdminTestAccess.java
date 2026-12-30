package com.example.demo.eth20;

import com.example.demo.auth.AuthTokenService;
import com.example.demo.common.response.BusinessException;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.eth20.entity.EthAdmin;
import com.example.demo.eth20.repository.EthAdminRepository;
import com.example.demo.eth20.service.jpa.EthAdminService;
import java.net.http.HttpRequest;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public final class AdminTestAccess {
    public static final String TOKEN = "a".repeat(64);
    public static final String PASSWORD = "admin-test-password";
    private AdminTestAccess() { }
    public static EthAdmin seed(EthAdminService service, EthAdminRepository repository, AuthTokenService tokens) {
        var admin = repository.findByAccount("verified-test-admin").orElseGet(() -> {
            var value = new EthAdmin();
            value.setAccount("verified-test-admin"); value.setPassword(PASSWORD); value.setLevel(0);
            return service.create(value);
        });
        admin.setLevel(0);
        if (admin.getHashKey() == null) admin.setHashKey(com.example.demo.common.ClientHashKeyGenerator.generateHashKey());
        repository.saveAndFlush(admin);
        when(tokens.requireAuthenticatedUser(anyString())).thenThrow(new BusinessException(ResponseCode.AUTH_TOKEN_INVALID));
        doReturn("eth_admin:" + admin.getId()).when(tokens).requireAuthenticatedUser(TOKEN);
        when(tokens.issueAfterSuccessfulLogin("eth_admin:" + admin.getId())).thenReturn(new AuthTokenService.TokenResponse(TOKEN, "Bearer", 900));
        return admin;
    }
    public static HttpRequest.Builder authorize(HttpRequest.Builder request, EthAdmin admin) {
        return request.header("Authorization", "Bearer " + TOKEN).header("X-Admin-Account", admin.getAccount())
                .header("X-Admin-Level", "0").header("X-Admin-Hash-Key", admin.getHashKey());
    }
}
