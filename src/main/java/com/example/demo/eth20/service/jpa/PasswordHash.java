package com.example.demo.eth20.service.jpa;

import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class PasswordHash {
    private PasswordHash() {}
    static boolean matches(String password, String encoded) {
        if (password == null || password.isBlank() || password.length() > 1024 || encoded == null) return false;
        PBEKeySpec spec = null;
        try {
            String[] parts = encoded.split("\\$");
            if (parts.length != 4 || !parts[0].equals("pbkdf2-sha256") || !parts[1].equals("600000")) return false;
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            if (salt.length != 16 || expected.length != 32) return false;
            spec = new PBEKeySpec(password.toCharArray(), salt, 600000, 256);
            byte[] actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return java.security.MessageDigest.isEqual(actual, expected);
        } catch (IllegalArgumentException ex) { return false; }
        catch (java.security.GeneralSecurityException ex) { throw new IllegalStateException("Password verification unavailable", ex); }
        finally { if (spec != null) spec.clearPassword(); }
    }

    static String encode(String password) {
        if (password == null || password.isBlank() || password.length() > 1024)
            throw new IllegalArgumentException("password is required and must be at most 1024 characters");
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 600000, 256);
        try {
            byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return "pbkdf2-sha256$600000$" + Base64.getEncoder().encodeToString(salt) + "$" + Base64.getEncoder().encodeToString(hash);
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("Password hashing unavailable", ex);
        } finally { spec.clearPassword(); }
    }
}