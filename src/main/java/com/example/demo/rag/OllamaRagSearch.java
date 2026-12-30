package com.example.demo.rag;

import com.example.demo.agent.AgentExecution;
import com.example.demo.agent.AgentHarnessProperties;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@ConditionalOnProperty(name = "agent.harness.enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(RagProperties.class)
public final class OllamaRagSearch implements RagSearch {
    public static final String PREPROCESSING = "nfc-lf-raw-no-prefix-v1";
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final RagProperties settings;
    private final RestClient http;
    private final int maxResponseBytes;

    public OllamaRagSearch(JdbcTemplate db, ObjectMapper json, RagProperties settings,
            AgentHarnessProperties limits, @Value("${chat.ollama-url:http://localhost:11434}") String url) {
        this.db = db; this.json = json; this.settings = settings; this.maxResponseBytes = limits.maxResponseBytes();
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(limits.modelTimeout());
        this.http = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    @Override
    public List<Source> search(String question, AgentExecution execution) {
        execution.checkActive();
        // First choose the configured scope and embedding space; never let request context broaden them.
        var rows = db.queryForList("""
                SELECT d.id AS document_id,c.id AS chunk_id,d.source_key,d.title,d.version,
                       c.content,d.source_uri,d.metadata,e.embedding
                FROM rag_knowledge_base k JOIN rag_document d ON d.knowledge_base_id=k.id
                JOIN rag_chunk c ON c.document_id=d.id JOIN rag_embedding e ON e.chunk_id=c.id
                WHERE k.code=? AND k.enabled=1 AND d.status='READY' AND e.provider='ollama'
                  AND e.model_digest=? AND e.preprocessing_version=? AND e.dimensions=?
                ORDER BY c.id LIMIT ?
                """, settings.knowledgeBase(), settings.modelDigest(), PREPROCESSING,
                settings.dimensions(), settings.maxCandidates() + 1);
        execution.checkActive();
        if (rows.size() > settings.maxCandidates())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "知識庫超過目前搜尋容量，請先建立向量索引。");
        if (rows.isEmpty()) return List.of();
        checkDigest(execution);
        var response = read(http.post().uri("/api/embed").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("model", settings.model(), "input", normalize(question), "truncate", false)), execution);
        var embeddings = response.path("embeddings");
        if (!embeddings.isArray() || embeddings.size() != 1) throw invalidVector();
        var query = vector(embeddings.get(0));
        checkDigest(execution);
        var matches = new ArrayList<Source>();
        for (var row : rows) {
            execution.checkActive();
            double score = cosine(query, vector(json.readTree(row.get("embedding").toString())));
            if (score < settings.minScore()) continue;
            var urls = new ArrayList<String>();
            if (row.get("metadata") != null) {
                var metadata = json.readTree(row.get("metadata").toString());
                var sources = metadata.path("source_urls");
                if (sources.isArray()) sources.forEach(url -> { if (url.isTextual()) urls.add(url.asText()); });
            }
            matches.add(new Source(row.get("document_id").toString(), row.get("chunk_id").toString(),
                    row.get("source_key").toString(), row.get("title").toString(), ((Number) row.get("version")).intValue(),
                    row.get("content").toString(), (String) row.get("source_uri"), List.copyOf(urls), score));
        }
        return matches.stream().sorted(Comparator.comparingDouble(Source::score).reversed()
                .thenComparing(Source::chunkId)).limit(settings.topK()).toList();
    }

    private void checkDigest(AgentExecution execution) {
        var tags = read(http.get().uri("/api/tags"), execution).path("models");
        if (tags.isArray()) for (var tag : tags) {
            if (settings.model().equals(tag.path("name").asText())
                    && settings.modelDigest().equals(tag.path("digest").asText())) return;
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "RAG 向量模型版本不一致或尚未安裝，請確認模型與匯入設定。");
    }

    private JsonNode read(RestClient.RequestHeadersSpec<?> request, AgentExecution execution) {
        return request.exchange((sent, response) -> {
            execution.checkActive();
            if (!response.getStatusCode().is2xxSuccessful())
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "RAG 向量服務暫時無法使用，請稍後再試。");
            try (var body = response.getBody()) {
                var bytes = body.readNBytes(maxResponseBytes + 1);
                execution.checkActive();
                if (bytes.length > maxResponseBytes) throw invalidVector();
                var value = json.readTree(bytes);
                if (value == null || !value.isObject() || value.has("error")) throw invalidVector();
                return value;
            }
        });
    }

    static String normalize(String text) {
        // Same NFC/LF/no-prefix policy used by scripts/rag.mjs; JS trim includes BOM and NBSP.
        return Normalizer.normalize(text.replaceFirst("^\\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n'), Normalizer.Form.NFC)
                .replaceAll("^[\\s\\p{Z}\\uFEFF]+|[\\s\\p{Z}\\uFEFF]+$", "");
    }

    private double[] vector(JsonNode values) {
        if (!values.isArray() || values.size() != settings.dimensions()) throw invalidVector();
        double[] vector = new double[values.size()];
        double norm = 0;
        for (int i = 0; i < vector.length; i++) {
            if (!values.get(i).isNumber() || !Double.isFinite(vector[i] = values.get(i).asDouble())) throw invalidVector();
            norm += vector[i] * vector[i];
        }
        if (!Double.isFinite(norm) || norm <= 0) throw invalidVector();
        return vector;
    }

    static double cosine(double[] a, double[] b) {
        double dot = 0, aa = 0, bb = 0;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i]; }
        return Math.max(-1, Math.min(1, dot / Math.sqrt(aa) / Math.sqrt(bb)));
    }

    private static ResponseStatusException invalidVector() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "RAG 向量資料格式錯誤，請確認模型與索引。");
    }
}
