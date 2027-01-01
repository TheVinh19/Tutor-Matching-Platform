package vn.giasu.care;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.care.Clients.CaseRef;
import vn.giasu.care.Clients.CaseState;
import vn.giasu.care.Clients.Links;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.security.StaffAccounts;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;

/** P18 support requests and FAQ on real PostgreSQL. The other services are mocked. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = CareApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "spring.kafka.listener.auto-startup=false"})
class CareApiPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @MockitoBean Clients clients;
    @MockitoBean Notifier notifier;
    @MockitoBean StaffAccounts accounts;
    @Autowired JsonMapper json;
    @Autowired PlatformTransactionManager transactions;
    MockMvc mvc;
    final UUID support = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(accounts.active(any())).thenReturn(true);
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        if (id != null) req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    static String id(ResultActions r) throws Exception { return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id"); }

    /** fields: more JSON fields of the request, or empty. */
    ResultActions create(UUID who, String role, String fields) throws Exception {
        return call(post("/api/v1/care/tickets"), who, role, "{\"clientId\":\"" + UUID.randomUUID() + "\",\"source\":\"CHAT\",\"body\":\"Nhờ hỗ trợ giúp\"" + (fields.isEmpty() ? "" : "," + fields) + "}");
    }
    String open(UUID who, String role, String fields) throws Exception { return id(create(who, role, fields).andExpect(status().isCreated())); }
    String claimed(UUID who, UUID staff, String fields) throws Exception {
        String id = open(who, "LEARNER", fields);
        step(id, "claim", staff, null).andExpect(status().isOk());
        return id;
    }
    ResultActions say(String id, UUID who, String role, String body) throws Exception { return say(id, who, role, UUID.randomUUID(), body, false); }
    ResultActions say(String id, UUID who, String role, UUID clientId, String body, boolean ask) throws Exception {
        return call(post("/api/v1/care/tickets/" + id + "/messages"), who, role, "{\"clientId\":\"%s\",\"body\":\"%s\",\"waitForUser\":%s}".formatted(clientId, body, ask));
    }
    /** A staff step that carries the current version; fields as in create. */
    ResultActions step(String id, String name, UUID staff, String fields) throws Exception {
        return call(post("/api/v1/care/support/tickets/" + id + "/" + name), staff, "SUPPORT", fields == null ? null : "{\"version\":" + version(id) + (fields.isEmpty() ? "" : "," + fields) + "}");
    }
    ResultActions author(String id, String name, UUID who, String json) throws Exception { return call(post("/api/v1/care/tickets/" + id + "/" + name), who, "LEARNER", json); }
    ResultActions resolve(String id, UUID staff) throws Exception { return step(id, "resolve", staff, "\"category\":\"TECHNICAL\",\"lastMessageId\":" + lastMessage(id)); }
    ResultActions thread(String id, UUID who, String role) throws Exception { return call(get("/api/v1/care/tickets/" + id + "/messages"), who, role, null); }
    <T> T value(String column, String id, Class<T> type) { return jdbc.sql("SELECT " + column + " FROM tickets WHERE id = ?").param(UUID.fromString(id)).query(type).optional().orElse(null); }
    int version(String id) { return value("version", id, Integer.class); }
    String state(String id) { return value("status", id, String.class); }
    long lastMessage(String id) { return jdbc.sql("SELECT max(id) FROM ticket_messages WHERE ticket_id = ?").param(UUID.fromString(id)).query(Long.class).single(); }
    void set(String id, String columns) { jdbc.sql("UPDATE tickets SET " + columns + " WHERE id = ?").param(UUID.fromString(id)).update(); }
    void staff(UUID id, String seen) {
        jdbc.sql("INSERT INTO support_staff (account_id, name, accepting, last_seen_at) VALUES (?, ?, true, now() - cast(? AS interval)) "
                + "ON CONFLICT (account_id) DO UPDATE SET last_seen_at = excluded.last_seen_at, accepting = true").params(id, "cskh-" + id, seen).update();
    }

    @Test
    void oneConversationFromFirstMessageToRating() throws Exception { // TH-08, TH-15
        UUID learner = UUID.randomUUID();
        String id = open(learner, "LEARNER", "");
        call(get("/api/v1/care/tickets/" + id), learner, "LEARNER", null).andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.category").value("OTHER")).andExpect(jsonPath("$.subject").value("Nhờ hỗ trợ giúp"))
                .andExpect(jsonPath("$.code").value(matchesPattern("HT-\\d{6}"))).andExpect(jsonPath("$.replyDueAt").isNotEmpty());
        // Somebody else's request does not exist.
        for (String path : new String[] { "", "/messages" }) call(get("/api/v1/care/tickets/" + id + path), UUID.randomUUID(), "LEARNER", null).andExpect(status().isNotFound());
        say(id, UUID.randomUUID(), "TUTOR", "Xin chào").andExpect(status().isNotFound());
        call(get("/api/v1/care/support/tickets"), learner, "LEARNER", null).andExpect(status().isForbidden());

        say(id, support, "SUPPORT", "Chào bạn").andExpect(status().isForbidden()); // nobody answers without taking it
        step(id, "claim", support, null).andExpect(status().isOk()).andExpect(jsonPath("$.summary.status").value("IN_PROGRESS"));
        say(id, support, "SUPPORT", "Bạn gửi ảnh lỗi giúp mình nhé").andExpect(status().isOk());
        say(id, support, "SUPPORT", "Mình chờ bạn").andExpect(status().isOk());
        verify(notifier, times(1)).send(eq(learner), eq("TICKET_REPLIED"), anyString(), anyString(), eq("TICKET"), eq(UUID.fromString(id))); // not one per line
        assertNull(value("reply_due_at", id, OffsetDateTime.class));
        call(patch("/api/v1/care/support/tickets/" + id), support, "SUPPORT", "{\"version\":" + version(id) + ",\"subject\":\"Lỗi micro\",\"category\":\"TECHNICAL\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.category").value("TECHNICAL"));

        UUID ask = UUID.randomUUID();
        long asked = JsonPath.<Integer>read(say(id, support, "SUPPORT", ask, "Bạn dùng máy gì?", true).andReturn().getResponse().getContentAsString(), "$.id");
        assertEquals("WAITING_USER", state(id));
        // The same sending again gives the same message.
        say(id, support, "SUPPORT", ask, "Bạn dùng máy gì?", true).andExpect(jsonPath("$.id").value(asked));
        say(id, learner, "LEARNER", ask, "Mượn mã", false).andExpect(status().isConflict());
        say(id, learner, "LEARNER", "Máy tính bảng").andExpect(status().isOk());
        assertEquals("IN_PROGRESS", state(id));
        OffsetDateTime due = value("reply_due_at", id, OffsetDateTime.class);
        say(id, learner, "LEARNER", "Còn đó không ạ").andExpect(status().isOk());
        assertEquals(due, value("reply_due_at", id, OffsetDateTime.class)); // writing again does not push it back

        step(id, "resolve", support, "\"category\":\"TECHNICAL\",\"lastMessageId\":" + asked).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NEW_MESSAGE"));
        call(post("/api/v1/care/support/tickets/" + id + "/resolve"), support, "SUPPORT", "{\"version\":0,\"category\":\"TECHNICAL\",\"lastMessageId\":" + lastMessage(id) + "}")
                .andExpect(jsonPath("$.code").value("STALE"));
        resolve(id, support).andExpect(status().isOk());
        say(id, learner, "LEARNER", "Cảm ơn").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS")); // thanks do not reopen
        author(id, "reopen", learner, "{\"reason\":\" \"}").andExpect(status().isBadRequest());
        author(id, "reopen", learner, "{\"reason\":\"Vẫn lỗi\"}").andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        assertEquals(support, value("assignee_id", id, UUID.class));
        assertEquals(1, value("reopen_count", id, Integer.class));
        resolve(id, support).andExpect(status().isOk());

        String rating = "{\"stars\":%d,\"comment\":\"Trả lời cộc lốc\",\"badAttitude\":true}";
        call(put("/api/v1/care/tickets/" + id + "/rating"), learner, "LEARNER", rating.formatted(2)).andExpect(status().isOk());
        call(put("/api/v1/care/tickets/" + id + "/rating"), UUID.randomUUID(), "LEARNER", rating.formatted(5)).andExpect(status().isNotFound());
        call(put("/api/v1/care/tickets/" + id + "/rating"), learner, "LEARNER", rating.formatted(6)).andExpect(status().isBadRequest());
        call(get("/api/v1/care/admin/ratings"), UUID.randomUUID(), "ADMIN", null).andExpect(jsonPath("$[*].ticketId", hasItem(id)));
        call(get("/api/v1/care/admin/ratings"), support, "SUPPORT", null).andExpect(status().isForbidden());
        thread(id, support, "SUPPORT").andExpect(content().string(not(containsString("cộc lốc")))); // staff do not see the complaint
        author(id, "close", learner, null).andExpect(jsonPath("$.status").value("CLOSED"));
        author(id, "reopen", learner, "{\"reason\":\"Nữa\"}").andExpect(status().isConflict());
        String next = open(learner, "LEARNER", "\"previousId\":\"" + id + "\"");
        create(UUID.randomUUID(), "LEARNER", "\"previousId\":\"" + id + "\"").andExpect(status().isNotFound());
        create(learner, "LEARNER", "\"category\":\"EXAM\",\"previousId\":\"" + next + "\"").andExpect(status().isNotFound()); // still open
    }

    @Test
    void authorNeverReceivesNotesStaffIdsOrEvents() throws Exception { // TH-09
        UUID learner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        staff(other, "0 seconds");
        String id = claimed(learner, support, "");
        call(post("/api/v1/care/support/tickets/" + id + "/notes"), support, "SUPPORT", "{\"note\":\"BI MAT\"}").andExpect(status().isOk());
        step(id, "transfer", support, "\"toStaffId\":\"" + other + "\"").andExpect(status().isBadRequest()); // a hand-over note is required
        step(id, "transfer", support, "\"toStaffId\":\"" + other + "\",\"note\":\"BI MAT ban giao\"").andExpect(status().isOk());
        say(id, support, "SUPPORT", "Tôi vẫn trả lời").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ASSIGNEE"));
        thread(id, support, "SUPPORT").andExpect(status().isForbidden());
        say(id, other, "SUPPORT", "Mình tiếp nhận nhé").andExpect(status().isOk());
        step(id, "escalate", other, "\"summary\":\"BI MAT cho admin\"").andExpect(jsonPath("$.summary.adminWait").value("ANSWER"));
        call(get("/api/v1/care/support/tickets?view=ADMIN"), UUID.randomUUID(), "ADMIN", null).andExpect(jsonPath("$[*].id", hasItem(id)));
        String answer = "{\"version\":" + version(id) + ",\"note\":\"BI MAT tra loi\"}";
        call(post("/api/v1/care/admin/tickets/" + id + "/answer"), other, "SUPPORT", answer).andExpect(status().isForbidden());
        call(post("/api/v1/care/admin/tickets/" + id + "/answer"), UUID.randomUUID(), "ADMIN", answer).andExpect(jsonPath("$.summary.status").value("IN_PROGRESS"));
        assertNotNull(value("reply_due_at", id, OffsetDateTime.class));
        thread(id, other, "SUPPORT").andExpect(jsonPath("$.events[*].action", hasItems("CLAIMED", "NOTE", "TRANSFERRED", "ESCALATED", "ADMIN_ANSWERED")));
        for (String path : new String[] { "/" + id, "/" + id + "/messages", "/me" }) {
            call(get("/api/v1/care/tickets" + path), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(content().string(not(containsString("BI MAT"))))
                    .andExpect(content().string(not(containsString(support.toString())))).andExpect(content().string(not(containsString(other.toString()))))
                    .andExpect(content().string(not(containsString("events"))));
        }
    }

    @Test
    void whatStaffTypeIsSearchedByAFormOnly() throws Exception {
        String url = "/api/v1/care/support/tickets", found = open(UUID.randomUUID(), "LEARNER", "\"category\":\"TECHNICAL\",\"subject\":\"Camera xanh lá\"");
        String other = open(UUID.randomUUID(), "LEARNER", "\"category\":\"TECHNICAL\",\"subject\":\"Loa rè\"");
        call(post(url + "/search").contentType(MediaType.APPLICATION_FORM_URLENCODED).content("q=camera+XANH&category=TECHNICAL"), support, "SUPPORT", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.contains(found)));
        call(get(url).param("q", "camera xanh"), support, "SUPPORT", null).andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItems(found, other))); // not read from a URL
        call(post(url + "/search?q=camera"), support, "SUPPORT", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SEARCH_IN_URL"));
        for (String role : List.of("LEARNER", "TUTOR")) call(post(url + "/search").param("q", "camera"), UUID.randomUUID(), role, null).andExpect(status().isForbidden());
    }

    @Test
    void queueGoesByPriorityThenTimeAndOnlyOneTakesARequest() throws Exception { // TH-04, TH-05
        jdbc.sql("UPDATE tickets SET status = 'CLOSED' WHERE status = 'NEW'").update();
        UUID third = UUID.randomUUID();
        String normal = open(UUID.randomUUID(), "LEARNER", "\"category\":\"TECHNICAL\"");
        String later = open(third, "LEARNER", "\"category\":\"TECHNICAL\"");
        String money = open(UUID.randomUUID(), "LEARNER", "\"category\":\"REFUND\"");
        assertEquals(List.of(money, normal, later), JsonPath.read(call(get("/api/v1/care/support/tickets?view=QUEUE"), support, "SUPPORT", null).andReturn().getResponse().getContentAsString(), "$[*].id"));
        thread(later, third, "LEARNER").andExpect(jsonPath("$.waitingAhead").value(2));

        Map<Integer, Integer> results = new ConcurrentHashMap<>();
        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) both.submit(() -> results.merge(step(money, "claim", UUID.randomUUID(), null).andReturn().getResponse().getStatus(), 1, Integer::sum));
        }
        assertEquals(Map.of(200, 1, 409, 1), results);
        assertEquals(1, jdbc.sql("SELECT count(*) FROM ticket_events WHERE ticket_id = ? AND action = 'CLAIMED'").param(UUID.fromString(money)).query(Integer.class).single());
    }

    @Test
    void takenOverOnlyFromSomebodyGoneForTenMinutes() throws Exception { // TH-06
        UUID gone = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        String id = claimed(learner, gone, "");
        staff(gone, "9 minutes");
        step(id, "takeover", support, "").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANNOT_TAKE_OVER"));
        thread(id, support, "SUPPORT").andExpect(status().isForbidden());
        staff(gone, "11 minutes");
        thread(id, support, "SUPPORT").andExpect(status().isOk());
        step(id, "takeover", support, "").andExpect(status().isOk()).andExpect(jsonPath("$.summary.assigneeId").value(support.toString()));
        thread(id, support, "SUPPORT").andExpect(jsonPath("$.messages[0].body").value("Nhờ hỗ trợ giúp"));
        // Nothing owed: nothing to take over.
        String quiet = claimed(UUID.randomUUID(), gone, "");
        say(quiet, gone, "SUPPORT", "Xong rồi nhé");
        staff(gone, "2 hours");
        step(quiet, "takeover", support, "").andExpect(status().isConflict());
    }

    @Test
    void sentTwiceIsOneRequestAndASimilarOneIsPointedOut() throws Exception { // TH-10, limits
        UUID learner = UUID.randomUUID();
        String body = "{\"clientId\":\"" + UUID.randomUUID() + "\",\"source\":\"WEB\",\"category\":\"EXAM\",\"subject\":\"Điểm\",\"body\":\"Sai điểm\"}";
        List<ResultActions> both = atOnce(() -> call(post("/api/v1/care/tickets"), learner, "LEARNER", body));
        for (ResultActions r : both) r.andExpect(status().isCreated());
        String made = id(both.getFirst());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM tickets WHERE author_id = ?").param(learner).query(Integer.class).single());
        create(learner, "LEARNER", "\"category\":\"EXAM\"").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SIMILAR_OPEN"))
                .andExpect(jsonPath("$.details.id").value(made));
        create(learner, "LEARNER", "\"category\":\"EXAM\",\"force\":true").andExpect(status().isCreated());
        for (String category : new String[] { "AI", "PROFILE", "SCHEDULE" }) open(learner, "LEARNER", "\"category\":\"" + category + "\"");
        create(learner, "LEARNER", "\"category\":\"ACCOUNT\"").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_OPEN"));
        set(made, "status = 'RESOLVED', resolved_at = now()");
        jdbc.sql("INSERT INTO tickets (id, author_id, author_role, category, subject) VALUES (?, ?, 'LEARNER', 'ACCOUNT', 'x')").params(UUID.randomUUID(), learner).update();
        author(made, "reopen", learner, "{\"reason\":\"Vẫn lỗi\"}").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_OPEN"));
        assertEquals("RESOLVED", state(made));
        jdbc.sql("UPDATE tickets SET status = 'CLOSED' WHERE author_id = ?").param(learner).update();
        create(learner, "LEARNER", "\"category\":\"ACCOUNT\"").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void linksOfOthersAreRefusedAndNothingIsStored() throws Exception { // TH-22
        UUID learner = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        when(clients.links(learner, plan, session, null)).thenThrow(new ApiException(HttpStatus.NOT_FOUND, "LINK_NOT_FOUND", "Không tìm thấy"));
        create(learner, "LEARNER", "\"planId\":\"" + plan + "\",\"sessionId\":\"" + session + "\"").andExpect(status().isNotFound());
        call(post("/api/v1/care/tickets"), learner, "LEARNER", "{\"clientId\":\"" + UUID.randomUUID() + "\",\"source\":\"CHATBOT\",\"body\":\"x\"}").andExpect(status().isBadRequest());
        create(learner, "LEARNER", "\"category\":\"PAYOUT\"").andExpect(status().isNotFound());
        create(learner, "LEARNER", "\"category\":\"FEEDBACK\"").andExpect(status().isBadRequest());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM tickets WHERE author_id = ?").param(learner).query(Integer.class).single());
        // A lesson alone brings its period.
        when(clients.links(learner, null, session, null)).thenReturn(new Links(plan, session, null));
        create(learner, "LEARNER", "\"sessionId\":\"" + session + "\"").andExpect(jsonPath("$.planId").value(plan.toString()));
    }

    /** A request in charge of support about a lesson, with the text of a case waiting for the author. */
    String drafted(UUID learner, UUID session) throws Exception {
        when(clients.links(learner, null, session, null)).thenReturn(new Links(UUID.randomUUID(), session, null));
        String id = claimed(learner, support, "\"category\":\"ABSENCE\",\"sessionId\":\"" + session + "\"");
        step(id, "case-draft", support, "\"reason\":\"Gia sư không đến buổi học\"").andExpect(status().isOk());
        return id;
    }
    ResultActions confirm(String id, UUID learner) throws Exception { return author(id, "case/confirm", learner, "{\"version\":" + version(id) + "}"); }

    @Test
    void caseOpensOnlyWithTheTextTheAuthorAgreedTo() throws Exception { // TH-11, TH-12, TH-20
        UUID learner = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        String id = drafted(learner, session);
        verify(clients, never()).caseFromTicket(any(), any(), any(), any());
        thread(id, learner, "LEARNER").andExpect(jsonPath("$.caseDraft").value("Gia sư không đến buổi học"));
        int shown = version(id);
        author(id, "case/decline", learner, "{\"version\":" + shown + "}").andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        step(id, "case-draft", support, "\"reason\":\"Nội dung khác\"").andExpect(status().isOk());
        author(id, "case/confirm", learner, "{\"version\":" + shown + "}").andExpect(jsonPath("$.code").value("STALE")); // the old tab
        verify(clients, never()).caseFromTicket(any(), any(), any(), any());

        UUID caseId = UUID.randomUUID();
        when(clients.caseFromTicket(UUID.fromString(id), learner, session, "Nội dung khác")).thenAnswer(call -> {
            // While booking works, nobody else can change what was agreed to.
            step(id, "case-draft", support, "\"reason\":\"Sửa trộm\"").andExpect(status().isConflict());
            author(id, "case/decline", learner, "{\"version\":" + version(id) + "}").andExpect(jsonPath("$.code").value("CASE_CONFIRMING"));
            return new CaseRef(caseId, "OPEN");
        });
        confirm(id, learner).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING_ADMIN")).andExpect(jsonPath("$.caseId").value(caseId.toString()));
        confirm(id, learner).andExpect(status().isOk());
        verify(clients, times(1)).caseFromTicket(any(), any(), any(), any());

        // Decided, twice the same event, appealed, decided again: always what booking says now.
        when(clients.caseStatuses(List.of(caseId))).thenReturn(List.of(new CaseState(caseId, "DECIDED")));
        String event = "{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"CaseDecided\",\"payload\":{\"caseId\":\"" + caseId + "\"}}";
        listen(event);
        assertEquals("IN_PROGRESS", state(id));
        int decided = version(id);
        listen(event);
        assertEquals(decided, version(id));
        when(clients.caseStatuses(List.of(caseId))).thenReturn(List.of(new CaseState(caseId, "APPEALED")));
        listen(event.replaceFirst("\"eventId\":\"[^\"]+\"", "\"eventId\":\"" + UUID.randomUUID() + "\"").replace("CaseDecided", "CaseAppealed"));
        assertEquals("WAITING_ADMIN", state(id));
        listen("{\"eventId\":\"" + UUID.randomUUID() + "\",\"type\":\"PlanConfirmed\",\"payload\":{}}"); // others are not even recorded
        assertEquals(2, jdbc.sql("SELECT count(*) FROM processed_events").query(Integer.class).single());
        resolve(id, support).andExpect(status().isConflict());
        when(clients.caseStatuses(any())).thenReturn(List.of(new CaseState(caseId, "DECIDED")));
        ReflectionTestUtils.invokeMethod(context.getBean("caseSync"), "reconcile"); // the event was lost
        assertEquals("IN_PROGRESS", state(id));

        // An appeal comes in while the job still waits for its older answer: the older one is dropped.
        set(id, "case_status = 'OPEN', status = 'WAITING_ADMIN', admin_wait = 'CASE'");
        when(clients.caseStatuses(any())).thenAnswer(call -> {
            set(id, "case_status = 'APPEALED', version = version + 1");
            return List.of(new CaseState(caseId, "DECIDED"));
        });
        ReflectionTestUtils.invokeMethod(context.getBean("caseSync"), "reconcile");
        assertEquals("APPEALED", value("case_status", id, String.class));
        assertEquals("WAITING_ADMIN", state(id));
        String late = event.replaceFirst("\"eventId\":\"[^\"]+\"", "\"eventId\":\"" + UUID.randomUUID() + "\"");
        assertThrows(IllegalStateException.class, () -> listen(late)); // Kafka brings it again
        doReturn(List.of(new CaseState(caseId, "DECIDED"))).when(clients).caseStatuses(any());
        listen(late);
        assertEquals("IN_PROGRESS", state(id));
        resolve(id, support).andExpect(status().isOk());

        // Appealed after the request was resolved, then reopened: it waits for the admin, and goes on once decided.
        doReturn(List.of(new CaseState(caseId, "APPEALED"))).when(clients).caseStatuses(any());
        listen(event.replaceFirst("\"eventId\":\"[^\"]+\"", "\"eventId\":\"" + UUID.randomUUID() + "\""));
        assertEquals("RESOLVED", state(id));
        author(id, "reopen", learner, "{\"reason\":\"Tôi đã kháng nghị\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING_ADMIN"));
        assertNull(value("reply_due_at", id, java.time.OffsetDateTime.class));
        doReturn(List.of(new CaseState(caseId, "DECIDED"))).when(clients).caseStatuses(any());
        ReflectionTestUtils.invokeMethod(context.getBean("caseSync"), "reconcile");
        assertEquals("IN_PROGRESS", state(id));
    }

    void listen(String event) { ReflectionTestUtils.invokeMethod(context.getBean("caseSync"), "on", event); }

    @Test
    void decidedCaseIsRefusedAndALostAnswerIsAskedForAgain() throws Exception { // TH-13, TH-21
        UUID learner = UUID.randomUUID();
        String refused = drafted(learner, UUID.randomUUID());
        when(clients.caseFromTicket(eq(UUID.fromString(refused)), any(), any(), any())).thenThrow(new ApiException(HttpStatus.CONFLICT, "CASE_DECIDED", "Hãy kháng nghị."));
        confirm(refused, learner).andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.caseId").isEmpty());
        thread(refused, learner, "LEARNER").andExpect(jsonPath("$.caseDraft").isEmpty()).andExpect(jsonPath("$.messages[-1:].body", hasItem("Chưa mở được vụ việc. Hãy kháng nghị.")));

        UUID other = UUID.randomUUID();
        String lost = drafted(other, UUID.randomUUID());
        when(clients.caseFromTicket(eq(UUID.fromString(lost)), any(), any(), any())).thenThrow(new ResourceAccessException("timeout")).thenReturn(new CaseRef(UUID.randomUUID(), "OPEN"));
        confirm(lost, other).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING_USER"));
        thread(lost, other, "LEARNER").andExpect(jsonPath("$.caseConfirming").value(true));
        set(lost, "case_confirming_at = now() - interval '2 minutes'");
        ReflectionTestUtils.invokeMethod(context.getBean("caseSync"), "reconcile");
        assertEquals("WAITING_ADMIN", state(lost));
    }

    @Test
    void lookupsFollowPersonStateAndCategoryAndAreLogged() throws Exception { // TH-16, TH-24
        UUID learner = UUID.randomUUID();
        String id = claimed(learner, support, "\"category\":\"TECHNICAL\"");
        String path = "/api/v1/care/support/tickets/" + id + "/context?section=";
        when(clients.account(learner)).thenReturn(json.readTree("{\"fullName\":\"An\"}"));
        call(get(path + "ACCOUNT"), support, "SUPPORT", null).andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("An"));
        call(get(path + "PAYMENTS"), support, "SUPPORT", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SECTION_NOT_ALLOWED"));
        call(get(path + "ACCOUNT"), UUID.randomUUID(), "SUPPORT", null).andExpect(jsonPath("$.code").value("NOT_ASSIGNEE"));
        call(get(path + "ACCOUNT"), learner, "LEARNER", null).andExpect(status().isForbidden());
        verify(clients, never()).charges(any(), any(), any());
        resolve(id, support).andExpect(status().isOk());
        call(get(path + "ACCOUNT"), support, "SUPPORT", null).andExpect(jsonPath("$.code").value("LOOKUP_CLOSED"));
        verify(clients, times(1)).account(any());
        call(get("/api/v1/care/admin/access-log?ticketId=" + id), UUID.randomUUID(), "ADMIN", null).andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.allowed == true)].length()", hasSize(1)));
        call(get("/api/v1/care/admin/access-log"), support, "SUPPORT", null).andExpect(status().isForbidden());
    }

    @Test
    void filesArePrivateCheckedAndLimited() throws Exception { // TH-18, TH-25
        UUID learner = UUID.randomUUID();
        String id = claimed(learner, support, "");
        byte[] pdf = "%PDF-1.7 noi dung".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID once = UUID.randomUUID();
        String file = JsonPath.read(upload(id, learner, once, "biên lai.pdf", pdf).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.file.id");
        upload(id, learner, once, "biên lai.pdf", pdf).andExpect(status().isOk()).andExpect(jsonPath("$.file.id").value(file));
        upload(id, learner, UUID.randomUUID(), "virus.pdf", "MZ".getBytes()).andExpect(status().isUnsupportedMediaType());
        upload(id, learner, UUID.randomUUID(), "to.pdf", java.util.Arrays.copyOf(pdf, 10 * 1024 * 1024 + 1)).andExpect(status().isContentTooLarge());
        upload(id, UUID.randomUUID(), UUID.randomUUID(), "a.pdf", pdf).andExpect(status().isNotFound());
        call(get("/api/v1/care/files/" + file), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(content().bytes(pdf))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Content-Disposition", startsWith("attachment")));
        call(get("/api/v1/care/files/" + file), support, "SUPPORT", null).andExpect(status().isOk());
        call(get("/api/v1/care/files/" + file), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isForbidden());
        call(get("/api/v1/care/files/" + file), UUID.randomUUID(), "TUTOR", null).andExpect(status().isNotFound());

        Object files = context.getBean(vn.giasu.care.tickets.Files.class);
        Object before = ReflectionTestUtils.getField(files, "maxTotal");
        ReflectionTestUtils.setField(files, "maxTotal", 1L);
        try {
            upload(id, learner, UUID.randomUUID(), "b.pdf", pdf).andExpect(status().isInsufficientStorage()).andExpect(jsonPath("$.code").value("STORAGE_FULL"));
            say(id, learner, "LEARNER", "Vẫn nhắn được").andExpect(status().isOk());
        } finally {
            ReflectionTestUtils.setField(files, "maxTotal", before);
        }
        assertEquals(1, jdbc.sql("SELECT count(*) FROM ticket_files WHERE ticket_id = ?").param(UUID.fromString(id)).query(Integer.class).single());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM ticket_messages WHERE body = 'b.pdf'").query(Integer.class).single());
    }

    /** CS-16: 90 days after the last of three: the request, its period and the cases of that period are over. */
    @Test
    void filesLoseTheirContentNinetyDaysAfterEverythingIsOver() throws Exception {
        UUID learner = UUID.randomUUID(), plan = UUID.randomUUID();
        when(clients.links(any(), eq(plan), any(), any())).thenReturn(new Links(plan, null, null));
        String linked = claimed(learner, support, "\"planId\":\"" + plan + "\"");
        String alone = claimed(UUID.randomUUID(), support, "");
        String old = claimed(UUID.randomUUID(), support, "");
        for (String id : List.of(linked, alone, old)) upload(id, support, UUID.randomUUID(), "biên lai.pdf", "%PDF-1.7".getBytes()).andExpect(status().isOk());
        DemoJob job = context.getBean(DemoJob.class);

        job.afterJump();
        assertEquals(List.of(true, true, true), List.of(kept(linked), kept(alone), kept(old))); // still open
        for (String id : List.of(linked, alone, old)) set(id, "status = 'CLOSED', closed_at = app_now() - interval '89 days'");
        job.afterJump();
        assertEquals(List.of(true, true, true), List.of(kept(linked), kept(alone), kept(old)));

        for (String id : List.of(linked, alone, old)) set(id, "closed_at = app_now() - interval '91 days'");
        set(old, "case_id = gen_random_uuid()"); // a case, but not of which period
        doThrow(new ResourceAccessException("down")).when(clients).settledPlans(any());
        job.afterJump();
        assertEquals(List.of(true, true), List.of(kept(linked), kept(old)));
        doReturn(Map.of()).when(clients).settledPlans(any()); // the period runs, or a case waits for its decision
        job.afterJump();
        assertEquals(List.of(true, false, true), List.of(kept(linked), kept(alone), kept(old)));
        doReturn(Map.of(plan, OffsetDateTime.now().minusDays(89))).when(clients).settledPlans(any()); // appealed and decided again since
        job.afterJump();
        assertEquals(true, kept(linked));
        doReturn(Map.of(plan, OffsetDateTime.now().minusDays(91))).when(clients).settledPlans(any());
        job.afterJump();
        assertEquals(List.of(false, true), List.of(kept(linked), kept(old)));

        String file = JsonPath.read(thread(linked, learner, "LEARNER").andExpect(jsonPath("$.messages[2].file.name").value("biên lai.pdf")).andExpect(jsonPath("$.messages[2].file.size").value(8))
                .andExpect(jsonPath("$.messages[2].file.purgedAt").isNotEmpty()).andReturn().getResponse().getContentAsString(), "$.messages[2].file.id");
        call(get("/api/v1/care/files/" + file), learner, "LEARNER", null).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("FILE_PURGED"));
    }

    boolean kept(String id) { return jdbc.sql("SELECT data IS NOT NULL AND purged_at IS NULL FROM ticket_files WHERE ticket_id = ?").param(UUID.fromString(id)).query(Boolean.class).single(); }

    /** CS-14: the words of both sides and nothing else, for whoever is in charge. */
    @Test
    void aiReadsOnlyTheWordsAndOnlyForTheStaffInCharge() throws Exception {
        UUID learner = UUID.randomUUID();
        when(clients.accountName(learner, "LEARNER")).thenReturn(null, "Nguyễn Văn An"); // given after the request was opened
        String id = claimed(learner, support, "\"category\":\"REFUND\",\"subject\":\"TIEU DE\"");
        call(post("/api/v1/care/support/tickets/" + id + "/notes"), support, "SUPPORT", "{\"note\":\"BI MAT\"}").andExpect(status().isOk());
        upload(id, learner, UUID.randomUUID(), "bien-lai.pdf", "%PDF-1.7".getBytes()).andExpect(status().isOk());
        say(id, support, "SUPPORT", "Mình kiểm tra nhé").andExpect(status().isOk());
        String path = "/api/v1/care/internal/tickets/" + id + "/transcript?staffId=";
        call(get(path + support), UUID.randomUUID(), "SERVICE", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.keys()", containsInAnyOrder("category", "status", "authorRole", "authorName", "categories", "messages")))
                .andExpect(jsonPath("$.messages[*].role", contains("LEARNER", "SUPPORT"))).andExpect(jsonPath("$.messages[*].text", contains("Nhờ hỗ trợ giúp", "Mình kiểm tra nhé")))
                .andExpect(jsonPath("$.authorName").value("Nguyễn Văn An")).andExpect(jsonPath("$.categories", hasItem("REFUND"))).andExpect(jsonPath("$.categories", not(hasItem("PAYOUT"))));
        call(get(path + UUID.randomUUID()), UUID.randomUUID(), "SERVICE", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ASSIGNEE"));
        call(get(path + support), support, "SUPPORT", null).andExpect(status().isForbidden());

        // Passed on while the words are being read: whoever had it before gets nothing.
        try (ExecutorService reader = Executors.newSingleThreadExecutor()) {
            Future<ResultActions> read = new TransactionTemplate(transactions).execute(s -> {
                set(id, "assignee_id = gen_random_uuid()");
                Future<ResultActions> started = reader.submit(() -> call(get(path + support), UUID.randomUUID(), "SERVICE", null));
                while (!started.isDone() && jdbc.sql("SELECT count(*) FROM pg_locks WHERE NOT granted").query(Integer.class).single() == 0) Thread.onSpinWait();
                return started;
            });
            read.get().andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ASSIGNEE"));
        }
    }

    ResultActions upload(String id, UUID who, UUID clientId, String name, byte[] data) throws Exception {
        return mvc.perform(multipart("/api/v1/care/tickets/" + id + "/files").file(new MockMultipartFile("file", name, "application/octet-stream", data)).param("clientId", clientId.toString())
                .header("Authorization", "Bearer " + issuer.issue(who, who.equals(support) ? "SUPPORT" : "LEARNER", "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    @Test
    void silenceResolvesAndThenClosesARequest() throws Exception {
        UUID learner = UUID.randomUUID();
        String id = claimed(learner, support, "");
        say(id, support, "SUPPORT", UUID.randomUUID(), "Bạn xác nhận giúp mình", true);
        DemoJob job = context.getBean(DemoJob.class);
        job.runDue();
        assertEquals("WAITING_USER", state(id));
        set(id, "waiting_since = app_now() - interval '7 days'");
        job.runDue();
        assertEquals("RESOLVED", state(id));
        assertEquals(support, value("resolved_by", id, UUID.class));
        set(id, "resolved_at = app_now() - interval '8 days'");
        author(id, "reopen", learner, "{\"reason\":\"Muộn\"}").andExpect(jsonPath("$.code").value("REOPEN_EXPIRED"));
        job.runDue();
        assertEquals("CLOSED", state(id));
    }

    /** CS-16: a disabled staff account is out with a token that is still valid, and is given no more work. */
    @Test
    void disabledStaffAreOutAndGetNoRequests() throws Exception {
        UUID gone = UUID.randomUUID();
        staff(gone, "0 seconds");
        String id = claimed(UUID.randomUUID(), support, "");
        when(accounts.active(gone)).thenReturn(false);
        call(get("/api/v1/care/support/tickets"), gone, "SUPPORT", null).andExpect(status().isUnauthorized());
        call(get("/api/v1/care/support/staff"), support, "SUPPORT", null).andExpect(jsonPath("$[?(@.accountId == '" + gone + "')].active").value(false));
        step(id, "transfer", support, "\"toStaffId\":\"" + gone + "\",\"note\":\"Nhờ bạn\"").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STAFF_DISABLED"));
        assertEquals(support, value("assignee_id", id, UUID.class));
    }

    /** CS-15: a first answer counts for who gave it, the rest for who ended the request; staff see one line, their own. */
    @Test
    void staffReadTheirOwnFiguresAndTheAdminEverybodys() throws Exception {
        UUID first = UUID.randomUUID(), last = UUID.randomUUID();
        staff(first, "0 seconds");
        staff(last, "0 seconds");
        String handed = claimed(UUID.randomUUID(), first, "\"category\":\"EXAM\"");
        say(handed, first, "SUPPORT", "Chào bạn").andExpect(status().isOk());
        step(handed, "transfer", first, "\"toStaffId\":\"" + last + "\",\"note\":\"Nhờ bạn\"").andExpect(status().isOk());
        resolve(handed, last).andExpect(status().isOk());
        jdbc.sql("INSERT INTO ticket_ratings (ticket_id, stars, bad_attitude) VALUES (?, 5, true)").param(UUID.fromString(handed)).update();
        String drafted = claimed(UUID.randomUUID(), last, "\"category\":\"EXAM\"");
        jdbc.sql("INSERT INTO ticket_events (ticket_id, actor_id, action, created_at) VALUES (?, ?, 'CASE_DRAFTED', app_now() - interval '1 minute')")
                .params(UUID.fromString(drafted), last).update();
        say(drafted, last, "SUPPORT", "Bạn xem giúp").andExpect(status().isOk());
        set(handed, "created_at = '2026-04-06T03:00Z', first_response_at = '2026-04-06T05:00Z'"); // Monday 10:00 and 12:00
        set(drafted, "created_at = '2026-04-06T03:00Z', first_response_at = '2026-04-07T03:00Z'"); // one working day of nine hours

        String path = "/api/v1/care/support/stats/staff?from=2026-04-06&to=2026-04-06";
        call(get(path), last, "SUPPORT", null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].keys()", containsInAnyOrder("accountId", "name", "resolved", "avgFirstResponseHours", "avgStars", "ratings")))
                .andExpect(jsonPath("$[0].accountId").value(last.toString())).andExpect(jsonPath("$[0].resolved").value(1)).andExpect(jsonPath("$[0].avgStars").value(5.0))
                .andExpect(jsonPath("$[0].avgFirstResponseHours").value(9.0));
        String other = "$[?(@.accountId == '" + first + "')]";
        call(get(path), UUID.randomUUID(), "ADMIN", null).andExpect(jsonPath(other + ".resolved", contains(0))).andExpect(jsonPath(other + ".avgFirstResponseHours", contains(2.0)))
                .andExpect(jsonPath("$[?(@.accountId == '" + last + "')].resolved", contains(1)));
        call(get("/api/v1/care/support/stats/staff?from=2026-04-07&to=2026-04-07"), last, "SUPPORT", null).andExpect(jsonPath("$[0].resolved").value(0))
                .andExpect(jsonPath("$[0].avgFirstResponseHours").isEmpty()).andExpect(jsonPath("$[0].avgStars").isEmpty());
        call(get(path), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
    }

    @Test
    void reportsCountWhatHappened() throws Exception {
        for (String table : new String[] { "ticket_ratings", "ticket_files", "support_access_log", "ticket_events", "ticket_messages" }) jdbc.sql("DELETE FROM " + table).update();
        jdbc.sql("DELETE FROM faqs WHERE source_ticket_id IS NOT NULL").update();
        jdbc.sql("DELETE FROM tickets").update();
        String late = open(UUID.randomUUID(), "LEARNER", "\"category\":\"REFUND\"");
        set(late, "created_at = '2026-03-02T03:00Z', first_due_at = '2026-03-03T03:00Z'"); // Monday 10:00, never answered
        String good = claimed(UUID.randomUUID(), support, "\"category\":\"EXAM\"");
        set(good, "created_at = '2026-03-02T03:00Z', first_due_at = '2026-03-03T03:00Z', first_response_at = '2026-03-02T05:00Z', resolved_at = '2026-03-02T07:00Z', "
                + "resolved_by = assignee_id, status = 'RESOLVED', reopen_count = 1");
        jdbc.sql("INSERT INTO ticket_ratings (ticket_id, stars) VALUES (?, 4)").param(UUID.fromString(good)).update();
        call(get("/api/v1/care/admin/stats?from=2026-03-01&to=2026-03-02"), UUID.randomUUID(), "ADMIN", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.byStatus.NEW").value(1)).andExpect(jsonPath("$.byCategory.EXAM").value(1))
                .andExpect(jsonPath("$.avgFirstResponseHours").value(2.0)).andExpect(jsonPath("$.lateRate").value(0.5)).andExpect(jsonPath("$.avgResolveHours").value(4.0))
                .andExpect(jsonPath("$.reopenRate").value(1.0)).andExpect(jsonPath("$.toAdmin").value(0)).andExpect(jsonPath("$.avgStars").value(4.0));
        call(get("/api/v1/care/admin/stats?from=2026-03-03&to=2026-03-04"), UUID.randomUUID(), "ADMIN", null).andExpect(jsonPath("$.total").value(0));
        call(get("/api/v1/care/admin/stats"), support, "SUPPORT", null).andExpect(status().isForbidden());
    }

    @Test
    void faqFeedsTheAssistantAndGapsComeBack() throws Exception {
        UUID learner = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        String faq = id(call(post("/api/v1/care/support/faqs"), support, "SUPPORT", """
                {"question":"Làm sao đổi giờ học cố định?","answer":"Gửi yêu cầu đổi khung giờ trong kỳ.","tags":"đổi lịch","category":"SCHEDULE"}""")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")));
        call(get("/api/v1/care/internal/faqs"), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$[*].id", not(hasItem(faq))));
        call(put("/api/v1/care/support/faqs/" + faq), support, "SUPPORT", """
                {"question":"Làm sao đổi giờ học cố định?","answer":"Gửi yêu cầu đổi khung giờ trong kỳ.","tags":"đổi lịch","category":"SCHEDULE","status":"PUBLISHED"}""")
                .andExpect(status().isOk());
        call(post("/api/v1/care/support/faqs"), learner, "LEARNER", "{\"question\":\"x\",\"answer\":\"y\",\"category\":\"OTHER\"}").andExpect(status().isForbidden());
        // public, without a token, and without what only staff may know
        call(get("/api/v1/care/faqs?q=đổi giờ&category=SCHEDULE"), null, null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(faq))).andExpect(jsonPath("$[0].sourceTicketId").doesNotExist()).andExpect(jsonPath("$[0].status").doesNotExist());
        call(get("/api/v1/care/tickets/me"), null, null, null).andExpect(status().isUnauthorized());
        call(get("/api/v1/care/internal/faqs"), learner, "LEARNER", null).andExpect(status().isForbidden());
        call(get("/api/v1/care/internal/faqs"), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$[*].id", hasItem(faq)));
        call(get("/api/v1/care/support/faqs"), learner, "LEARNER", null).andExpect(status().isForbidden());

        // Money: staff write the draft, the admin publishes it, and nobody walks around that through another category.
        String refund = "{\"question\":\"Khi nào được hoàn tiền?\",\"answer\":\"Theo quy định\",\"category\":\"%s\",\"status\":\"%s\"}";
        call(post("/api/v1/care/support/faqs"), support, "SUPPORT", refund.formatted("REFUND", "PUBLISHED")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FAQ_NEEDS_ADMIN"));
        String draft = id(call(post("/api/v1/care/support/faqs"), support, "SUPPORT", refund.formatted("REFUND", "DRAFT")).andExpect(status().isCreated()));
        call(put("/api/v1/care/support/faqs/" + draft), support, "SUPPORT", refund.formatted("REFUND", "PUBLISHED")).andExpect(status().isForbidden());
        call(put("/api/v1/care/support/faqs/" + draft), support, "SUPPORT", refund.formatted("OTHER", "DRAFT")).andExpect(status().isForbidden());
        call(put("/api/v1/care/support/faqs/" + draft), admin, "ADMIN", refund.formatted("REFUND", "PUBLISHED")).andExpect(status().isOk());
        call(put("/api/v1/care/support/faqs/" + draft), support, "SUPPORT", refund.formatted("REFUND", "HIDDEN")).andExpect(status().isForbidden());
        // A better answer: a new draft that takes the place of the old one when published.
        String better = "{\"question\":\"Khi nào được hoàn tiền?\",\"answer\":\"Rõ hơn\",\"category\":\"%s\",\"status\":\"%s\",\"replacesId\":\"" + draft + "\"}";
        call(post("/api/v1/care/support/faqs"), support, "SUPPORT", better.formatted("OTHER", "PUBLISHED")).andExpect(status().isForbidden());
        String next = id(call(post("/api/v1/care/support/faqs"), support, "SUPPORT", better.formatted("REFUND", "DRAFT")).andExpect(status().isCreated()));
        assertEquals("PUBLISHED", faqStatus(draft));
        call(put("/api/v1/care/support/faqs/" + next), admin, "ADMIN", better.formatted("REFUND", "PUBLISHED")).andExpect(status().isOk());
        assertEquals("HIDDEN", faqStatus(draft));
        // From a request: only after somebody says the personal details are out.
        String ticket = open(learner, "LEARNER", "\"category\":\"TECHNICAL\"");
        String fromTicket = "{\"question\":\"Lỗi micro?\",\"answer\":\"Cấp quyền\",\"category\":\"TECHNICAL\",\"status\":\"PUBLISHED\",\"sourceTicketId\":\"" + ticket + "\"%s}";
        call(post("/api/v1/care/support/faqs"), support, "SUPPORT", fromTicket.formatted("")).andExpect(jsonPath("$.code").value("PRIVACY_CHECK"));
        call(post("/api/v1/care/support/faqs"), support, "SUPPORT", fromTicket.formatted(",\"privacyChecked\":true")).andExpect(status().isCreated());

        UUID asker = UUID.randomUUID();
        call(post("/api/v1/care/internal/faq-gaps"), UUID.randomUUID(), "SERVICE", """
                {"question":"Có học thử miễn phí không?","reason":"NO_ANSWER","accountId":"%s"}""".formatted(asker)).andExpect(status().isCreated());
        call(get("/api/v1/care/support/faq-gaps"), support, "SUPPORT", null).andExpect(jsonPath("$[*].question", hasItem("Có học thử miễn phí không?")));

    }

    /** Both answers, with the same id; a request that failed fails the test. */
    List<ResultActions> atOnce(Callable<ResultActions> request) throws Exception {
        try (ExecutorService both = Executors.newFixedThreadPool(2)) {
            List<Future<ResultActions>> sent = both.invokeAll(List.of(request, request));
            List<ResultActions> answers = List.of(sent.getFirst().get(), sent.getLast().get());
            assertEquals(id(answers.getFirst()), id(answers.getLast()));
            return answers;
        }
    }

    ResultActions fromAssistant(UUID asker, UUID turn, String body) throws Exception {
        return call(post("/api/v1/care/internal/tickets"), UUID.randomUUID(), "SERVICE", """
                {"authorId":"%s","authorRole":"LEARNER","body":"%s","sourceRef":"%s","turns":[{"question":"Đổi giờ học?","answer":"Gửi yêu cầu đổi khung giờ."},
                 {"question":"Không thấy nút?","answer":"Mình chưa có câu trả lời."}]}""".formatted(asker, body, turn));
    }

    @Test
    void whatTheAssistantWasAskedBecomesOneRequest() throws Exception { // TH-02
        UUID asker = UUID.randomUUID();
        UUID turn = UUID.randomUUID();
        // The button pressed on two devices at once: only one is told that its words went in.
        List<ResultActions> both = atOnce(() -> fromAssistant(asker, turn, "Mình không đổi được giờ"));
        Set<Boolean> created = new HashSet<>();
        for (ResultActions r : both) created.add(JsonPath.read(r.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.created"));
        assertEquals(Set.of(true, false), created);
        assertEquals(1, jdbc.sql("SELECT count(*) FROM tickets WHERE source_ref = ?").param(turn).query(Integer.class).single());
        String id = id(both.getFirst());
        thread(id, asker, "LEARNER").andExpect(jsonPath("$.ticket.source").value("CHATBOT")).andExpect(jsonPath("$.ticket.subject").value("Mình không đổi được giờ"))
                .andExpect(jsonPath("$.ticket.unread").value(0)).andExpect(jsonPath("$.messages[*].authorRole", contains("LEARNER", "BOT", "LEARNER", "BOT", "LEARNER")))
                .andExpect(jsonPath("$.messages[1].body").value("Gửi yêu cầu đổi khung giờ.")).andExpect(jsonPath("$.messages[4].body").value("Mình không đổi được giờ"));
        // The description left as the question it came from is not written twice.
        thread(id(fromAssistant(asker, UUID.randomUUID(), "Không thấy nút?")), asker, "LEARNER").andExpect(jsonPath("$.messages.length()").value(4));
        fromAssistant(asker, UUID.randomUUID(), " ").andExpect(status().isBadRequest());
        call(post("/api/v1/care/internal/tickets"), asker, "LEARNER", "{}").andExpect(status().isForbidden());
        // They count like any other request.
        for (int i = 0; i < 3; i++) fromAssistant(asker, UUID.randomUUID(), "Thêm một việc").andExpect(status().isOk());
        fromAssistant(asker, UUID.randomUUID(), "Việc thứ sáu").andExpect(status().isTooManyRequests());
    }

    String faqStatus(String id) { return jdbc.sql("SELECT status FROM faqs WHERE id = ?").param(UUID.fromString(id)).query(String.class).single(); }
}
