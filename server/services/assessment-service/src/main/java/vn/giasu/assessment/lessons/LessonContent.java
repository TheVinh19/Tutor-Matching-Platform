package vn.giasu.assessment.lessons;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.library.ItemContent;
import vn.giasu.common.web.ApiException;

/** Lesson plan templates of the library. */
@Component
class LessonContent implements ItemContent {
    private final JsonMapper json;
    private final Validator validator;
    private final JdbcClient jdbc;

    LessonContent(JsonMapper json, Validator validator, JdbcClient jdbc) {
        this.json = json;
        this.validator = validator;
        this.jdbc = jdbc;
    }

    @Override
    public String kind() { return "LESSON"; }

    @Override
    public Checked check(JsonNode content, UUID tutor) {
        LessonPlan plan;
        try {
            plan = json.treeToValue(content, LessonPlan.class);
        } catch (JacksonException e) {
            throw invalid("Giáo án không đúng định dạng");
        }
        Set<ConstraintViolation<LessonPlan>> wrong = validator.validate(plan);
        if (!wrong.isEmpty()) throw invalid("Giáo án có phần bỏ trống hoặc quá dài: " + wrong.iterator().next().getPropertyPath());
        check(plan, tutor, Set.of());
        // A template keeps no file of its own: its materials are library items, and the library says which plans still need them.
        return new Checked(json.valueToTree(plan), List.of());
    }

    /** already: items the plan had before, which may have left the library since. */
    void check(LessonPlan plan, UUID tutor, Set<UUID> already) {
        if (plan.activities().stream().map(LessonPlan.Activity::id).distinct().count() != plan.activities().size()) throw invalid("Một hoạt động bị lặp lại");
        Set<UUID> wanted = plan.items().stream().filter(i -> !already.contains(i)).collect(Collectors.toSet());
        if (!wanted.isEmpty() && jdbc.sql("SELECT count(*) FROM library_items WHERE id IN (:ids) AND tutor_id = :tutor AND kind IN ('DOC', 'LINK') AND purged_at IS NULL")
                .param("ids", wanted).param("tutor", tutor).query(Integer.class).single() != wanted.size()) throw missing();
        if (plan.homeworkItemId() != null && !already.contains(plan.homeworkItemId())
                && jdbc.sql("SELECT count(*) FROM library_items WHERE id = ? AND tutor_id = ? AND kind = 'HOMEWORK' AND purged_at IS NULL")
                .params(plan.homeworkItemId(), tutor).query(Integer.class).single() == 0) throw missing();
    }

    private static ApiException missing() { return new ApiException(HttpStatus.BAD_REQUEST, "ITEM_MISSING", "Một tài liệu trong giáo án không còn trong kho. Hãy bỏ nó ra rồi lưu lại"); }

    private static ApiException invalid(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "LESSON_INVALID", message); }
}
