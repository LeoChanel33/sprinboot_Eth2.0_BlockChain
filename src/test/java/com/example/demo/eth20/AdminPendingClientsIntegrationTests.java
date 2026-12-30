package com.example.demo.eth20;

import com.example.demo.eth20.entity.EthClient;
import com.example.demo.eth20.repository.EthClientRepository;
import java.net.URI;
import java.net.http.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class AdminPendingClientsIntegrationTests {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.demo.auth.AuthTokenService adminTokens;
    @Autowired com.example.demo.eth20.repository.EthAdminRepository authAdmins;
    @Autowired com.example.demo.eth20.service.jpa.EthAdminService adminAccounts;
    com.example.demo.eth20.entity.EthAdmin authenticatedAdmin;
    @org.junit.jupiter.api.BeforeEach void authenticateTestAdmin() {
        authenticatedAdmin = AdminTestAccess.seed(adminAccounts, authAdmins, adminTokens);
    }
    @LocalServerPort int port;
    @Autowired EthClientRepository clients;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach void clearFixtures() { clients.deleteAll(); }

    EthClient fixture(String account, Boolean certification, LocalDate date) {
        var client = new EthClient();
        client.setAccount(account);
        client.setPassword("private-password-hash");
        client.setHashKey("private-internal-key");
        client.setCertification(certification);
        client.setCreateDate(date);
        client.setLevel(1);
        client.setMail(account + "@example.invalid");
        client.setPhone("0900000000");
        client.setAddress("Taipei");
        client.setMainCompany("Example / 12345678");
        return client;
    }

    HttpResponse<String> request(String query) throws Exception {
        return http.send(AdminTestAccess.authorize(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/eth/admin/api/clients/pending" + query)), authenticatedAdmin)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    JsonNode data(String query) throws Exception {
        var response = request(query);
        assertEquals(200, response.statusCode(), response.body());
        var envelope = json.readTree(response.body());
        assertEquals(14010, envelope.path("code").asInt());
        assertEquals("待審核帳號查詢成功", envelope.path("message").asText());
        assertTrue(envelope.path("data").isArray());
        assertFalse(response.body().contains("password"));
        assertFalse(response.body().contains("hashKey"));
        assertFalse(response.body().contains("private-internal-key"));
        return envelope.path("data");
    }

    @Test void selectsOnlyZeroAndOrdersAllRowsByDateThenIdWithNullDatesLast() throws Exception {
        var newer = clients.saveAndFlush(fixture("newer", false, LocalDate.of(2026, 12, 31)));
        var sameDayFirst = clients.saveAndFlush(fixture("same-first", false, LocalDate.of(2026, 1, 2)));
        var oldest = clients.saveAndFlush(fixture("oldest", false, LocalDate.of(2025, 12, 1)));
        var sameDaySecond = clients.saveAndFlush(fixture("same-second", false, LocalDate.of(2026, 1, 2)));
        clients.saveAndFlush(fixture("certified", true, LocalDate.of(2024, 1, 1)));
        clients.saveAndFlush(fixture("legacy-null", null, LocalDate.of(2024, 1, 1)));
        var noDate = clients.saveAndFlush(fixture("no-date", false, null));
        assertEquals(0, jdbc.queryForObject("SELECT certification FROM eth_client WHERE id = ?", Integer.class, oldest.getId()));
        var rows = data("");
        assertEquals(5, rows.size());
        var expected = List.of(oldest.getId(), sameDayFirst.getId(), sameDaySecond.getId(), newer.getId(), noDate.getId());
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(expected.get(i).intValue(), rows.get(i).path("id").asInt());
            assertTrue(rows.get(i).path("certification").isBoolean());
            assertFalse(rows.get(i).path("certification").asBoolean());
        }
        assertEquals("oldest@example.invalid", rows.get(0).path("mail").asText());
        assertEquals("Taipei", rows.get(0).path("address").asText());
        assertEquals("Example / 12345678", rows.get(0).path("mainCompany").asText());
        assertEquals(7, clients.count(), "Query must not modify records");
    }

    @Test void optionallyFiltersOneCalendarDateAndRejectsMalformedDates() throws Exception {
        clients.saveAllAndFlush(List.of(
                fixture("first-date", false, LocalDate.of(2026, 12, 30)),
                fixture("second-date", false, LocalDate.of(2026, 12, 31)),
                fixture("approved-date", true, LocalDate.of(2026, 12, 30)),
                fixture("null-date", null, LocalDate.of(2026, 12, 30))));
        var filtered = data("?date=2026-12-30");
        assertEquals(1, filtered.size());
        assertEquals("first-date", filtered.get(0).path("account").asText());
        assertEquals(0, data("?date=2030-01-01").size());
        for (String invalid : List.of("bad-date", "2026-02-30", "2026/12/30")) {
            var response = request("?date=" + invalid);
            assertEquals(400, response.statusCode(), response.body());
            assertEquals(10001, json.readTree(response.body()).path("code").asInt());
        }
    }

    @Test void emptyResultIsSuccessfulAndAllRowsAreReturnedWithoutImplicitPageLimit() throws Exception {
        assertEquals(0, data("").size());
        var fixtures = new ArrayList<EthClient>();
        for (int i = 0; i < 125; i++) fixtures.add(fixture("pending-" + i, false, LocalDate.of(2026, 1, 1).plusDays(i % 5)));
        clients.saveAllAndFlush(fixtures);
        var rows = data("");
        assertEquals(125, rows.size());
        for (int i = 1; i < rows.size(); i++) {
            int dateOrder = rows.get(i - 1).path("createDate").asText().compareTo(rows.get(i).path("createDate").asText());
            assertTrue(dateOrder <= 0);
            if (dateOrder == 0) assertTrue(rows.get(i - 1).path("id").asInt() < rows.get(i).path("id").asInt());
        }
    }
}
