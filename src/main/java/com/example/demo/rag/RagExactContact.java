package com.example.demo.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Copies a uniquely identified contact field from retrieved Markdown, without regenerating its characters. */
final class RagExactContact {
    record Value(String person, String field, String value, int sourceIndex) { }
    private record Field(String label, String query, List<String> headers) { }
    private static final List<Field> FIELDS = List.of(
            new Field("住址", "住址|地址", List.of("地址", "住址")),
            new Field("電話", "電話|手機", List.of("電話", "手機", "聯絡電話")),
            new Field("電子郵件", "email|mail|電子郵件|信箱", List.of("mail", "email", "電子郵件", "信箱")));

    static Value find(String question, List<RagSearch.Source> sources) {
        if (Pattern.compile("和|與|及|、|還有|\\band\\b", Pattern.CASE_INSENSITIVE).matcher(question).find()) return null;
        var fields = FIELDS.stream().filter(f -> Pattern.compile(f.query(), Pattern.CASE_INSENSITIVE).matcher(question).find()).toList();
        if (fields.size() != 1) return null;
        var field = fields.get(0);
        var values = new ArrayList<Value>();
        for (int index = 0; index < sources.size(); index++) {
            int personColumn = -1, fieldColumn = -1;
            for (String line : sources.get(index).content().split("\\R")) {
                if (!line.strip().startsWith("|")) { personColumn = -1; fieldColumn = -1; continue; }
                var cells = cells(line);
                if (cells.stream().anyMatch(s -> s.equals("姓名") || s.equals("名字"))) {
                    personColumn = cells.indexOf("姓名");
                    if (personColumn < 0) personColumn = cells.indexOf("名字");
                    fieldColumn = -1;
                    for (int c = 0; c < cells.size(); c++) if (field.headers().contains(cells.get(c).toLowerCase(Locale.ROOT))) fieldColumn = c;
                    continue;
                }
                if (personColumn < 0 || fieldColumn < 0 || cells.size() <= Math.max(personColumn, fieldColumn)) continue;
                String person = cells.get(personColumn), value = cells.get(fieldColumn);
                if (person.isBlank() || value.isBlank() || person.matches("[-: ]+") || value.matches("[-: ]+")) continue;
                if (!Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(person) + "(?![A-Za-z0-9])").matcher(question).find()) continue;
                values.add(new Value(person, field.label(), value, index));
            }
        }
        if (values.isEmpty()) return null;
        var first = values.get(0);
        return values.stream().allMatch(v -> v.person().equals(first.person()) && v.value().equals(first.value())) ? first : null;
    }

    private static List<String> cells(String row) {
        String text = row.strip();
        if (text.startsWith("|")) text = text.substring(1);
        if (text.endsWith("|")) text = text.substring(0, text.length() - 1);
        return java.util.Arrays.stream(text.split("\\|", -1)).map(String::strip).toList();
    }
}
