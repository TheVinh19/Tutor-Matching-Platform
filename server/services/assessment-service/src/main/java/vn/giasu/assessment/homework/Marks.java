package vn.giasu.assessment.homework;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import vn.giasu.assessment.homework.HomeworkContent.Grading;
import vn.giasu.assessment.homework.HomeworkContent.Question;
import vn.giasu.common.web.ApiException;

/** What the tutor marks. total only for OVERALL, points only for PER_QUESTION; there a multiple-choice question is listed only when the tutor overrules the server. */
record Marks(@DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal total,
             @Size(max = 50) Map<@NotNull UUID, @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal> points,
             @Size(max = 50) Map<@NotNull UUID, @NotNull @Size(max = 2000) String> notes, @Size(max = 5000) String comment) {
    static final Marks NONE = new Marks(null, null, null, null);

    Marks {
        points = points == null ? Map.of() : points;
        notes = notes == null ? Map.of() : notes;
        comment = comment == null ? "" : comment.strip();
    }

    /** Also for marks that are not complete yet. */
    void requireFits(HomeworkContent c) {
        if (total != null && (c.grading() != Grading.OVERALL || total.compareTo(c.maxPoints()) > 0)) throw wrong("Điểm phải từ 0 tới " + Results.text(c.maxPoints()));
        if (!points.isEmpty() && c.grading() != Grading.PER_QUESTION) throw wrong("Bài này không chấm điểm từng câu");
        points.forEach((id, p) -> {
            Question q = c.question(id);
            if (q == null) throw wrong("Một câu được chấm không có trong đề");
            if (p.compareTo(q.points()) > 0) throw wrong("Câu " + (c.questions().indexOf(q) + 1) + " có tối đa " + Results.text(q.points()) + " điểm");
        });
        if (notes.keySet().stream().anyMatch(id -> c.question(id) == null)) throw wrong("Một câu được nhận xét không có trong đề");
    }

    /** The score of finished work, null when the homework has none. Throws NOT_GRADED when a part is missing. */
    BigDecimal score(HomeworkContent c, AutoMarks auto, boolean files) {
        requireFits(c);
        return switch (c.grading()) {
            case OVERALL -> {
                if (total == null) throw notGraded("Chưa nhập điểm của bài");
                yield total;
            }
            case COMMENT -> {
                if (comment.isEmpty() && notes.values().stream().allMatch(String::isBlank) && !files) throw notGraded("Hãy viết nhận xét hoặc đính kèm bài chữa");
                yield null;
            }
            case PER_QUESTION -> {
                BigDecimal sum = BigDecimal.ZERO;
                for (int i = 0; i < c.questions().size(); i++) {
                    Question q = c.questions().get(i);
                    BigDecimal p = points.getOrDefault(q.id(), auto == null ? null : auto.points().get(q.id()));
                    if (p == null) throw notGraded("Câu " + (i + 1) + " chưa có điểm");
                    sum = sum.add(p);
                }
                yield sum.setScale(2, RoundingMode.HALF_UP);
            }
        };
    }

    private static ApiException wrong(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "MARKS_INVALID", message); }

    private static ApiException notGraded(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "NOT_GRADED", message); }
}
