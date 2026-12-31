package vn.giasu.tutor.experience;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.common.time.AppTime;
import vn.giasu.tutor.BookingClient;
import vn.giasu.tutor.BookingClient.ExpEvent;
import vn.giasu.tutor.BookingClient.ExpSources;
import vn.giasu.tutor.ranks.FraudFlags;

/** P09/P13 EXP ledger: append-only rows, one per source key and correction, EXP = max(0, sum). */
@Repository
public class ExpLedger {
    public record Entry(UUID id, String sourceKey, String type, int points, String refType, UUID refId, String reason,
                        OffsetDateTime occurredAt, OffsetDateTime createdAt) {}
    public record Stats(int taughtSessions, int tutorFaultFailed, int distinctLearners, int renewals, int openIssues, OffsetDateTime syncedAt) {
        public static final Stats EMPTY = new Stats(0, 0, 0, 0, 0, null);
    }

    private record Fact(String key, String type, int points, int entries, String refType, UUID refId) {}

    private final JdbcClient jdbc;
    private final BookingClient booking;
    private final FraudFlags fraud;
    private final TransactionTemplate tx;

    ExpLedger(JdbcClient jdbc, BookingClient booking, FraudFlags fraud, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.booking = booking;
        this.fraud = fraud;
        this.tx = tx;
    }

