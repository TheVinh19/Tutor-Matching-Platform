package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.assessment.files.Blobs;
import vn.giasu.assessment.files.Blobs.FileRef;
import vn.giasu.assessment.files.Blobs.Use;
import vn.giasu.common.time.DemoJob;

class FilesPostgresTest extends CourseworkPostgresTest {
    @Autowired Blobs blobs;
    @Autowired TransactionTemplate tx;
    @Autowired List<DemoJob> jobs;
    private final UUID tutor = UUID.randomUUID();

    private DemoJob cleaning() { return jobs.stream().filter(j -> j.getClass().getSimpleName().startsWith("FileJobs")).findFirst().orElseThrow(); }

    private void old(String file) { jdbc.sql("UPDATE files SET created_at = app_now() - interval '25 hours' WHERE id = ?::uuid").param(file).update(); }

    private boolean kept(String file) { return jdbc.sql("SELECT data IS NOT NULL FROM files WHERE id = ?::uuid").param(file).query(Boolean.class).single(); }

    @Test
    void same_client_id_is_one_file() throws Exception {
        UUID client = UUID.randomUUID();
        String first = read(upload(tutor, "TUTOR", client, "a.pdf", PDF).andExpect(status().isCreated()), "$.id");
        assertEquals(first, read(upload(tutor, "TUTOR", client, "a.pdf", PDF).andExpect(status().isCreated()), "$.id"));
        call(get(CW + "/storage"), tutor, "TUTOR", null).andExpect(jsonPath("$.usedBytes").value(PDF.length)).andExpect(jsonPath("$.maxBytes").value(524288000));
        // Somebody else may use the same number.
        upload(UUID.randomUUID(), "LEARNER", client, "b.pdf", PDF).andExpect(status().isCreated());
    }

    @Test
    void parallel_uploads_never_pass_the_quota() throws Exception {
        call(put(CW + "/admin/quotas/" + tutor), admin, "ADMIN", "{\"maxBytes\":" + PDF.length * 3 + "}").andExpect(status().isOk());
        call(put(CW + "/admin/quotas/" + tutor), tutor, "TUTOR", "{\"maxBytes\":999999}").andExpect(status().isForbidden());
        List<Integer> codes = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            List<CompletableFuture<Integer>> all = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                all.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        return upload(tutor, "TUTOR", UUID.randomUUID(), "a.pdf", PDF).andReturn().getResponse().getStatus();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }, pool));
            }
            all.forEach(f -> codes.add(f.join()));
        }
        assertEquals(3, codes.stream().filter(c -> c == 201).count());
        assertEquals(7, codes.stream().filter(c -> c == 409).count());
    }

    @Test
    void strangers_staff_and_admins_get_404() throws Exception {
        String file = file(tutor, "TUTOR");
        call(get(CW + "/files/" + file), tutor, "TUTOR", null).andExpect(status().isOk()).andExpect(content().bytes(PDF))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        call(get(CW + "/files/" + file), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());
        call(get(CW + "/files/" + file + "/download"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        call(get(CW + "/files/" + file), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isForbidden());
        call(get(CW + "/files/" + file), admin, "ADMIN", null).andExpect(status().isForbidden());
        call(get(CW + "/files/" + UUID.randomUUID()), tutor, "TUTOR", null).andExpect(status().isNotFound());
        call(get(CW + "/files/" + file), null, null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void only_known_kinds_come_in() throws Exception {
        upload(tutor, "TUTOR", UUID.randomUUID(), "a.exe", "MZ".getBytes()).andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.message", Matchers.containsString("DOCX")));
        upload(tutor, "TUTOR", UUID.randomUUID(), "a.docx", "PK nothing".getBytes()).andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void a_file_nobody_used_is_gone_after_a_day() throws Exception {
        String unused = file(tutor, "TUTOR");
        String used = file(tutor, "TUTOR");
        String young = file(tutor, "TUTOR");
        doc(tutor, "Tài liệu", used);
        old(unused);
        old(used);
        cleaning().runDue();
        assertEquals(List.of(false, true, true), List.of(kept(unused), kept(used), kept(young)));
        call(get(CW + "/files/" + unused), tutor, "TUTOR", null).andExpect(status().isGone());
    }

    @Test
    void a_file_taken_into_use_while_purging_survives() throws Exception {
        String file = file(tutor, "TUTOR");
        CompletableFuture<Integer> purge = tx.execute(t -> {
            blobs.use(tutor, Use.TEMPLATE, UUID.randomUUID(), List.of(new FileRef(UUID.fromString(file), null)));
            CompletableFuture<Integer> other = CompletableFuture.supplyAsync(() -> blobs.purgeUnused(List.of(UUID.fromString(file))));
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return other;
        });
        assertEquals(0, purge.join());
        assertEquals(true, kept(file));
    }

    @Test
    void only_the_owner_can_attach_a_file() throws Exception {
        String file = file(tutor, "TUTOR");
        UUID other = UUID.randomUUID();
        call(post(CW + "/library/items"), other, "TUTOR", "{\"id\":\"%s\",\"kind\":\"DOC\",\"title\":\"x\",\"fileId\":\"%s\"}".formatted(UUID.randomUUID(), file)).andExpect(status().isNotFound());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM file_uses WHERE file_id = ?::uuid").param(file).query(Integer.class).single());
    }
}
