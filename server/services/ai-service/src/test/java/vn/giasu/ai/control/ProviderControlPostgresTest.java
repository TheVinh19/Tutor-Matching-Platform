package vn.giasu.ai.control;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.ai.AiPostgresTest;
import vn.giasu.ai.control.AiClient.Options;
import vn.giasu.ai.control.AiClient.Reply;

/** Which provider a call goes to: the settings, the test accounts, the provider's terms and the person's own consent (plan 14.5, PV-01 to PV-09). */
class ProviderControlPostgresTest extends AiPostgresTest {
    final UUID tester = UUID.randomUUID();
    final UUID someone = UUID.randomUUID();
    final List<Options> called = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void provider() { answering(o -> reply(CHAT_ANSWER)); }

    void answering(Function<Options, Reply> answers) {
        doAnswer(i -> {
            Options o = i.getArgument(1);
            called.add(o);
            return answers.apply(o);
        }).when(model).complete(any(), any());
    }

    List<String> providers() { return called.stream().map(o -> o.provider() + " " + o.model()).toList(); }

    ResultActions rule(AiProvider p, String minorsRule, boolean confirmed) throws Exception {
        return admin(put("/api/v1/ai/admin/provider-rules/" + p), "{\"minorsRule\":\"" + minorsRule
                + "\",\"termsUrl\":\"https://example.com/terms\",\"reviewedOn\":\"2026-12-25\",\"note\":\"đã đọc\",\"confirmed\":" + confirmed + "}");
    }

    ResultActions consent(UUID who, String role, String kind) throws Exception { return consent(who, role, kind, AiConsents.TEXT_VERSION); }

    ResultActions consent(UUID who, String role, String kind, String textVersion) throws Exception {
        return call(put("/api/v1/ai/consent"), who, role, "{\"kind\":\"" + kind + "\",\"textVersion\":\"" + textVersion + "\"}");
    }

    /** Five questions of an exam, as assessment-service asks for them. */
    ResultActions generate(UUID tutor) throws Exception {
        return call(post("/api/v1/ai/internal/questions/generate"), UUID.randomUUID(), "SERVICE", "{\"operationId\":\"" + UUID.randomUUID() + "\",\"userId\":\"" + tutor
                + "\",\"role\":\"TUTOR\",\"spec\":{\"subject\":\"TOAN\",\"level\":\"THCS\",\"topics\":[{\"code\":\"t1\",\"name\":\"Căn bậc hai\"}],"
                + "\"cells\":[{\"topic\":\"t1\",\"difficulty\":1,\"count\":5}]}}");
    }

    ResultActions myStatus(UUID who) throws Exception { return call(get("/api/v1/ai/status"), who, "LEARNER", null); }

    void openToEveryone(AiProvider p) throws Exception {
        rule(p, "GUARDIAN_CONSENT", true).andExpect(status().isOk());
        configure("provider", p, "rollout", "EVERYONE").andExpect(status().isOk());
    }

    @Test
    void onlyTestAccountsReachTheProviderChosenAndAChangeAppliesToTheNextCall() throws Exception {
        testAccount(tester);
        configure("provider", "OPENAI").andExpect(status().isOk()).andExpect(jsonPath("$.rollout").value("TEST_ACCOUNTS")).andExpect(jsonPath("$.hasMinors").value(true));
        chat(tester, "LEARNER").andExpect(status().isOk());
        chat(someone, "LEARNER").andExpect(status().isOk());
        myStatus(tester).andExpect(jsonPath("$.simulated").value(false)).andExpect(jsonPath("$.consentRequired").value(false));
        myStatus(someone).andExpect(jsonPath("$.simulated").value(true)).andExpect(jsonPath("$.consentRequired").value(false));

        configure("provider", "GEMINI", "model", "gemini-3.8-flash").andExpect(status().isOk());
        chat(tester, "LEARNER").andExpect(status().isOk());
        admin(delete("/api/v1/ai/admin/test-accounts/" + tester), null).andExpect(status().isNoContent());
        chat(tester, "LEARNER").andExpect(status().isOk());
        assertEquals(List.of("OPENAI gpt-6-luna", "MOCK mock", "GEMINI gemini-3.8-flash", "MOCK mock"), providers());
        assertEquals(List.of("OPENAI", "MOCK", "GEMINI", "MOCK"), jdbc.sql("SELECT provider FROM ai_logs ORDER BY id").query(String.class).list());
        assertEquals(null, called.get(1).temperature(), "the temperature belongs to the provider it was set for");

        configure("provider", "MOCK").andExpect(status().isOk());
        myStatus(someone).andExpect(jsonPath("$.simulated").value(true));
    }

