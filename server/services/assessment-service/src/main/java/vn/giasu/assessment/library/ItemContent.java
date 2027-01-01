package vn.giasu.assessment.library;

import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import vn.giasu.assessment.files.Blobs.FileRef;

/** Checks what is written into a template of one kind, and says which files it holds. */
public interface ItemContent {
    record Checked(JsonNode content, List<FileRef> files) {}

    /** LESSON or HOMEWORK. */
    String kind();

    /** Throws when the content is not valid. Unknown fields are dropped. */
    Checked check(JsonNode content, UUID tutor);
}
