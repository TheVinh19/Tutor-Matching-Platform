package vn.giasu.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.DemoJob;
import vn.giasu.payment.partner.PaypalClient;

/**
 * Gives identity's demo tutors and learners (DemoAccountSeeder) one PayPal Sandbox account to receive money, at start and after a demo reset.
 * An account someone typed in stays. Nothing without PAYPAL_DEMO_EMAIL or the PayPal keys.
 */
@Component
@Profile("demo")
class DemoPaypalAccounts implements ApplicationRunner, DemoJob {
    private final JdbcClient jdbc;
    private final PaypalClient paypal;
    private final String email;

    DemoPaypalAccounts(JdbcClient jdbc, PaypalClient paypal, @Value("${payment.paypal.demo-email}") String email) {
        this.jdbc = jdbc;
        this.paypal = paypal;
        this.email = email;
    }

    @Override
    public void run(ApplicationArguments args) { reset(); }

    @Override
    public void runDue() {}

    @Override
    public void reset() {
        if (email.isBlank() || !paypal.configured()) return;
        // Ids: tutor1 and 2 are ...002 and 003, tutor3 to 17 are ...103 to 117, learner1 and 2 are ...004 and 005.
        jdbc.sql("""
                INSERT INTO tutor_payout_accounts (tutor_id, bank_code, account_no, holder)
                SELECT ('00000000-0000-0000-0000-' || lpad((CASE WHEN n <= 2 THEN n + 1 ELSE n + 100 END)::text, 12, '0'))::uuid, 'PAYPAL', ?, 'Gia su Demo ' || n
                FROM generate_series(1, 17) n ON CONFLICT DO NOTHING""").param(email).update();
        jdbc.sql("""
                INSERT INTO learner_refund_accounts (learner_id, bank_code, account_no, holder)
                SELECT ('00000000-0000-0000-0000-' || lpad((n + 3)::text, 12, '0'))::uuid, 'PAYPAL', ?, 'Hoc sinh Demo ' || n
                FROM generate_series(1, 2) n ON CONFLICT DO NOTHING""").param(email).update();
    }
}
