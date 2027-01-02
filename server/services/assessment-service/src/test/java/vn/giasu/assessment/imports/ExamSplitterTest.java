package vn.giasu.assessment.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.giasu.assessment.imports.Block.Kind;
import vn.giasu.assessment.imports.Block.Mark;
import vn.giasu.assessment.imports.Block.Style;
import vn.giasu.assessment.imports.Parsed.Question;
import vn.giasu.assessment.imports.Parsed.Source;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.web.ApiException;

class ExamSplitterTest {
    /** One block for each text; what is between two ~ is bold. */
    static List<Block> blocks(String... texts) {
        List<Block> blocks = new ArrayList<>();
        for (String t : texts) {
            StringBuilder text = new StringBuilder();
            List<Mark> marks = new ArrayList<>();
            String[] parts = t.split("~", -1);
            for (int i = 0; i < parts.length; i++) {
                if (i % 2 == 1) marks.add(new Mark(text.length(), text.length() + parts[i].length(), Style.BOLD));
                text.append(parts[i]);
            }
            blocks.add(new Block("p" + (blocks.size() + 1), blocks.size() + 1, null, null, t.startsWith("|") ? Kind.TABLE : Kind.TEXT, text.toString(), marks, null));
        }
        return blocks;
    }

    private static Parsed exam(String... texts) { return ExamSplitter.split(blocks(texts)); }
    private static Parsed sample(String name) { return ExamSplitter.split(DocxReader.read(DocxReaderTest.sample(name)).blocks()); }
    private static List<String> correct(Parsed p) { return p.questions().stream().map(Question::correct).toList(); }
    private static List<List<String>> problems(Parsed p) { return p.questions().stream().map(Question::problems).toList(); }

    @Test
    void fortyQuestionsWithTheirKeys() {
        Parsed p = sample("bon-muoi-cau");
        assertEquals(40, p.questions().size());
        for (int i = 1; i <= 40; i++) {
            Question q = p.questions().get(i - 1);
            assertEquals(i, q.no());
            assertEquals("Kết quả của " + i + " + " + i + " là bao nhiêu?", q.content());
            assertEquals(List.of("" + (i * 2 - 1), "" + i * 2, "" + (i * 2 + 1), "" + (i * 2 + 2)), q.options());
            assertEquals("B", q.correct());
            assertEquals(List.of(), q.problems());
            assertEquals(QuestionType.MULTIPLE_CHOICE, q.type());
        }
        assertTrue(p.keyTable().matched());
        assertEquals(List.of("ĐỀ THI CUỐI KỲ - MÔN TOÁN", "Thời gian làm bài: 60 phút"), p.leftovers().stream().map(Parsed.Leftover::text).toList());
    }

    @Test
    void numbersNobodyFound() {
        assertEquals(List.of(3, 4), exam("Câu 1. Một", "Câu 2. Hai", "Cu 3. Ba", "Câu 5. Năm").missing());
        assertEquals(List.of(), sample("ba-phan").missing(), "every part counts from one");
    }

    @Test
    void threePartsThatEachCountFromOne() {
        Parsed p = sample("ba-phan");
        assertEquals(List.of("PHẦN I. Trắc nghiệm nhiều lựa chọn (3,0 điểm)", "PHẦN II. Trắc nghiệm đúng sai (4,0 điểm)", "PHẦN III. Trả lời ngắn (3,0 điểm)"), p.sections().stream().map(Parsed.Section::title).toList());
        assertEquals(List.of(3.0, 4.0, 3.0), p.sections().stream().map(Parsed.Section::points).toList());
        assertEquals("Mỗi câu chỉ chọn một phương án.", p.sections().getFirst().instructions());
        assertEquals(List.of("A", "C", "A1B0C1D0", "3,5", "12"), correct(p));
        assertEquals(List.of(QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE, QuestionType.SHORT_ANSWER, QuestionType.SHORT_ANSWER), p.questions().stream().map(Question::type).toList());
        assertEquals("Một cửa hàng bán 12 quyển vở buổi sáng và 18 quyển vở buổi chiều.", p.stimuli().getFirst().content());
        assertEquals(List.of(p.stimuli().getFirst().ref(), p.stimuli().getFirst().ref()), p.questions().stream().map(Question::stimulus).filter(s -> s != null).toList());
        assertEquals(List.of("6 là số chẵn.", "6 là số nguyên tố.", "6 chia hết cho 3.", "6 lớn hơn 10."), p.questions().get(2).options());
        assertEquals(List.of(), p.leftovers());
    }

