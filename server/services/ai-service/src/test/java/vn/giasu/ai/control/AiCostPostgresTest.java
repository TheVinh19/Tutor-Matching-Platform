package vn.giasu.ai.control;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.ai.AiPostgresTest;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;

/** What calls cost, and the limit of a day. The model of these tests takes 10 tokens in and 5 out for every call. */
class AiCostPostgresTest extends AiPostgresTest {
    @Autowired AiCosts costs;
    final UUID tester = UUID.randomUUID();
    final LocalDate today = LocalDate.now(AiLimits.ZONE);

    @BeforeEach
    void realProvider() throws Exception {
        testAccount(tester);
        configure("provider", "OPENAI").andExpect(status().isOk());
    }

    ResultActions price(String provider, String model, double in, double out, LocalDate from) throws Exception {
        return admin(post("/api/v1/ai/admin/prices"), "{\"provider\":\"" + provider + "\",\"model\":\"" + model + "\",\"inputUsdPerMillion\":" + in
                + ",\"outputUsdPerMillion\":" + out + (from == null ? "" : ",\"effectiveFrom\":\"" + from + "\"") + "}");
    }

    void logged(String day, String provider, Integer in, Integer out) {
        jdbc.sql("INSERT INTO ai_logs (user_id, feature, provider, model, prompt_masked, status, tokens_in, tokens_out, created_at) "
                + "VALUES (?, 'CHAT', ?, 'gpt-6-luna', '', 'OK', ?, ?, cast(? AS timestamptz))").params(tester, provider, in, out, day + "T00:00:00+07:00").update();
    }

    BigDecimal spent() { return costs.today().stripTrailingZeros(); }

    @Test
    void aCallCostsThePriceInForceOnItsDay() throws Exception {
        price("OPENAI", "gpt-6-luna", 1, 5, LocalDate.of(2020, 1, 1)).andExpect(status().isOk());
        price("OPENAI", "gpt-6-luna", 2, 10, LocalDate.of(2020, 3, 2)).andExpect(status().isOk());
        price("OPENAI", "gpt-6-luna", 100, 500, today.plusDays(1)).andExpect(jsonPath("$.length()").value(3));
        chat(tester, "LEARNER").andExpect(status().isOk());
        assertEquals(new BigDecimal("0.00007"), spent()); // 10 x 2 + 5 x 10, for a million
        logged("2020-03-01", "OPENAI", 1_000_000, 100_000);
        logged("2020-03-02", "OPENAI", 1_000_000, 100_000);
        logged("2020-03-03", "MOCK", 1_000_000, 100_000);
        logged("2020-03-03", "OPENAI", 1_000_000, null);
        logged("2020-03-03", "OPENAI", null, null);
        admin(get("/api/v1/ai/admin/logs?from=2020-03-01&to=2020-03-03"), null).andExpect(jsonPath("$.items[4].costUsd").value(1.5))
                .andExpect(jsonPath("$.items[3].costUsd").value(3.0)).andExpect(jsonPath("$.items[2].costUsd").value(0)).andExpect(jsonPath("$.items[1].costUsd").value(2.0))
                .andExpect(jsonPath("$.items[0].costUsd").value(nullValue()));
        admin(get("/api/v1/ai/admin/usage/summary?from=2020-03-01&to=2020-03-04"), null).andExpect(jsonPath("$.total.costUsd").value(6.5))
                .andExpect(jsonPath("$.total.unpriced").value(0)).andExpect(jsonPath("$.byDay[0].costUsd").value(1.5)).andExpect(jsonPath("$.byDay[2].costUsd").value(2.0))
                .andExpect(jsonPath("$.byDay[3].costUsd").value(0)).andExpect(jsonPath("$.byFeature[0].costUsd").value(6.5));
        admin(get("/api/v1/ai/admin/logs?provider=MOCK"), null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].provider").value("MOCK"));
    }

    @Test
    void aModelWithoutAPriceIsNotShownAsFree() throws Exception {
        chat(tester, "LEARNER").andExpect(status().isOk());
        chat(UUID.randomUUID(), "LEARNER").andExpect(status().isOk()); // the mock provider
        admin(get("/api/v1/ai/admin/logs?provider=OPENAI"), null).andExpect(jsonPath("$.items[0].costUsd").value(nullValue()));
        admin(get("/api/v1/ai/admin/usage/summary"), null).andExpect(jsonPath("$.total.costUsd").value(0)).andExpect(jsonPath("$.total.unpriced").value(1));
        assertEquals(0, spent().signum());
        price("OPENAI", "gpt-6-luna", 1, 5, null).andExpect(jsonPath("$[0].effectiveFrom").value(today.toString()));
        admin(get("/api/v1/ai/admin/usage/summary"), null).andExpect(jsonPath("$.total.costUsd").value(0.000035)).andExpect(jsonPath("$.total.unpriced").value(0));
    }

