package vn.giasu.payment.pricing;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** P15 tuition table, owned by payment. For tutor-service, which compares it with the learner's budget. */
@RestController
class RankPriceController {
    record RankPrice(int rank, String mode, long perSession) {}

    private final JdbcClient jdbc;

    RankPriceController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** VND for one session of 120 minutes. */
    @GetMapping("/api/v1/payments/internal/rank-prices")
    List<RankPrice> rankPrices() {
        return jdbc.sql("SELECT rank, mode, per_session FROM rank_prices ORDER BY rank, mode").query(RankPrice.class).list();
    }
}
