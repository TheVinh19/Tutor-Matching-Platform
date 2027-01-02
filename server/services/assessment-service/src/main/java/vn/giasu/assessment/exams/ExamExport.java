package vn.giasu.assessment.exams;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.assessment.exams.Exams.Spot;
import vn.giasu.assessment.exams.Layout.Section;
import vn.giasu.assessment.exams.Layout.Stimulus;
import vn.giasu.assessment.exams.Variants.Place;
import vn.giasu.assessment.questions.AnswerCode;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Criterion;
import vn.giasu.assessment.questions.QuestionBody.Format;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.common.web.ApiException;

/** An exam or a draft for a file or for paper; the browser writes the file. */
@Component
public class ExamExport {
    /** STUDENT: nothing in it says what is right. */
    public enum Kind { STUDENT, KEY }
    /** code: one of codes, which are the orders this exam has; empty for the order the tutor wrote. pages: see Paper, else none. */
    @JsonInclude(Include.NON_NULL)
    public record Export(String title, int durationMinutes, String instructions, List<Section> sections, List<Stimulus> stimuli, List<Item> questions, List<UUID> pages, String code, List<String> codes) {}
    /** options in the order shown. key: only for the copy with the answers. */
    @JsonInclude(Include.NON_NULL)
    public record Item(int position, UUID sectionId, UUID stimulusId, QuestionType type, Format format, double maxPoints, String content, List<String> options, boolean numeric, Spot paper, Key key) {}
    /** correct is in the letters shown. */
    public record Key(String correct, List<Accepted> accepted, List<Criterion> rubric, String explanation) {}
    /** own: see {@link Points.Item}. */
    public record Question(UUID id, UUID sectionId, UUID stimulusId, QuestionType type, Double own, String content, QuestionBody body, String explanation) {}
    private record Head(UUID tutorId, String title, int durationMinutes, String instructions) {}

    private static final RowMapper<Question> QUESTION = QuestionBody.rows(Question.class);

    private final JdbcClient jdbc;
    private final Exams exams;
    private final Variants variants;

    ExamExport(JdbcClient jdbc, Exams exams, Variants variants) {
        this.jdbc = jdbc;
        this.exams = exams;
        this.variants = variants;
    }

    /** Only for its tutor. */
    Export of(UUID exam, UUID tutor, Kind kind, String code) {
        Head h = jdbc.sql("SELECT tutor_id, title, duration_minutes, coalesce(instructions, '') AS instructions FROM exams WHERE id = ?").param(exam).query(Head.class).optional()
                .filter(e -> e.tutorId().equals(tutor)).orElseThrow(Exams::notFound);
        List<Question> questions = jdbc.sql("SELECT id, section_id, stimulus_id, type, max_points AS own, content, body, explanation FROM exam_questions WHERE exam_id = ? ORDER BY position").param(exam).query(QUESTION).list();
        List<Variants.Variant> made = variants.of(exam);
        List<Place> order = code == null ? null : made.stream().filter(v -> v.code().equals(code)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CODE_NOT_FOUND", "Đề không có mã này")).places();
        return of(h.title(), h.durationMinutes(), h.instructions(), exams.layout(exam), exams.pages(exam), questions, kind, order, code, made.stream().map(Variants.Variant::code).toList());
    }

    /** questions: in their order. */
    public static Export of(String title, int durationMinutes, String instructions, Layout layout, Paper paper, List<Question> questions, Kind kind) {
        return of(title, durationMinutes, instructions, layout, paper == null ? List.of() : paper.files(), questions, kind, null, null, List.of());
    }

    private static Export of(String title, int durationMinutes, String instructions, Layout layout, List<UUID> pages, List<Question> questions, Kind kind, List<Place> order, String code, List<String> codes) {
        Map<UUID, Double> max = Points.max(layout, questions.stream().map(q -> new Points.Item(q.id(), q.sectionId(), q.own())).toList());
        List<Place> places = order != null ? order : questions.stream().map(q -> new Place(q.id(), AnswerCode.order(q.type(), q.body(), null))).toList();
        List<Item> items = IntStream.range(0, places.size()).mapToObj(i -> {
            Place at = places.get(i);
            Question q = questions.stream().filter(x -> x.id().equals(at.questionId())).findFirst().orElseThrow();
            QuestionBody b = q.body();
            return new Item(i + 1, q.sectionId(), q.stimulusId(), q.type(), b.format(), max.get(q.id()), q.content(), at.optionOrder().chars().mapToObj(c -> b.text((char) c)).toList(), b.numeric(),
                    Exams.spot(b, pages), kind == Kind.STUDENT ? null : new Key(AnswerCode.shown(q.type(), b.correct(), at.optionOrder()), b.accepted(), b.rubric(), q.explanation()));
        }).toList();
        return new Export(title, durationMinutes, instructions, layout.sections(), layout.stimuli(), items, pages, code, codes);
    }
}
