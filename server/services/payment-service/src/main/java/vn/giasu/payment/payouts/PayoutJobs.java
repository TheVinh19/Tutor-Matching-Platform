package vn.giasu.payment.payouts;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.PaypalClient;

/** Closing on the 8th, payday on the 10th, and the orders on their way. The schedule and the demo clock run the same code, one at a time. */
@Component
public class PayoutJobs implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(PayoutJobs.class);
    private static final long QUIET_NANOS = Duration.ofMinutes(1).toNanos();

    private final JdbcClient jdbc;
    private final Payouts payouts;
    private final PartnerClient partner;
    private final PaypalClient paypal;
    private volatile long postponedAt = System.nanoTime() - QUIET_NANOS;
    private volatile long paypalFailedAt = System.nanoTime() - QUIET_NANOS;

    PayoutJobs(JdbcClient jdbc, Payouts payouts, PartnerClient partner, PaypalClient paypal) {
        this.jdbc = jdbc;
        this.payouts = payouts;
        this.partner = partner;
        this.paypal = paypal;
    }

    /** After a failed attempt booking is left alone for a minute. */
    @Scheduled(fixedDelayString = "${payment.jobs.delay:1000}")
    void tick() { if (System.nanoTime() - postponedAt >= QUIET_NANOS) runDue(); }

    @Override
    public synchronized void runDue() {
        try {
            payouts.runDue();
        } catch (ApiException e) {
            postponedAt = System.nanoTime();
            log.warn("Closing or payday postponed: {}", e.getMessage());
        }
        payouts.find("p.status = 'PENDING'").forEach(this::send);
        payouts.find("p.status = 'SENT' AND p.updated_at <= app_now() - interval '1 minute'").forEach(this::lookup);
    }

    /** After commit, like refunds: the partner answers on the same rows. */
    private void send(Payouts.Payout p) {
        if (PaypalClient.BANK.equals(p.bankCode())) {
            sendByPaypal(p);
            return;
        }
        try {
            partner.payout(p.id(), p.tutorId(), new PartnerClient.Account(p.bankCode(), p.accountNo(), p.holder()), p.amount(), payouts.lines(p.id()));
            payouts.sent(p.id());
        } catch (RestClientException e) {
            log.warn("Payout {} not sent, retrying: {}", p.id(), e.getMessage());
        }
    }

    /** After a failed attempt PayPal is left alone for a minute. */
    private void sendByPaypal(Payouts.Payout p) {
        if (System.nanoTime() - paypalFailedAt < QUIET_NANOS) return;
        try {
            paypal.pay(p.id(), p.accountNo(), p.amount(), "Lumi chuyển tiền dạy").ifPresentOrElse(o -> payouts.sentByPaypal(p.id(), o), () -> payouts.answered(p.id(), "REJECTED", null));
        } catch (RestClientException e) {
            paypalFailedAt = System.nanoTime();
            log.warn("Payout {} not sent to PayPal, retrying: {}", p.id(), e.getMessage());
        }
    }

    private void lookup(Payouts.Payout p) {
        if (PaypalClient.BANK.equals(p.bankCode())) {
            try {
                PartnerClient.CommandResult r = paypal.answer(p.id(), p.paypalBatch());
                payouts.answered(p.id(), r.result(), r.reference());
            } catch (RestClientException e) {
                log.warn("PayPal lookup of payout {} failed: {}", p.id(), e.getMessage());
            }
            payouts.stillOpen(p.id(), true); // no effect after a final answer
            return;
        }
        try {
            PartnerClient.CommandResult r = partner.answer(p.id());
            payouts.answered(p.id(), r.result(), r.reference());
            if ("NOT_FOUND".equals(r.result())) payouts.notReceived(p.id());
            else payouts.stillOpen(p.id(), true);
        } catch (RestClientException e) {
            log.warn("Payout lookup of {} failed: {}", p.id(), e.getMessage());
        }
    }

    /** A PayPal order is no reason for the demo clock to stop: PayPal answers in real time. */
    @Override
    public Optional<Instant> nextDue() {
        Optional<OffsetDateTime> order = jdbc.sql("""
                SELECT min(t) FROM (
                    SELECT pay_at AS t FROM payout_batches WHERE paid_at IS NULL
                    UNION ALL SELECT updated_at + interval '1 minute' FROM payouts WHERE status = 'SENT' AND bank_code <> 'PAYPAL'
                ) due WHERE t > app_now()""").query(OffsetDateTime.class).optional();
        Optional<YearMonth> closing = payouts.nextToClose();
        return Stream.of(order, closing.map(Payouts::cutoff)).flatMap(Optional::stream).map(OffsetDateTime::toInstant)
                .filter(t -> t.isAfter(AppTime.instant())).min(Instant::compareTo);
    }
}
