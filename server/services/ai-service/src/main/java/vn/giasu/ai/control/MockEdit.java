package vn.giasu.ai.control;

import static vn.giasu.ai.control.MockQuestions.MARK;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Edits, wishes and remarks of the mock provider: enough to show every kind of change without a provider. */
final class MockEdit {
    /** By a word in the sentence; the first match wins, and anything else asks for an adjustment. */
    private static final List<Map.Entry<String, String>> WISHES = List.of(Map.entry("nhiễu|phương án sai", "DISTRACTORS"), Map.entry("lời giải|giải thích", "EXPLANATION"),
            Map.entry("kiểm tra|rà soát|soát lỗi|nhận xét", "REVIEW"), Map.entry("(tạo|soạn) lại|thay|câu khác", "REPLACE"),
            Map.entry("thêm|soạn|tạo", "GENERATE"), Map.entry("chủ đề|phân loại", "METADATA"));
    private static final Pattern NUMBERS = Pattern.compile("câu\\s+(\\d{1,2}(?:\\s*(?:,|và)\\s*(?:câu\\s+)?\\d{1,2})*)");

    private MockEdit() {}

    /** oneShort: the last question is left out, to show how a partial result looks. */
    static String changes(JsonNode data, String message, boolean oneShort) {
        Random r = new Random();
        String wish = message.toLowerCase(Locale.ROOT);
        Set<String> used = new HashSet<>();
        data.path("avoid").forEach(a -> used.add(a.stringValue().replace(MARK, "")));
        List<Map<String, Object>> changes = new ArrayList<>();
        for (JsonNode q : data.path("questions")) {
            int difficulty = q.path("difficulty").asInt(1);
            String topic = q.path("topic").asString(data.path("topics").path(0).path("code").asString(""));
            Map<String, Object> change = new HashMap<>(switch (data.path("action").stringValue()) {
                case "DISTRACTORS" -> Map.of("distractors", r.ints(1000, 9999).distinct().limit(3).mapToObj(n -> MARK + "Phương án nhiễu " + n).toList());
                case "EXPLANATION" -> Map.of("explanation", MARK + "Cách giải " + (1000 + r.nextInt(9000)) + ": "
                        + q.path("explanation").asString("").replaceFirst("^\\[Mock] Cách giải \\d+: ", ""));
                case "METADATA" -> Map.of("topic", topic, "difficulty", difficulty % 3 + 1);
                case "ADJUST" -> MockQuestions.question(r, data, topic, Math.clamp(difficulty + (wish.contains("dễ") ? -1 : wish.contains("khó") ? 1 : 0), 1, 3), used);
                default -> MockQuestions.question(r, data, topic, difficulty, used);
            });
            change.put("ref", q.path("ref").stringValue());
            changes.add(change);
        }
        if (oneShort) changes.removeLast();
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "changes", changes));
    }

    static String intent(JsonNode data, String message) {
        String wish = message.toLowerCase(Locale.ROOT);
        String action = WISHES.stream().filter(w -> Pattern.compile(w.getKey()).matcher(wish).find()).map(Map.Entry::getValue).findFirst().orElse("ADJUST");
        Set<String> refs = new LinkedHashSet<>();
        if (!action.equals("GENERATE")) {
            for (Matcher m = NUMBERS.matcher(wish); m.find(); ) Pattern.compile("\\d+").matcher(m.group(1)).results().forEach(n -> refs.add("q" + n.group()));
            data.path("questions").valueStream().filter(q -> !q.path("topic").asString("").isEmpty() && wish.contains(q.path("topic").stringValue().toLowerCase(Locale.ROOT)))
                    .forEach(q -> refs.add(q.path("ref").stringValue()));
        }
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "action", action, "refs", refs));
    }

    /** A remark on every fifth question. */
    static String remarks(JsonNode data) {
        JsonNode questions = data.path("questions");
        List<Map<String, String>> remarks = IntStream.iterate(0, i -> i < questions.size(), i -> i + 5)
                .mapToObj(i -> Map.of("ref", questions.get(i).path("ref").stringValue(), "text", MARK + "Nhận xét mẫu: kiểm tra lại số liệu và lời giải của câu này.")).toList();
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "remarks", remarks));
    }
}
