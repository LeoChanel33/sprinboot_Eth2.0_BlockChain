package com.example.demo.eth20.dto;

import com.example.demo.eth20.entity.EthClient;

/** Do not expose password, password hash, hash_key or wallet details to the registration form. */
public record ClientRegistrationResult(Integer id, String account, Boolean certification) {
    public static ClientRegistrationResult from(EthClient client) {
        return new ClientRegistrationResult(client.getId(), client.getAccount(), client.getCertification());
    }
}
