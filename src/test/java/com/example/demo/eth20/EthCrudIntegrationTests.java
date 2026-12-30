package com.example.demo.eth20;

import com.example.demo.eth20.entity.*;
import com.example.demo.eth20.repository.*;
import com.example.demo.eth20.service.jpa.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import java.net.URI;
import java.net.http.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class EthCrudIntegrationTests {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.demo.auth.AuthTokenService adminTokens;
    @Autowired com.example.demo.eth20.repository.EthAdminRepository authAdmins;
    @Autowired com.example.demo.eth20.service.jpa.EthAdminService adminAccounts;
    com.example.demo.eth20.entity.EthAdmin authenticatedAdmin;
    @org.junit.jupiter.api.BeforeEach void authenticateTestAdmin() {
        authenticatedAdmin = AdminTestAccess.seed(adminAccounts, authAdmins, adminTokens);
    }
    @LocalServerPort int port;
    @Autowired EthAdminRepository admins;
    @Autowired EthClientRepository clients;
    @Autowired EthLogRepository logs;
    @Autowired EthClientDetailRepository details;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> request(String method, String path, String json) throws Exception {
        return http.send(AdminTestAccess.authorize(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/eth/" + path)), authenticatedAdmin)
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
    }
    @Test void schemaScriptCreatesAllTablesInMysqlCompatibilityMode() throws Exception {
        try (var connection = java.sql.DriverManager.getConnection("jdbc:h2:mem:eth_schema;MODE=MySQL", "sa", "");
             var statement = connection.createStatement()) {
            String sql = java.nio.file.Files.readString(java.nio.file.Path.of("database/eth-schema.sql"))
                    .replace(" CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci", ""); // MySQL collation is checked by the live migration.
            for (String command : sql.split(";"))
                if (!command.isBlank()) statement.execute(command);
            try (var columns = connection.getMetaData().getColumns(null, null, "ETH_CLIENT", "CERTIFICATION")) {
                assertTrue(columns.next());
                assertEquals(java.sql.Types.TINYINT, columns.getInt("DATA_TYPE"));
                assertEquals(java.sql.DatabaseMetaData.columnNullable, columns.getInt("NULLABLE"));
            }
            for (String removed : java.util.List.of("CREATE_ACCOUNT", "MAIN_ACCOUNT")) {
                try (var columns = connection.getMetaData().getColumns(null, null, "ETH_CLIENT", removed)) {
                    assertFalse(columns.next(), removed + " should not remain in eth_client");
                }
            }
            try (var columns = connection.getMetaData().getColumns(null, null, "ETH_CLIENT", "WALLET_ACCOUNT")) {
                assertTrue(columns.next());
                assertEquals(java.sql.Types.VARCHAR, columns.getInt("DATA_TYPE"));
            }
            for (String table : java.util.List.of("eth_admin", "eth_client", "eth_log", "eth_client_detail"))
                try (var result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
                    assertTrue(result.next());
                    assertEquals(0, result.getInt(1));
                }
        }
    }

    @Test void resourceErrorsExposeTheirDomainCodesAndSwaggerDescribesTheEnvelope() throws Exception {
        var json = new tools.jackson.databind.ObjectMapper();
        for (var entry : java.util.Map.of("clients/2147483647", 14001,
                "admins/2147483647", 14101, "client-details/missing-response-code-detail", 14201,
                "logs/2147483647", 14301).entrySet()) {
            var response = request("GET", entry.getKey(), null);
            assertEquals(404, response.statusCode(), response.body());
            var body = json.readTree(response.body());
            assertEquals(entry.getValue().intValue(), body.path("code").asInt());
            assertTrue(body.path("data").isNull());
        }
        var spec = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, spec.statusCode(), spec.body());
        var document = json.readTree(spec.body());
        assertTrue(document.has("openapi"), "Swagger itself must not be wrapped");
        var success = document.path("paths").path("/eth/client/api/contract/info").path("get")
                .path("responses").path("200").path("content").path("application/json").path("schema");
        assertTrue(success.path("properties").has("code"), success.toString());
        assertTrue(success.path("properties").has("data"), success.toString());
    }
    @Test void accountLifecycleAndPasswordProtection() throws Exception {
        admins.findAll().stream().filter(admin -> !admin.getId().equals(authenticatedAdmin.getId())).forEach(admins::delete);
        var created = request("POST", "admins", """
                {"account":"test-admin","password":"test-password","level":1,"mail":"a@example.com"}
                """);
        assertEquals(201, created.statusCode(), created.body());
        assertFalse(created.body().contains("password"));
        var saved = admins.findByAccount("test-admin").orElseThrow();
        assertTrue(saved.getPassword().startsWith("pbkdf2-sha256$600000$"));
        assertNotEquals("test-password", saved.getPassword());
        String hash = saved.getPassword();
        String path = "admins/" + saved.getId();
        assertEquals(409, request("POST", "admins", """
                {"account":"test-admin","password":"another-password"}
                """).statusCode());
        assertEquals(200, request("PUT", path, """
                {"account":"updated-admin","level":2}
                """).statusCode());
        assertEquals(hash, admins.findById(saved.getId()).orElseThrow().getPassword());
        assertEquals(200, request("GET", path, null).statusCode());
        assertEquals(400, request("GET", "admins?size=101", null).statusCode());
        assertEquals(200, request("DELETE", path, null).statusCode());
        assertEquals(404, request("GET", path, null).statusCode());
        assertEquals(400, request("POST", "admins", """
{"account":"missing-password"}
""").statusCode());
    }
    @Test void clientLogAndDetailLifecycle() throws Exception {
        clients.deleteAll(); logs.deleteAll(); details.deleteAll();
        var created = request("POST", "clients", """
                {"account":"client","password":"secret","mainCompany":"company","walletAccount":"wallet"}
                """);
        assertEquals(201, created.statusCode(), created.body());
        assertTrue(created.body().contains("\"certification\":false"));
        assertFalse(created.body().contains("password"));
        assertFalse(created.body().contains("createAccount"));
        assertFalse(created.body().contains("mainAccount"));
        var client = clients.findAll().get(0);
        assertEquals("company", client.getMainCompany());
        assertEquals("wallet", client.getWalletAccount());
        assertEquals(Boolean.FALSE, client.getCertification());
        assertEquals(0, jdbc.queryForObject("SELECT certification FROM eth_client WHERE id = ?", Integer.class, client.getId()));
        assertEquals(200, request("PUT", "clients/" + client.getId(), """
                {"account":"client-updated","mainCompany":"new","walletAccount":"updated-wallet","certification":true}
                """).statusCode());
        var updated = clients.findById(client.getId()).orElseThrow();
        assertEquals("updated-wallet", updated.getWalletAccount());
        assertEquals(Boolean.TRUE, updated.getCertification());
        assertEquals(1, jdbc.queryForObject("SELECT certification FROM eth_client WHERE id = ?", Integer.class, client.getId()));
        assertEquals(200, request("PUT", "clients/" + client.getId(), """
                {"account":"client-updated-again"}
                """).statusCode());
        assertEquals(Boolean.TRUE, clients.findById(client.getId()).orElseThrow().getCertification());
        assertEquals(200, request("DELETE", "clients/" + client.getId(), null).statusCode());
        assertEquals(201, request("POST", "logs", """
{"registerLog":"registered"}
""").statusCode());
        var log = logs.findAll().get(0);
        assertEquals(200, request("PUT", "logs/" + log.getId(), """
{"modifyLog":"changed"}
""").statusCode());
        assertEquals("changed", logs.findById(log.getId()).orElseThrow().getModifyLog());
        assertEquals(200, request("DELETE", "logs/" + log.getId(), null).statusCode());
        assertEquals(201, request("POST", "client-details", """
                {"hashKey":"wallet-test","cash":12.5,"agreedAccount":"approver"}
                """).statusCode());
        assertEquals(409, request("POST", "client-details", """
{"hashKey":"wallet-test"}
""").statusCode());
        assertEquals(200, request("PUT", "client-details/wallet-test", """
{"cash":20.5}
""").statusCode());
        var detail = details.findById("wallet-test").orElseThrow();
        assertEquals(20.5, detail.getCash());
        assertNotNull(detail.getCreateDate());
        assertNotNull(detail.getModifyDate());
        assertEquals(200, request("DELETE", "client-details/wallet-test", null).statusCode());
        assertEquals(404, request("GET", "client-details/wallet-test", null).statusCode());
    }
}
