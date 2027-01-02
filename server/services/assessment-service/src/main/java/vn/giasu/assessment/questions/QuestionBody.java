package vn.giasu.assessment.questions;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SimplePropertyRowMapper;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a question has besides its text, by its type. correct is written like an answer: "B", "AC", "A1B0C1D0". The letter of an option is its name
 * and stays when the options are put in another order. rule empty: the usual one of the type. paper: the place of the question on a page of the
 * exam, which then holds its text.
 */
public record QuestionBody(Format format, List<Option> options, String correct, Rule rule, List<Accepted> accepted, boolean fixedOrder,
                           List<Criterion> rubric, Paper paper) {
    /** PLAIN: text and formulas, as every question was written at first. RICH: see RichText. */
    public enum Format { PLAIN, RICH }
    /** The first two are for several right options, the others for statements that are true or false. */
    public enum Rule { ALL_OR_NOTHING, PARTIAL, STEPS, EQUAL }
    /** What happens to spaces before two answers are compared: KEEP only drops those at both ends. */
    public enum Spaces { COLLAPSE, IGNORE, KEEP }
    public record Option(String id, String text) {}
    /** One answer that counts as right. tolerance: of a number, the largest difference; matchCase and spaces: of a text. */
    public record Accepted(Kind kind, String value, String tolerance, boolean matchCase, Spaces spaces) {
        public enum Kind { NUMBER, TEXT }
    }
    public record Criterion(String id, String name, double points) {}
    public record Paper(UUID fileId, int page, int no) {}

    public static final String LETTERS = "ABCD";
    public static final QuestionBody EMPTY = new QuestionBody(null, null, null, null, null, false, null, null);
    /** SQL over a table or alias with type, body and passage: the same as {@link #classic}, and nothing else is needed to understand the question. */
    public static final String CLASSIC = """
            (%1$stype = 'MULTIPLE_CHOICE' AND %1$sbody ->> 'format' = 'PLAIN' AND %1$spassage = '' AND jsonb_typeof(%1$sbody -> 'paper') IS DISTINCT FROM 'object'
                AND jsonb_path_query_array(%1$sbody, '$.options[*].id') = '["A", "B", "C", "D"]')""";

    private static final JsonMapper JSON = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    private static final DefaultConversionService CONVERSION = new DefaultConversionService();
    static { CONVERSION.addConverter(Object.class, QuestionBody.class, o -> of(o.toString())); }

    public QuestionBody {
        if (format == null) format = Format.PLAIN;
        options = options == null ? List.of() : List.copyOf(options);
        accepted = accepted == null ? List.of() : List.copyOf(accepted);
        rubric = rubric == null ? List.of() : List.copyOf(rubric);
    }

    /** One right option among those with the letters A, B, C... */
    public static QuestionBody plain(List<String> options, String correct) {
        return new QuestionBody(Format.PLAIN, IntStream.range(0, options.size()).mapToObj(i -> new Option(String.valueOf((char) ('A' + i)), options.get(i))).toList(),
                correct, null, null, false, null, null);
    }

    public static QuestionBody of(String json) { return JSON.readValue(json, QuestionBody.class); }

    public String json() { return JSON.writeValueAsString(this); }

    /** Maps columns to a record that has a QuestionBody. */
    public static <T> RowMapper<T> rows(Class<T> type) { return new SimplePropertyRowMapper<>(type, CONVERSION); }

    /** Gives a question saved before questions had a body the one it would have now. */
    public static void upgrade(JsonNode question) {
        if (question.hasNonNull("body") || !(question instanceof ObjectNode q)) return;
        List<String> options = q.path("options").valueStream().map(JsonNode::asString).toList();
        q.set("body", JSON.valueToTree(plain(options, q.hasNonNull("correct") ? q.get("correct").asString() : null)));
    }

    /** One right option among A to D in plain text: all that homework and AI can work with. */
    public boolean classic(QuestionType type) {
        return type == QuestionType.MULTIPLE_CHOICE && format == Format.PLAIN && paper == null && ids().equals(LETTERS);
    }

    /** The letters of the options as they stand in the question. */
    public String ids() { return options.stream().map(Option::id).collect(Collectors.joining()); }

    public List<String> texts() { return options.stream().map(Option::text).toList(); }

    public String text(char id) { return options.stream().filter(o -> o.id().charAt(0) == id).findFirst().map(Option::text).orElse(""); }

    /** The same question with these texts and this right option. */
    public QuestionBody with(List<String> texts, String right) {
        QuestionBody b = plain(texts, right);
        return new QuestionBody(format, b.options, right, rule, accepted, fixedOrder, rubric, paper);
    }
}
