package vn.giasu.assessment.drafts;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionType;

/** One question of a draft. body.correct is empty while the tutor has not chosen it. maxPoints: what the tutor set for this question, if anything. */
public record DraftQuestion(UUID id, int position, QuestionType type, Double maxPoints, UUID topicId, String topic, int difficulty, String content,
                            QuestionBody body, String explanation, int version, boolean locked, boolean reviewed,
                            String origin, String lastChangedBy, UUID sourceQuestionId, UUID aiTaskId, boolean editedByTutor) {
    boolean essay() { return type.essay(); }

    /** The only kind that AI works with. */
    boolean classic() { return body.classic(type); }

    /** options and correct as pages and AI read them. */
    @JsonProperty
    List<String> options() { return body.texts(); }

    @JsonProperty
    String correct() { return body.correct(); }

    /** Whether both say the same to a learner. Position, lock and history do not count. */
    boolean sameText(DraftQuestion o) {
        return type == o.type && Objects.equals(maxPoints, o.maxPoints) && Objects.equals(topicId, o.topicId) && difficulty == o.difficulty
                && content.equals(o.content) && body.equals(o.body) && explanation.equals(o.explanation);
    }

    DraftQuestion read(boolean yes) {
        return new DraftQuestion(id, position, type, maxPoints, topicId, topic, difficulty, content, body, explanation, version, locked, yes,
                origin, lastChangedBy, sourceQuestionId, aiTaskId, editedByTutor);
    }

    DraftQuestion byTutor() {
        return new DraftQuestion(id, position, type, maxPoints, topicId, topic, difficulty, content, body, explanation, version, locked, reviewed,
                origin, "TUTOR", sourceQuestionId, aiTaskId, true);
    }

    DraftQuestion copy(UUID newId) {
        return new DraftQuestion(newId, position, type, maxPoints, topicId, topic, difficulty, content, body, explanation, version, false, reviewed,
                origin, lastChangedBy, sourceQuestionId, aiTaskId, editedByTutor);
    }
}
