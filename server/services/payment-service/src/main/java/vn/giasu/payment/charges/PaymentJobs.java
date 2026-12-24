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
import vn.giasu.payment.partner.PaypalClient;
import vn.giasu.payment.refunds.Refunds;

/**
 * Time-driven steps of a payment, every second and at each demo clock step: open requests expire after 10 minutes, refund orders go out
 * after commit and an unanswered one is looked up every minute. A payment booking never answered is reported to it again.
 */
@Component
public class PaymentJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(PaymentJobs.class);
    private static final Duration ANSWER_WAIT = Duration.ofMinutes(10);
    private static final long QUIET_NANOS = Duration.ofMinutes(1).toNanos();

    private final JdbcClient jdbc;
    private final Refunds refunds;
    private final PartnerClient partner;
    private final PaypalClient paypal;
    private final Outbox outbox;
    private long paypalFailedAt = System.nanoTime() - QUIET_NANOS;

    PaymentJobs(JdbcClient jdbc, Refunds refunds, PartnerClient partner, PaypalClient paypal, Outbox outbox) {
        this.jdbc = jdbc;
        this.refunds = refunds;
        this.partner = partner;
        this.paypal = paypal;
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${payment.jobs.delay:1000}")
    void tick() { runDue(); }

    @Override
    public synchronized void runDue() {
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', updated_at = app_now() WHERE status = 'PENDING' AND expires_at <= app_now()").update();
        // Apart, so that orders waiting for PayPal never fill the list of the others.
        refunds.find("f.status = 'PENDING' AND f.bank_code IS DISTINCT FROM 'PAYPAL'").forEach(this::send);
        refunds.find("f.status = 'PENDING' AND f.bank_code = 'PAYPAL'").forEach(this::sendByPaypal);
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
            if (f.bankCode() == null) partner.refund(f.id(), f.provider(), f.providerTxn(), f.amount());
            else partner.refundTo(new PartnerClient.Account(f.bankCode(), f.accountNo(), f.holder()), f.id(), f.provider(), f.providerTxn(), f.amount());
            refunds.sent(f.id());
        } catch (RestClientException e) {
            log.warn("Refund {} not sent, retrying: {}", f.id(), e.getMessage());
        }
    }

    /** After a failed attempt PayPal is left alone for a minute. */
    private void sendByPaypal(Refunds.Refund f) {
        if (System.nanoTime() - paypalFailedAt < QUIET_NANOS) return;
        try {
            paypal.pay(f.id(), f.accountNo(), f.amount(), "Lumi hoàn tiền học")
                    .ifPresentOrElse(o -> refunds.sentByPaypal(f.id(), o), () -> refunds.answered(f.id(), "REJECTED"));
        } catch (RestClientException e) {
            paypalFailedAt = System.nanoTime();
            log.warn("Refund {} not sent to PayPal, retrying: {}", f.id(), e.getMessage());
        }
    }

    /** Asks the partner what became of an order whose answer never arrived. */
    void lookup(Refunds.Refund f) {
        try {
            if (PaypalClient.BANK.equals(f.bankCode())) {
                refunds.answered(f.id(), paypal.answer(f.id(), f.paypalBatch()).result());
                refunds.stillOpen(f.id(), true); // no effect after a final answer
                return;
            }
            String result = partner.lookup(f.id());
            refunds.answered(f.id(), result);
            refunds.stillOpen(f.id(), !"NOT_FOUND".equals(result));
        } catch (RestClientException e) {
            log.warn("Refund lookup of {} failed: {}", f.id(), e.getMessage());
        }
    }

    /** A PayPal order is no reason for the demo clock to stop: PayPal answers in real time. */
    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("""
                SELECT min(t) FROM (
                    SELECT expires_at AS t FROM charges WHERE status = 'PENDING'
                    UNION ALL SELECT updated_at + interval '1 minute' FROM refunds WHERE status = 'SENT' AND bank_code IS DISTINCT FROM 'PAYPAL'
                ) due WHERE t > app_now()""").query(OffsetDateTime.class).optional().map(OffsetDateTime::toInstant);
    }

    /** The partner stamps paidAt on the same time line as the platform. */
    @Override
    public void afterJump() { partner.setShift(AppTime.shift().toMillis()); }

    @Override
    public void reset() { partner.reset(); }
}
