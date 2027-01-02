package vn.giasu.assessment.questions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static vn.giasu.assessment.questions.Marking.credit;
import static vn.giasu.assessment.questions.QuestionType.ESSAY;
import static vn.giasu.assessment.questions.QuestionType.MULTIPLE_CHOICE;
import static vn.giasu.assessment.questions.QuestionType.MULTI_SELECT;
import static vn.giasu.assessment.questions.QuestionType.SHORT_ANSWER;
import static vn.giasu.assessment.questions.QuestionType.TRUE_FALSE;

import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionBody.Option;
import vn.giasu.assessment.questions.QuestionBody.Rule;
import vn.giasu.assessment.questions.QuestionBody.Spaces;

class MarkingTest {
    private static QuestionBody choices(int n, String correct, Rule rule) {
        List<Option> options = IntStream.range(0, n).mapToObj(i -> new Option(String.valueOf((char) ('A' + i)), "ý " + i)).toList();
        return new QuestionBody(Format.PLAIN, options, correct, rule, null, false, null, null);
    }

    private static QuestionBody accepting(Accepted... accepted) {
        return new QuestionBody(Format.PLAIN, null, null, null, List.of(accepted), false, null, null);
    }

    private static QuestionBody number(String value, String tolerance) { return accepting(new Accepted(Accepted.Kind.NUMBER, value, tolerance, false, null)); }

    /** The page tells the learner how a number was read, by the same examples. */
    @Test
    void numbersAreReadAsThePageSays() {
        JsonNode all = JsonMapper.shared().readTree(Path.of("../../../web/src/features/assessment/questions/numbers.json").toFile());
        assertTrue(all.size() > 10);
        for (JsonNode example : all) {
            String typed = example.get("typed").asString();
            assertEquals(example.get("read").isNull() ? null : read(example.get("read").asString()), read(typed), typed);
        }
    }

    private static BigDecimal read(String text) { return Marking.number(text).map(r -> r.top().divide(r.bottom(), MathContext.DECIMAL64).stripTrailingZeros()).orElse(null); }

    private static QuestionBody text(String value, Spaces spaces) { return accepting(new Accepted(Accepted.Kind.TEXT, value, null, false, spaces)); }

    @Test
    void oneRightOption() {
        QuestionBody b = QuestionBody.plain(List.of("1", "2", "3", "4"), "C");
        assertEquals(1, credit(MULTIPLE_CHOICE, b, "C"));
        assertEquals(0, credit(MULTIPLE_CHOICE, b, "A"));
        assertEquals(0, credit(MULTIPLE_CHOICE, b, null));
    }

    @Test
    void fourStatementsFollowTheScaleOfTheNationalExam() {
        QuestionBody b = choices(4, "A1B0C1D0", Rule.STEPS);
        assertEquals(1, credit(TRUE_FALSE, b, "A1B0C1D0"));
        assertEquals(.5, credit(TRUE_FALSE, b, "A1B0C1D1"));
        assertEquals(.25, credit(TRUE_FALSE, b, "A1B0C0D1"));
        assertEquals(.1, credit(TRUE_FALSE, b, "A1B1C0D1"));
        assertEquals(0, credit(TRUE_FALSE, b, "A0B1C0D1"));
        assertEquals(.25, credit(TRUE_FALSE, b, "A1B0"), "two statements left out");
        assertEquals(0, credit(TRUE_FALSE, b, null));
        assertEquals(.1, credit(TRUE_FALSE, choices(4, "A1B0C1D0", null), "A1"), "the scale is the default for four statements");
        assertEquals(.25, credit(TRUE_FALSE, choices(4, "A1B0C1D0", Rule.EQUAL), "A1"));
        assertEquals(2 / 3.0, credit(TRUE_FALSE, choices(3, "A1B0C1", null), "A1B0C0"));
    }

    @Test
    void severalRightOptions() {
        assertEquals(.5, credit(MULTI_SELECT, choices(4, "AC", Rule.PARTIAL), "ABC"));
        assertEquals(.5, credit(MULTI_SELECT, choices(4, "AC", Rule.PARTIAL), "A"));
        assertEquals(0, credit(MULTI_SELECT, choices(4, "ABC", Rule.PARTIAL), "ABCD"), "choosing everything is worth nothing");
        assertEquals(0, credit(MULTI_SELECT, choices(4, "AC", Rule.PARTIAL), "BD"));
        assertEquals(0, credit(MULTI_SELECT, choices(4, "AC", Rule.ALL_OR_NOTHING), "ABC"));
        assertEquals(1, credit(MULTI_SELECT, choices(4, "AC", null), "AC"));
        assertEquals(0, credit(MULTI_SELECT, choices(4, "AC", null), "A"));
    }

    @Test
    void shortAnswers() {
        assertEquals(1, credit(SHORT_ANSWER, number("3.5", "0"), " 3,50 "));
        assertEquals(1, credit(SHORT_ANSWER, number("0.33", "0.01"), "1/3"));
        assertEquals(1, credit(SHORT_ANSWER, number("1/3", "0"), "2/6"));
        assertEquals(0, credit(SHORT_ANSWER, number("0.33", null), "1/3"));
        assertEquals(0, credit(SHORT_ANSWER, number("1/3", "0"), "0.3333333333333333"), "close is not equal");
        assertEquals(1, credit(SHORT_ANSWER, number("10000000000000001", "0"), "10000000000000001/1"));
        assertEquals(1, credit(SHORT_ANSWER, number("0", "1/3"), "-1/3"), "on the edge of the tolerance");
        assertEquals(1, credit(SHORT_ANSWER, number("-2", "0"), "−2"), "the minus sign of a phone");
        assertEquals(0, credit(SHORT_ANSWER, number("1000", "0"), "1.000.000"));
        assertEquals(0, credit(SHORT_ANSWER, number("1000", "0"), "1.000"), "one separator is a decimal point");
        assertEquals(1, credit(SHORT_ANSWER, text("Hà Nội", Spaces.COLLAPSE), "hà  nội"));
        assertEquals(1, credit(SHORT_ANSWER, text("Hà Nội", null), " Ha\u0300 No\u0323\u0302i "), "the same letters typed as base and accent");
        assertEquals(1, credit(SHORT_ANSWER, text("x+1", Spaces.IGNORE), "x + 1"));
        assertEquals(0, credit(SHORT_ANSWER, text("Hà Nội", Spaces.KEEP), "Hà  Nội"));
        assertEquals(0, credit(SHORT_ANSWER, accepting(new Accepted(Accepted.Kind.TEXT, "Na", null, true, null)), "NA"));
        assertEquals(1, credit(SHORT_ANSWER, accepting(number("2", "0").accepted().getFirst(), text("hai", null).accepted().getFirst()), "Hai"), "any of them");
    }

    @Test
    void numbers() {
        assertEquals(1, credit(SHORT_ANSWER, number("0.5", "0"), ",5"));
        for (String no : List.of("", "1/0", "abc", "1e9", "1e999999999", "1.2.3", "1,000.5", "--2", "1/2/3", "x=2", "9".repeat(300))) {
            assertTrue(Marking.number(no).isEmpty(), no);
        }
    }

    @Test
    void anEssayIsForTheTutor() { assertEquals(0, credit(ESSAY, QuestionBody.EMPTY, "Bài viết")); }
}
