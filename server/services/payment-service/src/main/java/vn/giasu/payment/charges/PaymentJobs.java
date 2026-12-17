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

/**
 * Time-driven steps of a charge, every second and at each demo clock step: open requests expire after 10 minutes, hold and
 * refund orders go out after commit, an unanswered hold becomes HOLD_UNKNOWN after 10 minutes and is looked up every minute.
 * A payment booking never answered is reported to it again.
 */
@Component
public class PaymentJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(PaymentJobs.class);
    private static final Duration ANSWER_WAIT = Duration.ofMinutes(10);

    private final JdbcClient jdbc;
    private final Charges charges;
    private final PartnerClient partner;
    private final Outbox outbox;

    PaymentJobs(JdbcClient jdbc, Charges charges, PartnerClient partner, Outbox outbox) {
        this.jdbc = jdbc;
        this.charges = charges;
        this.partner = partner;
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${payment.jobs.delay:1000}")
    void tick() { runDue(); }

    @Override
    public synchronized void runDue() {
        jdbc.sql("UPDATE charges SET status = 'EXPIRED', updated_at = app_now() WHERE status = 'PENDING' AND expires_at <= app_now()").update();
        sendCommands();
        jdbc.sql("""
                UPDATE charges SET status = 'HOLD_UNKNOWN', updated_at = app_now()
                WHERE status = 'PAID_AWAITING_HOLD' AND hold_sent_at <= app_now() - interval '10 minutes'""").update();
        for (Charges.Charge c : due("status = 'HOLD_UNKNOWN' AND updated_at <= app_now() - interval '1 minute'")) lookupHold(c);
        for (Charges.Charge c : due("status = 'REFUNDING' AND refund_sent_at IS NOT NULL AND updated_at <= app_now() - interval '1 minute'")) {
            lookupRefund(c);
        }
        resendUnanswered();
    }

    /** Money is held but booking has neither confirmed nor refused the schedule after 10 minutes: report the payment again. */
    private void resendUnanswered() {
        for (Charges.Charge c : due("status = 'HELD' AND plan_confirmed_at IS NULL")) {
            if (outbox.resend(Charges.TOPIC, c.planId().toString(), "PaymentSucceeded", ANSWER_WAIT) > 0) {
                log.warn("No answer from booking for paid charge {}, reporting the payment again", c.id());
            }
        }
    }

    /** Orders written by a webhook are sent here, outside its transaction: the partner answers on the same rows by webhook. */
    void sendCommands() {
        for (Charges.Charge c : due("status = 'PAID_AWAITING_HOLD' AND hold_sent_at IS NULL")) {
            // shortcut: one hold for the whole charge; per-session hold accounts at the partner come with session funds (mục 4.2).
            if (send(c.holdCommandId(), "HOLD", c)) {
                jdbc.sql("UPDATE charges SET hold_sent_at = app_now() WHERE id = ? AND hold_sent_at IS NULL").param(c.id()).update();
            }
        }
        for (Charges.Charge c : due("status = 'REFUNDING' AND refund_sent_at IS NULL")) {
            if (send(c.refundCommandId(), "REFUND_CHARGE", c)) {
                jdbc.sql("UPDATE charges SET refund_sent_at = app_now(), updated_at = app_now() WHERE id = ? AND refund_sent_at IS NULL")
                        .param(c.id()).update();
            }
        }
    }

    /** Asks the partner what became of the hold. Never received: send it again with the same command id. */
    public void lookupHold(Charges.Charge c) {
        String result = lookup(c);
        if (result == null) return;
        if ("NOT_FOUND".equals(result)) {
            jdbc.sql("UPDATE charges SET status = 'PAID_AWAITING_HOLD', hold_sent_at = NULL, updated_at = app_now() WHERE id = ? AND status = 'HOLD_UNKNOWN'")
                    .param(c.id()).update();
        } else {
            charges.onCommand(c.holdCommandId(), result, "lookup");
        }
        jdbc.sql("UPDATE charges SET updated_at = app_now() WHERE id = ? AND status = 'HOLD_UNKNOWN'").param(c.id()).update();
    }

    public void lookupRefund(Charges.Charge c) {
        String result;
        try {
            result = partner.lookup(c.refundCommandId());
        } catch (RestClientException e) {
            log.warn("Refund lookup of {} failed: {}", c.id(), e.getMessage());
            return;
        }
        if ("NOT_FOUND".equals(result)) {
            jdbc.sql("UPDATE charges SET refund_sent_at = NULL WHERE id = ? AND status = 'REFUNDING'").param(c.id()).update();
        } else {
            charges.onCommand(c.refundCommandId(), result, "lookup");
        }
        jdbc.sql("UPDATE charges SET updated_at = app_now() WHERE id = ? AND status = 'REFUNDING'").param(c.id()).update();
    }

    private String lookup(Charges.Charge c) {
        try {
            return partner.lookup(c.holdCommandId());
        } catch (RestClientException e) {
            log.warn("Hold lookup of {} failed: {}", c.id(), e.getMessage());
            return null;
        }
    }

    private boolean send(java.util.UUID commandId, String kind, Charges.Charge c) {
        try {
            partner.command(commandId, kind, c.id(), c.paidAmount());
            return true;
        } catch (RestClientException e) {
            log.warn("{} of charge {} not sent, retrying: {}", kind, c.id(), e.getMessage());
            return false;
        }
    }

    private List<Charges.Charge> due(String where) {
        return jdbc.sql(Charges.SELECT + " WHERE " + where + " ORDER BY updated_at LIMIT 50").query(Charges.Charge.class).list();
    }

    @Override
    public Optional<Instant> nextDue() {
        return jdbc.sql("""
                SELECT min(t) FROM (
                    SELECT expires_at AS t FROM charges WHERE status = 'PENDING'
                    UNION ALL SELECT hold_sent_at + interval '10 minutes' FROM charges WHERE status = 'PAID_AWAITING_HOLD' AND hold_sent_at IS NOT NULL
                    UNION ALL SELECT updated_at + interval '1 minute' FROM charges
                        WHERE status = 'HOLD_UNKNOWN' OR (status = 'REFUNDING' AND refund_sent_at IS NOT NULL)
                ) due WHERE t > app_now()""").query(OffsetDateTime.class).optional().map(OffsetDateTime::toInstant);
    }

    /** The partner stamps paidAt on the same time line as the platform. */
    @Override
    public void afterJump() { partner.setShift(AppTime.shift().toMillis()); }

    @Override
    public void reset() { partner.reset(); }
}
