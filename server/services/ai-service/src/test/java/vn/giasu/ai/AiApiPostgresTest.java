package vn.giasu.ai;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.ai.Clients.Exam;
import vn.giasu.ai.Clients.Faq;
import vn.giasu.ai.Clients.Gradebook;
import vn.giasu.ai.Clients.GradebookEntry;
import vn.giasu.ai.Clients.PlanSummary;
import vn.giasu.ai.Clients.Progress;
import vn.giasu.ai.Clients.Result;
import vn.giasu.ai.Clients.ResultItem;
import vn.giasu.ai.Clients.TopicScore;
import vn.giasu.ai.control.AiClient;
import vn.giasu.common.security.JwtIssuer;

/** P17 assistant on real PostgreSQL; care, assessment and booking are mocked. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = AiApplication.class, properties = "JWT_SECRET=test-secret-test-secret-test-secret-123")
class AiApiPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static final UUID ADMIN = UUID.randomUUID();
    static final UUID MEET_FAQ = UUID.fromString("10000000-0000-0000-0000-000000000003");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @MockitoBean Clients clients;
    @MockitoBean AiClient model;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        for (String table : List.of("ai_config", "ai_logs", "ai_usage")) jdbc.sql("DELETE FROM " + table).update();
        when(model.complete(anyString(), any())).thenReturn(new AiClient.Reply("câu trả lời của AI", 10, 5));
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(clients.faqs()).thenReturn(List.of(new Faq(MEET_FAQ, "Tôi xem link học online ở đâu?",
                "Link Google Meet nằm ở thẻ buổi học trong Lịch học (nút Vào lớp học).", "meet, link học, online, vào lớp"),
                // The word a hidden phone number is replaced with must not find this entry.
                new Faq(UUID.randomUUID(), "Cập nhật phone ở đâu?", "Ô Liên hệ có mục nhập phone của bạn.", "phone, id, email")));
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        if (id != null) req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    String ask(UUID who, String question) throws Exception {
        return call(post("/api/v1/ai/chat"), who, "LEARNER", "{\"question\":\"" + question + "\"}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void answersWithSourceOrSaysItDoesNotKnowAndEscalates() throws Exception {
        UUID learner = UUID.randomUUID();
        String late = ask(learner, "Gia sư vào lớp trễ 15 phút thì sao?");
        org.junit.jupiter.api.Assertions.assertEquals("POL-START", JsonPath.read(late, "$.sources[0].ref"));
        String meet = ask(learner, "Link Google Meet để học online ở đâu?");
        org.junit.jupiter.api.Assertions.assertEquals(MEET_FAQ.toString(), JsonPath.read(meet, "$.sources[0].ref"));

        String unknown = ask(learner, "Giá vàng hôm nay, gọi 0901234567");
        org.junit.jupiter.api.Assertions.assertEquals(false, JsonPath.read(unknown, "$.matched"));
        String turn = JsonPath.read(unknown, "$.turnId");
        verify(clients).reportGap(argThat(q -> q.contains("[PHONE]") && !q.contains("0901234567")), eq("NO_ANSWER"), eq(learner));
        assertFalse(jdbc.sql("SELECT question FROM chat_turns WHERE id = ?").param(UUID.fromString(turn)).query(String.class).single()
                .contains("0901234567"));

        UUID ticket = UUID.randomUUID();
        when(clients.openTicket(eq(learner), eq("LEARNER"), anyString(), anyString())).thenReturn(ticket);
        call(post("/api/v1/ai/chat/turns/" + turn + "/escalate"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
        call(post("/api/v1/ai/chat/turns/" + turn + "/escalate"), learner, "LEARNER", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticketId").value(ticket.toString()));
        call(post("/api/v1/ai/chat/turns/" + turn + "/escalate"), learner, "LEARNER", null).andExpect(status().isConflict());

        String lateTurn = JsonPath.read(late, "$.turnId");
        call(post("/api/v1/ai/chat/turns/" + lateTurn + "/feedback"), learner, "LEARNER", "{\"helpful\":false}")
                .andExpect(jsonPath("$.helpful").value(false));
        verify(clients).reportGap(anyString(), eq("UNHELPFUL"), eq(learner));

        call(get("/api/v1/ai/chat/history"), learner, "LEARNER", null).andExpect(jsonPath("$.length()").value(3));
        call(get("/api/v1/ai/admin/stats"), UUID.randomUUID(), "SUPPORT", null).andExpect(jsonPath("$.escalated").value(1));
        call(get("/api/v1/ai/admin/stats"), learner, "LEARNER", null).andExpect(status().isForbidden());
    }

    ResultActions admin(MockHttpServletRequestBuilder req, String json) throws Exception { return call(req, ADMIN, "ADMIN", json); }

    ResultActions configure(int limit, boolean enabled) throws Exception {
        return admin(put("/api/v1/ai/admin/config"), "{\"provider\":\"MOCK\",\"model\":\"\",\"temperature\":0.7,\"maxTokens\":200,\"dailyLimitPerUser\":"
                + limit + ",\"enabled\":" + enabled + "}");
    }

    ResultActions tryPrompt(String prompt) throws Exception { return admin(post("/api/v1/ai/admin/config/test-prompt"), "{\"prompt\":\"" + prompt + "\"}"); }

    ResultActions chat(UUID who) throws Exception {
        return call(post("/api/v1/ai/chat"), who, "LEARNER", "{\"question\":\"Gia sư vào lớp trễ 15 phút thì sao?\"}");
    }

    @Test
    void modelAnswersFromTheSourceFoundAndTheStoredTextReplacesAFailedModel() throws Exception {
        UUID learner = UUID.randomUUID();
        chat(learner).andExpect(jsonPath("$.answer").value("câu trả lời của AI")).andExpect(jsonPath("$.sources[0].ref").value("POL-START"));
        verify(model).complete(argThat(p -> p.contains("Nguồn: ") && p.endsWith("Câu hỏi: Gia sư vào lớp trễ 15 phút thì sao?")), any());

        when(model.complete(anyString(), any())).thenThrow(new IllegalStateException("401 invalid key"));
        chat(learner).andExpect(status().isOk()).andExpect(jsonPath("$.answer").value(containsString("15 phút trước giờ học")));
        admin(get("/api/v1/ai/admin/logs?status=ERROR"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].feature").value("CHAT"))
                .andExpect(jsonPath("$.items[0].errorMessage").value(containsString("401 invalid key")));
        tryPrompt("hi").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
    }

    @Test
    void personalDataIsHiddenFromTheModelAndTheLog() throws Exception {
        String kept = "Liên hệ [EMAIL], [PHONE], CCCD [ID]";
        tryPrompt("Liên hệ a@b.com, 0912345678, CCCD 001203004567").andExpect(status().isOk()).andExpect(jsonPath("$.maskedPrompt").value(kept));
        verify(model).complete(eq(kept), any());
        admin(get("/api/v1/ai/admin/logs"), null).andExpect(jsonPath("$.items[0].promptMasked").value(kept)).andExpect(jsonPath("$.items[0].status").value("OK"))
                .andExpect(jsonPath("$.items[0].tokensIn").value(10)).andExpect(jsonPath("$.items[0].latencyMs").isNumber());
    }

    @Test
    void thirdQuestionOverALimitOfTwoIsBlockedAndLogged() throws Exception {
        UUID learner = UUID.randomUUID();
        configure(2, true).andExpect(status().isOk());
        chat(learner).andExpect(jsonPath("$.remainingToday").value(1));
        chat(learner).andExpect(jsonPath("$.remainingToday").value(0));
        chat(learner).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("DAILY_LIMIT"));
        call(get("/api/v1/ai/status"), learner, "LEARNER", null).andExpect(jsonPath("$.usedToday").value(2)).andExpect(jsonPath("$.remainingToday").value(0));
        admin(get("/api/v1/ai/admin/logs?status=BLOCKED"), null).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].errorMessage").value("Vượt hạn mức 2 lượt/ngày"));
        configure(3, true).andExpect(status().isOk());
        chat(learner).andExpect(status().isOk());
    }

    @Test
    void turnedOffAssistantSaysSoAndKeepsTheHistory() throws Exception {
        UUID learner = UUID.randomUUID();
        chat(learner).andExpect(status().isOk());
        configure(30, false).andExpect(status().isOk());
        chat(learner).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_DISABLED"));
        tryPrompt("hi").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_DISABLED"));
        verify(model).complete(anyString(), any());
        verify(model, never()).complete(eq("hi"), any());
        call(get("/api/v1/ai/status"), learner, "LEARNER", null).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.usedToday").value(1))
                .andExpect(jsonPath("$.message").value("AI đang tạm tắt, vui lòng thử lại sau."));
        call(get("/api/v1/ai/chat/history"), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        admin(get("/api/v1/ai/admin/logs?status=BLOCKED"), null).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].errorMessage").value("AI đang tắt"));
    }

    @Test
    void settingsApplyToTheNextCallAndAreValidated() throws Exception {
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.provider").value("MOCK")).andExpect(jsonPath("$.dailyLimitPerUser").value(30))
                .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.providers.length()").value(4))
                .andExpect(jsonPath("$.providers[3].keyConfigured").value(true));
        configure(7, true).andExpect(jsonPath("$.model").value("mock")).andExpect(jsonPath("$.updatedBy").value(ADMIN.toString()));
        tryPrompt("hi").andExpect(status().isOk());
        verify(model).complete(eq("hi"), argThat(o -> o.model().equals("mock") && o.maxTokens() == 200 && o.temperature().doubleValue() == 0.7));
        admin(put("/api/v1/ai/admin/config"), "{\"provider\":\"MOCK\",\"temperature\":3,\"maxTokens\":0,\"dailyLimitPerUser\":0,\"enabled\":true}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.length()").value(3));
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.dailyLimitPerUser").value(7));
    }

    @Test
    void logFiltersAndUsageSummary() throws Exception {
        UUID learner = UUID.randomUUID();
        tryPrompt("một").andExpect(status().isOk());
        chat(learner).andExpect(status().isOk());
        for (String at : List.of("2020-03-01T23:59:59+07:00", "2020-03-02T00:00:00+07:00", "2020-03-03T23:59:59+07:00", "2020-03-04T00:00:00+07:00")) {
            jdbc.sql("INSERT INTO ai_logs (user_id, feature, provider, model, prompt_masked, status, created_at) "
                    + "VALUES (?, 'CHAT', 'MOCK', 'mock', 'cũ', 'BLOCKED', cast(? AS timestamptz))").params(ADMIN, at).update();
        }
        admin(get("/api/v1/ai/admin/logs?feature=TEST"), null).andExpect(jsonPath("$.total").value(1));
        admin(get("/api/v1/ai/admin/logs?userId=" + learner), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].feature").value("CHAT"));
        admin(get("/api/v1/ai/admin/logs?from=2020-03-02&to=2020-03-03"), null).andExpect(jsonPath("$.total").value(2));
        admin(get("/api/v1/ai/admin/logs?size=4&page=1"), null).andExpect(jsonPath("$.total").value(6)).andExpect(jsonPath("$.items.length()").value(2));
        for (String bad : List.of("logs?size=101", "logs?page=-1", "logs?feature=FOO", "usage/summary?from=2026-01-01&to=2026-12-31",
                "usage/summary?from=2026-01-02&to=2026-01-01")) {
            admin(get("/api/v1/ai/admin/" + bad), null).andExpect(status().isBadRequest());
        }
        admin(get("/api/v1/ai/admin/usage/summary"), null).andExpect(jsonPath("$.byDay.length()").value(14)).andExpect(jsonPath("$.total.total").value(2))
                .andExpect(jsonPath("$.total.tokensIn").value(20)).andExpect(jsonPath("$.byDay[13].ok").value(2)).andExpect(jsonPath("$.byFeature.length()").value(2));
        admin(get("/api/v1/ai/admin/usage/summary?from=2020-03-01&to=2020-03-03"), null).andExpect(jsonPath("$.byDay.length()").value(3))
                .andExpect(jsonPath("$.byDay[0].key").value("2020-03-01")).andExpect(jsonPath("$.byDay[1].blocked").value(1)).andExpect(jsonPath("$.total.total").value(3));
    }

    @Test
    void onlyAdminControlsTheAssistant() throws Exception {
        for (String role : List.of("LEARNER", "TUTOR", "SUPPORT")) {
            for (String path : List.of("config", "logs", "usage/summary")) {
                call(get("/api/v1/ai/admin/" + path), UUID.randomUUID(), role, null).andExpect(status().isForbidden());
            }
            call(put("/api/v1/ai/admin/config"), UUID.randomUUID(), role,
                    "{\"provider\":\"MOCK\",\"temperature\":0.5,\"maxTokens\":100,\"dailyLimitPerUser\":5,\"enabled\":false}").andExpect(status().isForbidden());
            call(post("/api/v1/ai/admin/config/test-prompt"), UUID.randomUUID(), role, "{\"prompt\":\"hi\"}").andExpect(status().isForbidden());
        }
        call(get("/api/v1/ai/admin/config"), null, null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void explainsWrongAnswersAndSummarisesThePlan() throws Exception {
        UUID learner = UUID.randomUUID();
        UUID tutor = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        UUID examId = UUID.randomUUID();
        Exam exam = new Exam(examId, plan, tutor, learner, "PERIODIC", "Bài định kỳ 1");
        when(clients.examResult(examId)).thenReturn(new Result(exam, 50,
                List.of(new TopicScore("Đại số", 1, 1, 100), new TopicScore("Hình học", 0, 1, 0)),
                List.of(new ResultItem(1, "Đại số", "2 + 2 = ?", List.of("4", "5", "6", "7"), "A", "A", true, "Cộng hai số"),
                        new ResultItem(2, "Hình học", "Tam giác có mấy cạnh?", List.of("4", "3", "5", "6"), "A", "B", false, "Tam giác có 3 cạnh"))));
        call(get("/api/v1/ai/learning/exams/" + examId + "/explain"), learner, "LEARNER", null)
                .andExpect(jsonPath("$.wrong.length()").value(1)).andExpect(jsonPath("$.wrong[0].correctText").value("3"))
                .andExpect(jsonPath("$.review[0].topic").value("Hình học"));
        call(get("/api/v1/ai/learning/exams/" + examId + "/explain"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());

        when(clients.plan(plan)).thenReturn(new PlanSummary(plan, learner, tutor, "TOAN", "THCS", "CONFIRMED"));
        when(clients.gradebook(plan)).thenReturn(new Gradebook(List.of(plan), List.of(
                new GradebookEntry(new Exam(UUID.randomUUID(), plan, tutor, learner, "PLACEMENT", "Đầu vào"), 40.0, List.of()),
                new GradebookEntry(exam, 50.0, List.of())),
                List.of(new Progress("Đại số", 50.0, 100.0, 50.0), new Progress("Hình học", 30.0, 0.0, -30.0))));
        call(get("/api/v1/ai/learning/plans/" + plan + "/summary"), tutor, "TUTOR", null)
                .andExpect(jsonPath("$.examsTaken").value(2)).andExpect(jsonPath("$.placementPercent").value(40.0))
                .andExpect(jsonPath("$.text").value(containsString("Cần ôn: Hình học")));
        call(get("/api/v1/ai/learning/plans/" + plan + "/summary"), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());
    }
}
