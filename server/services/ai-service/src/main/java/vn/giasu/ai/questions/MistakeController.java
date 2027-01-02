package vn.giasu.ai.questions;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.questions.MistakeAnalyst.Analysis;
import vn.giasu.ai.questions.SimilarWriter.Similar;

/** For assessment-service (role SERVICE), which has checked that this learner may see the answer. Nothing is stored here but numbers about the call. */
@RestController
@RequestMapping("/api/v1/ai/internal/mistakes")
class MistakeController {
    private final MistakeAnalyst analyst;
    private final SimilarWriter writer;

    MistakeController(MistakeAnalyst analyst, SimilarWriter writer) {
        this.analyst = analyst;
        this.writer = writer;
    }

    /** Runs up to two minutes. */
    @PostMapping("/analyse")
    Analysis analyse(@Valid @RequestBody MistakeAnalyst.Request r) { return analyst.analyse(r); }

    /** Runs up to two minutes. Fewer questions than asked for is not an error. */
    @PostMapping("/similar")
    Similar similar(@Valid @RequestBody SimilarWriter.Request r) { return writer.write(r); }
}
