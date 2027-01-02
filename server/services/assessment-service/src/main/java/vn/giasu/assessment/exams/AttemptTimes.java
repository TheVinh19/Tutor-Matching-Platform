package vn.giasu.assessment.exams;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** How long a learner looked at each question, as an estimate: the browser counts while the question stands in the middle of a page that is shown. */
@Component
public class AttemptTimes {
    /** seconds: by position, everything this tab has counted so far and not only what is new, so a packet sent again or late changes nothing. */
    record Times(@NotBlank @Size(max = 40) String tabId, @NotNull @Size(max = 50) Map<@NotNull Integer, @NotNull @Min(0) Integer> seconds) {}
    private record Line(int position, int seconds) {}

    /** Of one attempt; more only come from a page made to send them. */
    private static final int MAX_TABS = 20;

    private final JdbcClient jdbc;

    AttemptTimes(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** The caller holds the lock on the attempt. Positions it does not have are left out. */
    void add(UUID attempt, Times t) {
        if (t == null) return;
        if (jdbc.sql("SELECT count(DISTINCT tab_id) FROM attempt_times WHERE attempt_id = ? AND tab_id <> ?").params(attempt, t.tabId()).query(Integer.class).single() >= MAX_TABS) return;
        t.seconds().forEach((position, seconds) -> jdbc.sql("""
                INSERT INTO attempt_times (attempt_id, tab_id, position, seconds)
                SELECT a.id, :tab, i.position, least(:seconds, greatest(0, extract(epoch FROM app_now() - a.started_at))::integer)
                FROM attempts a JOIN attempt_items i ON i.attempt_id = a.id AND i.position = :position WHERE a.id = :attempt
                ON CONFLICT (attempt_id, tab_id, position) DO UPDATE SET seconds = greatest(attempt_times.seconds, excluded.seconds), updated_at = app_now()""")
                .param("attempt", attempt).param("tab", t.tabId()).param("position", position).param("seconds", seconds).update());
    }

    /** By position, all tabs together. Two tabs side by side count twice, so what goes beyond the time the attempt took is taken off every question alike. */
    public Map<Integer, Integer> of(UUID attempt) {
        return jdbc.sql("""
                SELECT t.position, floor(sum(t.seconds) * least(1, greatest(0, extract(epoch FROM coalesce(a.submitted_at, app_now()) - a.started_at)) / nullif(sum(sum(t.seconds)) OVER (), 0)))::integer AS seconds
                FROM attempt_times t JOIN attempts a ON a.id = t.attempt_id WHERE a.id = ? GROUP BY t.position, a.id HAVING sum(t.seconds) > 0""")
                .param(attempt).query(Line.class).list().stream().collect(Collectors.toMap(Line::position, Line::seconds));
    }
}
