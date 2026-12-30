package com.example.demo.rag;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Renders every row of retrieved people tables for an explicit, unfiltered directory request. */
final class RagPeopleDirectory {
    private static final Pattern EVERYONE = Pattern.compile(
            "(?:所有|全部|全體|每(?:一)?位|列出|列舉).{0,12}(?:開發人員|開發者|工程師|人員|成員)"
            + "|(?:開發人員|開發者|工程師|人員|成員).{0,6}(?:所有|全部|全體)");
    private static final Pattern DETAILS = Pattern.compile("資料|資訊|名單|列表|介紹");
    // Keep attribute-specific questions and requested field/row filters on the normal answer path.
    private static final Pattern FILTER = Pattern.compile(
            "專案|專長|技能|經歷|年資|證照|成果|合作|分工|電話|手機|住址|地址|信箱|mail|薪|密碼"
            + "|只有|僅|只要|除了|不包含|不要|排除|篩選|其中|哪些|是否|是不是", Pattern.CASE_INSENSITIVE);

    private static final class Table {
        final List<String> headers;
        final int personColumn;
        final LinkedHashSet<List<String>> rows = new LinkedHashSet<>();
        final LinkedHashSet<Integer> citations = new LinkedHashSet<>();
        Table(List<String> headers, int personColumn) { this.headers = headers; this.personColumn = personColumn; }
    }

    static String render(String question, List<RagSearch.Source> sources) {
        if (!EVERYONE.matcher(question).find() || !DETAILS.matcher(question).find() || FILTER.matcher(question).find()) return null;
        var tables = new LinkedHashMap<List<String>, Table>();
        for (int index = 0; index < sources.size(); index++) {
            String[] lines = sources.get(index).content().split("\\R");
            for (int i = 0; i + 1 < lines.length; i++) {
                if (!lines[i].strip().startsWith("|")) continue;
                var headers = cells(lines[i]);
                int personColumn = -1;
                for (int c = 0; c < headers.size(); c++) {
                    if (List.of("姓名", "名字", "name").contains(headers.get(c).toLowerCase(Locale.ROOT))) personColumn = c;
                }
                if (personColumn < 0 || !lines[i + 1].strip().startsWith("|")) continue;
                var separator = cells(lines[i + 1]);
                if (separator.size() != headers.size() || !separator.stream().allMatch(c -> c.matches(":?-{3,}:?"))) continue;
                var table = tables.get(headers);
                if (table == null) {
                    table = new Table(headers, personColumn);
                    tables.put(headers, table);
                }
                int row = i + 2;
                while (row < lines.length && lines[row].strip().startsWith("|")) {
                    var values = cells(lines[row++]);
                    // Do not silently omit a person when a retrieved table is malformed.
                    if (values.size() != headers.size() || values.get(personColumn).isBlank()
                            || values.get(personColumn).matches("[-: ]+")) return null;
                    table.rows.add(values);
                    table.citations.add(index + 1);
                }
                i = row - 1;
            }
        }
        var people = new LinkedHashSet<String>();
        for (var table : tables.values()) for (var row : table.rows) people.add(row.get(table.personColumn));
        if (people.isEmpty()) return null;
        var reply = new StringBuilder("目前檢索到的人員資料如下，共 ").append(people.size()).append(" 位。"
                + "名單不代表所有人共同參與同一專案。\n");
        var citations = new LinkedHashSet<Integer>();
        for (var table : tables.values()) {
            if (table.rows.isEmpty()) continue;
            reply.append("\n資料表");
            for (int id : table.citations) reply.append(" [").append(id).append("]");
            reply.append("\n\n| ").append(String.join(" | ", table.headers)).append(" |\n| ")
                    .append(String.join(" | ", table.headers.stream().map(h -> "---").toList())).append(" |\n");
            for (var row : table.rows) reply.append("| ").append(String.join(" | ", row)).append(" |\n");
            citations.addAll(table.citations);
        }
        reply.append("\n參考來源：");
        for (int id : citations) {
            var source = sources.get(id - 1);
            reply.append("\n[").append(id).append("] ").append(source.title()).append("（").append(source.sourceKey()).append("）");
            for (String url : source.sourceUrls()) reply.append("\n").append(url);
        }
        return reply.length() > 8000 ? null : reply.toString();
    }

    private static List<String> cells(String line) {
        String text = line.strip().substring(1);
        if (text.endsWith("|")) text = text.substring(0, text.length() - 1);
        return Arrays.stream(text.split("(?<!\\\\)\\|", -1)).map(String::strip).toList();
    }

    static List<String> focusedPeople(String question, List<RagSearch.Source> sources) {
        String rendered = render(question, sources);
        if (rendered == null) return List.of();
        var people = new LinkedHashSet<String>();
        var lines = rendered.split("\\R");
        for (int i = 0; i + 1 < lines.length; i++) {
            if (!lines[i].strip().startsWith("|")) continue;
            var headers = cells(lines[i]);
            int column = -1;
            for (int c = 0; c < headers.size(); c++)
                if (List.of("姓名", "名字", "name").contains(headers.get(c).toLowerCase(Locale.ROOT))) column = c;
            if (column < 0 || !lines[i + 1].strip().startsWith("|")) continue;
            int row = i + 2;
            while (row < lines.length && lines[row].strip().startsWith("|")) people.add(cells(lines[row++]).get(column));
            i = row - 1;
        }
        return List.copyOf(people);
    }
}
