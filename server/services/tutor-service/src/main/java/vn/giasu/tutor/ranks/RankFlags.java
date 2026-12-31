package vn.giasu.tutor.ranks;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.AppTime;
import vn.giasu.tutor.ranks.RankRules.Flag;

/** P10 flag from the ledger and the last synced booking numbers; shared by rank review, recommendations and the internal profile for booking. */
@Component
public class RankFlags {
    private record Row(UUID accountId, int rank, boolean entryRank2, OffsetDateTime rankSince, int exp, int distinctLearners, int renewals,
                       int taughtSessions, int tutorFaultFailed, int openIssues, boolean penalized, boolean suspected) {}

    private final JdbcClient jdbc;

    RankFlags(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** By tutor, for the approved ones among ids. One query however many there are. */
    public Map<UUID, Flag> flags(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        Instant now = AppTime.instant();
        return jdbc.sql("""
                SELECT p.account_id, p.rank, p.entry_rank2, p.rank_since,
                       greatest(0, coalesce(l.points, 0)) AS exp,
                       coalesce(s.distinct_learners, 0) AS distinct_learners, coalesce(s.renewals, 0) AS renewals,
                       coalesce(s.taught_sessions, 0) AS taught_sessions, coalesce(s.tutor_fault_failed, 0) AS tutor_fault_failed,
                       coalesce(s.open_issues, 0) AS open_issues,
                       coalesce(l.penalized, false) AS penalized,
                       EXISTS (SELECT 1 FROM fraud_flags f WHERE f.tutor_id = p.account_id AND f.status = 'REVIEWING') AS suspected
                FROM tutor_profiles p LEFT JOIN tutor_stats s ON s.account_id = p.account_id
                    LEFT JOIN (SELECT tutor_id, sum(points) AS points, bool_or(type = 'PENALTY' AND created_at >= :since) AS penalized
                               FROM exp_ledger WHERE tutor_id IN (:ids) GROUP BY tutor_id) l ON l.tutor_id = p.account_id
                WHERE p.account_id IN (:ids) AND p.status = 'APPROVED'""")
                .param("ids", ids).param("since", now.minus(Duration.ofDays(90)).atOffset(ZoneOffset.UTC)) // P10, rank 3: discipline in the last 90 days
                .query(Row.class).list().stream().collect(Collectors.toMap(Row::accountId, r -> noRise(r.suspected(), RankRules.flag(new RankRules.Input(
                        r.rank(), r.exp(), r.distinctLearners(), r.renewals(), r.taughtSessions(), r.tutorFaultFailed(), r.openIssues(), r.entryRank2(),
                        r.rankSince() == null ? 0 : Duration.between(r.rankSince().toInstant(), now).toDays(), r.penalized())))));
    }

    /** P13: no way up while signs of cheating are looked into; the way down stays as it is. */
    private static Flag noRise(boolean suspected, Flag flag) { return suspected && flag == Flag.ELIGIBLE_UP ? Flag.OK : flag; }

    /** P09: lost a rank condition -> no new plans until the admin decides. */
    public boolean underReview(UUID id) { return flags(List.of(id)).get(id) == Flag.MUST_REVIEW; }
}
