package vn.giasu.ai;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.Clients.Transcript;
import vn.giasu.ai.Clients.Words;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiProvider;
import vn.giasu.ai.control.MockAi;
import vn.giasu.common.web.ApiException;

/** P18, CS-14 and CS-17: what staff get from AI, and what AI gets of a conversation. */
class SupportPostgresTest extends AiPostgresTest {
    static final List<String> CATEGORIES = List.of("ACCOUNT", "SCHEDULE", "REFUND", "TECHNICAL", "OTHER");
    final UUID staff = UUID.randomUUID();
    final UUID ticket = UUID.randomUUID();

    @BeforeEach
    void inCharge() {
        when(clients.transcript(any(), any())).thenThrow(new ApiException(HttpStatus.FORBIDDEN, "NOT_ASSIGNEE", "Bạn không phụ trách yêu cầu này"));
        conversation("IN_PROGRESS", "USER", "Chào bạn. Gia sư vào lớp trễ 15 phút thì sao?");
    }

    /** who, words, who, words… */
    void conversation(String status, String... lines) {
        List<Words> words = new ArrayList<>();
        for (int i = 0; i < lines.length; i += 2) words.add(new Words(lines[i].equals("USER") ? "LEARNER" : lines[i], lines[i + 1]));
        org.mockito.Mockito.doReturn(new Transcript("OTHER", status, "LEARNER", "Nguyễn Văn An", CATEGORIES, words)).when(clients).transcript(eq(ticket), eq(staff));
    }

    ResultActions support(String what, Object... fields) throws Exception { return support(staff, what, fields); }

