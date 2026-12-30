package com.example.demo.eth20;

import com.example.demo.common.ClientHashKeyGenerator;
import com.example.demo.eth20.repository.EthClientRepository;
import com.example.demo.eth20.repository.UserAccountRepository;
import java.net.URI;
import java.net.http.*;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class ClientRegistrationIntegrationTests {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.demo.auth.AuthTokenService adminTokens;
    @Autowired com.example.demo.eth20.repository.EthAdminRepository authAdmins;
    @Autowired com.example.demo.eth20.service.jpa.EthAdminService adminAccounts;
    com.example.demo.eth20.entity.EthAdmin authenticatedAdmin;
    @org.junit.jupiter.api.BeforeEach void authenticateTestAdmin() {
        authenticatedAdmin = AdminTestAccess.seed(adminAccounts, authAdmins, adminTokens);
    }
    @LocalServerPort int port;
    @Autowired EthClientRepository clients;
    @Autowired UserAccountRepository users;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    HttpResponse<String> register(String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/eth/client/api/accounts/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void controllerRegistersEthClientWithServerGeneratedKeyAndUncertifiedDefault() throws Exception {
        clients.deleteAll();
        long oldUsers = users.count();
        var response = register("""
                {"account":" jpa-client ","password":"test-password","mail":"client@example.com",
                 "phone":"0912345678","address":"Taipei","mainCompany":"Example / 12345678"}
                """);
        assertEquals(201, response.statusCode(), response.body());
        var envelope = json.readTree(response.body());
        assertEquals(12000, envelope.path("code").asInt());
        assertFalse(envelope.path("data").path("certification").asBoolean());
        assertEquals("jpa-client", envelope.path("data").path("account").asText());
        assertFalse(response.body().contains("password"));
        assertFalse(response.body().contains("hashKey"));
        var saved = clients.findAll().get(0);
        assertEquals(saved.getId().intValue(), envelope.path("data").path("id").asInt());
        assertEquals("jpa-client", saved.getAccount());
        assertEquals("client@example.com", saved.getMail());
        assertEquals("0912345678", saved.getPhone());
        assertEquals("Taipei", saved.getAddress());
        assertEquals("Example / 12345678", saved.getMainCompany());
        assertEquals(1, saved.getLevel());
        assertEquals(Boolean.FALSE, saved.getCertification());
        assertNotNull(saved.getCreateDate());
        assertNull(saved.getWalletAccount());
        assertTrue(saved.getHashKey().matches("[0-9a-f]{64}"));
        assertTrue(saved.getPassword().startsWith("pbkdf2-sha256$600000$"));
        assertNotEquals("test-password", saved.getPassword());
        assertEquals(0, jdbc.queryForObject("SELECT certification FROM eth_client WHERE id = ?", Integer.class, saved.getId()));
        assertEquals(oldUsers, users.count(), "eth_client registration must not write user_accounts");
        String hashKey = saved.getHashKey();
        var duplicate = register("""
                {"account":"jpa-client","password":"another-password","mail":"client@example.com",
                 "phone":"0912345678","address":"Taipei","mainCompany":"Example / 12345678"}
                """);
        assertEquals(409, duplicate.statusCode(), duplicate.body());
        assertEquals(14002, json.readTree(duplicate.body()).path("code").asInt());
        assertEquals(1, clients.count());
        assertEquals(hashKey, clients.findById(saved.getId()).orElseThrow().getHashKey());
    }

    @Test void mailIsUniqueAcrossRegistrationAndProfileUpdates() throws Exception {
        clients.deleteAll();
        var first = register("""
                {"account":"mail-owner","password":"test-password","mail":" Owner@Example.COM ",
                 "phone":"123","address":"Taipei","mainCompany":"Example"}
                """);
        assertEquals(201, first.statusCode(), first.body());
        int ownerId = json.readTree(first.body()).path("data").path("id").asInt();
        assertEquals("owner@example.com", clients.findById(ownerId).orElseThrow().getMail());
        var duplicate = register("""
                {"account":"mail-duplicate","password":"test-password","mail":"OWNER@example.com",
                 "phone":"123","address":"Taipei","mainCompany":"Example"}
                """);
        assertEquals(409, duplicate.statusCode(), duplicate.body());
        assertEquals(14003, json.readTree(duplicate.body()).path("code").asInt());
        assertEquals(1, clients.count());
        var second = register("""
                {"account":"other-owner","password":"test-password","mail":"other@example.com",
                 "phone":"123","address":"Taipei","mainCompany":"Example"}
                """);
        assertEquals(201, second.statusCode(), second.body());
        int otherId = json.readTree(second.body()).path("data").path("id").asInt();
        var sameOwner = http.send(AdminTestAccess.authorize(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/eth/clients/" + ownerId)), authenticatedAdmin)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"account\":\"mail-owner\",\"mail\":\"OWNER@example.com\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, sameOwner.statusCode(), sameOwner.body());
        var conflict = http.send(AdminTestAccess.authorize(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/eth/clients/" + otherId)), authenticatedAdmin)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"account\":\"other-owner\",\"mail\":\"OWNER@example.com\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(409, conflict.statusCode(), conflict.body());
        assertEquals(14003, json.readTree(conflict.body()).path("code").asInt());
        assertEquals("other@example.com", clients.findById(otherId).orElseThrow().getMail());
    }

    @Test void databaseConstraintStopsBypassingServiceAndMapsRaceConflicts() {
        clients.deleteAll();
        var first = new com.example.demo.eth20.entity.EthClient();
        first.setAccount("db-mail-owner");
        first.setPassword("test-hash");
        first.setMail("unique-db@example.com");
        clients.saveAndFlush(first);
        var duplicate = new com.example.demo.eth20.entity.EthClient();
        duplicate.setAccount("db-mail-duplicate");
        duplicate.setPassword("test-hash");
        duplicate.setMail(first.getMail());
        var error = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> clients.saveAndFlush(duplicate));
        var handler = new com.example.demo.exception.GlobalExceptionHandler(new com.example.demo.common.response.ResponseCodes());
        var response = handler.handleConflict(error);
        assertEquals(409, response.getStatusCode().value());
        assertEquals(14003, response.getBody().code());
        assertEquals(1, clients.count());
    }

    @Test void invalidInputDoesNotPersist() throws Exception {
        long before = clients.count();
        for (String invalid : new String[] {
                "{}", "null",
                "{\"account\":\"bad\",\"password\":\"short\"}",
                "{\"account\":\"bad\",\"password\":\"test-password\",\"mail\":\"invalid\",\"phone\":\"123\",\"address\":\"Taipei\",\"mainCompany\":\"Example\"}" }) {
            assertEquals(400, register(invalid).statusCode());
        }
        assertEquals(before, clients.count());
    }

    @Test void hashKeyGeneratorProducesIndependentOpaqueIdentifiers() {
        var keys = new HashSet<String>();
        for (int i = 0; i < 500; i++) {
            String key = ClientHashKeyGenerator.generateHashKey();
            assertTrue(key.matches("[0-9a-f]{64}"));
            assertTrue(keys.add(key));
        }
    }
}