    @Test
    void aTestAccountIsAddedOnlyWithTheAdminsWordThatItBelongsToAnAdult() throws Exception {
        for (String bad : List.of("{\"accountId\":\"" + tester + "\"}", "{\"accountId\":\"" + tester + "\",\"adult\":false}", "{\"adult\":true}")) {
            admin(post("/api/v1/ai/admin/test-accounts"), bad).andExpect(status().isBadRequest());
        }
        testAccount(tester);
        testAccount(tester);
        admin(get("/api/v1/ai/admin/test-accounts"), null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].accountId").value(tester.toString()))
                .andExpect(jsonPath("$[0].addedBy").value(ADMIN.toString())).andExpect(jsonPath("$[0].addedAt").isNotEmpty());
    }

    @Test
    void aProviderWithoutAKeyCannotBeTurnedOn() throws Exception {
        configure("provider", "OPENAI").andExpect(status().isOk());
        configure("provider", "CLAUDE", "maxTokens", 999).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_KEY_MISSING"));
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.provider").value("OPENAI")).andExpect(jsonPath("$.maxTokens").value(200));
        // but AI can always be turned off, also after the key was taken away
        configure("provider", "CLAUDE", "enabled", false).andExpect(status().isOk());
        configure("provider", "CLAUDE").andExpect(jsonPath("$.code").value("AI_KEY_MISSING"));
    }

    @Test
    void openingToEveryoneNeedsConfirmedTermsThatFitTheUsers() throws Exception {
        configure("provider", "GEMINI", "rollout", "EVERYONE").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_ALLOWED"))
                .andExpect(jsonPath("$.details.missing", contains("RULES_NOT_CONFIRMED", "MINORS_NOT_ALLOWED")));
        rule(AiProvider.GEMINI, "NOT_ALLOWED", true).andExpect(status().isOk()).andExpect(jsonPath("$.confirmedBy").value(ADMIN.toString()))
                .andExpect(jsonPath("$.termsUrl").value("https://example.com/terms"));
        configure("provider", "GEMINI", "rollout", "EVERYONE").andExpect(status().isConflict())
                .andExpect(jsonPath("$.details.missing", contains("MINORS_NOT_ALLOWED")));
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.provider").value("MOCK"));
        configure("provider", "GEMINI", "rollout", "EVERYONE", "hasMinors", false).andExpect(status().isOk());

        // while it is open, neither side of the condition can be taken away
        configure("provider", "GEMINI", "rollout", "EVERYONE", "hasMinors", true).andExpect(status().isConflict());
        rule(AiProvider.GEMINI, "NOT_ALLOWED", false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_ALLOWED"));
        admin(get("/api/v1/ai/admin/provider-rules"), null).andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.provider == 'GEMINI')].confirmedAt").isNotEmpty())
                .andExpect(jsonPath("$[?(@.provider == 'OPENAI')].minorsRule").value("GUARDIAN_CONSENT"));
        rule(AiProvider.OPENAI, "GUARDIAN_CONSENT", true).andExpect(status().isOk());
        rule(AiProvider.OPENAI, "GUARDIAN_CONSENT", false).andExpect(status().isOk()).andExpect(jsonPath("$.confirmedBy").value(nullValue()));
        configure("rollout", "EVERYONE").andExpect(status().isOk()); // the mock provider has no terms