    @Test
    void tablePictureAndAnswersUnderTheQuestion() {
        Parsed p = sample("bang-va-anh");
        assertEquals(List.of("B", "B"), correct(p));
        assertTrue(p.questions().getFirst().content().contains("\n| Bạn | Số sách |\n"), p.questions().getFirst().content());
        assertTrue(p.questions().get(1).content().contains("](file:"));
        assertEquals("Hình có một góc vuông. Xem lại Câu 1 của phần trước nếu cần.", p.questions().get(1).explanation());
        assertEquals(List.of("Đều", "Vuông", "Cân", "Tù"), p.questions().get(1).options());
    }

    @Test
    void numbersWordWroteByItself() {
        Parsed p = sample("cong-thuc");
        assertEquals(10, p.questions().size());
        assertEquals(List.of("một", "hai", "$\\frac{1}{2}$", "không có"), p.questions().getFirst().options());
        assertTrue(p.questions().stream().allMatch(q -> q.problems().equals(List.of(Parsed.MISSING))));
    }

    /** The table says 2 to 6, the exam has 1 to 5. */
    @Test
    void aTableThatIsOffByOneFillsNothing() {
        Parsed p = sample("lech-so");
        assertFalse(p.keyTable().matched());
        assertEquals(5, p.keyTable().keys().size());
        assertTrue(p.questions().stream().allMatch(q -> q.correct() == null && q.problems().equals(List.of(Parsed.MISSING))));
        List<Block> blocks = DocxReader.read(DocxReaderTest.sample("lech-so")).blocks();
        Parsed moved = ExamSplitter.split(blocks, new ExamSplitter.Pairing(1, null));
        assertEquals(List.of("B", "B", "B", "B", "B"), correct(moved));
        assertEquals(p.questions().get(2).ref(), moved.keyTable().keys().get(2).question());
        Parsed byHand = ExamSplitter.split(blocks, new ExamSplitter.Pairing(0, Map.of(0, p.questions().get(4).ref())));
        assertEquals("B", byHand.questions().get(4).correct());
        assertEquals(List.of(Parsed.MISSING), byHand.questions().getFirst().problems());
    }

    /** In a table with the numbers above the answers and in one that names them, a doubtful answer is none. */
    @Test
    void anAnswerInDoubtIsNone() {
        for (String doubt : List.of("B hoặc C", "B/C", "B?", "B sai")) {
            Parsed p = exam("Câu 1. Một? A. 1 B. 2 C. 3 D. 4", "Câu 2. Hai? A. 1 B. 2 C. 3 D. 4", "BẢNG ĐÁP ÁN", "Câu 1: A", "Câu 2: " + doubt);
            assertNull(p.questions().get(1).correct(), doubt);
        }
    }

    @Test
    void aPairThatIsNotInTheTableIsRefused() {
        List<Block> blocks = blocks("Câu 1. Một? A. 1 B. 2 C. 3 D. 4", "BẢNG ĐÁP ÁN", "1.A");
        String ref = ExamSplitter.split(blocks).questions().getFirst().ref();
        for (int at : new int[] {-1, 1, 99}) {
            ApiException e = assertThrows(ApiException.class, () -> ExamSplitter.split(blocks, new ExamSplitter.Pairing(0, Map.of(at, ref))));
            assertEquals("INVALID_KEY_MAPPING", e.code());
        }
        assertThrows(ApiException.class, () -> ExamSplitter.split(blocks, new ExamSplitter.Pairing(0, Map.of(0, "khong-co"))));
        assertEquals("A", ExamSplitter.split(blocks, new ExamSplitter.Pairing(0, Map.of(0, ref))).questions().getFirst().correct());
    }

    @Test
    void twiceTheSameNumberOrOneTooFew() {
        String[] exam = {"Câu 1. a?", "A. 1\tB. 2", "Câu 2. b?", "A. 1\tB. 2", "ĐÁP ÁN", ""};
        for (String keys : List.of("1.A 1.B", "1.A", "1.A 2.B 3.A", "1.A 2.D")) {
            exam[5] = keys;
            Parsed p = exam(exam);
            assertFalse(p.keyTable().matched(), keys);
            assertEquals(Arrays.asList(null, null), correct(p), keys);
        }
    }

    @Test
    void boldAloneIsOnlyASuggestion() {
        Parsed p = exam("Câu 1. Số chẵn?", "A. 1", "~B. 2~", "C. 3", "Câu 2. Số lẻ?", "~A. 1~", "B. 2", "C. 4");
        assertEquals(Arrays.asList(null, null), correct(p));
        assertEquals(List.of("B", "A"), p.questions().stream().map(Question::suggested).toList());
        assertEquals(List.of(List.of(Parsed.UNCERTAIN), List.of(Parsed.UNCERTAIN)), problems(p));
        Parsed agreed = sample("dam-va-bang");
        assertEquals(List.of("B", "A", "D"), correct(agreed));
        assertEquals(List.of(Source.Where.TABLE, Source.Where.EMPHASIS), agreed.questions().getFirst().answerFrom().stream().map(Source::where).toList());
    }

