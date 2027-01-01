package vn.giasu.assessment.library;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import vn.giasu.assessment.files.Blobs.UsedFile;
import vn.giasu.assessment.library.Folders.Folder;
import vn.giasu.assessment.library.Library.Fields;
import vn.giasu.assessment.library.Library.Filter;
import vn.giasu.assessment.library.Library.Item;
import vn.giasu.assessment.library.Library.Page;
import vn.giasu.assessment.library.Library.Uses;

/** The library is private: only its tutor ever reads it here. */
@RestController
@PreAuthorize("hasRole('TUTOR')")
class LibraryController {
    private static final String CODE = "[A-Z0-9_]{2,32}";

    /** id: made by the browser. fileId for DOC, url for LINK, content for a template. inLibrary false: only for the class it is given to. */
    record ItemRequest(@NotNull UUID id, @NotNull @Pattern(regexp = "DOC|LINK|LESSON|HOMEWORK") String kind, UUID folderId, @NotBlank @Size(max = 160) String title,
                       @Size(max = 1000) String description, @Size(max = 300) String source, @Pattern(regexp = CODE) String subjectCode, @Pattern(regexp = CODE) String levelCode,
                       UUID topicId, @Size(max = 10) List<@NotNull @Size(max = 30) String> tags, Boolean inLibrary, UUID fileId,
                       @Size(max = 2000) @Pattern(regexp = Library.LINK) String url, JsonNode content) {}
    /** What is left out stays. subjectCode, levelCode and topicId go together; an empty code takes it away. */
    record ItemPatch(@NotNull Integer revision, @Size(max = 160) @Pattern(regexp = "(?s).*\\S.*") String title, @Size(max = 1000) String description, @Size(max = 300) String source,
                     @Pattern(regexp = CODE + "|") String subjectCode, @Pattern(regexp = CODE + "|") String levelCode, UUID topicId,
                     @Size(max = 10) List<@NotNull @Size(max = 30) String> tags, Boolean starred, JsonNode content) {}
    record VersionRequest(UUID fileId, @Size(max = 2000) @Pattern(regexp = Library.LINK) String url) {}
    record NewId(@NotNull UUID id) {}
    /** folderId empty: the top. */
    record Place(UUID folderId) {}
    record FolderRequest(@NotNull UUID id, @NotBlank @Size(max = 100) String name, UUID parentId) {}
    record FolderPatch(@Size(max = 100) @Pattern(regexp = "(?s).*\\S.*") String name, Boolean starred) {}

    private final Library library;
    private final Folders folders;

    LibraryController(Library library, Folders folders) {
        this.library = library;
        this.folders = folders;
    }

    /** folder: an id, or "top" for what is in no folder; left out, everything. */
    @GetMapping("/api/v1/coursework/library")
    Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String folder, @RequestParam(required = false) String kind,
              @RequestParam(required = false) String q, @RequestParam(required = false) String subject, @RequestParam(required = false) String level,
              @RequestParam(required = false) String tag, @RequestParam(defaultValue = "false") boolean starred, @RequestParam(defaultValue = "false") boolean trash,
              @RequestParam(defaultValue = "updated") String sort, @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page) {
        UUID in = folder == null || folder.equals("top") ? null : UUID.fromString(folder);
        return library.list(caller(jwt), new Filter(in, folder == null, kind, q, subject, level, tag, starred, trash, sort, page));
    }

    @GetMapping("/api/v1/coursework/library/items/{id}")
    Item get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return library.item(id, caller(jwt)); }

    /** The files the content of a template names; a file item has its own in version. */
    @GetMapping("/api/v1/coursework/library/items/{id}/files")
    List<UsedFile> files(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return library.files(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/library/items")
    @ResponseStatus(HttpStatus.CREATED)
    Item create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ItemRequest r) {
        Fields f = new Fields(r.title(), r.description(), r.source(), r.subjectCode(), r.levelCode(), r.topicId(), r.tags(), false);
        return library.create(caller(jwt), r.id(), r.kind(), r.folderId(), f, !Boolean.FALSE.equals(r.inLibrary()), r.fileId(), r.url(), r.content());
    }

    @PatchMapping("/api/v1/coursework/library/items/{id}")
    Item update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ItemPatch r) {
        return library.update(id, caller(jwt), r.revision(),
                new Fields(r.title(), r.description(), r.source(), r.subjectCode(), r.levelCode(), r.topicId(), r.tags(), r.starred()), r.content());
    }

    @PostMapping("/api/v1/coursework/library/items/{id}/move")
    Item move(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody Place r) { return library.move(id, caller(jwt), r.folderId()); }

    @PostMapping("/api/v1/coursework/library/items/{id}/versions")
    Item version(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody VersionRequest r) {
        return library.newVersion(id, caller(jwt), r.fileId(), r.url());
    }

    @PostMapping("/api/v1/coursework/library/items/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    Item copy(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody NewId r) { return library.copy(id, caller(jwt), r.id()); }

    @DeleteMapping("/api/v1/coursework/library/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void trash(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { library.trash(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/library/items/{id}/restore")
    Item restore(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return library.restore(id, caller(jwt)); }

    @PostMapping("/api/v1/coursework/library/items/{id}/purge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void purge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { library.purge(id, caller(jwt)); }

    @GetMapping("/api/v1/coursework/library/items/{id}/uses")
    Uses uses(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return library.uses(id, caller(jwt)); }

    @GetMapping("/api/v1/coursework/library/folders")
    List<Folder> folders(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "false") boolean trash) { return folders.list(caller(jwt), trash); }

    @PostMapping("/api/v1/coursework/library/folders")
    @ResponseStatus(HttpStatus.CREATED)
    Folder createFolder(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FolderRequest r) { return folders.create(caller(jwt), r.id(), r.name(), r.parentId()); }

    @PatchMapping("/api/v1/coursework/library/folders/{id}")
    Folder updateFolder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody FolderPatch r) { return folders.update(caller(jwt), id, r.name(), r.starred()); }

    @PostMapping("/api/v1/coursework/library/folders/{id}/move")
    Folder moveFolder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody Place r) { return folders.move(caller(jwt), id, r.folderId()); }

    @DeleteMapping("/api/v1/coursework/library/folders/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void trashFolder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { folders.trash(caller(jwt), id); }

    @PostMapping("/api/v1/coursework/library/folders/{id}/restore")
    Folder restoreFolder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { return folders.restore(caller(jwt), id); }

    @PostMapping("/api/v1/coursework/library/folders/{id}/purge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void purgeFolder(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) { folders.purge(caller(jwt), id); }

    private static UUID caller(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
