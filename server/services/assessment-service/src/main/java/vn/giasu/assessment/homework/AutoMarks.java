package vn.giasu.assessment.homework;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import vn.giasu.assessment.homework.HomeworkContent.Grading;
import vn.giasu.assessment.homework.HomeworkContent.Question;

/** What the server marked when the homework was handed in. points is empty unless each question has its own. Kept apart from what the tutor marks. */
record AutoMarks(Map<UUID, Boolean> right, Map<UUID, BigDecimal> points) {
    /** Null: no question the server can mark. An empty answer is wrong. */
    static AutoMarks of(HomeworkContent c, Map<UUID, String> answers) {
        Map<UUID, Boolean> right = new LinkedHashMap<>();
        Map<UUID, BigDecimal> points = new LinkedHashMap<>();
        for (Question q : c.questions()) {
            if (!q.choice()) continue;
            boolean ok = q.correct().equals(answers.get(q.id()));
            right.put(q.id(), ok);
            if (c.grading() == Grading.PER_QUESTION) points.put(q.id(), ok ? q.points() : BigDecimal.ZERO);
        }
        return right.isEmpty() ? null : new AutoMarks(right, points);
    }
}
