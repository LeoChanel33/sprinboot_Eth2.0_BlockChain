package com.example.demo.auth;

import com.example.demo.common.CommonFunctions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthTokenServiceTests {
    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private AuthTokenService tokens;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        tokens = new AuthTokenService(redis);
    }

    private String key(String token) throws Exception {
        return "auth:token:sha256:" + HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void issuesUniqueTokensWithAtomicFifteenMinuteExpiryAndHashOnlyStorage() throws Exception {
        var first = tokens.issueAfterSuccessfulLogin("client:42");
        var second = tokens.issueAfterSuccessfulLogin("client:42");
        assertTrue(first.accessToken().matches("[0-9a-f]{64}"));
        assertNotEquals(first.accessToken(), second.accessToken());
        assertEquals("Bearer", first.tokenType());
        assertEquals(900, first.expiresIn());
        assertFalse(first.toString().contains(first.accessToken()));
        verify(values).setIfAbsent(key(first.accessToken()), "client:42", Duration.ofMinutes(15));
        verify(values).setIfAbsent(key(second.accessToken()), "client:42", Duration.ofMinutes(15));
    }

    @Test
    void validationUsesStoredIdentityWithoutRefreshingExpiry() throws Exception {
        String token = tokens.issueAfterSuccessfulLogin("client:42").accessToken();
        when(values.get(key(token))).thenReturn("client:42");
        clearInvocations(redis, values);
        assertEquals("client:42", tokens.requireAuthenticatedUser(token));
        verify(redis).opsForValue();
        verify(values).get(key(token));
        verifyNoMoreInteractions(redis, values);
    }

    @Test
    void expiredAndUnknownTokensReturnUnauthorized() throws Exception {
        String token = tokens.issueAfterSuccessfulLogin("client:42").accessToken();
        when(values.get(key(token))).thenReturn(null); // Redis removes the key on TTL expiry.
        var error = assertThrows(ResponseStatusException.class, () -> tokens.requireAuthenticatedUser(token));
        assertEquals(401, error.getStatusCode().value());
    }

    @Test
    void malformedTokensAreRejectedBeforeAccessingRedis() {
        clearInvocations(redis, values);
        for (String token : new String[] {null, "", "fake", "a".repeat(65), "G".repeat(64)}) {
            var error = assertThrows(ResponseStatusException.class, () -> tokens.requireAuthenticatedUser(token));
            assertEquals(401, error.getStatusCode().value());
        }
        verifyNoInteractions(redis, values);
    }

    @Test
    void logoutDeletesHashAndRejectsSubsequentValidation() throws Exception {
        String token = tokens.issueAfterSuccessfulLogin("client:42").accessToken();
        tokens.revoke(token);
        verify(redis).delete(key(token));
        assertThrows(ResponseStatusException.class, () -> tokens.requireAuthenticatedUser(token));
        tokens.revoke(null);
    }

    @Test
    void refusesInvalidIdentityAndDoesNotIssueTokensWhenRedisFails() {
        for (String userId : new String[] {null, "", " ", "a".repeat(129)}) {
            assertThrows(IllegalArgumentException.class, () -> tokens.issueAfterSuccessfulLogin(userId));
        }
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("unavailable"));
        assertThrows(RedisConnectionFailureException.class, () -> tokens.issueAfterSuccessfulLogin("client:42"));
    }

    @Test
    void commonFunctionsDelegatesToInjectedTokenBean() {
        new ApplicationContextRunner()
                .withBean(StringRedisTemplate.class, () -> redis)
                .withUserConfiguration(CommonFunctions.class, AuthTokenService.class)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    var response = context.getBean(CommonFunctions.class).generateAuthToken("client:42");
                    assertEquals(900, response.expiresIn());
                });
    }
}