    ResultActions support(UUID who, String what, Object... fields) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("ticketId", ticket));
        for (int i = 0; i < fields.length; i += 2) body.put((String) fields[i], fields[i + 1]);
        return call(post("/api/v1/ai/support/" + what), who, "SUPPORT", JsonMapper.shared().writeValueAsString(body));
    }

    void answers(String json) { when(model.complete(any(), any())).thenReturn(reply(json)); }

    void mock() { when(model.complete(any(), any())).thenAnswer(call -> call.getArgument(0) == null ? null : new MockAi().reply(call.getArgument(0))); }

    @Test
    void aDraftNamesItsSourcesAndMayNotInventNumbers() throws Exception {
        answers("{\"refusal\":\"NONE\",\"text\":\" Gia sư bấm bắt đầu sớm nhất 15 phút. \",\"sources\":[\"s1\"]}");
        support("reply", "instruction", "Soạn câu trả lời").andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Gia sư bấm bắt đầu sớm nhất 15 phút."))
                .andExpect(jsonPath("$.sources[0].ref").value("POL-START")).andExpect(jsonPath("$.sources[0].text").value(containsString("15 phút")))
                .andExpect(jsonPath("$.simulated").value(true));
        assertEquals(1, used("SUPPORT_REPLY"));

        // The same words without the source, and an amount nobody gave: asked for once more, then the use goes back.
        for (String wrong : List.of("{\"refusal\":\"NONE\",\"text\":\"Sớm nhất 15 phút\",\"sources\":[]}", "{\"refusal\":\"NONE\",\"text\":\"Bạn được hoàn 500.000đ\",\"sources\":[\"s1\"]}")) {
            clearInvocations(model);
            answers(wrong);
            support("reply", "instruction", "Soạn câu trả lời").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_BAD_FORMAT"));
            verify(model, times(2)).complete(any(), any());
        }
        assertEquals(1, used("SUPPORT_REPLY"));
        support("reply", "instruction", "Báo sẽ hoàn 500.000đ").andExpect(status().isOk()); // the staff member's own number
        support("reply", "instruction", "Viết gọn", "draft", "Bạn được hoàn 500.000đ nhé").andExpect(status().isOk());

        answers("{\"refusal\":\"OUT_OF_SCOPE\",\"text\":\"\",\"sources\":[]}");
        support("reply", "instruction", "Viết một bài thơ").andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("OUT_OF_SCOPE"));
    }

    @Test
    void personalDetailsAreHiddenFromEveryProviderAndTheLog() throws Exception {
        String secrets = "Mình là Nguyễn Văn An, sđt 0912345678, mail an@gmail.com, stk 19034567890123, mã LUMI1A2B3C4D5E, xem https://a.vn/x";
        conversation("RESOLVED", "USER", secrets + ". Lớp trễ thì sao?", "SUPPORT", "Chào Nguyễn Văn An, gọi 0987654321 nhé");
        mock();
        support("reply", "instruction", "Nhắc gọi 0987 654 321", "draft", "Gửi về an@gmail.com").andExpect(status().isOk());
        for (String purpose : List.of("READ", "HANDOVER", "ADMIN")) support("summary", "purpose", purpose).andExpect(status().isOk());
        support("triage").andExpect(status().isOk());
        support("faq").andExpect(status().isOk());
        ArgumentCaptor<Prompt> sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(6)).complete(sent.capture(), any());
        List<String> seen = new ArrayList<>(sent.getAllValues().stream().map(p -> p.system() + p.user() + p.data()).toList());
        seen.addAll(jdbc.sql("SELECT prompt_masked || coalesce(response, '') FROM ai_logs").query(String.class).list());
        assertEquals(12, seen.size());
        for (String text : seen) {
            for (String secret : List.of("Nguyễn", "0912345678", "0987", "gmail", "19034567890123", "LUMI1A2B", "a.vn")) assertFalse(text.contains(secret), secret + " in " + text);
        }
        assertTrue(sent.getAllValues().getFirst().user().contains("<<<[{\"role\":\"USER\""));
    }

    /** D-11: also when an admin has opened a real provider to everyone, or named this very account. */
    @Test
    void neverLeavesTheMockProviderAndAsksForNoConsent() throws Exception {
        admin(post("/api/v1/ai/admin/prices"), "{\"provider\":\"GEMINI\",\"model\":\"m\",\"inputUsdPerMillion\":1,\"outputUsdPerMillion\":1}");
        admin(put("/api/v1/ai/admin/provider-rules/GEMINI"), "{\"minorsRule\":\"NONE\",\"confirmed\":true}").andExpect(status().isOk());
        configure("provider", "GEMINI", "model", "m", "rollout", "EVERYONE").andExpect(status().isOk());
        testAccount(staff);
        call(get("/api/v1/ai/status"), staff, "SUPPORT", null).andExpect(jsonPath("$.simulated").value(true)).andExpect(jsonPath("$.consentRequired").value(false))
                .andExpect(jsonPath("$.features", hasSize(4)));
        call(get("/api/v1/ai/status"), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$.simulated").value(false)).andExpect(jsonPath("$.consentRequired").value(true));
        mock();
        support("reply", "instruction", "Soạn câu trả lời").andExpect(status().isOk());
        support("summary", "purpose", "READ").andExpect(status().isOk());
        support("triage").andExpect(status().isOk());
        conversation("CLOSED", "USER", "Lỗi micro");
        support("faq").andExpect(status().isOk());
        verify(model, times(4)).complete(any(), argThat(o -> o.provider() == AiProvider.MOCK));
        verify(model, never()).complete(any(), argThat(o -> o.provider() != AiProvider.MOCK));
        assertEquals(4, jdbc.sql("SELECT count(*) FROM ai_logs WHERE provider = 'MOCK'").query(Integer.class).single());
    }

    @Test
    void onlyForTheStaffInChargeAndWhileItIsOn() throws Exception {
        for (String what : List.of("reply", "summary", "triage", "faq")) {
            support(UUID.randomUUID(), what, "instruction", "Soạn", "purpose", "READ").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ASSIGNEE"));
            for (String role : List.of("LEARNER", "TUTOR", "ADMIN")) {
                call(post("/api/v1/ai/support/" + what), staff, role, "{\"ticketId\":\"" + ticket + "\",\"instruction\":\"x\",\"purpose\":\"READ\"}").andExpect(status().isForbidden());
            }
        }
        support("reply", "instruction", " ").andExpect(status().isBadRequest());
        admin(put("/api/v1/ai/admin/features"), "[{\"feature\":\"SUPPORT_REPLY\",\"role\":\"SUPPORT\",\"enabled\":false,\"dailyLimit\":5}]").andExpect(status().isOk());
        support("reply", "instruction", "Soạn").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("FEATURE_DISABLED"));
        verify(model, never()).complete(any(), any());
    }

    @Test
    void aSuggestedCategoryTheRequestCannotHaveIsDropped() throws Exception {
        answers("{\"refusal\":\"NONE\",\"category\":\"REFUND\",\"priority\":\"HIGH\"}");
        support("triage").andExpect(jsonPath("$.category").value("REFUND")).andExpect(jsonPath("$.priority").value("HIGH"));
        for (String code : List.of("PAYOUT", "REFUND_NOW")) { // for tutors only; made up
            answers("{\"refusal\":\"NONE\",\"category\":\"" + code + "\",\"priority\":\"NORMAL\"}");
            support("triage").andExpect(status().isOk()).andExpect(jsonPath("$.category").isEmpty()).andExpect(jsonPath("$.priority").value("NORMAL"));
        }
        answers("{\"refusal\":\"NONE\",\"category\":\"REFUND\",\"priority\":\"NOW\"}");
        support("triage").andExpect(status().isServiceUnavailable());
    }

    @Test
    void aFaqComesFromAResolvedRequestAndDoesNotCopyIt() throws Exception {
        support("faq").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));
        verify(model, never()).complete(any(), any());
        conversation("RESOLVED", "USER", "Mình học với cô Hà ở lớp chín mà micro không bật được. Giúp mình với", "SUPPORT", "Bạn cấp quyền micro nhé");
        answers("{\"refusal\":\"NONE\",\"question\":\"Micro không bật được?\",\"answer\":\"Cấp quyền micro cho trình duyệt.\",\"tags\":\"micro\"}");
        support("faq").andExpect(status().isOk()).andExpect(jsonPath("$.question").value("Micro không bật được?")).andExpect(jsonPath("$.tags").value("micro"));
        for (String answer : List.of("Mình học với cô Hà ở lớp chín mà micro không bật được. Hãy cấp quyền.", "Chờ 3 ngày.")) {
            answers("{\"refusal\":\"NONE\",\"question\":\"Micro?\",\"answer\":\"" + answer + "\",\"tags\":\"\"}");
            support("faq").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_BAD_FORMAT"));
        }
    }

    /** The answers people see while no provider is chosen pass the same checks. */
    @Test
    void theMockProviderAnswersInEveryFeature() throws Exception {
        mock();
        support("reply", "instruction", "Soạn câu trả lời").andExpect(jsonPath("$.sources[0].ref").value("POL-START")).andExpect(jsonPath("$.text").value(containsString("15 phút")));
        support("reply", "instruction", "Viết lại lịch sự hơn", "draft", "Không được đâu").andExpect(jsonPath("$.text").value("Chào bạn, Không được đâu. Cảm ơn bạn đã thông cảm."));
        support("reply", "instruction", "Ngắn gọn hơn", "draft", "Câu một. Câu hai. Câu ba. Câu bốn.").andExpect(jsonPath("$.text").value("Câu một. Câu hai."));
        support("summary", "purpose", "ADMIN").andExpect(jsonPath("$.text").value(startsWith("Người dùng nêu: Chào bạn."))).andExpect(jsonPath("$.text").value(containsString("Admin")));
        conversation("RESOLVED", "USER", "Mình cần hoàn tiền gấp, 500.000 bị trừ hai lần");
        support("triage").andExpect(jsonPath("$.category").value("REFUND")).andExpect(jsonPath("$.priority").value("URGENT"));
        conversation("RESOLVED", "USER", "Ảnh bị mờ zzz qqq");
        support("reply", "instruction", "Soạn câu trả lời").andExpect(jsonPath("$.sources", hasSize(0))).andExpect(jsonPath("$.text").value(containsString("cho mình biết thêm")));
        support("faq").andExpect(jsonPath("$.answer").value(not(containsString("Ảnh bị mờ"))));
        conversation("IN_PROGRESS"); // only files so far
        support("reply", "instruction", "Soạn câu trả lời").andExpect(status().isOk());
        support("summary", "purpose", "READ").andExpect(status().isOk());
        support("triage").andExpect(jsonPath("$.category").value("OTHER"));
    }
}