    @Test
    void theLimitOfADayStopsTheRealProviderOnly() throws Exception {
        price("OPENAI", "gpt-6-luna", 1000, 1000, null).andExpect(status().isOk()); // 0.015 a call
        configure("provider", "OPENAI", "dailyCostLimitUsd", 0.03).andExpect(status().isOk()).andExpect(jsonPath("$.dailyCostLimitUsd").value(0.03));
        chat(tester, "LEARNER").andExpect(status().isOk());
        chat(tester, "LEARNER").andExpect(status().isOk());
        chat(tester, "LEARNER").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_DISABLED"))
                .andExpect(jsonPath("$.message").value(containsString("ngân sách")));
        chat(UUID.randomUUID(), "LEARNER").andExpect(status().isOk());
        admin(post("/api/v1/ai/admin/config/test-prompt"), "{\"prompt\":\"hi\"}").andExpect(status().isServiceUnavailable());
        assertEquals(3, used("CHAT")); // a blocked call takes no use
        admin(get("/api/v1/ai/admin/logs?status=BLOCKED"), null).andExpect(jsonPath("$.total").value(2));
        admin(get("/api/v1/ai/admin/config"), null).andExpect(jsonPath("$.costTodayUsd").value(0.03));
        configure("provider", "OPENAI", "dailyCostLimitUsd", 1).andExpect(status().isOk());
        chat(tester, "LEARNER").andExpect(status().isOk());
        jdbc.sql("UPDATE ai_daily_cost SET usage_date = usage_date - 1, cost_usd = 1000").update();
        chat(tester, "LEARNER").andExpect(status().isOk()); // a new day
    }

    @Test
    void theLimitAlsoStopsAnExamHalfWayAndABrokenAnswerCostsToo() throws Exception {
        price("OPENAI", "gpt-6-luna", 1000, 1000, null).andExpect(status().isOk());
        configure("provider", "OPENAI", "dailyCostLimitUsd", 0.04).andExpect(status().isOk());
        when(model.complete(any(), any())).thenReturn(new Reply("{\"questions\":[", Stop.TRUNCATED, "length", 10, 5, null));
        call(post("/api/v1/ai/internal/questions/generate"), UUID.randomUUID(), "SERVICE", "{\"operationId\":\"" + UUID.randomUUID() + "\",\"userId\":\"" + tester
                + "\",\"role\":\"TUTOR\",\"spec\":{\"subject\":\"TOAN\",\"level\":\"THCS\",\"topics\":[{\"code\":\"t1\",\"name\":\"Căn bậc hai\"}],"
                + "\"cells\":[{\"topic\":\"t1\",\"difficulty\":1,\"count\":30}]}}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_DISABLED")).andExpect(jsonPath("$.message").value(containsString("ngân sách")));
        assertEquals(new BigDecimal("0.045"), spent()); // the first round of three; the second never started
        assertEquals(0, used("GENERATE"));
    }

    @Test
    void costsOfCallsAtTheSameMomentAddUp() throws Exception {
        price("OPENAI", "gpt-6-luna", 1000, 1000, null).andExpect(status().isOk());
        try (var pool = Executors.newFixedThreadPool(12)) {
            for (int i = 0; i < 40; i++) pool.submit(() -> costs.add(AiProvider.OPENAI, "gpt-6-luna", 10, 5));
        }
        assertEquals(new BigDecimal("0.6"), spent());
        costs.add(AiProvider.MOCK, "mock", 10, 5);
        costs.add(AiProvider.OPENAI, "gpt-6-luna", null, null);
        costs.add(AiProvider.OPENAI, "gpt-6-luna", 10, null); // a prompt that was blocked
        assertEquals(new BigDecimal("0.61"), spent());
    }

    /** Without a price nothing would ever count against the limit. */
    @Test
    void aLimitNeedsThePriceOfTheModel() throws Exception {
        configure("provider", "OPENAI", "dailyCostLimitUsd", 5).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_MISSING"));
        price("OPENAI", "gpt-6-luna", 1, 5, today.plusDays(1)).andExpect(status().isOk());
        configure("provider", "OPENAI", "dailyCostLimitUsd", 5).andExpect(status().isConflict());
        price("OPENAI", "gpt-6-luna", 1, 5, null).andExpect(status().isOk());
        configure("provider", "OPENAI", "dailyCostLimitUsd", 5).andExpect(status().isOk());
        configure("provider", "OPENAI", "model", "gpt-6.1-terra", "dailyCostLimitUsd", 5).andExpect(status().isConflict());
        configure("dailyCostLimitUsd", 5).andExpect(status().isOk());
        // Nor may an admin try a model whose calls would not count.
        admin(post("/api/v1/ai/admin/config/test-prompt"), "{\"prompt\":\"hi\",\"provider\":\"OPENAI\",\"model\":\"gpt-6.1-terra\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_MISSING"));
        assertEquals(0, used("TEST"));
    }

    @Test
    void aPriceIsCheckedAndCanBeCorrected() throws Exception {
        price("OPENAI", " m ", 1, 5, today).andExpect(status().isOk());
        price("OPENAI", "m", 1.25, 5, today).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].inputUsdPerMillion").value(1.25));
        price("GEMINI", "m", 1, 5, today).andExpect(jsonPath("$.length()").value(2));
        for (ResultActions bad : List.of(price("OPENAI", "m", -1, 5, today), price("OPENAI", "", 1, 5, today), price("MOCK", "mock", 1, 5, today),
                price("OPENAI", "m", 1, 100001, today))) {
            bad.andExpect(status().isBadRequest());
        }
        admin(get("/api/v1/ai/admin/prices"), null).andExpect(jsonPath("$.length()").value(2));
    }
}
