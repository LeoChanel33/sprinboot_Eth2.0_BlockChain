package com.example.demo.eth20;

import com.example.demo.auth.AuthTokenService;
import com.example.demo.eth20.entity.EthAdmin;
import com.example.demo.eth20.repository.EthAdminRepository;
import com.example.demo.eth20.service.jpa.EthAdminService;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class AdminAuthorizationIntegrationTests {
    @LocalServerPort int port;
    @Autowired EthAdminRepository admins;
    @Autowired EthAdminService accounts;
    @MockitoBean AuthTokenService adminTokens;
    EthAdmin admin;
    final HttpClient http = HttpClient.newHttpClient();
    final ObjectMapper json = new ObjectMapper();
    @BeforeEach void setup() { admin = AdminTestAccess.seed(accounts, admins, adminTokens); }
    HttpRequest.Builder request(String path) { return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)); }
    HttpResponse<String> send(HttpRequest.Builder request) throws Exception { return http.send(request.build(), HttpResponse.BodyHandlers.ofString()); }
    void error(HttpResponse<String> response, int status, int code) {
        assertEquals(status, response.statusCode(), response.body());
        var body = json.readTree(response.body());
        assertEquals(code, body.path("code").asInt());
        assertTrue(body.path("data").isNull());
    }
    HttpResponse<String> login(String account, String password) throws Exception {
        return send(request("/eth/admin/api/auth/login").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("account", account, "password", password)))));
    }
    @Test void validPasswordAuthenticatesDatabaseIdentityAndIssuesBoundToken() throws Exception {
        var response = login(admin.getAccount(), AdminTestAccess.PASSWORD);
        assertEquals(200, response.statusCode(), response.body());
        var body = json.readTree(response.body());
        assertEquals(14100, body.path("code").asInt());
        assertEquals(admin.getId().intValue(), body.path("data").path("admin").path("id").asInt());
        assertEquals(admin.getHashKey(), body.path("data").path("admin").path("hashKey").asText());
        assertEquals(AdminTestAccess.TOKEN, body.path("data").path("accessToken").asText());
        assertFalse(response.body().contains(AdminTestAccess.PASSWORD));
        verify(adminTokens).issueAfterSuccessfulLogin("eth_admin:" + admin.getId());
        assertTrue(admin.getHashKey().matches("[0-9a-f]{64}"));
    }
    @Test void wrongPasswordAndUnknownAccountReturnSameFailure() throws Exception {
        error(login(admin.getAccount(), "wrong-password"), 401, 14103);
        error(login("missing-test-admin", AdminTestAccess.PASSWORD), 401, 14103);
        verify(adminTokens, never()).issueAfterSuccessfulLogin(anyString());
    }
    @Test void dataRequiresTokenAndAllThreeMatchingDatabaseFields() throws Exception {
        error(send(request("/eth/admin/api/clients/pending").GET()), 401, 11001);
        for (var headers : java.util.List.of(
                java.util.List.of("wrong-account", "0", admin.getHashKey()),
                java.util.List.of(admin.getAccount(), "1", admin.getHashKey()),
                java.util.List.of(admin.getAccount(), "0", "c".repeat(64)))) {
            error(send(request("/eth/admin/api/clients/pending").header("Authorization", "Bearer " + AdminTestAccess.TOKEN)
                    .header("X-Admin-Account", headers.get(0)).header("X-Admin-Level", headers.get(1)).header("X-Admin-Hash-Key", headers.get(2)).GET()), 403, 11002);
        }
        var valid = send(AdminTestAccess.authorize(request("/eth/admin/api/clients/pending"), admin).GET());
        assertEquals(200, valid.statusCode(), valid.body());
        assertEquals(14010, json.readTree(valid.body()).path("code").asInt());
        for (String path : java.util.List.of("/api/eth/admins", "/api/eth/clients")) error(send(request(path).GET()), 401, 11001);
        error(send(request("/api/eth/admins").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}"))), 401, 11001);
    }
    @Test void changedDatabaseLevelOrHashRevokesAccessEvenWithPreviouslyValidToken() throws Exception {
        admin.setLevel(1); admins.saveAndFlush(admin);
        error(send(AdminTestAccess.authorize(request("/eth/admin/api/clients/pending"), admin).GET()), 403, 11002);
        admin.setLevel(0); admins.saveAndFlush(admin);
        String previousHash = admin.getHashKey();
        admin.setHashKey("d".repeat(64)); admins.saveAndFlush(admin);
        error(send(request("/eth/admin/api/clients/pending").header("Authorization", "Bearer " + AdminTestAccess.TOKEN)
                .header("X-Admin-Account", admin.getAccount()).header("X-Admin-Level", "0").header("X-Admin-Hash-Key", previousHash).GET()), 403, 11002);
    }
    @Test void logoutRevokesToken() throws Exception {
        var response = send(request("/eth/admin/api/auth/logout").header("Authorization", "Bearer " + AdminTestAccess.TOKEN).POST(HttpRequest.BodyPublishers.noBody()));
        assertEquals(200, response.statusCode());
        verify(adminTokens).revoke(AdminTestAccess.TOKEN);
    }
}
