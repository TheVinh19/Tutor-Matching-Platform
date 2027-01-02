package vn.giasu.assessment.drafts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.drafts.DraftRules.Issue;
import vn.giasu.assessment.drafts.DraftRules.Level;
import vn.giasu.assessment.exams.Layout;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Rule;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.text.Formulas;

class DraftRulesTest {
    static final UUID TOPIC = UUID.randomUUID();

    static DraftQuestion question(int position, String content, List<String> options, String correct, String explanation) {
        return new DraftQuestion(UUID.randomUUID(), position, QuestionType.MULTIPLE_CHOICE, null, TOPIC, "Đại số", 1, content, QuestionBody.plain(options, correct), explanation,
                1, false, true, "MANUAL", "TUTOR", null, null, true, null, null, false, null);
    }

    static DraftQuestion good(int position, String content) { return question(position, content, List.of("1", "2", "3", "4"), "A", ""); }

    static List<String> codes(boolean shuffle, DraftQuestion... questions) {
        return DraftRules.check(Arrays.asList(questions), Layout.DEFAULT, shuffle).stream().map(i -> i.level() + " " + i.code()).toList();
    }

    @Test
    void aCompleteDraftHasNoIssues() {
        assertEquals(List.of(), codes(true, good(1, "Tính $1 + 0$"), good(2, "Số nguyên tố nhỏ nhất là số nào?")));
    }

    @Test
    void everyMissingPartIsListedWithItsQuestion() {
        DraftQuestion empty = new DraftQuestion(UUID.randomUUID(), 7, QuestionType.MULTIPLE_CHOICE, null, null, null, 2, " ", QuestionBody.plain(List.of("", "x", "", "x"), null), "",
                1, false, false, "AI", "AI", null, null, false, null, null, false, null);
        List<Issue> issues = DraftRules.check(List.of(empty), Layout.DEFAULT, false);
        assertEquals(List.of("CONTENT_MISSING", "TOPIC_MISSING", "OPTION_MISSING", "OPTIONS_SAME", "CORRECT_MISSING", "NOT_REVIEWED"),
                issues.stream().map(Issue::code).toList());
        assertTrue(issues.stream().allMatch(i -> i.level() == Level.ERROR && i.position() == 7 && i.questionId().equals(empty.id())));
        assertEquals("Phương án A, C đang trống", issues.get(2).message());
        assertEquals("Phương án B và D giống nhau", issues.get(3).message());
    }

    static DraftQuestion essay(int position, Double points) {
        return new DraftQuestion(UUID.randomUUID(), position, QuestionType.ESSAY, points, TOPIC, "Nghị luận xã hội", 2, "Đề số " + position + " " + "x".repeat(position), QuestionBody.EMPTY, "",
                1, false, true, "MANUAL", "TUTOR", null, null, true, null, null, false, null);
    }

    @Test
    void essaysLeavePointsForTheOtherQuestions() {
        assertEquals(List.of(), codes(true, essay(1, 6.0), good(2, "Tính 2 + 3")));
        assertEquals(List.of("ERROR SECTION_POINTS"), codes(true, essay(1, 6.0), essay(2, 4.0), good(3, "Tính 2 + 3")));
        assertEquals(List.of("ERROR POINTS_MISSING"), codes(true, essay(1, null), good(2, "Tính 2 + 3")));
        assertEquals(List.of(), codes(true, essay(1, 3.3), essay(2, 6.7)));
        assertEquals(List.of("ERROR SECTION_POINTS"), codes(true, essay(1, 6.0)));
    }

    @Test
    void theNumberOfQuestionsIsLimited() {
        assertEquals(List.of("ERROR EMPTY_DRAFT"), codes(false));
        DraftQuestion[] many = IntStream.rangeClosed(1, 51).mapToObj(i -> good(i, "Câu hỏi số " + i + " " + "x".repeat(i))).toArray(DraftQuestion[]::new);
        assertTrue(codes(false, many).contains("ERROR TOO_MANY_QUESTIONS"));
    }

    @Test
    void optionsAreComparedAsTheyAreRead() {
        assertEquals(List.of("ERROR OPTIONS_SAME"), codes(false, question(1, "Giá trị của x?", List.of("$2$", " 2 ", "3", "4"), "A", "")));
        // Letters keep their case: 5 mW and 5 MW are different answers. So are "every day" and "everyday".
        assertEquals(List.of(), codes(false, question(1, "Công suất là bao nhiêu?", List.of("5 mW", "5 MW", "every day", "everyday"), "A", "")));
    }

