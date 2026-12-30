package com.example.demo.auth;

import com.example.demo.common.response.BusinessException;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.eth20.entity.EthAdmin;
import com.example.demo.eth20.repository.EthAdminRepository;
import com.example.demo.eth20.service.jpa.EthAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuthorizationService {
    private final EthAdminRepository admins;
    private final EthAdminService adminService;
    private final AuthTokenService tokens;

    public record Identity(Integer id, String account, Integer level, String hashKey) { }
    public record Login(String account, String password) {
        @Override public String toString() { return "AdminLogin[REDACTED]"; }
    }
    public record Session(Identity admin, String accessToken, long expiresIn) {
        @Override public String toString() { return "AdminSession[REDACTED]"; }
    }

    private Identity identity(EthAdmin admin) {
        if (!Integer.valueOf(0).equals(admin.getLevel()) || admin.getHashKey() == null || !admin.getHashKey().matches("[0-9a-f]{64}"))
            throw new BusinessException(ResponseCode.ACCESS_DENIED);
        return new Identity(admin.getId(), admin.getAccount(), admin.getLevel(), admin.getHashKey());
    }

    @Transactional(readOnly = true)
    public Session login(Login request) {
        if (request == null) throw new BusinessException(ResponseCode.ADMIN_CREDENTIALS_INVALID);
        var admin = identity(adminService.authenticate(request.account(), request.password()));
        var token = tokens.issueAfterSuccessfulLogin("eth_admin:" + admin.id());
        return new Session(admin, token.accessToken(), token.expiresIn());
    }

    private String token(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) throw new BusinessException(ResponseCode.AUTH_TOKEN_INVALID);
        return authorization.substring(7);
    }

    @Transactional(readOnly = true)
    public Identity session(String authorization) {
        String subject = tokens.requireAuthenticatedUser(token(authorization));
        if (subject == null || !subject.matches("eth_admin:[1-9][0-9]*")) throw new BusinessException(ResponseCode.ACCESS_DENIED);
        final int id;
        try { id = Integer.parseInt(subject.substring("eth_admin:".length())); }
        catch (NumberFormatException ex) { throw new BusinessException(ResponseCode.ACCESS_DENIED); }
        return identity(admins.findById(id).orElseThrow(() -> new BusinessException(ResponseCode.ACCESS_DENIED)));
    }

    @Transactional(readOnly = true)
    public Identity require(String authorization, String account, String level, String hashKey) {
        var trusted = session(authorization);
        var submitted = account == null ? null : admins.findByAccount(account).orElse(null);
        if (submitted == null || !submitted.getId().equals(trusted.id())
                || !"0".equals(level) || !Integer.valueOf(0).equals(submitted.getLevel())
                || hashKey == null || !hashKey.equals(submitted.getHashKey()))
            throw new BusinessException(ResponseCode.ACCESS_DENIED);
        return trusted;
    }

    public void logout(String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) tokens.revoke(authorization.substring(7));
    }
}
