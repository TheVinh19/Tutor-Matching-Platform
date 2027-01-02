package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;

class OptionOrderTest {
    @Test
    void optionOrderIsAPermutation() {
        Random rnd = new Random(4);
        for (int i = 0; i < 20; i++) {
            String order = AnswerCode.order(QuestionType.MULTIPLE_CHOICE, QuestionBody.plain(List.of("1", "2", "3", "4"), "A"), rnd);
            assertEquals(List.of('A', 'B', 'C', 'D'), order.chars().sorted().mapToObj(c -> (char) c).toList());
        }
    }

    @Test
    void statementsAndFixedOptionsKeepTheirOrder() {
        QuestionBody b = new QuestionBody(null, QuestionBody.plain(List.of("1", "2", "3", "4", "5"), "A").options(), "A", null, null, true, null, null);
        for (int i = 0; i < 20; i++) {
            assertEquals("ABCDE", AnswerCode.order(QuestionType.MULTIPLE_CHOICE, b, new Random(i)));
            assertEquals("ABCD", AnswerCode.order(QuestionType.TRUE_FALSE, QuestionBody.plain(List.of("1", "2", "3", "4"), "A1B0C0D0"), new Random(i)));
        }
        assertEquals("", AnswerCode.order(QuestionType.SHORT_ANSWER, QuestionBody.EMPTY, new Random()));
    }
}
