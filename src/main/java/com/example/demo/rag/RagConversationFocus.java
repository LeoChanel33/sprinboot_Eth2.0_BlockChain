package com.example.demo.rag;

import java.util.List;

/** Server-owned conversation references, never user identity, permissions or answer evidence. */
public record RagConversationFocus(List<String> people, String question) {
    public RagConversationFocus {
        people = people == null ? List.of() : List.copyOf(people);
        question = question == null ? "" : question;
        if (people.size() > 4 || people.stream().anyMatch(p -> p == null || p.isBlank() || p.length() > 80)
                || people.stream().distinct().count() != people.size() || question.length() > 4000)
            throw new IllegalArgumentException("對話焦點格式錯誤。");
    }
    public static RagConversationFocus empty() { return new RagConversationFocus(List.of(), ""); }
}
