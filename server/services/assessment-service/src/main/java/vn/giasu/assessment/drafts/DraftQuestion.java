package vn.giasu.assessment.drafts;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One question of a draft. The options are A to D; correct is the letter of the right one, null while the tutor has not chosen it. An essay has
 * maxPoints and no options; for multiple choice maxPoints is empty.
 */
public record DraftQuestion(UUID id, int position, String type, Double maxPoints, UUID topicId, String topic, int difficulty, String content,
                            List<String> options, String correct, String explanation, int version, boolean locked, boolean reviewed,
                            String origin, String lastChangedBy, UUID sourceQuestionId, UUID aiTaskId, boolean editedByTutor) {
    boolean essay() { return type.equals("ESSAY"); }

    /** Whether both say the same to a learner. Position, lock and history do not count. */
    boolean sameText(DraftQuestion o) {
        return type.equals(o.type) && Objects.equals(maxPoints, o.maxPoints) && Objects.equals(topicId, o.topicId) && difficulty == o.difficulty
                && content.equals(o.content) && options.equals(o.options) && Objects.equals(correct, o.correct) && explanation.equals(o.explanation);
    }

    DraftQuestion read(boolean yes) {
        return new DraftQuestion(id, position, type, maxPoints, topicId, topic, difficulty, content, options, correct, explanation, version, locked, yes,
                origin, lastChangedBy, sourceQuestionId, aiTaskId, editedByTutor);
    }

    DraftQuestion byTutor() {
        return new DraftQuestion(id, position, type, maxPoints, topicId, topic, difficulty, content, options, correct, explanation, version, locked, reviewed,
                origin, "TUTOR", sourceQuestionId, aiTaskId, true);
    }

    DraftQuestion copy(UUID newId) {
        return new DraftQuestion(newId, position, type, maxPoints, topicId, topic, difficulty, content, options, correct, explanation, version, false, reviewed,
                origin, lastChangedBy, sourceQuestionId, aiTaskId, editedByTutor);
    }
}