    @Test
    void boldAgainstTheTable() {
        Parsed p = exam("Câu 1. Số chẵn?", "A. 1", "~B. 2~", "Câu 2. Số lẻ?", "~A. 1~", "B. 2", "ĐÁP ÁN", "1.A 2.A");
        assertEquals(Arrays.asList(null, "A"), correct(p));
        assertEquals(List.of(List.of(Parsed.CONFLICT), List.of()), problems(p));
    }

    @ParameterizedTest
    @CsvSource({"4", "40"})
    void everyOptionAInBoldSaysNothing(int count) {
        String[] exam = IntStream.rangeClosed(1, count).boxed().flatMap(i -> Stream.of("Câu " + i + ". Số nào?", "~A. 1~", "B. 2", "C. 3", "D. 4")).toArray(String[]::new);
        Parsed p = exam(exam);
        assertTrue(p.questions().stream().allMatch(q -> q.suggested() == null && q.correct() == null && q.answerFrom().isEmpty() && q.problems().equals(List.of(Parsed.MISSING))));
        assertTrue(count != 4 || sample("thieu-dap-an").questions().stream().allMatch(q -> q.suggested() == null && q.problems().equals(List.of(Parsed.MISSING))));
    }

    @Test
    void aBoldWordOrLabelSaysNothing() {
        String[] exam = IntStream.rangeClosed(1, 5).boxed().flatMap(i -> Stream.of("Câu " + i + ". Câu nào?", "A. một", "B. hai ~không~ ba", "~C.~ bốn", "D. năm")).toArray(String[]::new);
        assertTrue(exam(exam).questions().stream().allMatch(q -> q.suggested() == null && q.problems().equals(List.of(Parsed.MISSING))));
    }

    @Test
    void typesThatAreStated() {
        Parsed p = exam("Câu 1. (Chọn nhiều đáp án) Số chẵn?", "A. 2\tB. 3\tC. 4", "Đáp án: A, C", "Câu 2 (Đúng/Sai). Xét số 6", "a) chẵn", "b) lẻ", "Đáp án: a) Đ b) S", "Câu 3. (Trả lời ngắn) 7 : 2 = ?", "Đáp án: 3,5",
                "Câu 4 (Tự luận) (1,5 điểm): Trình bày", "a) ý một", "b) ý hai");
        assertEquals(List.of(QuestionType.MULTI_SELECT, QuestionType.TRUE_FALSE, QuestionType.SHORT_ANSWER, QuestionType.ESSAY), p.questions().stream().map(Question::type).toList());
        assertEquals(Arrays.asList("AC", "A1B0", "3,5", null), correct(p));
        assertEquals(List.of("Số chẵn?", "Xét số 6", "7 : 2 = ?", "Trình bày\na) ý một\nb) ý hai"), p.questions().stream().map(Question::content).toList());
        assertEquals(1.5, p.questions().get(3).points());
        assertTrue(problems(p).stream().allMatch(List::isEmpty), problems(p).toString());
    }

    @Test
    void theTemplateReadsWithoutAProblem() throws Exception {
        Parsed p = ExamSplitter.split(DocxReader.read(Files.readAllBytes(Path.of("../../../web/public/mau-de/mau-de-lumi.docx"))).blocks());
        assertEquals(List.of(QuestionType.MULTIPLE_CHOICE, QuestionType.MULTI_SELECT, QuestionType.TRUE_FALSE, QuestionType.SHORT_ANSWER, QuestionType.ESSAY), p.questions().stream().map(Question::type).toList());
        assertEquals(Arrays.asList("B", "AC", "A1B0C1D0", "3,5", null), correct(p));
        assertTrue(problems(p).stream().allMatch(List::isEmpty), problems(p).toString());
        assertEquals(4, p.sections().size());
    }

    @Test
    void aSolutionThatNamesAnotherQuestion() {
        Parsed p = exam("Câu 1. a?", "A. 1\tB. 2", "Câu 2. b?", "A. 1\tB. 2", "Câu 3. c?", "A. 1\tB. 2", "Lời giải:", "Làm như sau", "Câu 12. của đề cũ tương tự", "nên chọn B.", "Câu 4. d?", "A. 1\tB. 2");
        assertEquals(List.of(1, 2, 3, 4), p.questions().stream().map(Question::no).toList());
        assertEquals("Làm như sau\nCâu 12. của đề cũ tương tự\nnên chọn B.", p.questions().get(2).explanation());
        assertEquals("B", p.questions().get(2).correct());
    }

