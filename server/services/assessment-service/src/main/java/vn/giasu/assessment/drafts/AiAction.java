package vn.giasu.assessment.drafts;

import static vn.giasu.assessment.drafts.AiAction.Field.CONTENT;
import static vn.giasu.assessment.drafts.AiAction.Field.CORRECT;
import static vn.giasu.assessment.drafts.AiAction.Field.DIFFICULTY;
import static vn.giasu.assessment.drafts.AiAction.Field.OPTIONS;
import static vn.giasu.assessment.drafts.AiAction.Field.TOPIC;

import java.util.List;

/** What a tutor can ask AI to do with a draft; also the kind of the task. fields: all that may change in the questions the tutor named. */
enum AiAction {
    /** New questions. */
    GENERATE,
    REPLACE(CONTENT, OPTIONS, CORRECT, Field.EXPLANATION, TOPIC, DIFFICULTY),
    ADJUST(CONTENT, OPTIONS, CORRECT, Field.EXPLANATION, DIFFICULTY),
    /** The three wrong options. */
    DISTRACTORS(OPTIONS),
    EXPLANATION(Field.EXPLANATION),
    METADATA(TOPIC, DIFFICULTY),
    /** Remarks only. */
    REVIEW;

    enum Field { CONTENT, OPTIONS, CORRECT, EXPLANATION, TOPIC, DIFFICULTY }

    final List<Field> fields;

    AiAction(Field... fields) { this.fields = List.of(fields); }

    boolean edits() { return !fields.isEmpty(); }
}
