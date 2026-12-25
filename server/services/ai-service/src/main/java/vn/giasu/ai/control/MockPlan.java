package vn.giasu.ai.control;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads "30 câu, 45 phút, 40% dễ…" with a few patterns, so describing an exam in words can be shown without a provider. */
final class MockPlan {
    private static final Pattern COUNT = Pattern.compile("(\\d{1,3})\\s*câu");
    private static final Pattern MINUTES = Pattern.compile("(\\d{1,3})\\s*phút");
    private static final Pattern HOURS = Pattern.compile("(\\d)\\s*(?:tiếng|giờ)");
    private static final Pattern SHARE = Pattern.compile("(\\d{1,3})\\s*%\\s*(?:câu\\s+)?(dễ|trung bình|khó)");
    private static final Pattern LEVEL = Pattern.compile("(?U)\\b(dễ|khó)\\b");

    private static final double WEAK = 60;

    private MockPlan() {}

    static String write(JsonNode data, String message) {
        String text = message.toLowerCase(Locale.ROOT);
        int minutes = number(MINUTES, text);
        Map<String, Integer> share = new LinkedHashMap<>();
        for (Matcher m = SHARE.matcher(text); m.find(); ) share.put(m.group(2), Integer.valueOf(m.group(1)));
        Matcher level = LEVEL.matcher(text);
        if (share.isEmpty() && level.find()) {
            share.putAll(level.group(1).equals("dễ") ? Map.of("dễ", 50, "trung bình", 40, "khó", 10) : Map.of("dễ", 20, "trung bình", 40, "khó", 40));
        }
        Map<String, List<String>> topics = data.path("topics").valueStream().collect(Collectors.toMap(t -> t.path("code").stringValue(),
                t -> parts(t.path("name").stringValue()), (a, b) -> a, LinkedHashMap::new));
        List<Map<String, Object>> named = topics.entrySet().stream().filter(t -> t.getValue().stream().anyMatch(text::contains))
                .map(t -> Map.<String, Object>of("code", t.getKey(), "weight", 1)).toList();
        boolean next = data.path("results").size() > 0;
        if (next && named.isEmpty()) {
            named = data.path("results").valueStream().map(t -> Map.<String, Object>of("code", t.path("code").stringValue(), "weight", t.path("percent").doubleValue() < WEAK ? 3 : 1)).toList();
        }
        if (next && share.isEmpty()) share.putAll(Map.of("dễ", 30, "trung bình", 50, "khó", 20));
        String note = Arrays.stream(message.split("[,.;\\n]")).map(String::strip).filter(s -> !s.isEmpty() && !understood(s.toLowerCase(Locale.ROOT), topics))
                .collect(Collectors.joining(". "));
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "questionCount", number(COUNT, text),
                "durationMinutes", minutes > 0 ? minutes : 60 * number(HOURS, text), "easy", share.getOrDefault("dễ", 0),
                "medium", share.getOrDefault("trung bình", 0), "hard", share.getOrDefault("khó", 0), "topics", named, "note", note));
    }

    private static int number(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** "Tam giác và tứ giác" is named by either half. */
    private static List<String> parts(String name) { return List.of(name.toLowerCase(Locale.ROOT).split("\\s*,\\s*|\\s+và\\s+")); }

    private static boolean understood(String clause, Map<String, List<String>> topics) {
        return List.of(COUNT, MINUTES, HOURS, SHARE, LEVEL).stream().anyMatch(p -> p.matcher(clause).find())
                || topics.values().stream().flatMap(List::stream).anyMatch(clause::contains);
    }
}
