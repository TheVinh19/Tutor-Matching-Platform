package vn.giasu.ai.materials;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.ai.materials.MaterialWriter.Written;

/** For assessment-service (role SERVICE), which shows the draft to the tutor. */
@RestController
class MaterialController {
    private final MaterialWriter writer;

    MaterialController(MaterialWriter writer) { this.writer = writer; }

    /** Runs up to 160 seconds. */
    @PostMapping("/api/v1/ai/internal/materials/write")
    Written write(@Valid @RequestBody MaterialWriter.Request r) { return writer.write(r); }
}
