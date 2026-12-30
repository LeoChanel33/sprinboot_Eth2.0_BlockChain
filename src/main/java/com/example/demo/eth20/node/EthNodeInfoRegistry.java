package com.example.demo.eth20.node;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Immutable topology loaded once at startup from the generated node_info/eth-nodes.json file. */
public class EthNodeInfoRegistry {
    public record NodeInfo(String id, String executionClient, String executionVersion,
            String executionRpcUrl, String executionDockerRpcUrl,
            String consensusClient, String consensusVersion,
            String beaconRestUrl, String beaconDockerRestUrl) {
    }

    private final long chainId;
    private final Map<String, NodeInfo> nodes;

    public EthNodeInfoRegistry(long chainId, List<NodeInfo> nodes) {
        if (chainId <= 0) throw new IllegalArgumentException("Ethereum chain ID must be positive");
        Map<String, NodeInfo> byId = new LinkedHashMap<>();
        for (NodeInfo node : nodes) {
            if (node.id() == null || node.id().isBlank()) throw new IllegalArgumentException("Node info requires an id");
            if (byId.putIfAbsent(node.id(), node) != null) {
                throw new IllegalArgumentException("Duplicate node info id: " + node.id());
            }
        }
        this.chainId = chainId;
        this.nodes = Collections.unmodifiableMap(byId);
    }

    /** Reads the generated file; a missing or malformed file fails startup. */
    public static EthNodeInfoRegistry load(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Ethereum node info file not found: " + file.toAbsolutePath());
        }
        JsonNode root = new ObjectMapper().readTree(file.toFile());
        List<NodeInfo> nodes = new ArrayList<>();
        for (JsonNode node : root.path("nodes")) {
            JsonNode execution = node.path("execution");
            JsonNode executionRpc = execution.path("jsonRpc");
            JsonNode consensus = node.path("consensus");
            JsonNode beaconRest = consensus.path("restApi");
            nodes.add(new NodeInfo(node.path("id").asText(),
                    execution.path("client").asText(), execution.path("version").asText(),
                    executionRpc.path("hostUrl").asText(), executionRpc.path("dockerUrl").asText(),
                    consensus.path("client").asText(), consensus.path("version").asText(),
                    beaconRest.path("hostUrl").asText(), beaconRest.path("dockerUrl").asText()));
        }
        return new EthNodeInfoRegistry(root.path("network").path("chainId").asLong(), nodes);
    }

    public long chainId() {
        return chainId;
    }

    public Optional<NodeInfo> find(String nodeId) {
        return Optional.ofNullable(nodeId == null ? null : nodes.get(nodeId));
    }

    public Collection<NodeInfo> nodes() {
        return nodes.values();
    }
}
