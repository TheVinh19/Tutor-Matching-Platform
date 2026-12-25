package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.questions.ExamPlanner.Plan;
import vn.giasu.ai.questions.QuestionWriter.Request;
import vn.giasu.ai.questions.QuestionWriter.Written;

/** For assessment-service (role SERVICE), which has checked who is asking and keeps the questions; nothing is stored here but the call log. */
@RestController
class QuestionController {
    private final ExamPlanner planner;
    private final QuestionWriter writer;

    QuestionController(ExamPlanner planner, QuestionWriter writer) {
        this.planner = planner;
        this.writer = writer;
    }

    /** The use stays held for the questions that follow under the same operationId; without them it goes back after ten minutes. */
    @PostMapping("/api/v1/ai/internal/questions/plan")
    Plan plan(@Valid @RequestBody ExamPlanner.Request r) { return planner.plan(r); }

    /** Runs up to 150 seconds. Fewer questions than asked for is not an error: missing says how many of which kind. */
    @PostMapping("/api/v1/ai/internal/questions/generate")
    Written generate(@Valid @RequestBody Request r) { return writer.write(r); }
}
