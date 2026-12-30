package com.example.demo.common;

import java.security.SecureRandom;
import java.util.HexFormat;

/** Generates an opaque client identifier independently of account, password and wallet keys. */
public final class ClientHashKeyGenerator {
    private static final SecureRandom RANDOM = new SecureRandom();

    private ClientHashKeyGenerator() { }

    public static String generateHashKey() {
        byte[] value = new byte[32];
        RANDOM.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }
}
