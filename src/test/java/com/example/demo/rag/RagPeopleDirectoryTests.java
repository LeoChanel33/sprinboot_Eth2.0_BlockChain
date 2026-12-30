package com.example.demo.rag;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RagPeopleDirectoryTests {
    private RagSearch.Source source(String key, String text) {
        return new RagSearch.Source("1", key, key, "開發人員資料", 1, text, "file:///private/source.md", List.of(), 0.8);
    }
    private final String table = "| 姓名 | 電話 | Mail | 職位 | 地址 |\n| --- | --- | --- | --- | --- |\n"
            + "| Alex | 00123 | alex@example.test | 工程師 | 原文甲路333號 |\n"
            + "| Sam | 00456 | sam@example.test | 工程師 | 原文乙路333 |";

    @Test void copiesEveryPersonAndEveryColumnWithoutModelGenerationOrPrivatePaths() {
        var onlyOne = source("ownership", "這個作品由 Alex 獨立開發，沒有其他協作開發者。");
        var sources = List.of(onlyOne, source("directory", table));
        var composer = new RagAnswerComposer((messages, schema, execution) -> {
            fail("A people table must not be summarized into a single developer"); return null;
        }, new tools.jackson.databind.ObjectMapper());
        var answer = composer.compose("我想知道所有開發人員資料", "Alex 的資料", sources,
                new com.example.demo.agent.AgentExecution(java.time.Duration.ofSeconds(5), () -> false));
        assertTrue(answer.answerable());
        assertTrue(answer.reply().contains("共 2 位"));
        assertTrue(answer.reply().contains(table));
        assertTrue(answer.reply().contains("[2] 開發人員資料（directory）"));
        assertFalse(answer.reply().contains("file:///private"));
        assertFalse(answer.reply().contains("[1]"));
    }

    @Test void supportsReorderedColumnsExtraFieldsAndOverlappingChunksWithoutDuplicateRows() {
        String first = "| 專案 | 姓名 |\n| :--- | ---: |\n| CAD | Alex |\n| 採購 | Sam |";
        String next = "| 專案 | 姓名 |\n| :--- | ---: |\n| 採購 | Sam |\n| 維運 | Jordan |";
        String reply = RagPeopleDirectory.render("請列出全部人員資訊", List.of(source("a", first), source("b", next)));
        assertNotNull(reply);
        assertTrue(reply.contains("共 3 位"));
        assertEquals(1, reply.split("\\| 採購 \\| Sam \\|", -1).length - 1);
        assertTrue(reply.contains("| 維運 | Jordan |"));
        assertTrue(reply.contains("[1]")); assertTrue(reply.contains("[2]"));
    }

    @Test void doesNotTurnSpecificOrFilteredQuestionsIntoAnUnfilteredDirectory() {
        for (String question : List.of("Alex 的資料", "所有開發人員的專長是什麼？", "所有人員資料只要姓名",
                "所有人員資料不要地址", "所有開發人員是否共同開發此作品？", "所有專案的資料")) {
            assertNull(RagPeopleDirectory.render(question, List.of(source("directory", table))), question);
        }
    }

    @Test void requiresAnActualValidPeopleTableAndDoesNotClaimMissingRows() {
        for (String invalid : List.of("Alex 和 Sam 都是工程師。", table.replace("| Sam | 00456", "| Sam | 缺少欄位 | 00456"),
                table.replace("| 姓名 |", "| 專案 |"), "| 姓名 |\n| --- |")) {
            assertNull(RagPeopleDirectory.render("所有開發人員資料", List.of(source("invalid", invalid))));
        }
    }
}
