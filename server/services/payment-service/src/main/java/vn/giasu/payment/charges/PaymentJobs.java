package vn.giasu.payment.charges;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.refunds.Refunds;

/**
 * Time-driven steps of a payment, every second and at each demo clock step: open requests expire after 10 minutes, refund orders go out
 * after commit and an unanswered one is looked up every minute. A payment booking never answered is reported to it again.
 */
@Component
public class PaymentJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(PaymentJobs.class);
    private static final Duration ANSWER_WAIT = Duration.ofMinutes(10);

    private final JdbcClient jdbc;
    private final Refunds refunds;
    private final PartnerClient partner;
    private final Outbox outbox;

    PaymentJobs(JdbcClient jdbc, Refunds refunds, PartnerClient partner, Outbox outbox) {
        this.jdbc = jdbc;
        this.refunds = refunds;
        this.partner = partner;
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${payment.jobs.delay:1000}")
    void tick() { runDue(); }

    @Override
    public synchronized void runDue() {
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', updated_at = app_now() WHERE status = 'PENDING' AND expires_at <= app_now()").update();
        refunds.find("f.status = 'PENDING'").forEach(this::send);
        refunds.find("f.status = 'SENT' AND f.updated_at <= app_now() - interval '1 minute'").forEach(this::lookup);
        resendUnanswered();
    }

    /** Money is held but booking has neither confirmed nor refused the schedule after 10 minutes: report the payment again. */
    private void resendUnanswered() {
        List<Charges.Charge> unanswered = jdbc.sql(Charges.SELECT + " WHERE status = 'PAID' AND plan_confirmed_at IS NULL AND kind <> 'PENALTY' ORDER BY updated_at LIMIT 50")
                .query(Charges.Charge.class).list();
        for (Charges.Charge c : unanswered) {
            if (outbox.resend(Refunds.TOPIC, c.planId().toString(), Charges.TOP_UP.equals(c.kind()) ? "TopUpPaid" : "PaymentSucceeded", ANSWER_WAIT) > 0) {
                log.warn("No answer from booking for paid charge {}, reporting the payment again", c.id());
            }
        }
    }

    /** Sent here and not where the order is written: the partner answers on the same rows by webhook, so they must be committed. */
    private void send(Refunds.Refund f) {
        try {
            partner.refund(f.id(), f.provider(), f.providerTxn(), f.amount());
            refunds.sent(f.id());
        } catch (RestClientException e) {
            log.warn("Refund {} not sent, retrying: {}", f.id(), e.getMessage());
        }
    }

    /** Asks the partner what became of an order whose answer never arrived. */
    void lookup(Refunds.Refund f) {
        try {
            String result = partner.lookup(f.id());
            refunds.answered(f.id(), result);
            refunds.stillOpen(f.id(), !"NOT_FOUND".equals(result));
        } catch (RestClientException e) {
            log.warn("Refund lookup of {} failed: {}", f.id(), e.getMessage());
        }
    }

    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("""
                SELECT min(t) FROM (
                    SELECT expires_at AS t FROM charges WHERE status = 'PENDING'
                    UNION ALL SELECT updated_at + interval '1 minute' FROM refunds WHERE status = 'SENT'
                ) due WHERE t > app_now()""").query(OffsetDateTime.class).optional().map(OffsetDateTime::toInstant);
    }

    /** The partner stamps paidAt on the same time line as the platform. */
    @Override
    public void afterJump() { partner.setShift(AppTime.shift().toMillis()); }

    @Override
    public void reset() { partner.reset(); }
}