    @Test
    void repeatedQuestionsAreOnlyWarnedAbout() {
        assertEquals(List.of("WARNING DUPLICATE"), codes(false, good(1, "Thủ đô của Việt Nam?"), good(2, "  thủ đô của  Việt Nam. ")));
        assertEquals(List.of("WARNING SIMILAR"), codes(false, good(1, "Một hình chữ nhật có chiều dài 8 cm và chiều rộng 5 cm. Tính diện tích."),
                good(2, "Một hình chữ nhật có chiều dài 9 cm và chiều rộng 5 cm. Tính diện tích.")));
        assertEquals(List.of(), codes(false, good(1, "Tính 2 + 3"), good(2, "Giải phương trình bậc hai")));
    }

    @Test
    void sampleTextIsWarnedAboutWhereverItStillStands() {
        assertEquals(List.of("WARNING MOCK"), codes(true, good(1, "[Mock] Tính 2 + 3")));
        assertEquals(List.of("WARNING MOCK"), codes(true, question(1, "Tính 2 + 3", List.of("5", "[Mock] 6", "7", "8"), "A", "")));
        assertEquals(List.of("WARNING MOCK"), codes(true, question(1, "Tính 2 + 3", List.of("5", "6", "7", "8"), "A", "[Mock] Cộng hai số")));
        assertEquals(List.of(), codes(true, good(1, "Tính 2 + 3")));
    }

    @Test
    void textThatNamesAnOptionLetterBreaksWhenOptionsAreShuffled() {
        DraftQuestion explains = question(1, "Chọn kết quả đúng", List.of("1", "2", "3", "4"), "B", "Vậy đáp án B đúng.");
        assertEquals(List.of("ERROR LETTER_IN_EXPLANATION"), codes(true, explains));
        assertEquals(List.of("WARNING LETTER_IN_EXPLANATION"), codes(false, explains));
        for (String option : List.of("Tất cả đáp án trên", "Cả ba phương án trên đều đúng", "Cả A và B", "A và C đều đúng", "Cả A, B và C")) {
            assertEquals(List.of("ERROR OPTION_REFERS_TO_OTHERS"), codes(true, question(1, "Chọn kết quả", List.of("1", "2", "3", option), "D", "")), option);
        }
        // Names of points are not option letters.
        assertEquals(List.of(), codes(true, question(1, "Hai điểm nào nằm trên đường tròn?", List.of("A và B", "Chỉ A", "Không có điểm nào", "O"), "A",
                "Chọn A là gốc tọa độ, khi đó đáp án là hai điểm A và B.")));
    }

    @Test
    void brokenFormulasAreFound() {
        assertNull(Formulas.problem("Giải $\\frac{x}{2} = \\sqrt{3}$ rồi so với $1$"));
        assertNull(Formulas.problem("Giá vở là 5\\$ một quyển"));
        assertNull(Formulas.problem("Tập hợp $\\{1; 2\\}$"));
        assertEquals("thiếu dấu $", Formulas.problem("Giải $x^2 = 4"));
        assertEquals("ngoặc nhọn không khớp", Formulas.problem("Rút gọn $\\frac{x}{2$"));
        assertEquals("ngoặc nhọn không khớp", Formulas.problem("Rút gọn $}x{$"));
        assertEquals("có ký tự lạ", Formulas.problem("Rút gọn $\frac{x}{2}$"));
        assertEquals(List.of("ERROR FORMULA"), codes(false, question(1, "Rút gọn $x", List.of("1", "2", "3", "4"), "A", "")));
    }

    @Test
    void similarityComparesWords() {
        assertEquals(1.0, DraftRules.similarity("Tính 2 + 3", "tính 2 + 3."));
        assertEquals(0.75, DraftRules.similarity("Tính 2 + 3", "Tính 2 + 4"));
        assertFalse(DraftRules.similarity("Hà Nội", "Đà Nẵng") > 0);
    }

    static DraftQuestion of(QuestionType type, Double points, QuestionBody body, UUID section) {
        return new DraftQuestion(UUID.randomUUID(), 1, type, points, TOPIC, "Đại số", 1, "Câu " + UUID.randomUUID(), body, "", 1, false, true, "MANUAL", "TUTOR", null, null, true, section, null, false, null);
    }

    static QuestionBody body(int options, String correct, Rule rule) {
        return new QuestionBody(null, QuestionBody.plain(List.of("1", "2", "3", "4", "5").subList(0, options), null).options(), correct, rule, null, false, null, null);
    }

    static QuestionBody accepts(String... numbers) {
        return new QuestionBody(null, null, null, null, Arrays.stream(numbers).map(n -> new QuestionBody.Accepted(QuestionBody.Accepted.Kind.NUMBER, n, null, false, null)).toList(), false, null, null);
    }

