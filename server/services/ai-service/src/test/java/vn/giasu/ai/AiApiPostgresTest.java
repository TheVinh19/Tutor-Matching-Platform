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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.ai.Clients.Exam;
import vn.giasu.ai.Clients.Faq;
import vn.giasu.ai.Clients.Gradebook;
import vn.giasu.ai.Clients.GradebookEntry;
import vn.giasu.ai.Clients.PlanSummary;
import vn.giasu.ai.Clients.Progress;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;

/** P17 assistant on real PostgreSQL; care, assessment and booking are mocked. */
class AiApiPostgresTest extends AiPostgresTest {
    static final UUID MEET_FAQ = UUID.fromString("10000000-0000-0000-0000-000000000003");

    @BeforeEach
    void faqs() {
        when(clients.faqs()).thenReturn(List.of(new Faq(MEET_FAQ, "Tôi xem link học online ở đâu?",
                "Link Google Meet nằm ở thẻ buổi học trong Lịch học (nút Vào lớp học).", "meet, link học, online, vào lớp"),
                // The word a hidden phone number is replaced with must not find this entry.
                new Faq(UUID.randomUUID(), "Cập nhật phone ở đâu?", "Ô Liên hệ có mục nhập phone của bạn.", "phone, id, email")));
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

    ResultActions tryPrompt(String prompt) throws Exception { return admin(post("/api/v1/ai/admin/config/test-prompt"), "{\"prompt\":\"" + prompt + "\"}"); }

    ResultActions chat(UUID who) throws Exception { return chat(who, "LEARNER"); }

    @Test
    void modelAnswersFromTheSourceFoundAndTheStoredTextReplacesAFailedModel() throws Exception {
        UUID learner = UUID.randomUUID();
        chat(learner).andExpect(jsonPath("$.answer").value("câu trả lời của AI")).andExpect(jsonPath("$.sources[0].ref").value("POL-START"));
        verify(model).complete(argThat(p -> p.user().contains("Nguồn: ") && p.user().endsWith("Câu hỏi: Gia sư vào lớp trễ 15 phút thì sao?")), any());

        when(model.complete(any(), any())).thenThrow(new IllegalStateException("401 invalid key"));
        chat(learner).andExpect(status().isOk()).andExpect(jsonPath("$.answer").value(containsString("15 phút trước giờ học")));
        admin(get("/api/v1/ai/admin/logs?status=ERROR"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].feature").value("CHAT"))
                .andExpect(jsonPath("$.items[0].errorMessage").value(containsString("401 invalid key")));
        tryPrompt("hi").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
    }

    /** Half an answer reads well and may say the opposite of the whole one. */
    @Test
    void anAnswerThatWasNotFinishedIsNotShown() throws Exception {
        for (Reply r : List.of(new Reply("Gia sư được trễ", Stop.TRUNCATED, "length", 10, 5, null), new Reply("Gia sư được", Stop.BLOCKED, "SAFETY", 10, 5, null),
                new Reply(" ", Stop.DONE, "stop", 10, 5, null))) {
            when(model.complete(any(), any())).thenReturn(r);
            chat(UUID.randomUUID()).andExpect(status().isOk()).andExpect(jsonPath("$.answer").value(containsString("15 phút trước giờ học")));
        }
        admin(get("/api/v1/ai/admin/logs?status=ERROR"), null).andExpect(jsonPath("$.total").value(3));
    }

    @Test
    void personalDataIsHiddenFromTheModelAndTheLog() throws Exception {
        String kept = "Liên hệ [EMAIL], [PHONE], CCCD [ID]";
        when(model.complete(any(), any())).thenReturn(reply("Gọi 0912345678 nhé"));
        tryPrompt("Liên hệ a@b.com, 0912345678, CCCD 001203004567").andExpect(status().isOk()).andExpect(jsonPath("$.maskedPrompt").value(kept));
        verify(model).complete(argThat(p -> p.user().equals(kept)), any());
        admin(get("/api/v1/ai/admin/logs"), null).andExpect(jsonPath("$.items[0].promptMasked").value(kept)).andExpect(jsonPath("$.items[0].status").value("OK"))
                .andExpect(jsonPath("$.items[0].response").value("Gọi [PHONE] nhé")).andExpect(jsonPath("$.items[0].tokensIn").value(10)).andExpect(jsonPath("$.items[0].latencyMs").isNumber());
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
                .andExpect(jsonPath("$.items[0].errorMessage").value(containsString("đã dùng hết 2 lượt AI hôm nay")));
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
        verify(model).complete(any(), any());
        verify(model, never()).complete(argThat(p -> p.user().equals("hi")), any());
        call(get("/api/v1/ai/status"), learner, "LEARNER", null).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.usedToday").value(1))
                .andExpect(jsonPath("$.message").value("AI đang tạm tắt, vui lòng thử lại sau."));
        call(get("/api/v1/ai/chat/history"), learner, "LEARNER", null).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        admin(get("/api/v1/ai/admin/logs?status=BLOCKED"), null).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].errorMessage").value("AI đang tạm tắt, vui lòng thử lại sau."));
    }

    @Test
    void settingsApplyToTheNextCallAndAreValidated() throws Exception {
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.provider").value("MOCK")).andExpect(jsonPath("$.dailyLimitPerUser").value(100))
                .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.providers.length()").value(4))
                .andExpect(jsonPath("$.providers[3].keyConfigured").value(true));
        configure(7, true).andExpect(jsonPath("$.model").value("mock")).andExpect(jsonPath("$.updatedBy").value(ADMIN.toString()));
        tryPrompt("hi").andExpect(status().isOk());
        verify(model).complete(argThat(p -> p.user().equals("hi")), argThat(o -> o.model().equals("mock") && o.maxTokens() == 200 && o.temperature().doubleValue() == 0.7));
        configure("temperature", 3, "maxTokens", 0, "dailyLimitPerUser", 0, "dailyCostLimitUsd", -1).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.length()").value(4));
        configure("temperature", null).andExpect(jsonPath("$.temperature").value(org.hamcrest.Matchers.nullValue()));
        configure(7, true).andExpect(status().isOk());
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
            call(put("/api/v1/ai/admin/config"), UUID.randomUUID(), role, "{\"provider\":\"MOCK\",\"temperature\":0.5,\"maxTokens\":100,\"dailyLimitPerUser\":5,"
                    + "\"enabled\":false,\"rollout\":\"EVERYONE\",\"hasMinors\":false}").andExpect(status().isForbidden());
            call(post("/api/v1/ai/admin/config/test-prompt"), UUID.randomUUID(), role, "{\"prompt\":\"hi\"}").andExpect(status().isForbidden());
        }
        call(get("/api/v1/ai/admin/config"), null, null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void summarisesThePlanAndNeverShowsExamAnswers() throws Exception {
        UUID learner = UUID.randomUUID();
        UUID tutor = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        Exam exam = new Exam(UUID.randomUUID(), plan, tutor, learner, "PERIODIC", "Bài định kỳ 1");
        // the old "explain" API had no idea whether the tutor had opened the answers
        call(get("/api/v1/ai/learning/exams/" + exam.id() + "/explain"), learner, "LEARNER", null).andExpect(status().isNotFound());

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
