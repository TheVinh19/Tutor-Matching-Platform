package vn.giasu.assessment.mistakes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.events.Outbox;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;

/**
 * At 18:00 in Vietnam tells every learner who asked for it how many questions are due. Nothing is planned ahead: what is due is worked out then, so
 * there is no old reminder to take back. last_sent_on is the last day a learner was looked at, also when nothing was due.
 */
@Component
class ReviewJob implements DemoJob {
    /** due: now, of every subject. */
    record Reminders(boolean enabled, int due) {}

    private static final Logger log = LoggerFactory.getLogger(ReviewJob.class);
    private static final LocalTime SIX = LocalTime.of(18, 0);

    private final JdbcClient jdbc;
    private final Mistakes mistakes;
    private final Outbox outbox;
    private final TransactionTemplate tx;

    ReviewJob(JdbcClient jdbc, Mistakes mistakes, Outbox outbox, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.mistakes = mistakes;
        this.outbox = outbox;
        this.tx = new TransactionTemplate(manager);
    }

    @Override
    @Scheduled(fixedDelayString = "${assessment.jobs.delay:60000}", initialDelayString = "${assessment.jobs.delay:60000}")
    public void runDue() {
        ZonedDateTime now = ZonedDateTime.ofInstant(AppTime.instant(), AppTime.VN);
        if (now.toLocalTime().isBefore(SIX)) return;
        LocalDate day = now.toLocalDate();
        UUID last = new UUID(0, 0);
        for (List<UUID> some = after(last, day); !some.isEmpty(); some = after(last, day)) {
            for (UUID learner : some) {
                try {
                    tx.executeWithoutResult(t -> tell(learner, day)); // one each: who fails does not undo the others
                } catch (RuntimeException e) { // tried again at the next run of this evening
                    log.error("Learner {} not reminded", learner, e);
                }
            }
            last = some.getLast();
        }
    }

    private List<UUID> after(UUID last, LocalDate day) {
        return jdbc.sql("SELECT learner_id FROM review_settings WHERE enabled AND last_sent_on IS DISTINCT FROM ? AND learner_id > ? ORDER BY learner_id LIMIT 50").params(day, last).query(UUID.class).list();
    }

    private void tell(UUID learner, LocalDate day) {
        // Turned off just now, or done by another instance.
        if (jdbc.sql("SELECT 1 FROM review_settings WHERE learner_id = ? AND enabled AND last_sent_on IS DISTINCT FROM ? FOR UPDATE").params(learner, day).query(Integer.class).optional().isEmpty()) return;
        int due = due(learner);
        if (due > 0) outbox.add("assessment.events", learner.toString(), "MISTAKES_DUE", Map.of("learnerId", learner, "count", due));
        jdbc.sql("UPDATE review_settings SET last_sent_on = ? WHERE learner_id = ?").params(day, learner).update();
    }

    private int due(UUID learner) {
        OffsetDateTime now = AppTime.now();
        return (int) mistakes.groups(learner).stream().filter(g -> g.due(now)).count();
    }

    /** The next 18:00, as long as anyone wants to be told. */
    @Override
    public Optional<Instant> nextDue() {
        if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM review_settings WHERE enabled)").query(Boolean.class).single()) return Optional.empty();
        ZonedDateTime now = ZonedDateTime.ofInstant(AppTime.instant(), AppTime.VN), six = now.with(SIX);
        return Optional.of((six.isAfter(now) ? six : six.plusDays(1)).toInstant());
    }

    Reminders reminders(UUID learner) {
        return new Reminders(jdbc.sql("SELECT enabled FROM review_settings WHERE learner_id = ?").param(learner).query(Boolean.class).optional().orElse(false), due(learner));
    }

    /** Turned on after 18:00 the first notice comes tomorrow. */
    void remind(UUID learner, boolean enabled) {
        ZonedDateTime now = ZonedDateTime.ofInstant(AppTime.instant(), AppTime.VN);
        jdbc.sql("""
                INSERT INTO review_settings AS r (learner_id, enabled, last_sent_on) VALUES (?, ?, ?) ON CONFLICT (learner_id) DO UPDATE SET enabled = excluded.enabled,
                    last_sent_on = CASE WHEN r.enabled THEN r.last_sent_on ELSE coalesce(excluded.last_sent_on, r.last_sent_on) END""")
                .params(learner, enabled, enabled && !now.toLocalTime().isBefore(SIX) ? now.toLocalDate() : null).update();
    }
}
