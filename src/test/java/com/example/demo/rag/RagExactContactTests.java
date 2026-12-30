package com.example.demo.rag;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RagExactContactTests {
    private RagSearch.Source source(String body) { return new RagSearch.Source("1", "1", "contacts", "聯絡資料", 1, body, null, List.of(), 0.8); }
    private final String table = "# 名單\n\n| 姓名 | 地址 | 電話 | Mail |\n| --- | --- | --- | --- |\n| Leo | 汐字原文甲路333號 | 00123 | a@example.test |\n| Tim | 示範乙路2 | 00456 | b@example.test |";

    @Test
    void copiesRequestedPersonAndFieldExactly() {
        var value = RagExactContact.find("Leo 工程師的住址是什麼？", List.of(source(table)));
        assertNotNull(value); assertEquals("汐字原文甲路333號", value.value());
        assertEquals("00456", RagExactContact.find("Tim 的電話？", List.of(source(table))).value());
        assertEquals("b@example.test", RagExactContact.find("Tim 的信箱？", List.of(source(table))).value());
    }

    @Test
    void doesNotInferPeopleOrChooseAmongConflictingValues() {
        assertNull(RagExactContact.find("他的地址？", List.of(source(table))));
        assertNull(RagExactContact.find("Tom 的地址？", List.of(source(table))));
        assertNull(RagExactContact.find("Leo 和 Tim 的地址？", List.of(source(table))));
        assertNull(RagExactContact.find("Leo 的地址與電話？", List.of(source(table))));
        assertNull(RagExactContact.find("Leo 的地址？", List.of(source(table), source(table.replace("汐字原文甲路333號", "另一地址")))));
    }
}
