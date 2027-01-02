package vn.giasu.assessment.exams;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** When the learner left the page during an attempt, only if the tutor asked for it. The tutor reads it; nothing else follows from it. */
@Component
class AttemptEvents {
    enum Kind { HIDDEN, SHOWN, FULLSCREEN_LEFT, OFFLINE, ONLINE }
    /** clientId: made by the browser, so sending again adds nothing. at: by the clock of the device. */
    record Event(@NotNull UUID clientId, @NotNull Kind kind, @NotNull OffsetDateTime at) {}
    /** deviceAt: for comparison only, empty when the clock of the device is far off. */
    record Seen(Kind kind, OffsetDateTime receivedAt, OffsetDateTime deviceAt) {}

    /** Of one attempt; what comes after is dropped. */
    static final int MAX = 500;

    private final JdbcClient jdbc;
    private final Attempts attempts;

    AttemptEvents(JdbcClient jdbc, Attempts attempts) {
        this.jdbc = jdbc;
        this.attempts = attempts;
    }

    @Transactional
    void add(UUID attempt, List<Event> events) {
        if (!jdbc.sql("SELECT e.watch FROM attempts a JOIN exams e ON e.id = a.exam_id WHERE a.id = ?").param(attempt).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "WATCH_OFF", "Bài này không ghi sự kiện trong lúc làm");
        }
        attempts.lockOpen(attempt);
        OffsetDateTime now = AppTime.now();
        for (Event e : events) {
            OffsetDateTime at = Duration.between(e.at(), now).abs().toDays() < 365 ? e.at() : null;
            jdbc.sql("""
                    INSERT INTO attempt_events (attempt_id, client_id, kind, device_at)
                    SELECT :attempt, :client, :kind, cast(:at AS timestamptz) WHERE (SELECT count(*) FROM attempt_events WHERE attempt_id = :attempt) < :max
                    ON CONFLICT DO NOTHING""")
                    .param("attempt", attempt).param("client", e.clientId()).param("kind", e.kind().name()).param("at", at).param("max", MAX).update();
        }
    }

    List<Seen> of(UUID attempt) {
        return jdbc.sql("SELECT kind, received_at, device_at FROM attempt_events WHERE attempt_id = ? ORDER BY received_at, device_at, client_id").param(attempt).query(Seen.class).list();
    }
}
