package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.questions.EditIntent.Intent;
import vn.giasu.ai.questions.ExamPlanner.Plan;
import vn.giasu.ai.questions.QuestionEditor.Edited;
import vn.giasu.ai.questions.QuestionExplainer.Explained;
import vn.giasu.ai.questions.QuestionReviewer.Reviewed;
import vn.giasu.ai.questions.QuestionWriter.Written;

/** For assessment-service (role SERVICE), which has checked who is asking and keeps the questions; nothing is stored here but the call log. */
@RestController
@RequestMapping("/api/v1/ai/internal/questions")
class QuestionController {
    private final ExamPlanner planner;
    private final QuestionWriter writer;
    private final EditIntent intents;
    private final QuestionEditor editor;
    private final QuestionReviewer reviewer;
    private final QuestionExplainer explainer;

    QuestionController(ExamPlanner planner, QuestionWriter writer, EditIntent intents, QuestionEditor editor, QuestionReviewer reviewer,
                       QuestionExplainer explainer) {
        this.planner = planner;
        this.writer = writer;
        this.intents = intents;
        this.editor = editor;
        this.reviewer = reviewer;
        this.explainer = explainer;
    }

    /** The use stays held for the questions that follow under the same operationId; without them it goes back after ten minutes. */
    @PostMapping("/plan")
    Plan plan(@Valid @RequestBody ExamPlanner.Request r) { return planner.plan(r); }

    /** Runs up to 150 seconds. Fewer questions than asked for is not an error: missing says how many of which kind. */
    @PostMapping("/generate")
    Written generate(@Valid @RequestBody QuestionWriter.Request r) { return writer.write(r); }

    /** The use stays held for the edit that follows under the same operationId; GENERATE and REVIEW start an operation of their own. */
    @PostMapping("/intent")
    Intent intent(@Valid @RequestBody EditIntent.Request r) { return intents.read(r); }

    /** Runs up to 150 seconds. A question the model did not change is no error: untouched names it. */
    @PostMapping("/edit")
    Edited edit(@Valid @RequestBody QuestionEditor.Request r) { return editor.edit(r); }

    @PostMapping("/review")
    Reviewed review(@Valid @RequestBody QuestionReviewer.Request r) { return reviewer.review(r); }

    /** One question somebody has answered. The caller has checked that this person may see the right answer. */
    @PostMapping("/explain")
    Explained explain(@Valid @RequestBody QuestionExplainer.Request r) { return explainer.explain(r); }
}
