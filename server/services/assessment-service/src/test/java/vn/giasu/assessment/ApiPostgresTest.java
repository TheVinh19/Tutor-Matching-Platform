package vn.giasu.assessment;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.common.security.JwtIssuer;

/**
 * Shared setup of the API tests: one real PostgreSQL and one Spring context for every subclass, booking and ai-service mocked. Skipped without Docker.
 * The data is shared too, so each test uses its own accounts and its own subject code.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = AssessmentApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false", "assessment.jobs.delay=86400000", "assessment.ai.threads=1"})
abstract class ApiPostgresTest {
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static { postgres.start(); } // not @Container: that would stop it after the first class while the cached context still uses it

    static final String API = "/api/v1/assessments";

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @MockitoBean BookingClient booking;
    @MockitoBean AiClient ai;
    MockMvc mvc;
    final UUID admin = UUID.randomUUID();
    private final Map<UUID, PlanSummary> plans = new LinkedHashMap<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        if (id != null) req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    static String body(ResultActions r) throws Exception { return r.andReturn().getResponse().getContentAsString(); }

    static <T> T read(ResultActions r, String path) throws Exception { return JsonPath.read(body(r), path); }

    static String json(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n"); }

    /** Call it again to change a period. A renewal is added after the period it continues. */
    void plan(UUID plan, UUID learner, UUID tutor, String subject, String status, UUID renewedFrom) {
        plans.put(plan, new PlanSummary(plan, learner, tutor, subject, "THCS", status, renewedFrom));
        for (PlanSummary p : plans.values()) {
            when(booking.plan(p.id())).thenReturn(p);
            when(booking.chain(p.id())).thenReturn(plans.values().stream().filter(x -> first(x).equals(first(p))).toList());
        }
    }

    private UUID first(PlanSummary p) { return p.renewedFrom() == null ? p.id() : first(plans.get(p.renewedFrom())); }

    /** Writes a draft for the period with `count` questions of the bank, assigns it and returns the exam id. */
    /** The tutor of the exam marks a question of the last attempt, with what is there on the screen. fields: "points":4 and more. */
    ResultActions mark(String exam, int position, String fields) throws Exception {
        record At(UUID tutor, UUID attempt, Integer version) {}
        At at = jdbc.sql("""
                SELECT e.tutor_id AS tutor, a.id AS attempt, (SELECT grade_version FROM attempt_items WHERE attempt_id = a.id AND position = ?) AS version
                FROM exams e JOIN attempts a ON a.exam_id = e.id WHERE e.id = ?::uuid ORDER BY a.no DESC LIMIT 1""").params(position, exam).query(At.class).single();
        return call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(API + "/exams/" + exam + "/attempts/" + at.attempt() + "/questions/" + position + "/grade"),
                at.tutor(), "TUTOR", "{\"version\":" + (at.version() == null ? 0 : at.version()) + "," + fields + "}");
    }

    /** The tutor hands the last attempt back; the reply is the result. */
    ResultActions handBack(String exam) throws Exception {
        record At(UUID tutor, UUID attempt) {}
        At at = jdbc.sql("SELECT e.tutor_id AS tutor, a.id AS attempt FROM exams e JOIN attempts a ON a.exam_id = e.id WHERE e.id = ?::uuid ORDER BY a.no DESC LIMIT 1").param(exam).query(At.class).single();
        return call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(API + "/exams/" + exam + "/attempts/" + at.attempt() + "/return"), at.tutor(), "TUTOR", null);
    }

    String assign(UUID plan, UUID tutor, String kind, int count) throws Exception {
        String draft = read(call(post(API + "/drafts"), tutor, "TUTOR", "{\"planId\":\"%s\",\"kind\":\"%s\",\"title\":\"Bài %s\"}".formatted(plan, kind, kind))
                .andExpect(status().isCreated()), "$.draft.id");
        int revision = read(call(post(API + "/drafts/" + draft + "/pick-from-bank"), tutor, "TUTOR", "{\"count\":" + count + "}")
                .andExpect(status().isOk()), "$.draft.revision");
        return read(call(post(API + "/drafts/" + draft + "/assign"), tutor, "TUTOR",
                "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"planId\":\"%s\",\"revision\":%d,\"shuffleOptions\":true}".formatted(plan, revision)).andExpect(status().isCreated()), "$.examId");
    }

    /** Creates a topic of the subject at level THCS and returns its id. */
    String topic(String subject, String name) throws Exception {
        return read(call(post(API + "/admin/topics"), admin, "ADMIN", """
                {"subjectCode":"%s","levelCode":"THCS","name":"%s"}""".formatted(subject, name)).andExpect(status().isCreated()), "$.id");
    }

    /** A CSV with `n` questions for the subject, topics "Đại số" and "Hình học" in turn, difficulty cycling 1..3. The right answer is A. */
    static String csv(String subject, int n) {
        StringBuilder sb = new StringBuilder("subject,level,topic,difficulty,content,a,b,c,d,correct,explanation,source\n");
        for (int i = 0; i < n; i++) {
            sb.append(subject).append(",THCS,").append(i % 2 == 0 ? "Đại số" : "Hình học").append(',').append(i % 3 + 1)
                    .append(",\"Câu ").append(i).append(": 2 + ").append(i).append(" = ?\",").append(i + 2).append(',').append(i + 3).append(',')
                    .append(i + 4).append(',').append(i + 5).append(",A,\"Cộng hai số được ").append(i + 2).append("\",Đề tự soạn\n");
        }
        return sb.toString();
    }

    ResultActions importCsv(String csv) throws Exception {
        return call(post(API + "/admin/questions/import"), admin, "ADMIN", "{\"csv\":\"" + json(csv) + "\"}");
    }

    /** Topics "Đại số" and "Hình học" plus `n` approved questions in the shared bank. */
    void bank(String subject, int n) throws Exception {
        topic(subject, "Đại số");
        topic(subject, "Hình học");
        importCsv(csv(subject, n)).andExpect(status().isOk());
    }
}
