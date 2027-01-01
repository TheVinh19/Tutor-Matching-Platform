package vn.giasu.assessment.lessons;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A plan as the tutor writes it, in the library or for one lesson. attachments and itemIds are library items; homeworkItemId a homework template. */
public record LessonPlan(@Size(max = 10) List<@NotBlank @Size(max = 300) String> goals, @Size(max = 2000) String preparation, @Size(max = 30) List<@Valid @NotNull Activity> activities,
                         @Size(max = 8000) String examples, @Size(max = 8000) String practice, UUID homeworkItemId, @Size(max = 8000) String answers,
                         @Size(max = 4000) String privateNotes, @Size(max = 20) List<@NotNull UUID> attachments) {

    /** content is what the learner may see once it is published; method never is. */
    public record Activity(@NotNull UUID id, @NotBlank @Size(max = 200) String name, @Min(0) @Max(600) int minutes, @Size(max = 8000) String content,
                           @Size(max = 2000) String method, @Size(max = 10) List<@NotNull UUID> itemIds) {
        public Activity {
            content = text(content);
            method = text(method);
            itemIds = list(itemIds);
        }
    }

    public LessonPlan {
        goals = list(goals);
        preparation = text(preparation);
        activities = list(activities);
        examples = text(examples);
        practice = text(practice);
        answers = text(answers);
        privateNotes = text(privateNotes);
        attachments = list(attachments);
    }

    /** Each once, in the order of the plan. */
    List<UUID> items() {
        List<UUID> all = new ArrayList<>(attachments);
        activities.forEach(a -> all.addAll(a.itemIds()));
        return all.stream().distinct().toList();
    }

    LessonPlan withActivities(List<Activity> others) { return new LessonPlan(goals, preparation, others, examples, practice, homeworkItemId, answers, privateNotes, attachments); }

    /** For a template made of a lesson: without what the tutor wrote for themselves about this learner. */
    LessonPlan asTemplate() { return new LessonPlan(goals, preparation, activities, examples, practice, homeworkItemId, answers, "", attachments); }

    private static String text(String s) { return s == null ? "" : s; }

    private static <T> List<T> list(List<T> l) { return l == null ? List.of() : l; }
}
