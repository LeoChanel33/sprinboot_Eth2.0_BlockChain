package com.example.demo.common;

import com.example.demo.auth.AuthTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Stateless shared functions available to Spring-managed components. */
@Component
public class CommonFunctions {
    @Autowired
    @Lazy
    private AuthTokenService authTokens;

    /** Invoke after successful server-side authentication, using the verified user ID. */
    public AuthTokenService.TokenResponse generateAuthToken(String authenticatedUserId) {
        return authTokens.issueAfterSuccessfulLogin(authenticatedUserId);
    }

    public String validateAuthToken(String token) {
        return authTokens.requireAuthenticatedUser(token);
    }

    public void revokeAuthToken(String token) {
        authTokens.revoke(token);
    }

    public String text(String value, String name, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(name + " is required and must not exceed " + maxLength + " characters");
        }
        return value.trim();
    }
}