package com.example.demo.eth20.dto;

/** Public registration input; server-owned fields are intentionally absent. */
public record ClientRegistrationRequest(String account, String password, String mail,
        String phone, String address, String mainCompany) { }