    /** By tutor; one without entries has none. */
    public Map<UUID, Integer> totals(Collection<UUID> tutorIds) {
        if (tutorIds.isEmpty()) return Map.of();
        return jdbc.sql("SELECT tutor_id, greatest(0, sum(points))::int FROM exp_ledger WHERE tutor_id IN (:ids) GROUP BY tutor_id").param("ids", tutorIds)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getInt(2))).list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public List<Entry> entries(UUID tutorId, int limit) {
        return jdbc.sql("""
                SELECT id, source_key, type, points, ref_type, ref_id, reason, occurred_at, created_at FROM exp_ledger
                WHERE tutor_id = ? ORDER BY occurred_at DESC, created_at DESC LIMIT ?""")
                .params(tutorId, limit).query(Entry.class).list();
    }

    /** Inserts once per (tutor, source key); returns false when that key is already in the ledger. */
    public boolean add(UUID tutorId, String sourceKey, String type, int points, String refType, UUID refId, String reason, UUID actorId,
                       Instant occurredAt) {
        return jdbc.sql("""
                INSERT INTO exp_ledger (id, tutor_id, source_key, type, points, ref_type, ref_id, reason, actor_id, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (tutor_id, source_key) DO NOTHING""")
                .params(UUID.randomUUID(), tutorId, sourceKey, type, points, refType, refId, reason, actorId,
                        (occurredAt != null ? occurredAt : AppTime.instant()).atOffset(ZoneOffset.UTC))
                .update() > 0;
    }

    /**
     * Pulls qualifying events and rank inputs from booking; safe to repeat. Returns how many new rows were written.
     * Not @Transactional on purpose: a booking failure must not mark a caller's transaction rollback-only. New signs of cheating (P13)
     * are raised first, so the EXP they are about is not added; when that or an admin changes what is held, booking is asked again.
     */
    public int sync(UUID tutorId) {
        List<FraudFlags.Sign> signs = null;
        for (int tries = 0; tries < 3; tries++) {
            FraudFlags.Held held = fraud.held(tutorId);
            ExpSources sources = booking.expSources(tutorId, held.confirmed(), held.reviewing());
            if (signs == null) signs = fraud.shared(tutorId, sources.plans());
            List<FraudFlags.Sign> found = signs;
            Optional<Integer> added = tx.execute(t -> {
                fraud.lock(tutorId);
                fraud.raise(tutorId, found, sources.plans());
                return fraud.held(tutorId).equals(held) ? Optional.of(write(tutorId, sources, held)) : Optional.empty();
            });
            if (added.isPresent()) return added.get();
        }
        return 0; // still changing: the next run catches up
    }

    private int write(UUID tutorId, ExpSources sources, FraudFlags.Held held) {
        Set<String> frozen = Set.copyOf(sources.frozen());
        int added = 0;
        for (ExpEvent e : sources.events()) {
            if (!frozen.contains(e.key()) && add(tutorId, e.key(), e.type(), e.points(), e.refType(), e.refId(), null, null, e.occurredAt())) added++;
        }
        added += adjust(tutorId, sources.events(), frozen);
        BookingClient.ExpStats s = sources.stats();
        jdbc.sql("""
                INSERT INTO tutor_stats (account_id, taught_sessions, tutor_fault_failed, distinct_learners, renewals, open_issues, recent_learners, synced_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, app_now())
                ON CONFLICT (account_id) DO UPDATE SET taught_sessions = excluded.taught_sessions, tutor_fault_failed = excluded.tutor_fault_failed,
                    distinct_learners = excluded.distinct_learners, renewals = excluded.renewals, open_issues = excluded.open_issues,
                    recent_learners = excluded.recent_learners, synced_at = app_now()""")
                .params(tutorId, s.taughtSessions(), s.tutorFaultFailed(), s.distinctLearners(), s.renewals(), s.openIssues(), s.recentLearners()).update();
        jdbc.sql("""
                UPDATE reviews SET excluded = NOT excluded
                WHERE tutor_id = :tutor AND excluded <> (plan_id = ANY (cast(:plans AS uuid[])))""").param("tutor", tutorId)
                .param("plans", Stream.concat(sources.testPlans().stream(), held.confirmed().stream()).map(UUID::toString).collect(Collectors.joining(",", "{", "}"))).update();
        return added;
    }

    /**
     * A reversed decision takes its EXP back (TASK 6.6): where the rows of a booking fact no longer add up to what booking says now,
     * one more row ("key#n") makes up the difference. So does a period marked as a test or found to be cheating.
     * One under review (frozen) neither gains nor loses. Two syncs at once write the same n, so only one of them counts.
     */
    private int adjust(UUID tutorId, List<ExpEvent> events, Set<String> frozen) {
        Map<String, Integer> expected = events.stream().collect(Collectors.toMap(ExpEvent::key, ExpEvent::points, (a, b) -> a));
        List<Fact> facts = jdbc.sql("""
                SELECT split_part(source_key, '#', 1) AS key, min(type) AS type, sum(points)::int AS points, count(*)::int AS entries,
                       min(ref_type) AS ref_type, (array_agg(ref_id))[1] AS ref_id
                FROM exp_ledger WHERE tutor_id = ? AND (source_key LIKE 'session:%' OR source_key LIKE 'period:%' OR source_key LIKE 'renewal:%')
                GROUP BY 1""").param(tutorId).query(Fact.class).list();
        int added = 0;
        for (Fact f : facts) {
            int difference = expected.getOrDefault(f.key(), 0) - f.points();
            if (difference == 0 || frozen.contains(f.key())) continue;
            String reason = difference < 0 ? "Thu hồi EXP do kết luận thay đổi" : "Cộng lại EXP do kết luận thay đổi";
            if (add(tutorId, f.key() + "#" + f.entries(), f.type(), difference, f.refType(), f.refId(), reason, null, null)) added++;
        }
        return added;
    }

    public Stats stats(UUID tutorId) { return stats(List.of(tutorId)).getOrDefault(tutorId, Stats.EMPTY); }

    /** By tutor; one never synced has none. */
    public Map<UUID, Stats> stats(Collection<UUID> tutorIds) {
        if (tutorIds.isEmpty()) return Map.of();
        return jdbc.sql("""
                SELECT account_id, taught_sessions, tutor_fault_failed, distinct_learners, renewals, open_issues, synced_at FROM tutor_stats WHERE account_id IN (:ids)""")
                .param("ids", tutorIds)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), new Stats(rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getObject(7, OffsetDateTime.class))))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public Optional<Integer> pointsOf(UUID tutorId, String sourceKey) {
        return jdbc.sql("SELECT points FROM exp_ledger WHERE tutor_id = ? AND source_key = ?").params(tutorId, sourceKey).query(Integer.class).optional();
    }
}