    @Test
    void optionsHoweverTheyAreSet() {
        for (String[] lines : List.of(new String[] {"A. x\tB. y\tC. z\tD. t"}, new String[] {"A. x   B. y", "C. z   D. t"}, new String[] {"A. x B. y C. z D. t"}, new String[] {"A) x", "B) y", "C) z", "D) t"},
                new String[] {"| A. x | B. y |\n| C. z | D. t |"}, new String[] {"A. x\nB. y\nC. z\nD. t"})) {
            Parsed p = exam(Stream.concat(Stream.of("Câu 1. Hỏi gì?"), Stream.of(lines)).toArray(String[]::new));
            assertEquals(List.of("x", "y", "z", "t"), p.questions().getFirst().options(), String.join("/", lines));
            assertEquals("Hỏi gì?", p.questions().getFirst().content());
        }
        assertEquals(List.of("x", "y"), exam("Câu 1. Hỏi gì? A. x B. y").questions().getFirst().options());
        Parsed inside = exam("Câu 1. Chất nào?", "A. vitamin B. rất tốt", "B. vitamin A. cũng tốt", "C. $A. B$", "D. nước", "chảy");
        assertEquals(List.of("vitamin B. rất tốt", "vitamin A. cũng tốt", "$A. B$", "nước\nchảy"), inside.questions().getFirst().options());
    }

    @Test
    void plainNumbersOnlyWhereThePartUsesThem() {
        Parsed p = exam("I. TRẮC NGHIỆM", "1. Hỏi một?", "A. 1\tB. 2", "2. Hỏi hai?", "A. 1\tB. 2", "II. TỰ LUẬN (4 điểm)", "Câu 1. Làm theo các bước:", "1. đọc", "2. viết");
        assertEquals(List.of(1, 2, 1), p.questions().stream().map(Question::no).toList());
        assertEquals("Làm theo các bước:\n1. đọc\n2. viết", p.questions().get(2).content());
        assertEquals(QuestionType.ESSAY, p.questions().get(2).type());
        assertEquals(List.of("I. TRẮC NGHIỆM", "II. TỰ LUẬN (4 điểm)"), p.sections().stream().map(Parsed.Section::title).toList());
    }

    @Test
    void sharedTextsGoToTheNumbersTheyName() {
        Parsed p = exam("Câu 1. a?", "Đọc đoạn văn sau và trả lời các câu hỏi từ câu 2 đến câu 3:", "Đoạn văn.", "| x | y |", "Câu 2. b?", "Câu 3. c?", "Dựa vào hình, trả lời câu 4, 6.", "Câu 4. d?", "Câu 5. e?", "Câu 6. g?",
                "Dựa vào đoạn cuối, trả lời câu 9 và câu 10", "thừa");
        assertEquals(List.of("Đoạn văn.\n| x | y |", "Dựa vào hình, trả lời câu 4, 6."), p.stimuli().stream().map(Parsed.Stimulus::content).toList());
        String one = p.stimuli().get(0).ref(), two = p.stimuli().get(1).ref();
        assertEquals(Arrays.asList(null, one, one, two, null, two), p.questions().stream().map(Question::stimulus).toList());
        assertEquals(List.of("Dựa vào đoạn cuối, trả lời câu 9 và câu 10", "thừa"), p.leftovers().stream().map(Parsed.Leftover::text).toList());
    }

    @Test
    void statementsWithoutAnAnswerForEach() {
        Parsed p = exam("Câu 1. Xét số 6", "a) chẵn", "b) lẻ", "c) lớn", "Đáp án: a) Đ c) S");
        assertNull(p.questions().getFirst().correct());
        assertEquals("A1C0", p.questions().getFirst().suggested());
        assertEquals(List.of(Parsed.INCOMPLETE), p.questions().getFirst().problems());
    }

    @Test
    void nothingIsLostWithoutAWord() {
        Parsed p = exam("SỞ GIÁO DỤC", "Câu 1. a?", "A. 1\tB. 2", "--- HẾT ---", "Giám thị không giải thích gì thêm.");
        assertEquals(List.of("SỞ GIÁO DỤC", "--- HẾT ---", "Giám thị không giải thích gì thêm."), p.leftovers().stream().map(Parsed.Leftover::text).toList());
        assertEquals(List.of("1", "2"), p.questions().getFirst().options());
        List<Block> lost = new ArrayList<>(blocks("Câu 1. Tính"));
        lost.add(new Block("p2", 2, null, null, Kind.UNREADABLE, "[công thức]", List.of(), "MathType"));
        assertEquals(List.of(Parsed.UNREADABLE), ExamSplitter.split(lost).questions().getFirst().problems());
        assertEquals(0, ExamSplitter.split(List.of()).questions().size());
    }
}
