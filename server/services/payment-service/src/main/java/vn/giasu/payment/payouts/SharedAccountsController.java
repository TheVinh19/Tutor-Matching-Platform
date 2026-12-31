package vn.giasu.payment.payouts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** For tutor-service, signs of cheating (P13): who among these people gets money at the same account. Only who, never which account. */
@RestController
class SharedAccountsController {
    record PeopleRequest(@NotNull @Size(max = 1000) List<@NotNull UUID> ids) {}

    private final JdbcClient jdbc;

    private final String demoEmail;

    /** demoEmail: DemoPaypalAccounts gives it to every demo account, so sharing it says nothing. */
    SharedAccountsController(JdbcClient jdbc, @Value("${payment.paypal.demo-email}") String demoEmail) {
        this.jdbc = jdbc;
        this.demoEmail = demoEmail;
    }

    @PostMapping("/api/v1/payments/internal/shared-accounts")
    List<List<UUID>> shared(@Valid @RequestBody PeopleRequest r) {
        if (r.ids().isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT array_agg(DISTINCT id ORDER BY id) FROM (
                    SELECT tutor_id AS id, bank_code, lower(account_no) AS account FROM tutor_payout_accounts WHERE tutor_id IN (:ids)
                    UNION ALL SELECT learner_id, bank_code, lower(account_no) FROM learner_refund_accounts WHERE learner_id IN (:ids)) a
                WHERE account <> lower(:demo) GROUP BY bank_code, account HAVING count(DISTINCT id) > 1""")
                .param("ids", r.ids()).param("demo", demoEmail).query((rs, n) -> Arrays.asList((UUID[]) rs.getArray(1).getArray())).list();
    }
}