        jdbc.sql("UPDATE ai_config SET provider = 'CLAUDE', rollout = 'TEST_ACCOUNTS'").update(); // its key was taken away since
        rule(AiProvider.CLAUDE, "SAFEGUARDS", true).andExpect(status().isOk());
    }

    @Test
    void onceOpenToEveryoneEachPersonMustAgreeFirstAndMayTakeItBack() throws Exception {
        openToEveryone(AiProvider.OPENAI);
        myStatus(someone).andExpect(jsonPath("$.consentRequired").value(true)).andExpect(jsonPath("$.simulated").value(false));
        chat(someone, "LEARNER").andExpect(jsonPath("$.note.code").value("AI_CONSENT_REQUIRED"));
        assertEquals(List.of(), providers());
        assertEquals(0, used("CHAT"));
        admin(get("/api/v1/ai/status"), null).andExpect(jsonPath("$.consentRequired").value(false)); // has nothing to use AI for
        admin(get("/api/v1/ai/admin/logs?status=BLOCKED"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].provider").value("OPENAI"));

        call(get("/api/v1/ai/consent"), someone, "LEARNER", null).andExpect(jsonPath("$.text.length()").isNumber()).andExpect(jsonPath("$.textVersion").isNotEmpty())
                .andExpect(jsonPath("$.kind").value(nullValue()));
        consent(someone, "LEARNER", "GUARDIAN").andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("GUARDIAN")).andExpect(jsonPath("$.agreedAt").isNotEmpty());
        myStatus(someone).andExpect(jsonPath("$.consentRequired").value(false));
        chat(someone, "LEARNER").andExpect(status().isOk());
        consent(someone, "LEARNER", "ADULT").andExpect(jsonPath("$.kind").value("ADULT"));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM ai_consents WHERE revoked_at IS NULL").query(Integer.class).single());

        call(delete("/api/v1/ai/consent"), someone, "LEARNER", null).andExpect(status().isNoContent());
        chat(someone, "LEARNER").andExpect(jsonPath("$.note.code").value("AI_CONSENT_REQUIRED"));
        assertEquals(2, jdbc.sql("SELECT count(DISTINCT revoked_at) FROM ai_consents").query(Integer.class).single()); // kept as evidence, each with its own time

        consent(someone, "LEARNER", "ADULT").andExpect(status().isOk());
        jdbc.sql("UPDATE ai_consents SET text_version = 'cũ'").update();
        chat(someone, "LEARNER").andExpect(jsonPath("$.note.code").value("AI_CONSENT_REQUIRED")); // agreed to another text
        testAccount(tester);
        chat(tester, "TUTOR").andExpect(status().isOk()); // the admin has vouched for test accounts
        assertEquals(List.of("OPENAI gpt-6-luna", "OPENAI gpt-6-luna"), providers());

        for (String bad : List.of("PARENT", "")) consent(someone, "LEARNER", bad).andExpect(status().isBadRequest());
        for (String role : List.of("ADMIN", "SUPPORT")) consent(UUID.randomUUID(), role, "ADULT").andExpect(status().isForbidden());
    }

    /** The page was open while a new text came into force. */
    @Test
    void nobodyAgreesToATextTheyHaveNotSeen() throws Exception {
        openToEveryone(AiProvider.OPENAI);
        consent(someone, "LEARNER", "ADULT", "2025-01").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONSENT_TEXT_CHANGED"));
        call(put("/api/v1/ai/consent"), someone, "LEARNER", "{\"kind\":\"ADULT\"}").andExpect(status().isBadRequest());
        myStatus(someone).andExpect(jsonPath("$.consentRequired").value(true));
    }

    /** Only a learner's account may belong to a child. */
    @Test
    void aTutorAgreesOnlyForThemselves() throws Exception {
        openToEveryone(AiProvider.OPENAI);
        consent(someone, "TUTOR", "GUARDIAN").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONSENT_KIND_NOT_ALLOWED"));
        call(get("/api/v1/ai/status"), someone, "TUTOR", null).andExpect(jsonPath("$.consentRequired").value(true));
        consent(someone, "TUTOR", "ADULT").andExpect(status().isOk());
        consent(someone, "TUTOR", "GUARDIAN").andExpect(status().isBadRequest());
        call(get("/api/v1/ai/consent"), someone, "TUTOR", null).andExpect(jsonPath("$.kind").value("ADULT")); // the refusal changed nothing
        consent(someone, "TUTOR", "GUARDIAN", "2025-01").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONSENT_TEXT_CHANGED"));
        for (String kind : List.of("ADULT", "GUARDIAN")) consent(UUID.randomUUID(), "LEARNER", kind).andExpect(status().isOk());
    }

    @Test
    void agreeingTwiceAtTheSameMomentLeavesOneConsent() throws Exception {
        List<Integer> answers = Collections.synchronizedList(new ArrayList<>());
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 16; i++) {
                pool.submit(() -> answers.add(consent(someone, "LEARNER", "ADULT").andReturn().getResponse().getStatus()));
            }
        }
        assertEquals(Collections.nCopies(16, 200), answers);
        assertEquals(1, jdbc.sql("SELECT count(*) FROM ai_consents WHERE revoked_at IS NULL").query(Integer.class).single());
    }

    /** The internal API is called by a service, but it is the tutor's consent that counts. */
    @Test
    void anotherServiceCannotUseAiForSomeoneWhoHasNotAgreed() throws Exception {
        openToEveryone(AiProvider.OPENAI);
        generate(someone).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_CONSENT_REQUIRED"));
        assertEquals(List.of(), providers());
        assertEquals(0, used("GENERATE"));
        consent(someone, "TUTOR", "ADULT").andExpect(status().isOk());
        generate(someone).andExpect(jsonPath("$.code").value("AI_BAD_FORMAT")); // it has answered, only not with questions
        assertEquals("OPENAI gpt-6-luna", providers().getFirst());
    }

    @Test
    void aRealProviderThatFailsIsReportedAndNeverReplacedByTheMock() throws Exception {
        testAccount(tester);
        configure("provider", "OPENAI").andExpect(status().isOk());
        answering(o -> { throw new IllegalStateException("500 server error"); });
        generate(tester).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        chat(tester, "LEARNER").andExpect(jsonPath("$.answer").value(containsString("15 phút trước giờ học"))); // the source itself
        assertEquals(List.of("OPENAI gpt-6-luna", "OPENAI gpt-6-luna"), providers());
    }

    @Test
    void aProviderCanBeTriedBeforeItIsSaved() throws Exception {
        String prompt = "{\"prompt\":\"hi\"";
        admin(post("/api/v1/ai/admin/config/test-prompt"), prompt + ",\"provider\":\"OPENAI\",\"model\":\"\",\"maxTokens\":300}").andExpect(status().isOk());
        admin(post("/api/v1/ai/admin/config/test-prompt"), prompt + ",\"provider\":\"GEMINI\",\"model\":\"m\",\"temperature\":1.5}").andExpect(status().isOk());
        admin(post("/api/v1/ai/admin/config/test-prompt"), prompt + "}").andExpect(status().isOk());
        assertEquals(List.of("OPENAI gpt-6-luna", "GEMINI m", "MOCK mock"), providers());
        assertEquals(300, called.getFirst().maxTokens());
        assertEquals(null, called.getFirst().temperature());
        assertEquals("1.5", called.get(1).temperature().toPlainString());
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.provider").value("MOCK"));

        admin(post("/api/v1/ai/admin/config/test-prompt"), prompt + ",\"provider\":\"CLAUDE\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AI_KEY_MISSING"));
        answering(o -> { throw new IllegalStateException("404 model not found, a@b.com"); });
        admin(post("/api/v1/ai/admin/config/test-prompt"), prompt + ",\"provider\":\"OPENAI\"}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_UNAVAILABLE")).andExpect(jsonPath("$.details.reason").value(containsString("404 model not found, [EMAIL]")));
    }

    @Test
    void everySaveIsKeptWithWhoMadeIt() throws Exception {
        configure("hasMinors", false).andExpect(status().isOk());
        configure("provider", "OPENAI", "hasMinors", true).andExpect(status().isOk());
        configure("provider", "CLAUDE").andExpect(status().isConflict());
        assertEquals(List.of("MOCK false", "OPENAI true"),
                jdbc.sql("SELECT (snapshot ->> 'provider') || ' ' || (snapshot ->> 'has_minors') FROM ai_config_history ORDER BY id").query(String.class).list());
        assertEquals(List.of(ADMIN), jdbc.sql("SELECT DISTINCT changed_by FROM ai_config_history").query(UUID.class).list());
    }

    @Test
    void onlyAdminDecidesWhoReachesAProvider() throws Exception {
        for (String role : List.of("LEARNER", "TUTOR", "SUPPORT")) {
            for (String path : List.of("provider-rules", "test-accounts", "prices")) {
                call(get("/api/v1/ai/admin/" + path), someone, role, null).andExpect(status().isForbidden());
            }
            call(put("/api/v1/ai/admin/provider-rules/OPENAI"), someone, role, "{\"minorsRule\":\"NONE\",\"confirmed\":true}").andExpect(status().isForbidden());
            call(post("/api/v1/ai/admin/test-accounts"), someone, role, "{\"accountId\":\"" + someone + "\",\"adult\":true}").andExpect(status().isForbidden());
            call(delete("/api/v1/ai/admin/test-accounts/" + someone), someone, role, null).andExpect(status().isForbidden());
            call(post("/api/v1/ai/admin/prices"), someone, role, "{\"provider\":\"OPENAI\",\"model\":\"m\",\"inputUsdPerMillion\":1,\"outputUsdPerMillion\":1}")
                    .andExpect(status().isForbidden());
        }
    }
}
