package vn.giasu.assessment.questions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static vn.giasu.assessment.questions.AnswerCode.original;
import static vn.giasu.assessment.questions.AnswerCode.shown;
import static vn.giasu.assessment.questions.QuestionType.MULTIPLE_CHOICE;
import static vn.giasu.assessment.questions.QuestionType.MULTI_SELECT;
import static vn.giasu.assessment.questions.QuestionType.SHORT_ANSWER;
import static vn.giasu.assessment.questions.QuestionType.TRUE_FALSE;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.giasu.common.web.ApiException;

class AnswerCodeTest {
    @Test
    void lettersShownBecomeTheLettersOfTheQuestion() {
        assertEquals("C", original(MULTIPLE_CHOICE, "A", "CADB"));
        assertEquals("A", shown(MULTIPLE_CHOICE, "C", "CADB"));
        assertEquals("AC", original(MULTI_SELECT, "AB", "CADB"));
        assertEquals("AC", original(MULTI_SELECT, "BA", "CADB"), "in whatever order they were chosen");
        assertEquals("AB", shown(MULTI_SELECT, "AC", "CADB"));
        assertEquals("A1B0D1", original(TRUE_FALSE, "D1A1B0", "ABCD"));
        assertEquals("A1B0", shown(TRUE_FALSE, "A1B0", "ABCD"));
        assertEquals("3,5", original(SHORT_ANSWER, " 3,5 ", ""));
        assertEquals("3,5", shown(SHORT_ANSWER, "3,5", ""));
    }

    @Test
    void nothingIsNoAnswer() {
        for (QuestionType t : List.of(MULTIPLE_CHOICE, MULTI_SELECT, TRUE_FALSE, SHORT_ANSWER)) {
            assertNull(original(t, null, "ABCD"));
            assertNull(original(t, " ", "ABCD"));
            assertNull(shown(t, null, "ABCD"));
        }
    }

    @Test
    void whatIsNoAnswerToTheQuestionIsRefused() {
        refused(MULTIPLE_CHOICE, "AB");
        refused(MULTIPLE_CHOICE, "E");
        refused(MULTI_SELECT, "AA");
        refused(MULTI_SELECT, "AE");
        refused(TRUE_FALSE, "A2");
        refused(TRUE_FALSE, "A1A0");
        refused(TRUE_FALSE, "E1");
        refused(TRUE_FALSE, "A");
        refused(SHORT_ANSWER, "x".repeat(201));
    }

    private static void refused(QuestionType type, String shown) {
        assertEquals("INVALID_ANSWER", assertThrows(ApiException.class, () -> original(type, shown, "ABCD"), type + " " + shown).code());
    }
}
