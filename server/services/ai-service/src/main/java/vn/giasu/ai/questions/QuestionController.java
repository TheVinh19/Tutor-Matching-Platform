package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.questions.QuestionWriter.Request;
import vn.giasu.ai.questions.QuestionWriter.Written;

/** For assessment-service (role SERVICE), which has checked who is asking and keeps the questions; nothing is stored here but the call log. */
@RestController
class QuestionController {
    private final QuestionWriter writer;

    QuestionController(QuestionWriter writer) { this.writer = writer; }

    /** Runs up to 150 seconds. Fewer questions than asked for is not an error: missing says how many of which kind. */
    @PostMapping("/api/v1/ai/internal/questions/generate")
    Written generate(@Valid @RequestBody Request r) { return writer.write(r); }
}
