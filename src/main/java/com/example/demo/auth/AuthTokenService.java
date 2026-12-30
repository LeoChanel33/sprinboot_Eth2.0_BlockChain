package com.example.demo.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.example.demo.common.response.BusinessException;
import com.example.demo.common.response.ResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Opaque bearer tokens. Redis enforces a fixed lifetime across application instances. */
@Service
public class AuthTokenService {
    public static final Duration TOKEN_TTL = Duration.ofMinutes(15);
    private static final String KEY_PREFIX = "auth:token:sha256:";
    private final StringRedisTemplate redis;
    private final SecureRandom random = new SecureRandom();

    public AuthTokenService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Contains a bearer credential: never log this response. */
    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {
        @Override
        public String toString() {
            return "TokenResponse[accessToken=REDACTED, tokenType=" + tokenType + ", expiresIn=" + expiresIn + "]";
        }
    }

    /** Call ONLY after the server has authenticated the user; subject must be a trusted user ID. */
    public TokenResponse issueAfterSuccessfulLogin(String authenticatedUserId) {
        if (authenticatedUserId == null || authenticatedUserId.isBlank()
                || authenticatedUserId.length() > 128) {
            throw new IllegalArgumentException("Authenticated user ID is required (at most 128 characters)");
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String token = HexFormat.of().formatHex(bytes);
            Boolean stored = redis.opsForValue().setIfAbsent(key(token), authenticatedUserId, TOKEN_TTL);
            if (Boolean.TRUE.equals(stored)) {
                return new TokenResponse(token, "Bearer", TOKEN_TTL.toSeconds());
            }
        }
        throw new IllegalStateException("Unable to issue authentication token");
    }

    /** Returns the server-stored user ID; unknown, revoked and expired tokens all receive 401. */
    public String requireAuthenticatedUser(String token) {
        if (!wellFormed(token)) throw unauthorized();
        String userId = redis.opsForValue().get(key(token));
        if (userId == null || userId.isBlank()) throw unauthorized();
        return userId;
    }

    /** Logout is idempotent and does not reveal whether a token was present. */
    public void revoke(String token) {
        if (wellFormed(token)) redis.delete(key(token));
    }

    private static boolean wellFormed(String token) {
        return token != null && token.matches("[0-9a-f]{64}");
    }

    private static String key(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII));
            return KEY_PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static ResponseStatusException unauthorized() {
        return new BusinessException(ResponseCode.AUTH_TOKEN_INVALID);
    }
}