package vn.giasu.ai.control;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.ai.control.AiSettings.Config;
import vn.giasu.common.web.ApiException;

/** What calls cost: an estimate from their tokens and the prices an admin entered. Days are real days in Vietnam, as for the limits. */
@Component
class AiCosts {
    private static final Logger log = LoggerFactory.getLogger(AiCosts.class);

    record Price(AiProvider provider, String model, BigDecimal inputUsdPerMillion, BigDecimal outputUsdPerMillion, LocalDate effectiveFrom) {}

    /** For a query on ai_logs l: p is the price in force on the day of the call, empty when there was none. */
    static final String PRICE = """
            LEFT JOIN LATERAL (SELECT input_usd_per_million AS i, output_usd_per_million AS o FROM ai_model_prices
                                WHERE provider = l.provider AND model = l.model AND effective_from <= (l.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
                                ORDER BY effective_from DESC LIMIT 1) p ON true""";
    /** Empty when the call has no price; a call without tokens cost nothing that is known. */
    static final String COST = """
            CASE WHEN l.provider = 'MOCK' THEN 0
                 WHEN coalesce(l.tokens_in, l.tokens_out) IS NOT NULL THEN (coalesce(l.tokens_in, 0) * p.i + coalesce(l.tokens_out, 0) * p.o) / 1000000 END""";
    static final String UNPRICED = "l.provider <> 'MOCK' AND coalesce(l.tokens_in, l.tokens_out) IS NOT NULL AND p.i IS NULL";

    private static final String IN_FORCE = " FROM ai_model_prices WHERE provider = ? AND model = ? AND effective_from <= ? ORDER BY effective_from DESC LIMIT 1";

    private final JdbcClient jdbc;

    AiCosts(JdbcClient jdbc) { this.jdbc = jdbc; }

    List<Price> prices() {
        return jdbc.sql("SELECT provider, model, input_usd_per_million, output_usd_per_million, effective_from FROM ai_model_prices "
                + "ORDER BY provider, model, effective_from DESC").query(Price.class).list();
    }

    /** The same model and day again corrects the price. */
    void save(Price p) {
        jdbc.sql("""
                INSERT INTO ai_model_prices (provider, model, input_usd_per_million, output_usd_per_million, effective_from) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (provider, model, effective_from) DO UPDATE SET input_usd_per_million = excluded.input_usd_per_million,
                       output_usd_per_million = excluded.output_usd_per_million""")
                .params(p.provider().name(), p.model(), p.inputUsdPerMillion(), p.outputUsdPerMillion(), p.effectiveFrom()).update();
    }

    private boolean priced(AiProvider provider, String model) {
        return jdbc.sql("SELECT 1" + IN_FORCE).params(provider.name(), model, AiLimits.today()).query(Integer.class).optional().isPresent();
    }

    /** Adds one call to today's cost; nothing for a model without a price. A cost that cannot be written must not break the feature. */
    void add(AiProvider provider, String model, Integer tokensIn, Integer tokensOut) {
        if (tokensIn == null && tokensOut == null) return;
        try {
            jdbc.sql("INSERT INTO ai_daily_cost (usage_date, cost_usd) SELECT ?, cost FROM (SELECT (? * input_usd_per_million + ? * output_usd_per_million)"
                            + " / 1000000 AS cost" + IN_FORCE + ") p ON CONFLICT (usage_date) DO UPDATE SET cost_usd = ai_daily_cost.cost_usd + excluded.cost_usd")
                    .params(AiLimits.today(), tokensIn == null ? 0 : tokensIn, tokensOut == null ? 0 : tokensOut, provider.name(), model, AiLimits.today()).update();
        } catch (DataAccessException e) {
            log.error("AI cost not written", e);
        }
    }

    BigDecimal today() {
        return jdbc.sql("SELECT coalesce((SELECT cost_usd FROM ai_daily_cost WHERE usage_date = ?), 0)").param(AiLimits.today()).query(BigDecimal.class).single();
    }

    /** 409 PRICE_MISSING: without a price the calls of this model would not count towards the limit. */
    void requirePrice(Config c) {
        if (c.simulated() || c.dailyCostLimitUsd() == null || priced(c.provider(), c.model())) return;
        throw new ApiException(HttpStatus.CONFLICT, "PRICE_MISSING",
                "Model " + c.model() + " chưa có giá nên không tính được trần chi phí. Nhập giá trước, hoặc bỏ trần chi phí.");
    }

    /** A soft limit: calls under way when it is reached still finish. The mock provider costs nothing and goes on. */
    void requireBudget(Config c) {
        if (!c.simulated() && c.dailyCostLimitUsd() != null && today().compareTo(c.dailyCostLimitUsd()) >= 0) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_DISABLED", "AI đã dùng hết ngân sách hôm nay, vui lòng thử lại vào ngày mai.");
        }
    }
}
