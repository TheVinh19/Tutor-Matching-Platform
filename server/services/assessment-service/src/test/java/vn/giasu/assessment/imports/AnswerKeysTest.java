package vn.giasu.assessment.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.giasu.assessment.questions.QuestionType;

class AnswerKeysTest {
    private static String table(String... texts) {
        return String.join(" ", AnswerKeys.table(ExamSplitterTest.blocks(texts).stream().flatMap(b -> Line.of(b).stream()).toList(), new ArrayList<>()).stream()
                .map(e -> (e.part > 0 ? e.part + "/" : "") + e.no + "=" + e.value).toList());
    }

    @Test
    void everyWayToWriteATable() {
        assertEquals("1=A 2=B 3=AC", table("1.A 2.B 3.AC"));
        assertEquals("1=A 2=B 3=C", table("1A 2B", "Câu 3: C"));
        assertEquals("1=A 2=B", table("1-A; 2-B."));
        assertEquals("4=a)Đ b)S", table("4.a)Đ b)S"));
        assertEquals("5=3,5", table("5. 3,5"));
        assertEquals("1=3,5 2=12", table("1. 3,5\t2. 12"));
        assertEquals("1=B 2=A 3=D", table("| 1 | 2 | 3 |\n| B | A | D |"));
        assertEquals("1=B 2=A 3=D 4=C", table("| Câu | 1 | 2 |\n| Đáp án | B | A |\n| Câu | 3 | 4 |\n| Đáp án | D | C |"));
        assertEquals("1=A 2=12", table("| Câu | Đáp án |\n| 1 | A |\n| 2 | 12 |"));
        assertEquals("1=A 11=C 2=B 12=D", table("| Câu | ĐA | Câu | ĐA |\n| 1 | A | 11 | C |\n| 2 | B | 12 | D |"));
        assertEquals("1=A 2=B 3=C 4=D", table("| 1.A | 2.B |\n| 3.C | 4.D |"));
        assertEquals("1=a) Đ b) S  2=a) S b) Đ ", table("| Câu | a | b |\n| 1 | Đ | S |\n| 2 | S | Đ |"));
        assertEquals("1/1=A 1/2=B 2/1=Đ S Đ S", table("PHẦN I", "1.A 2.B", "PHẦN II", "1. Đ S Đ S"));
        assertEquals("1=A 2=B 1/1=C", table("1.A 2.B", "1.C"));
    }

    @Test
    void solutionsWithTheAnswerAtTheEnd() {
        List<Line> lines = ExamSplitterTest.blocks("Câu 1: Ta có 1 + 1 = 2.", "Chọn B.", "Câu 2. Vì 3 lẻ nên chọn A", "1. bước một", "Câu 3. Xem lại sách giáo khoa trang 12").stream().flatMap(b -> Line.of(b).stream()).toList();
        List<AnswerKeys.Entry> found = AnswerKeys.table(lines, new ArrayList<>());
        assertEquals(Arrays.asList("B", "A", null), found.stream().map(e -> e.value).toList());
        assertEquals(List.of(2, 2, 1), found.stream().map(e -> e.solution.size()).toList());
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "MULTIPLE_CHOICE, ABCD, B, B", "MULTIPLE_CHOICE, ABCD, B. 12, B", "MULTIPLE_CHOICE, ABCD, E, -", "MULTIPLE_CHOICE, ABCD, Bình, -", "MULTIPLE_CHOICE, ABCD, A hoặc B, -", "MULTIPLE_CHOICE, ABCD, A/B, -", "MULTIPLE_CHOICE, ABCD, A hay C, -", "MULTIPLE_CHOICE, ABCD, A?, -",
            "MULTIPLE_CHOICE, ABCD, A sai, -", "MULTIPLE_CHOICE, ABCD, A là sai, -", "MULTIPLE_CHOICE, ABCD, A không đúng, -", "MULTIPLE_CHOICE, ABCD, B vì 2 là số nguyên tố, B", "MULTIPLE_CHOICE, ABCD, A. 5/2, A", "MULTI_SELECT, ABCD, 'A, B hoặc C', -", "MULTI_SELECT, ABCD, 'C, A', AC", "MULTI_SELECT, ABCD, A và D, AD",
            "TRUE_FALSE, ABCD, a) Đ b) S c) Đúng d) Sai, A1B0C1D0", "TRUE_FALSE, ABCD, Đ S S Đ, A1B0C0D1", "TRUE_FALSE, ABCD, ĐSĐS, A1B0C1D0", "TRUE_FALSE, ABCD, a) Đ, A1", "TRUE_FALSE, AB, a) Đ c) S, -",
            "TRUE_FALSE, ABCD, a-Đ; b-S, A1B0", "SHORT_ANSWER, '', '3,5', '3,5'", "SHORT_ANSWER, '', $-2$, -2", "SHORT_ANSWER, '', Hà Nội., Hà Nội", "SHORT_ANSWER, '', B, -", "SHORT_ANSWER, '', Ta có x = 2, -"})
    void whatCountsAsAnAnswer(QuestionType type, String ids, String written, String expected) {
        if (expected == null) assertNull(AnswerKeys.read(type, ids, written));
        else assertEquals(expected, AnswerKeys.read(type, ids, written));
    }
}
