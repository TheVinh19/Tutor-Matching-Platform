package vn.giasu.assessment.lessons;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** What the learner sees of a lesson plan. A type of its own, so that a field added to LessonPlan does not reach them by accident. */
public record LearnerLesson(List<String> goals, List<Shown> activities) {
    public record Shown(String name, String content) {}

    static LearnerLesson of(LessonPlan plan, boolean goals, Collection<UUID> activities) {
        return new LearnerLesson(goals ? plan.goals() : List.of(),
                plan.activities().stream().filter(a -> activities.contains(a.id())).map(a -> new Shown(a.name(), a.content())).toList());
    }
}
