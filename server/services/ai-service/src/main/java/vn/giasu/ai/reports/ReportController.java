package vn.giasu.ai.reports;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.reports.ReportWriter.Written;

/** For assessment-service (role SERVICE), which has worked out the numbers and keeps the report. */
@RestController
class ReportController {
    private final ReportWriter writer;

    ReportController(ReportWriter writer) { this.writer = writer; }

    /** Runs up to 160 seconds. */
    @PostMapping("/api/v1/ai/internal/reports/write")
    Written write(@Valid @RequestBody ReportWriter.Request r) { return writer.write(r); }
}
