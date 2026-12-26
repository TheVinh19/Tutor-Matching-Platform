package vn.giasu.ai.control;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.ai.AiPostgresTest;
import vn.giasu.common.web.ApiException;

/** Limits per feature and per account, and uses held for an operation of several calls. */
class AiLimitsPostgresTest extends AiPostgresTest {
    @Autowired AiLimits limits;
    @Autowired PlatformTransactionManager transactions;

    final UUID tutor = UUID.randomUUID();

    UUID hold(AiFeature feature) {
        UUID operation = UUID.randomUUID();
        limits.hold(operation, tutor, "TUTOR", feature, AiStep.QUESTION_GENERATE);
        return operation;
    }

    static String code(org.junit.jupiter.api.function.Executable e) { return assertThrows(ApiException.class, e).code(); }

    void rule(String feature, String role, boolean enabled, int limit) throws Exception {
        admin(put("/api/v1/ai/admin/features"), "[{\"feature\":\"" + feature + "\",\"role\":\"" + role + "\",\"enabled\":" + enabled + ",\"dailyLimit\":" + limit
                + "}]").andExpect(status().isOk());
    }

    /** How many of 24 calls at the same moment get through. */
    static int together(Callable<?> call) throws Exception {
        try (var pool = Executors.newFixedThreadPool(12)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                results.add(pool.submit(() -> {
                    try { call.call(); return true; } catch (ApiException e) { return false; }
                }));
            }
            int through = 0;
            for (Future<Boolean> r : results) if (r.get()) through++;
            return through;
        }
    }

    @Test
    void callsAtTheSameMomentNeverGoOverTheFeatureLimit() throws Exception {
        assertEquals(10, together(() -> hold(AiFeature.GENERATE)));
        assertEquals(10, used("GENERATE"));
        assertEquals("DAILY_LIMIT", code(() -> hold(AiFeature.GENERATE)));
        hold(AiFeature.EDIT); // another feature has its own limit
    }

    @Test
    void norOverTheLimitOfTheAccountForAllFeaturesTogether() throws Exception {
        configure(7, true).andExpect(status().isOk());
        List<AiFeature> features = List.of(AiFeature.GENERATE, AiFeature.EDIT, AiFeature.REVIEW);
        var turn = new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(7, together(() -> hold(features.get(turn.getAndIncrement() % 3))));
        assertEquals(7, used("GENERATE") + used("EDIT") + used("REVIEW"));
    }

    @Test
    void anOperationCostsOneUseHoweverManyStepsItTakesAndEachStepRunsOnce() {
        UUID operation = hold(AiFeature.GENERATE);
        assertEquals("OPERATION_REPEATED", code(() -> limits.hold(operation, tutor, "TUTOR", AiFeature.GENERATE, AiStep.QUESTION_GENERATE)));
        limits.hold(operation, tutor, "TUTOR", AiFeature.GENERATE, AiStep.CHAT); // any other step
        assertEquals(1, used("GENERATE"));
        limits.settle(operation, true);
        assertEquals("OPERATION_REPEATED", code(() -> limits.hold(operation, tutor, "TUTOR", AiFeature.GENERATE, AiStep.QUESTION_GENERATE)));
        assertEquals("OPERATION_REPEATED", code(() -> limits.hold(operation, UUID.randomUUID(), "TUTOR", AiFeature.GENERATE, AiStep.TEST)));
        assertEquals("OPERATION_REPEATED", code(() -> limits.hold(operation, tutor, "TUTOR", AiFeature.EDIT, AiStep.TEST)));
        assertEquals(1, used("GENERATE"));
    }

    @Test
    void theSameOperationSentTwiceAtOnceRunsOnce() throws Exception {
        UUID operation = UUID.randomUUID();
        assertEquals(1, together(() -> { limits.hold(operation, tutor, "TUTOR", AiFeature.GENERATE, AiStep.QUESTION_GENERATE); return null; }));
        assertEquals(1, used("GENERATE"));
    }

    @Test
    void aFailedOperationGivesItsUseBackOnceToTheDayItWasTaken() throws Exception {
        UUID kept = hold(AiFeature.GENERATE);
        limits.settle(kept, true);
        UUID failed = hold(AiFeature.GENERATE);
        // it started before midnight
        jdbc.sql("INSERT INTO ai_usage (user_id, usage_date, feature, used) SELECT user_id, usage_date - 1, feature, 5 FROM ai_usage").update();
        jdbc.sql("UPDATE ai_operations SET usage_date = usage_date - 1 WHERE operation_id = ?").param(failed).update();
        together(() -> { limits.settle(failed, false); return null; });
        limits.settle(failed, true);
        limits.settle(kept, false); // already counted: stays so
        assertEquals(List.of(4, 2), jdbc.sql("SELECT used FROM ai_usage ORDER BY usage_date").query(Integer.class).list());
        assertEquals(List.of("COUNTED", "REFUNDED"), jdbc.sql("SELECT status FROM ai_operations ORDER BY status").query(String.class).list());
    }

    @Test
    void aUseHeldForTenMinutesIsGivenBackAndALaterStepTakesANewOne() {
        UUID lost = hold(AiFeature.GENERATE);
        UUID running = hold(AiFeature.GENERATE);
        limits.settle(hold(AiFeature.EDIT), true);
        jdbc.sql("UPDATE ai_operations SET held_at = now() - interval '11 minutes' WHERE operation_id = ?").param(lost).update();
        jdbc.sql("UPDATE ai_operations SET held_at = now() - interval '9 minutes' WHERE operation_id = ?").param(running).update();
        limits.releaseStale();
        limits.releaseStale();
        assertEquals(1, used("GENERATE"));
        assertEquals(1, used("EDIT"));
        limits.settle(lost, true); // too late, it was given back
        assertEquals(1, used("GENERATE"));
        limits.hold(lost, tutor, "TUTOR", AiFeature.GENERATE, AiStep.TEST);
        assertEquals(2, used("GENERATE"));
        limits.releaseStale();
        limits.settle(lost, true);
        limits.settle(running, true);
        assertEquals(2, used("GENERATE"));
        assertEquals(List.of("COUNTED", "COUNTED", "COUNTED"), jdbc.sql("SELECT status FROM ai_operations").query(String.class).list());
    }

    /** The tutor read the settings for nine minutes, then asked for the questions, which take a while. */
    @Test
    void theNextStepStartsTheTenMinutesAnew() {
        UUID operation = hold(AiFeature.GENERATE);
        jdbc.sql("UPDATE ai_operations SET held_at = now() - interval '9 minutes 50 seconds'").update();
        limits.hold(operation, tutor, "TUTOR", AiFeature.GENERATE, AiStep.TEST);
        jdbc.sql("UPDATE ai_operations SET held_at = held_at - interval '9 minutes'").update();
        limits.releaseStale();
        limits.settle(operation, true);
        assertEquals(1, used("GENERATE"));
    }

    @Test
    void aStepThatMeetsTheRefundTakesANewUse() throws Exception {
        UUID operation = hold(AiFeature.GENERATE);
        jdbc.sql("UPDATE ai_operations SET held_at = now() - interval '11 minutes'").update();
        try (var pool = Executors.newSingleThreadExecutor()) {
            Future<?> step = new TransactionTemplate(transactions).execute(tx -> {
                limits.releaseStale();
                Future<?> waiting = pool.submit(() -> limits.hold(operation, tutor, "TUTOR", AiFeature.GENERATE, AiStep.TEST));
                assertThrows(TimeoutException.class, () -> waiting.get(500, TimeUnit.MILLISECONDS));
                return waiting;
            });
            step.get(10, TimeUnit.SECONDS);
        }
        limits.settle(operation, true);
        assertEquals(1, used("GENERATE"));
    }

    @Test
    void eachFeatureHasItsOwnSwitchAndTheGeneralOneComesFirst() throws Exception {
        rule("GENERATE", "TUTOR", false, 1);
        assertEquals("FEATURE_DISABLED", code(() -> hold(AiFeature.GENERATE)));
        hold(AiFeature.EDIT);
        assertEquals("FEATURE_DISABLED", code(() -> limits.hold(UUID.randomUUID(), tutor, "LEARNER", AiFeature.EDIT, AiStep.TEST))); // no such feature for learners
        configure(100, false).andExpect(status().isOk());
        assertEquals("AI_DISABLED", code(() -> hold(AiFeature.GENERATE)));
        assertEquals(0, used("GENERATE"));

        configure(100, true).andExpect(status().isOk());
        rule("CHAT", "LEARNER", false, 30);
        String question = "{\"question\":\"Gia sư vào lớp trễ 15 phút thì sao?\"}";
        call(post("/api/v1/ai/chat"), UUID.randomUUID(), "LEARNER", question).andExpect(jsonPath("$.note.code").value("FEATURE_DISABLED"));
        call(post("/api/v1/ai/chat"), UUID.randomUUID(), "TUTOR", question).andExpect(status().isOk());
        admin(get("/api/v1/ai/admin/logs?status=BLOCKED"), null).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].errorMessage").value(containsString("đang tạm tắt"))).andExpect(jsonPath("$.items[0].accountRole").value("LEARNER"));
    }

    @Test
    void statusTellsWhatIsLeftForEachFeatureOfTheRole() throws Exception {
        configure(12, true).andExpect(status().isOk());
        for (int i = 0; i < 8; i++) hold(AiFeature.GENERATE);
        call(get("/api/v1/ai/status"), tutor, "TUTOR", null).andExpect(jsonPath("$.usedToday").value(8)).andExpect(jsonPath("$.remainingToday").value(4))
                .andExpect(jsonPath("$.resetAt").value(endsWith("+07:00"))).andExpect(jsonPath("$.features.length()").value(6))
                .andExpect(jsonPath("$.features[?(@.feature == 'GENERATE')].remainingToday").value(2))
                .andExpect(jsonPath("$.features[?(@.feature == 'GENERATE')].maxItems").value(40))
                .andExpect(jsonPath("$.features[?(@.feature == 'EDIT')].remainingToday").value(4)); // the account's limit comes first
        call(get("/api/v1/ai/status"), UUID.randomUUID(), "LEARNER", null)
                .andExpect(jsonPath("$.features[*].feature").value(org.hamcrest.Matchers.containsInAnyOrder("CHAT", "PRACTICE", "EXPLAIN")));
    }

    ResultActions held() throws Exception { return call(get("/api/v1/ai/status"), tutor, "TUTOR", null); }

    /** What the page asks before it offers the next step: an id alone does not say that its use is still there. */
    @Test
    void statusNamesTheOperationsThatStillHoldAUse() throws Exception {
        rule("GENERATE", "TUTOR", true, 2);
        UUID read = hold(AiFeature.GENERATE);
        limits.settle(hold(AiFeature.GENERATE), true);
        held().andExpect(jsonPath("$.heldOperations", org.hamcrest.Matchers.contains(read.toString())))
                .andExpect(jsonPath("$.features[?(@.feature == 'GENERATE')].remainingToday").value(0));
        call(get("/api/v1/ai/status"), UUID.randomUUID(), "TUTOR", null).andExpect(jsonPath("$.heldOperations.length()").value(0));

        jdbc.sql("UPDATE ai_operations SET held_at = now() - interval '11 minutes' WHERE operation_id = ?").param(read).update();
        limits.releaseStale();
        held().andExpect(jsonPath("$.heldOperations.length()").value(0)).andExpect(jsonPath("$.features[?(@.feature == 'GENERATE')].remainingToday").value(1));
        // Another tab takes the use that came back; the step that comes late is refused and costs nothing.
        limits.settle(hold(AiFeature.GENERATE), true);
        assertEquals("DAILY_LIMIT", code(() -> limits.hold(read, tutor, "TUTOR", AiFeature.GENERATE, AiStep.TEST)));
        assertEquals(2, used("GENERATE"));
        assertEquals("REFUNDED", jdbc.sql("SELECT status FROM ai_operations WHERE operation_id = ?").param(read).query(String.class).single());
        held().andExpect(jsonPath("$.heldOperations.length()").value(0));
    }

    @Test
    void adminChangesLimitsAndSwitches() throws Exception {
        admin(get("/api/v1/ai/admin/features"), null).andExpect(jsonPath("$.length()").value(13))
                .andExpect(jsonPath("$[?(@.feature == 'PRACTICE')].dailyLimit").value(3));
        String change = "[{\"feature\":\"PRACTICE\",\"role\":\"LEARNER\",\"enabled\":true,\"dailyLimit\":5,\"maxItems\":15,\"maxOutputTokens\":4000}]";
        admin(put("/api/v1/ai/admin/features"), change).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(13))
                .andExpect(jsonPath("$[?(@.feature == 'PRACTICE')].maxItems").value(15)).andExpect(jsonPath("$[?(@.feature == 'GENERATE')].dailyLimit").value(10));
        for (String bad : List.of("[]", change.replace("5,", "0,"), change.replace("\"LEARNER\"", "\"ADMIN\""), change.replace("\"LEARNER\"", "\"TUTOR\""),
                change.replace("4000", "10"), change.replace("PRACTICE", "TEST"))) {
            admin(put("/api/v1/ai/admin/features"), bad).andExpect(status().isBadRequest());
        }
        call(put("/api/v1/ai/admin/features"), tutor, "TUTOR", change).andExpect(status().isForbidden());
        call(get("/api/v1/ai/admin/features"), tutor, "TUTOR", null).andExpect(status().isForbidden());
    }

    @Test
    void theAnswerOverTheLimitSaysWhenNewUsesCome() throws Exception {
        rule("EXPLAIN", "LEARNER", true, 1);
        when(model.complete(any(), any())).thenReturn(reply("{\"refusal\":\"NONE\",\"text\":\"vì 1 + 1 = 2\"}"));
        UUID learner = UUID.randomUUID();
        for (int asked = 1; asked <= 2; asked++) {
            ResultActions r = call(post("/api/v1/ai/internal/questions/explain"), UUID.randomUUID(), "SERVICE", "{\"operationId\":\"" + UUID.randomUUID() + "\",\"userId\":\""
                    + learner + "\",\"role\":\"LEARNER\",\"subject\":\"TOAN\",\"level\":\"THCS\",\"question\":{\"ref\":\"q1\",\"content\":\"1 + 1 = ?\","
                    + "\"options\":[\"1\",\"2\",\"3\",\"4\"],\"correct\":\"B\"}}");
            if (asked == 1) r.andExpect(status().isOk());
            else r.andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("DAILY_LIMIT"))
                .andExpect(jsonPath("$.details.resetAt").value(containsString("T00:00:00+07:00")));
        }
    }
}
