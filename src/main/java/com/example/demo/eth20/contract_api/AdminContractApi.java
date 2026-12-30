package com.example.demo.eth20.contract_api;

import com.example.demo.eth20.node.EthereumNodeRegistry;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Encapsulates calls to the deployed Admin.sol contract. Read-only; no signing happens here. */
@Component
public class AdminContractApi {
    // keccak256("test()") first 4 bytes, taken from solc methodIdentifiers.
    static final String TEST_SELECTOR = "0xf8a8fd6d";
    private static final int WORD = 32;

    private final EthereumNodeRegistry nodes;
    private final String contractAddress;

    public AdminContractApi(EthereumNodeRegistry nodes,
                            @Value("${ethereum.contracts.admin-address:}") String contractAddress) {
        this.nodes = nodes;
        this.contractAddress = contractAddress == null ? "" : contractAddress.trim();
    }

    /** Calls Admin.test(); an omitted or blank node ID selects the configured default node. */
    public Map<String, Object> test(String nodeId) {
        if (contractAddress.isBlank()) {
            throw new IllegalStateException("ethereum.contracts.admin-address is not configured");
        }
        String selectedNode = nodeId == null || nodeId.isBlank() ? nodes.defaultNodeId() : nodeId;
        String result = nodes.client(selectedNode).callContract(contractAddress, TEST_SELECTOR);
        return Map.of("nodeId", selectedNode, "contract", contractAddress, "result", decodeString(result));
    }

    /** Decodes a single ABI-encoded dynamic string: offset word, length word, UTF-8 bytes. */
    static String decodeString(String hex) {
        if (hex == null || !hex.matches("0x(?:[0-9a-fA-F]{2})*")) {
            throw new IllegalStateException("Malformed ABI string return data");
        }
        byte[] data = HexFormat.of().parseHex(hex.substring(2));
        if (data.length == 0) {
            throw new IllegalStateException("No contract code at configured address or empty return data");
        }
        if (data.length < 2 * WORD || data.length % WORD != 0) {
            throw new IllegalStateException("Malformed ABI string return data");
        }
        int offset = readWord(data, 0);
        // A single dynamic return value has exactly one head word.
        if (offset != WORD) {
            throw new IllegalStateException("Malformed ABI string offset");
        }
        int length = readWord(data, offset);
        int start = offset + WORD;
        // Compare with remaining bytes to avoid overflowing offset + WORD + length.
        if (length > data.length - start) {
            throw new IllegalStateException("Malformed ABI string return data");
        }
        return new String(data, start, length, StandardCharsets.UTF_8);
    }

    private static int readWord(byte[] data, int position) {
        if (position < 0 || position > data.length - WORD) {
            throw new IllegalStateException("Malformed ABI return data");
        }
        BigInteger value = new BigInteger(1, Arrays.copyOfRange(data, position, position + WORD));
        if (value.bitLength() > 31) {
            throw new IllegalStateException("ABI word out of range");
        }
        return value.intValue();
    }
}
