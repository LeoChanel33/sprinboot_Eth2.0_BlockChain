package com.example.demo.eth20.contract_api;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AdminContractApiTests {
    private static String word(int value) {
        return String.format("%064x", value);
    }

    @Test
    void decodesEmptyAndMultiWordUtf8Strings() {
        for (String value : List.of("", "test", "合約呼叫測試".repeat(8))) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            String encoded = "0x" + word(32) + word(bytes.length) + HexFormat.of().formatHex(bytes)
                    + "00".repeat((32 - bytes.length % 32) % 32);
            assertEquals(value, AdminContractApi.decodeString(encoded));
        }
    }

    @Test
    void rejectsMalformedHexEmptyResultsAndTruncatedWords() {
        assertThrows(IllegalStateException.class, () -> AdminContractApi.decodeString(null));
        for (String encoded : List.of("", "0x", "1234", "0xgg", "0x0", "0x00", "0x" + word(32),
                "0x" + word(32) + word(4) + "74657374")) {
            assertThrows(IllegalStateException.class, () -> AdminContractApi.decodeString(encoded), encoded);
        }
    }

    @Test
    void rejectsInvalidOffsetsAndLengthsWithoutIntegerOverflow() {
        for (String encoded : List.of(
                "0x" + word(0) + word(0),
                "0x" + word(33) + word(0) + word(0),
                "0x" + word(Integer.MAX_VALUE) + word(0),
                "0x" + "f".repeat(64) + word(0),
                "0x" + word(32) + word(Integer.MAX_VALUE),
                "0x" + word(32) + "f".repeat(64),
                "0x" + word(32) + word(33) + word(0))) {
            assertThrows(IllegalStateException.class, () -> AdminContractApi.decodeString(encoded), encoded);
        }
    }
}