    @Test
    void everyKindNeedsItsAnswer() {
        assertEquals(List.of("ERROR CORRECT_MISSING"), codes(true, of(QuestionType.MULTI_SELECT, null, body(4, null, null), null)));
        assertEquals(List.of("ERROR PARTIAL_NEEDS_WRONG"), codes(true, of(QuestionType.MULTI_SELECT, null, body(3, "ABC", Rule.PARTIAL), null)));
        assertEquals(List.of(), codes(true, of(QuestionType.MULTI_SELECT, null, body(3, "ABC", Rule.ALL_OR_NOTHING), null)));
        assertEquals(List.of("ERROR CORRECT_MISSING"), codes(true, of(QuestionType.TRUE_FALSE, null, body(4, "A1B0C1", null), null)));
        assertEquals(List.of("ERROR STEPS_NEEDS_FOUR"), codes(true, of(QuestionType.TRUE_FALSE, null, body(3, "A1B0C1", Rule.STEPS), null)));
        assertEquals(List.of(), codes(true, of(QuestionType.TRUE_FALSE, null, body(3, "A1B0C1", null), null)));
        assertEquals(List.of("ERROR ACCEPTED_MISSING"), codes(true, of(QuestionType.SHORT_ANSWER, null, accepts(), null)));
        assertEquals(List.of("ERROR ACCEPTED_MISSING"), codes(true, of(QuestionType.SHORT_ANSWER, null, accepts("3,5", "ba"), null)));
        assertEquals(List.of(), codes(true, of(QuestionType.SHORT_ANSWER, null, accepts("3,5"), null)));
        assertEquals(List.of("ERROR OPTION_MISSING"), codes(true, of(QuestionType.MULTIPLE_CHOICE, null, body(1, "A", null), null)));
        QuestionBody rubric = new QuestionBody(null, null, null, null, null, false, List.of(new QuestionBody.Criterion("r1", "Lập luận", 1.5), new QuestionBody.Criterion("r2", "Diễn đạt", 2.5)), null);
        assertEquals(List.of(), codes(true, of(QuestionType.ESSAY, 4.0, rubric, null), good(2, "Tính 2 + 3")));
        assertEquals(List.of("ERROR RUBRIC_SUM"), codes(true, of(QuestionType.ESSAY, 5.0, rubric, null), good(2, "Tính 2 + 3")));
    }

    @Test
    void textThatPointsAtOptionsIsFineWhereTheyNeverMove() {
        QuestionBody fixed = new QuestionBody(null, QuestionBody.plain(List.of("1", "2", "Cả A và B"), null).options(), "C", null, null, true, null, null);
        assertEquals(List.of(), codes(true, of(QuestionType.MULTIPLE_CHOICE, null, fixed, null)));
    }

    @Test
    void everySectionHasQuestionsAndEnoughPoints() {
        UUID one = UUID.randomUUID(), two = UUID.randomUUID();
        QuestionBody b = body(4, "A", null);
        QuestionType type = QuestionType.MULTIPLE_CHOICE;
        assertEquals(List.of("SECTION_EMPTY"), codes(layout(one, 5.0, two, 5.0), of(type, null, b, one)));
        assertEquals(List.of(), codes(layout(one, 5.0, two, 5.0), of(type, null, b, one), of(type, 5.0, b, two)));
        assertEquals(List.of("SECTION_POINTS"), codes(layout(one, 5.0, two, 5.0), of(type, null, b, one), of(type, 6.0, b, two)));
        assertEquals(List.of("SECTION_POINTS"), codes(layout(one, 5.0, two, 5.0), of(type, null, b, one), of(type, 4.0, b, two)));
        assertEquals(List.of("SECTION_POINTS"), codes(layout(one, 5.0, two, 5.0), of(type, null, b, one), of(type, 5.0, b, two), of(type, null, b, two)));
        assertEquals(List.of("SECTION_POINTS"), codes(layout(one, 5.0, two, null), of(type, null, b, one), of(type, 5.0, b, two), of(type, null, b, two)));
        assertEquals(List.of(), codes(layout(one, 5.0, two, null), of(type, null, b, one), of(type, 5.0, b, two)));
        assertEquals(List.of(), codes(layout(one, 20.0, two, 30.0), of(type, null, b, one), of(QuestionType.ESSAY, 30.0, QuestionBody.EMPTY, two)));
    }

    static Layout layout(UUID one, Double first, UUID two, Double second) {
        return new Layout(List.of(new Section(one, "I", "", first, true), new Section(two, "II", "", second, true)), List.of());
    }

    static List<String> codes(Layout layout, DraftQuestion... questions) { return DraftRules.check(Arrays.asList(questions), layout, true).stream().map(Issue::code).toList(); }
}
