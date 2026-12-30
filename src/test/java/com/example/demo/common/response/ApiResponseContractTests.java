package com.example.demo.common.response;

import com.example.demo.exception.GlobalExceptionHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** 真實 HTTP 契約測試，涵蓋 converter、MVC 例外、空資料與 Bean 注入。 */
@SpringBootTest(classes = ApiResponseContractTests.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.config.location=optional:classpath:/response-code-test-empty.properties")
class ApiResponseContractTests {
    @Configuration(proxyBeanMethods = false)
    @TestComponent
    @EnableAutoConfiguration(excludeName = "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
    @Import({ResponseCodes.class, ResponseCodeController.class, ApiResponseAdvice.class,
            GlobalExceptionHandler.class, FixtureController.class, FixtureService.class})
    static class TestApplication { }

    @Autowired ApplicationContext context;
    @Autowired ObjectMapper json;
    @Autowired ResponseCodes responseCodes;
    @LocalServerPort int port;
    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> request(String method, String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode envelope(HttpResponse<String> response, int status, ResponseCode code) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("application/json"));
        var body = json.readTree(response.body());
        assertEquals(3, body.size(), response.body());
        assertEquals(code.getCode(), body.path("code").asInt());
        assertTrue(body.path("message").isString());
        assertTrue(body.has("data"));
        return body;
    }

    @Test void startupRegistersOneBeanForControllerAndServiceAndUniqueCatalog() throws Exception {
        assertSame(responseCodes, context.getBean("responseCodes"));
        assertSame(responseCodes, context.getBean(FixtureService.class).codes);
        assertSame(responseCodes, context.getBean(FixtureController.class).service.codes);
        assertEquals(ResponseCode.values().length, Arrays.stream(ResponseCode.values()).map(ResponseCode::getCode).distinct().count());
        var body = envelope(request("GET", "/api/response-codes", null), 200, ResponseCode.SUCCESS);
        assertEquals(ResponseCode.values().length, body.path("data").size());
        assertThrows(IllegalArgumentException.class, () -> responseCodes.success(ResponseCode.INTERNAL_ERROR, null));
        assertThrows(IllegalArgumentException.class, () -> responseCodes.exception(ResponseCode.SUCCESS));
    }

    @Test void wrapsStringsBooleansListsAndNullWithoutDoubleWrapping() throws Exception {
        assertEquals("hello", envelope(request("GET", "/contract/string", null), 200, ResponseCode.SUCCESS).path("data").asText());
        assertFalse(envelope(request("GET", "/contract/boolean", null), 200, ResponseCode.SUCCESS).path("data").asBoolean(true));
        assertEquals(2, envelope(request("GET", "/contract/list", null), 200, ResponseCode.SUCCESS).path("data").size());
        assertTrue(envelope(request("DELETE", "/contract/delete", null), 200, ResponseCode.SUCCESS).path("data").isNull());
        assertEquals(1, envelope(request("GET", "/contract/prewrapped", null), 200, ResponseCode.SUCCESS).path("data").path("id").asInt());
    }

    @Test void preservesCreatedStatusAndScenarioCode() throws Exception {
        assertEquals(7, envelope(request("POST", "/contract/create", "{}"), 201, ResponseCode.USER_REGISTERED)
                .path("data").path("id").asInt());
        envelope(request("GET", "/contract/degraded", null), 200, ResponseCode.NODE_QUERY_DEGRADED);
    }

    @Test void businessExceptionsAndUnexpectedFailuresUseStableCodes() throws Exception {
        assertTrue(envelope(request("GET", "/contract/missing", null), 404, ResponseCode.USER_NOT_FOUND).path("data").isNull());
        envelope(request("GET", "/contract/forbidden", null), 403, ResponseCode.ACCESS_DENIED);
        var failure = envelope(request("GET", "/contract/failure", null), 500, ResponseCode.INTERNAL_ERROR);
        assertFalse(failure.toString().contains("private internal details"));
    }

    @Test void mvcRequestFailuresKeepHttpStatusAndEnvelope() throws Exception {
        envelope(request("GET", "/contract/number?value=abc", null), 400, ResponseCode.INVALID_ARGUMENT);
        envelope(request("GET", "/contract/number", null), 400, ResponseCode.INVALID_ARGUMENT);
        envelope(request("POST", "/contract/create", "{"), 400, ResponseCode.INVALID_JSON);
        envelope(request("POST", "/contract/string", "{}"), 405, ResponseCode.METHOD_NOT_ALLOWED);
        envelope(request("GET", "/does-not-exist", null), 404, ResponseCode.RESOURCE_NOT_FOUND);
    }

    @Service
    static class FixtureService {
        final ResponseCodes codes;
        FixtureService(ResponseCodes codes) { this.codes = codes; }
    }

    @RestController
    @RequestMapping("/contract")
    static class FixtureController {
        private final FixtureService service;
        FixtureController(FixtureService service) { this.service = service; }
        @GetMapping("/string") public String text() { return "hello"; }
        @GetMapping("/boolean") public boolean bool() { return false; }
        @GetMapping("/list") public List<Integer> list() { return List.of(1, 2); }
        @DeleteMapping("/delete") public Object delete() { return null; }
        @GetMapping("/prewrapped") public ApiResponse<?> prewrapped() { return service.codes.success(Map.of("id", 1)); }
        @PostMapping("/create") @ResponseStatus(HttpStatus.CREATED) @ResponseScenario(ResponseCode.USER_REGISTERED)
        public Map<String, Integer> create(@RequestBody Map<String, Object> request) { return Map.of("id", 7); }
        @GetMapping("/missing") public Object missing() { throw service.codes.exception(ResponseCode.USER_NOT_FOUND); }
        @GetMapping("/forbidden") public Object forbidden() { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
        @GetMapping("/failure") public Object failure() { throw new RuntimeException("private internal details"); }
        @GetMapping("/number") public int number(@RequestParam int value) { return value; }
        @GetMapping("/degraded") public Map<String, Object> degraded() { return Map.of("nodes", List.of(Map.of("status", "UNAVAILABLE"))); }
    }
}
