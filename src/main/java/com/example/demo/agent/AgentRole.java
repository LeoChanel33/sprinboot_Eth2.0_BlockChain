package com.example.demo.agent;

/** Routing audience only. A frontend-supplied role never grants authorization. */
public enum AgentRole {
    CLIENT("Client"), ADMIN("Admin");

    private final String label;
    AgentRole(String label) { this.label = label; }
    public String label() { return label; }

    public static AgentRole parse(String value) {
        if (value != null) {
            for (var role : values()) {
                if (role.label.equalsIgnoreCase(value.trim())) return role;
            }
        }
        throw new IllegalArgumentException("role 必須為 Client 或 Admin。");
    }
}
