package vn.giasu.assessment.homework;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.homework.HomeworkContent.AnswerMode;
import vn.giasu.assessment.homework.HomeworkContent.Grading;
import vn.giasu.assessment.homework.HomeworkContent.Question;
import vn.giasu.assessment.homework.HomeworkContent.Reference;
import vn.giasu.assessment.library.ItemContent;
import vn.giasu.assessment.questions.QuestionBank;
import vn.giasu.common.web.ApiException;

/** What homework must look like, as a template of the library and when it is given. */
@Component
class HomeworkRules implements ItemContent {
    private final JsonMapper json;
    private final Validator validator;
    private final QuestionBank bank;

    HomeworkRules(JsonMapper json, Validator validator, QuestionBank bank) {
        this.json = json;
        this.validator = validator;
        this.bank = bank;
    }

    @Override
    public String kind() { return "HOMEWORK"; }

    @Override
    public Checked check(JsonNode content, UUID tutor) {
        HomeworkContent c;
        try {
            c = json.treeToValue(content, HomeworkContent.class);
        } catch (JacksonException e) {
            throw invalid("Bài tập không đúng định dạng");
        }
        Set<ConstraintViolation<HomeworkContent>> wrong = validator.validate(c);
        if (!wrong.isEmpty()) throw invalid("Bài tập có phần bỏ trống hoặc quá dài: " + wrong.iterator().next().getPropertyPath());
        HomeworkContent ready = prepare(c, tutor, null, null, null);
        return new Checked(json.valueToTree(ready), ready.allFiles());
    }

    /** Takes the questions of the bank from the bank, and checks the whole. before: what the class has now, whose questions may have left the bank since. */
    HomeworkContent prepare(HomeworkContent c, UUID tutor, String subject, String level, HomeworkContent before) {
        List<Question> all = new ArrayList<>();
        for (Question q : c.questions()) {
            if (q.bankId() == null) {
                all.add(q);
                continue;
            }
            Question had = before == null ? null : before.question(q.id());
            if (had != null && q.bankId().equals(had.bankId())) {
                all.add(new Question(q.id(), had.type(), had.content(), had.options(), had.correct(), had.explanation(), q.points(), q.bankId()));
                continue;
            }
            QuestionBank.Copy b = bank.copy(q.bankId(), subject, level, tutor).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "QUESTION_NOT_USABLE",
                    "Câu " + (all.size() + 1) + " không còn dùng được trong ngân hàng, hoặc không đúng môn và cấp của lớp. Hãy bỏ câu đó ra"));
            all.add(new Question(q.id(), "MULTIPLE_CHOICE", b.content(), b.options(), b.correct(), b.explanation(), q.points(), q.bankId()));
        }
        return check(c.with(all, c.maxPoints()));
    }

    /** Throws, or returns it without the points its way of marking does not use. */
    static HomeworkContent check(HomeworkContent c) {
        for (Reference r : c.references()) if ((r.fileId() == null) == (r.url() == null)) throw invalid("Mỗi tài liệu tham khảo là một tệp hoặc một liên kết");
        if (c.questions().stream().map(Question::id).distinct().count() != c.questions().size()) throw invalid("Một câu hỏi bị lặp lại");
        for (int i = 0; i < c.questions().size(); i++) check(c.questions().get(i), i + 1);
        if (c.instructions().isEmpty() && c.questions().isEmpty() && c.files().isEmpty()) throw invalid("Bài tập cần có nội dung, câu hỏi hoặc tệp đề");
        if (c.mode() == AnswerMode.CONFIRM) {
            if (!c.questions().isEmpty()) throw invalid("Nhiệm vụ chỉ cần xác nhận hoàn thành thì không có câu hỏi");
            return new HomeworkContent(c.instructions(), c.mode(), Grading.COMMENT, null, c.questions(), c.files(), c.references(), c.solution(), c.solutionFiles());
        }
        return switch (c.grading()) {
            case COMMENT -> c.with(withoutPoints(c.questions()), null);
            case OVERALL -> {
                if (c.maxPoints() == null) throw invalid("Hãy nhập điểm tối đa");
                yield c.with(withoutPoints(c.questions()), c.maxPoints());
            }
            case PER_QUESTION -> {
                if (c.questions().isEmpty()) throw invalid("Chấm từng câu thì cần ít nhất một câu hỏi");
                if (c.maxPoints() == null) throw invalid("Hãy nhập điểm tối đa");
                if (c.questions().stream().anyMatch(q -> q.points() == null)) throw invalid("Hãy nhập điểm cho từng câu");
                BigDecimal sum = c.questions().stream().map(Question::points).reduce(BigDecimal.ZERO, BigDecimal::add);
                if (sum.compareTo(c.maxPoints()) != 0) throw invalid("Tổng điểm các câu là " + Results.text(sum) + ", chưa bằng thang điểm " + Results.text(c.maxPoints()));
                yield c;
            }
        };
    }

    private static void check(Question q, int no) {
        if (q.content().isEmpty()) throw invalid("Câu " + no + " chưa có nội dung");
        if (!q.choice()) {
            if (!q.options().isEmpty() || q.correct() != null) throw invalid("Câu tự luận " + no + " không có lựa chọn");
            return;
        }
        if (q.options().size() < 2) throw invalid("Câu trắc nghiệm " + no + " cần ít nhất hai lựa chọn");
        if (!q.offers(q.correct())) throw invalid("Câu trắc nghiệm " + no + " chưa chọn đáp án đúng");
    }

    private static List<Question> withoutPoints(List<Question> all) {
        return all.stream().map(q -> new Question(q.id(), q.type(), q.content(), q.options(), q.correct(), q.explanation(), null, q.bankId())).toList();
    }

    private static ApiException invalid(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "HOMEWORK_INVALID", message); }
}
