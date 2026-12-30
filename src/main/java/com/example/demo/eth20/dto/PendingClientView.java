package com.example.demo.eth20.dto;

import com.example.demo.eth20.entity.EthClient;
import java.time.LocalDate;

/** Account review data; password hashes and internal hash_key are not returned in bulk. */
public record PendingClientView(Integer id, String account, Integer level, LocalDate createDate,
        Boolean certification, String mail, String phone, String address,
        String mainCompany, String walletAccount) {
    public static PendingClientView from(EthClient client) {
        return new PendingClientView(client.getId(), client.getAccount(), client.getLevel(),
                client.getCreateDate(), client.getCertification(), client.getMail(), client.getPhone(),
                client.getAddress(), client.getMainCompany(), client.getWalletAccount());
    }
}
