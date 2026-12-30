package com.example.demo.rag;

import com.example.demo.agent.AgentExecution;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RagFocusTrackerTests {
    final ObjectMapper json = new ObjectMapper();
    private AgentExecution execution() { return new AgentExecution(Duration.ofSeconds(5), () -> false); }
    private RagFocusTracker tracker(String action, List<String> people) {
        return new RagFocusTracker((messages, schema, execution) -> json.valueToTree(Map.of("action", action, "people", people)), json);
    }
    @Test void keepsPersonAcrossAttributesAndTechnicalTopicsAndReplacesAnExplicitNewPerson() throws Exception {
        var first = tracker("replace", List.of("Alex")).next("介紹 Alex", "Alex 是誰？", "Alex 是工程師。", RagConversationFocus.empty(), execution());
        var technical = tracker("keep", List.of()).next("Gas 是什麼？", "Gas 是什麼？", "Gas 是交易計費單位。", first, execution());
        assertEquals(List.of("Alex"), technical.people());
        assertEquals("Gas 是什麼？", technical.question());
        var changed = tracker("replace", List.of("Sam")).next("Sam 的電話？", "Sam 的電話？", "Sam 的電話是 00123。", technical, execution());
        assertEquals(List.of("Sam"), changed.people());
        assertFalse(json.writeValueAsString(changed).contains("00123"), "Focus stores subjects and questions, not answer facts");
    }
    @Test void recordsGroupsAsAmbiguousAndRejectsNamesThatWereNeverMentioned() throws Exception {
        var group = tracker("replace", List.of("Alex", "Sam")).next("介紹 Alex 和 Sam", "介紹 Alex 和 Sam", "兩位都是工程師。", RagConversationFocus.empty(), execution());
        assertEquals(List.of("Alex", "Sam"), group.people());
        assertThrows(IllegalArgumentException.class, () -> tracker("replace", List.of("Bob"))
                .next("介紹 Alex", "介紹 Alex", "Alex 是工程師。", group, execution()));
        assertEquals(List.of("Alex"), tracker("keep", List.of("Alex"))
                .next("Alex", "Alex", "Alex", group, execution()).people());
        assertThrows(IllegalArgumentException.class, () -> tracker("keep", List.of("Bob"))
                .next("Alex", "Alex", "Alex", group, execution()));
    }
    @Test void stableAttributeFollowUpsDoNotNeedAnotherModelDecisionAndKeepMayRepeatExistingPeople() throws Exception {
        var previous = new RagConversationFocus(List.of("Alex"), "Alex 的專案？");
        var noModel = new RagFocusTracker((messages, schema, execution) -> { fail("A bound attribute follow-up must retain its person"); return null; }, json);
        assertEquals(List.of("Alex"), noModel.next("他的電話", "Alex 的電話？", "Alex 的電話是 00123。", previous, execution()).people());
        assertEquals(List.of("Alex"), noModel.next("Alex 的專案有哪些？", "Alex 的專案有哪些？",
                "Alex 的專案包括專案一、專案二。", previous, execution()).people());
        assertEquals(List.of("Sam"), noModel.next("那 Sam 呢", "Sam 的專案有哪些？", "目前資料不足。", previous, execution()).people());
        assertEquals(List.of("王小明"), noModel.next("那王小明呢", "王小明的專案有哪些？", "王小明有專案。", previous, execution()).people());
        assertEquals(List.of("Alex"), tracker("keep", List.of("Alex")).next("Gas 是什麼？", "Gas 是什麼？",
                "Gas 是交易計費單位。", previous, execution()).people());
    }
    @Test void structuredDirectoryRowsSetTheGroupWithoutModelReinterpretation() throws Exception {
        var noModel = new RagFocusTracker((messages, schema, execution) -> { fail("Directory names already have structured evidence"); return null; }, json);
        var directory = new RagSearch.Source("1", "1", "directory", "開發人員資料", 1,
                "| 姓名 | 電話 |\n| --- | --- |\n| Alex | 00123 |\n| Sam | 00456 |", null, List.of(), 1);
        var focus = noModel.next("我想知道所有開發人員資料", "所有開發人員資料", "完整人員表格",
                new RagConversationFocus(List.of("Sam"), "Sam 的電話？"), List.of(directory), execution());
        assertEquals(List.of("Alex", "Sam"), focus.people());
    }
    @Test void preservesTheExplicitNameWhenTheAnswerProvidesAnAliasPair() throws Exception {
        var focus = tracker("replace", List.of("王小明")).next("介紹 Alex 工程師", "介紹 Alex 工程師",
                "王小明（Alex）是一位工程師。", RagConversationFocus.empty(), execution());
        assertEquals(List.of("Alex"), focus.people());
        var unchanged = tracker("replace", List.of("王小明（Alex）")).next("他的專長", "Alex 的專長",
                "王小明（Alex）的專長是全端開發。", focus, execution());
        assertEquals(List.of("Alex"), unchanged.people());
        var sentence = tracker("replace", List.of("王小明")).next("介紹 Alex 工程師", "介紹 Alex 工程師",
                "Alex 工程師是王小明，目前負責全端開發。", RagConversationFocus.empty(), execution());
        assertEquals(List.of("Alex"), sentence.people());
        var evidence = new RagSearch.Source("1", "1", "profile", "工程師王小明（Alex）：介紹", 1, "介紹", null, List.of(), 1);
        var sourced = tracker("replace", List.of("王小明")).next("介紹 Alex 工程師", "介紹 Alex 工程師",
                "王小明是一位工程師。", RagConversationFocus.empty(), List.of(evidence), execution());
        assertEquals(List.of("Alex"), sourced.people());
        var titled = tracker("replace", List.of("Alex 工程師")).next("介紹 Alex 工程師", "介紹 Alex 工程師",
                "Alex 的專長是全端開發。", RagConversationFocus.empty(), execution());
        assertEquals(List.of("Alex"), titled.people());
        var aliases = tracker("replace", List.of("王小明", "Alex 工程師")).next("介紹 Alex 工程師", "介紹 Alex 工程師",
                "王小明（Alex）是一位工程師。", RagConversationFocus.empty(), execution());
        assertEquals(List.of("Alex"), aliases.people(), "Two proven aliases describe one focused person");
        assertThrows(IllegalArgumentException.class, () -> tracker("replace", List.of("Alex", "Alex"))
                .next("介紹 Alex", "介紹 Alex", "Alex 是工程師。", RagConversationFocus.empty(), execution()));
        var differentPeople = tracker("replace", List.of("王小明")).next("Alex 的主管是誰？", "Alex 的主管是誰？",
                "Alex 是王小明的主管。", RagConversationFocus.empty(), execution());
        assertEquals(List.of("王小明"), differentPeople.people());
    }
}
