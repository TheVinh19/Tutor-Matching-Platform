package vn.giasu.assessment.questions;

import java.sql.Array;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SimplePropertyRowMapper;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.giasu.common.web.ApiException;

/**
 * What a question has besides its text, by its type. correct is written like an answer: "B", "AC", "A1B0C1D0". The letter of an option is its name
 * and stays when the options are put in another order. rule empty: the usual one of the type. paper: the place of the question on a page of the
 * exam, which then holds its text.
 */
public record QuestionBody(Format format, List<Option> options, String correct, Rule rule, List<Accepted> accepted, Boolean fixedOrder,
                           List<Criterion> rubric, Paper paper) {
    /** PLAIN: text and formulas, as every question was written at first. RICH: see RichText. */
    public enum Format { PLAIN, RICH }
    /** The first two are for several right options, the others for statements that are true or false. */
    public enum Rule { ALL_OR_NOTHING, PARTIAL, STEPS, EQUAL }
    /** What happens to spaces before two answers are compared: KEEP only drops those at both ends. */
    public enum Spaces { COLLAPSE, IGNORE, KEEP }
    public record Option(String id, String text) {}
    /** One answer that counts as right. tolerance: of a number, the largest difference; matchCase and spaces: of a text. */
    public record Accepted(Kind kind, String value, String tolerance, Boolean matchCase, Spaces spaces) {
        public Accepted { matchCase = Boolean.TRUE.equals(matchCase); }
        public enum Kind { NUMBER, TEXT }
    }
    public record Criterion(String id, String name, double points) {}
    /** page counts from 1, no is the number printed there. box: where on the page the question stands, as x, y, width and height from 0 to 1. */
    public record Paper(UUID fileId, int page, int no, List<Double> box) {}

    public static final String LETTERS = "ABCD";
    private static final int MAX_OPTIONS = 10, MAX_TEXT = 4000;
    public static final QuestionBody EMPTY = new QuestionBody(null, null, null, null, null, false, null, null);
    /** SQL over a table or alias with type, body and passage: the same as {@link #classic}, and nothing else is needed to understand the question. */
    public static final String CLASSIC = """
            (%1$stype = 'MULTIPLE_CHOICE' AND %1$sbody ->> 'format' = 'PLAIN' AND %1$spassage = '' AND jsonb_typeof(%1$sbody -> 'paper') IS DISTINCT FROM 'object'
                AND jsonb_path_query_array(%1$sbody, '$.options[*].id') = '["A", "B", "C", "D"]')""";

    private static final JsonMapper JSON = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    private static final DefaultConversionService CONVERSION = new DefaultConversionService();
    static {
        CONVERSION.addConverter(Object.class, QuestionBody.class, o -> of(o.toString()));
        CONVERSION.addConverter(Array.class, List.class, a -> {
            try {
                return List.of((Object[]) a.getArray());
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    public QuestionBody {
        if (format == null) format = Format.PLAIN;
        fixedOrder = Boolean.TRUE.equals(fixedOrder);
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

    /** Maps columns to a record that has a QuestionBody, or a list for an array. */
    public static <T> RowMapper<T> rows(Class<T> type) { return new SimplePropertyRowMapper<>(type, CONVERSION); }

    /** Points by criterion, as kept in the database; null when there are none. */
    public static Map<String, Double> criteria(String stored) { return stored == null ? null : JSON.readValue(stored, new TypeReference<Map<String, Double>>() {}); }

    /** Gives a question saved before questions had a body the one it would have now. */
    public static void upgrade(JsonNode question) {
        if (question.hasNonNull("body") || !(question instanceof ObjectNode q)) return;
        List<String> options = q.path("options").valueStream().map(JsonNode::asString).toList();
        q.set("body", JSON.valueToTree(plain(options, q.hasNonNull("correct") ? q.get("correct").asString() : null)));
    }

    /** What a tutor sent for a question of this type, without the parts the type has no use for. It may be unfinished; 400 when it makes no sense. */
    public QuestionBody checked(QuestionType type) {
        boolean lettered = type.lettered(), sure = type == QuestionType.TRUE_FALSE || type == QuestionType.MULTI_SELECT;
        if (options.size() > MAX_OPTIONS || accepted.size() > MAX_OPTIONS || rubric.size() > MAX_OPTIONS
                || lettered && (options.isEmpty() || ids().chars().distinct().count() < options.size())
                || options.stream().anyMatch(o -> o.id() == null || !o.id().matches("[A-Z]") || o.text() == null || o.text().length() > MAX_TEXT)
                || accepted.stream().anyMatch(a -> a.kind() == null || a.value() == null || a.value().length() > AnswerCode.MAX
                        || a.tolerance() != null && Marking.number(a.tolerance()).filter(t -> !t.negative()).isEmpty())
                || rubric.stream().anyMatch(c -> c.id() == null || c.id().length() > 36 || c.name() == null || c.name().isBlank() || c.name().length() > AnswerCode.MAX
                        || !(c.points() > 0 && c.points() <= 100))
                || rubric.stream().map(Criterion::id).distinct().count() < rubric.size()
                || sure && rule != null && (type == QuestionType.TRUE_FALSE) != (rule == Rule.STEPS || rule == Rule.EQUAL)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BODY", "Nội dung câu hỏi không hợp lệ");
        }
        return new QuestionBody(format, lettered ? options : null, AnswerCode.checked(type, correct, ids()), sure ? rule : null,
                type == QuestionType.SHORT_ANSWER ? accepted : null, lettered && (fixedOrder || paper != null), // the letters are in the picture
                 type.essay() ? rubric : null, paper);
    }

    /** One right option among A to D in plain text: all that homework and AI can work with. */
    public boolean classic(QuestionType type) {
        return type == QuestionType.MULTIPLE_CHOICE && format == Format.PLAIN && paper == null && ids().equals(LETTERS);
    }

    /** A short answer that has to be a number. */
    public boolean numeric() { return !accepted.isEmpty() && accepted.stream().allMatch(a -> a.kind() == Accepted.Kind.NUMBER); }

    /** The letters of the options as they stand in the question. */
    public String ids() { return options.stream().map(Option::id).collect(Collectors.joining()); }

    public List<String> texts() { return options.stream().map(Option::text).toList(); }

    public String text(char id) { return options.stream().filter(o -> o.id().charAt(0) == id).findFirst().map(Option::text).orElse(""); }

    public QuestionBody at(Paper place) { return new QuestionBody(format, options, correct, rule, accepted, fixedOrder, rubric, place); }

    /** The same question with these texts and this right option. */
    public QuestionBody with(List<String> texts, String right) {
        QuestionBody b = plain(texts, right);
        return new QuestionBody(format, b.options, right, rule, accepted, fixedOrder, rubric, paper);
    }
}
