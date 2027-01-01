package vn.giasu.notification.delivery;

import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoBacklog;
import vn.giasu.common.time.DemoJob;
import vn.giasu.notification.email.Mail;

/**
 * Sends the emails that wait. A row is claimed by moving its next try LEASE ahead, so two workers never take the same one, and one a
 * crashed worker left behind comes back by itself. No error while it is out: that is how a retry by hand leaves it alone. The mail server may have taken an email just before a crash: that one goes out twice.
 */
@Component
class EmailJob implements DemoJob, DemoBacklog {
    private static final Logger log = LoggerFactory.getLogger(EmailJob.class);
    private static final String LEASE = "interval '2 minutes'"; // longer than identity and SMTP can take together
    /** 30s, 1m, 2m, 4m ... 30m apart: about three hours in all, then an admin decides. */
    static final int MAX_ATTEMPTS = 12;
    private static final Duration FIRST_WAIT = Duration.ofSeconds(30);
    private static final Duration LONGEST_WAIT = Duration.ofMinutes(30);

    record Contact(String email, String role) {}
    private record Waiting(UUID noticeId, UUID recipientId, int attempts, String type, String title, String body, String refType, UUID refId, boolean tooLate) {}

    private final JdbcClient jdbc;
    private final Mail mail;
    private final TransactionTemplate tx;
    private final Results results;
    private final RestClient identity;
    private final String webUrl;

    EmailJob(JdbcClient jdbc, Mail mail, TransactionTemplate tx, Results results, InternalClients clients, @Value("${IDENTITY_SERVICE_URL:http://localhost:8081}") String identityUrl,
             @Value("${WEB_URL:http://localhost:3000}") String webUrl) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.tx = tx;
        this.results = results;
        this.identity = clients.create(identityUrl, Duration.ofSeconds(10));
        this.webUrl = webUrl.replaceAll("/+$", "");
    }

    /** Also at every step of the demo clock, so an email carries the time of the step it belongs to. */
    @Override
    @Scheduled(fixedDelayString = "${notification.email.delay:1000}")
    public void runDue() {
        for (Waiting w = claim(); w != null; w = claim()) deliver(w);
    }

    /** The clock waits for the first try of every email, not for the next one: that can be half an hour away. */
    @Override
    public long waiting() {
        runDue();
        return count("error IS NULL");
    }

    @Override
    public long delayed() { return count("error IS NOT NULL"); }

    private long count(String which) {
        return jdbc.sql("SELECT count(*) FROM deliveries WHERE channel = 'EMAIL' AND status = 'PENDING' AND " + which).query(Long.class).single();
    }

    private Waiting claim() {
        return jdbc.sql("""
                WITH taken AS (
                    UPDATE deliveries SET attempts = attempts + 1, error = NULL, next_try_at = real_now() + %s
                    WHERE channel = 'EMAIL' AND notice_id = (
                        SELECT notice_id FROM deliveries WHERE channel = 'EMAIL' AND status = 'PENDING' AND next_try_at <= real_now()
                        ORDER BY next_try_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                    RETURNING notice_id, recipient_id, attempts)
                SELECT t.*, n.type, n.title, n.body, n.ref_type, n.ref_id,
                    n.type = 'SESSION_REMINDER' AND n.created_at < app_now() - interval '30 minutes' AS too_late
                FROM taken t JOIN notifications n ON n.id = t.notice_id""".formatted(LEASE)).query(Waiting.class).optional().orElse(null);
    }

    private void deliver(Waiting w) {
        if (w.tooLate()) { fail(w, "TOO_LATE", true); return; } // the lesson has begun
        try {
            Contact to = identity.get().uri("/api/v1/identity/internal/accounts/{id}/email", w.recipientId()).retrieve().body(Contact.class);
            if (to == null || to.email() == null) { fail(w, "NO_EMAIL", true); return; }
            mail.send(to.email(), w.title(), EmailText.of(w.type(), w.title(), w.body(),
                    webUrl + EmailText.path(to.role(), w.refType(), w.refId()), webUrl + "/help"));
        } catch (HttpClientErrorException.NotFound e) {
            fail(w, "NO_ACCOUNT", true);
            return;
        } catch (RestClientException e) {
            fail(w, "ACCOUNT_UNAVAILABLE", false);
            return;
        } catch (MailAuthenticationException e) {
            fail(w, "SMTP_LOGIN", false);
            return;
        } catch (MailException e) {
            fail(w, "SMTP_REFUSED", false);
            return;
        }
        tx.executeWithoutResult(t -> {
            int sent = jdbc.sql("UPDATE deliveries SET status = 'SENT', sent_at = app_now(), next_try_at = NULL, error = NULL WHERE notice_id = ? AND channel = 'EMAIL' AND status = 'PENDING'")
                    .param(w.noticeId()).update();
            if (sent == 1) results.delivered(w.noticeId(), w.recipientId());
        });
    }

    /** Only the kind of error is kept: the text of a mail server often repeats the address. */
    private void fail(Waiting w, String error, boolean hopeless) {
        boolean last = hopeless || w.attempts() >= MAX_ATTEMPTS;
        log.warn("Email of notice {} not sent ({}), try {}{}", w.noticeId(), error, w.attempts(), last ? ", given up" : "");
        tx.executeWithoutResult(t -> {
            int changed = jdbc.sql("""
                UPDATE deliveries SET error = :error, status = CASE WHEN :last THEN 'FAILED' ELSE 'PENDING' END,
                    next_try_at = CASE WHEN :last THEN NULL ELSE real_now() + :wait * interval '1 second' END
                WHERE notice_id = :id AND channel = 'EMAIL' AND status = 'PENDING' AND attempts = :attempts""")
                .param("error", error).param("last", last).param("wait", wait(w.attempts()).toSeconds()).param("id", w.noticeId())
                .param("attempts", w.attempts()).update();
            if (changed == 1 && last) results.failed(w.noticeId(), w.recipientId(), error, AppTime.now());
        });
    }

    static Duration wait(int attempts) {
        Duration wait = FIRST_WAIT.multipliedBy(1L << Math.min(attempts - 1, 10));
        return wait.compareTo(LONGEST_WAIT) > 0 ? LONGEST_WAIT : wait;
    }
}
