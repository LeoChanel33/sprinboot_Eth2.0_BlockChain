package com.example.demo.agent;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/agent", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Agent Harness", description = "API 分流及其他業務 RAG 檢索與 AI 整理回答；不執行業務 API")
@ConditionalOnProperty(name = "agent.harness.enabled", havingValue = "true", matchIfMissing = true)
public class AgentHarnessController {
    private final AgentHarness harness;
    private final AgentApiCatalog catalog;

    public AgentHarnessController(AgentHarness harness, AgentApiCatalog catalog) {
        this.harness = harness; this.catalog = catalog;
    }

    @GetMapping("/operations")
    @Operation(summary = "列出可供 LLM 判別的 API 功能目錄")
    public List<AgentApiCatalog.Operation> operations(@RequestParam(required = false) String role) {
        return catalog.operations(role == null ? null : AgentRole.parse(role));
    }

    public record RouteRequest(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {"Client", "Admin"}, example = "Client",
                    description = "功能目錄範圍，不作為身分授權依據") String role,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "我想知道現在的 Gas 費用") String message,
            @Schema(description = "已知的 API 參數，可省略", example = "{}") Map<String, Object> context,
            @Schema(description = "省略沿用 API 分流；其他業務檢索 RAG 知識庫後由 AI 依問題整理並引用來源", allowableValues = {"API", "其他業務"}) String businessType) { }

    @PostMapping(value = "/route", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "判別建議 API，或以 businessType=其他業務取得 RAG 整理回答（不執行業務 API）")
    public AgentHarness.Response route(@RequestBody RouteRequest request) {
        return harness.route(new AgentHarness.Request(request.role(), request.message(), request.context(), request.businessType()));
    }

    @PostMapping(value = "/dispatch", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "判別需求 API 或取得 RAG 整理回答，省略 role 預設 Client（不執行業務 API）")
    public AgentHarness.Response dispatch(@RequestBody AgentHarness.Request request) {
        return harness.dispatch(request);
    }
}
