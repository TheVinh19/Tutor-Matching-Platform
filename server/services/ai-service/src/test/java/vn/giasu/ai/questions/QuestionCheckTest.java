package vn.giasu.ai.questions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.giasu.ai.questions.QuestionCheck.Raw;
import vn.giasu.ai.questions.QuestionWriter.Cell;
import vn.giasu.ai.questions.QuestionWriter.Question;

class QuestionCheckTest {
    static final List<String> OPTIONS = List.of("$1$", "$2$", "$3$", "$4$");

    static Raw raw(String content, String topic, int difficulty) { return new Raw(content, OPTIONS, 1, "Vì vậy", topic, difficulty); }

    static QuestionCheck one(String... avoid) { return new QuestionCheck(List.of(new Cell("t1", 1, 1)), List.of(avoid)); }

    static int kept(Raw q) {
        QuestionCheck check = one();
        check.add(q);
        return check.items().size();
    }

    @Test
    void keepsWhatWasAskedForInTheOrderAskedAndSaysWhatIsMissing() {
        QuestionCheck check = new QuestionCheck(List.of(new Cell("t1", 1, 2), new Cell("t1", 3, 1), new Cell("t2", 2, 2)), List.of());
        check.add(raw("Câu a", "t2", 2));
        check.add(raw("Câu b", "t1", 1));
        check.add(raw("Câu c", "t1", 2)); // nobody asked for this difficulty
        check.add(raw("Câu d", "t9", 1)); // nor for this topic
        check.add(raw("Câu e", "t1", 1));
        check.add(raw("Câu g", "t1", 1)); // one more than asked
        assertEquals(List.of("Câu b", "Câu e", "Câu a"), check.items().stream().map(Question::content).toList());
        assertEquals(new Question("Câu b", OPTIONS, "B", "Vì vậy", "t1", 1), check.items().getFirst());
        assertEquals(List.of(new Cell("t1", 3, 1), new Cell("t2", 2, 1)), check.missing());
    }

    @Test
    void theSameTopicAndDifficultyAskedForTwiceAddsUp() {
        QuestionCheck check = new QuestionCheck(List.of(new Cell("t1", 1, 1), new Cell("t1", 1, 2)), List.of());
        assertEquals(List.of(new Cell("t1", 1, 3)), check.missing());
    }

    @Test
    void dropsQuestionsThatCannotBeUsed() {
        assertEquals(1, kept(raw("Câu", "t1", 1)));
        assertEquals(1, kept(new Raw("x".repeat(4000), List.of("1", "2", "3", "x".repeat(1000)), 1, "x".repeat(4000), "t1", 1))); // as long as a draft takes
        assertEquals(0, kept(raw("  ", "t1", 1)));
        assertEquals(0, kept(raw(null, "t1", 1)));
        assertEquals(0, kept(raw("x".repeat(4001), "t1", 1)));
        for (List<String> options : Arrays.asList(null, List.of("1", "2", "3"), List.of("1", "2", "3", "4", "5"), List.of("1", "2", "3", " "),
                Arrays.asList("1", "2", "3", null), List.of("1", "2", "3", "x".repeat(1001)), List.of("$2$", "1", "3", " 2 "))) {
            assertEquals(0, kept(new Raw("Câu", options, 1, "Vì vậy", "t1", 1)), String.valueOf(options));
        }
        assertEquals(1, kept(new Raw("Câu", List.of("5 mW", "5 MW", "5 W", "5 kW"), 1, "Vì vậy", "t1", 1))); // capitals matter
        for (Integer correct : new Integer[] {null, -1, 4}) assertEquals(0, kept(new Raw("Câu", OPTIONS, correct, "Vì vậy", "t1", 1)));
        for (String explanation : new String[] {null, " ", "x".repeat(4001)}) assertEquals(0, kept(new Raw("Câu", OPTIONS, 1, explanation, "t1", 1)));
        assertEquals(0, kept(new Raw("Câu", OPTIONS, 1, "Vì vậy", null, 1)));
        assertEquals(0, kept(new Raw("Câu", OPTIONS, 1, "Vì vậy", "t1", null)));
    }

    @Test
    void dropsAQuestionAlreadyThereButKeepsOneThatIsOnlySimilar() {
        QuestionCheck check = new QuestionCheck(List.of(new Cell("t1", 1, 5)), List.of("Tính  $2 + 3$."));
        check.add(raw("tính 2 + 3", "t1", 1));
        assertEquals(0, check.items().size());
        check.add(raw("Tính 2 + 4", "t1", 1));
        check.add(raw("Tính $2 + 4$?", "t1", 1));
        assertEquals(1, check.items().size());
    }

    /** \f, \b, \t and \r are what JSON makes of "\frac", "\beta", "\times" and "\rho" written with one backslash. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
            $<FF>rac{1}{2}$|$\\frac{1}{2}$
            $a <TAB>imes b$|$a \\times b$
            góc $<BS>eta$|góc $\\beta$
            $a <CR>ightarrow b$|$a \\rightarrow b$
            $x <LF>e 0$|$x \\ne 0$
            $x <LF>eq 0$|$x \\neq 0$
            $a <LF>otin B$|$a \\notin B$
            Dòng 1<LF>e là số Euler|Dòng 1<LF>e là số Euler
            Dòng 1<LF>Dòng 2|Dòng 1<LF>Dòng 2
            $$<LF>x^2$$|$$<LF>x^2$$
            Bảng<TAB>1|Bảng<TAB>1
            Lạ<FF>|Lạ
            Lạ<NUL> <ESC>kỳ|Lạ kỳ
            """)
    void restoresFormulasThatJsonSwallowed(String read, String meant) { assertEquals(control(meant), QuestionCheck.repair(control(read))); }

    static String control(String s) {
        return s.replace("<FF>", "\f").replace("<TAB>", "\t").replace("<BS>", "\b").replace("<CR>", "\r").replace("<LF>", "\n").replace("<NUL>", "\0")
                .replace("<ESC>", "\u001b").replace("\\\\", "\\");
    }

    @Test
    void repairsEveryPartOfAQuestion() {
        QuestionCheck check = one();
        check.add(new Raw("$\frac{a}{b}$", List.of("$\times$", "2", "3", "4"), 0, "$\beta$", "t1", 1));
        assertEquals(new Question("$\\frac{a}{b}$", List.of("$\\times$", "2", "3", "4"), "A", "$\\beta$", "t1", 1), check.items().getFirst());
    }
}
