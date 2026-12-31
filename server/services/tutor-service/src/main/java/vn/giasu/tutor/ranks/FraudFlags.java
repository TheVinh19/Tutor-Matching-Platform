package vn.giasu.tutor.ranks;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.BookingClient.PaidPlan;
import vn.giasu.tutor.IdentityClient;
import vn.giasu.tutor.PaymentClient;

/**
 * Signs of cheating with EXP (P13): the same phone or the same account for money between a tutor and their learners or among those learners,
 * or renewals that follow each other too fast. A sign asks for a review and never decides anything; an IP address is not one.
 */
@Component
public class FraudFlags {
    public enum Kind { SHARED_PHONE, SHARED_ACCOUNT, DENSE_RENEWALS, MANUAL }
    public enum Status { REVIEWING, CONFIRMED, DISMISSED }
    public record Decision(UUID flagId, Status outcome, String reason, UUID actorId, OffsetDateTime createdAt) {}
    public record Flag(UUID id, Kind kind, String basis, Status status, UUID raisedBy, OffsetDateTime createdAt, List<UUID> planIds, List<Decision> decisions) {}
    /** reviewing: periods whose EXP stands still. confirmed: periods that count for nothing. One in both counts as confirmed. */
    public record Held(Set<UUID> reviewing, Set<UUID> confirmed) {}

    private record Row(UUID id, UUID tutorId, Kind kind, String basis, Status status, UUID raisedBy, OffsetDateTime createdAt) {}
    private record FlagPlan(UUID flagId, UUID planId) {}
    private record HeldPlan(UUID planId, Status status) {}
    /** key: see fraud_flags.sign. */
    public record Sign(Kind kind, String key, String basis, Set<UUID> plans) {}

    /** So many renewals of one learner within so long. */
    static final int RENEWALS = 3;
    static final Duration RENEWAL_WINDOW = Duration.ofDays(90);

    private static final Logger log = LoggerFactory.getLogger(FraudFlags.class);
    private static final String ROW = "SELECT id, tutor_id, kind, basis, status, raised_by, created_at FROM fraud_flags";

    private final JdbcClient jdbc;
    private final IdentityClient identity;
    private final PaymentClient payment;

    FraudFlags(JdbcClient jdbc, IdentityClient identity, PaymentClient payment) {
        this.jdbc = jdbc;
        this.identity = identity;
        this.payment = payment;
    }

    public Held held(UUID tutorId) {
        Map<Status, Set<UUID>> plans = jdbc.sql("""
                SELECT p.plan_id, f.status FROM fraud_flags f JOIN fraud_flag_plans p ON p.flag_id = f.id WHERE f.tutor_id = ? AND f.status <> 'DISMISSED'""")
                .param(tutorId).query(HeldPlan.class).list().stream()
                .collect(Collectors.groupingBy(HeldPlan::status, Collectors.mapping(HeldPlan::planId, Collectors.toSet())));
        Set<UUID> confirmed = plans.getOrDefault(Status.CONFIRMED, Set.of());
        Set<UUID> reviewing = new HashSet<>(plans.getOrDefault(Status.REVIEWING, Set.of()));
        reviewing.removeAll(confirmed);
        return new Held(reviewing, confirmed);
    }

    /** Those of the tutors with signs still being looked into. */
    public Set<UUID> reviewingAmong(Collection<UUID> tutorIds) {
        if (tutorIds.isEmpty()) return Set.of();
        return jdbc.sql("SELECT DISTINCT tutor_id FROM fraud_flags WHERE tutor_id IN (:ids) AND status = 'REVIEWING'").param("ids", tutorIds).query(UUID.class).set();
    }

    public boolean reviewing(UUID tutorId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM fraud_flags WHERE tutor_id = ? AND status = 'REVIEWING')").param(tutorId).query(Boolean.class).single();
    }

    /** Newest first, the ones to look into before the others. */
    public List<Flag> of(UUID tutorId) {
        Map<UUID, List<UUID>> plans = jdbc.sql("SELECT p.flag_id, p.plan_id FROM fraud_flag_plans p JOIN fraud_flags f ON f.id = p.flag_id WHERE f.tutor_id = ? ORDER BY p.plan_id")
                .param(tutorId).query(FlagPlan.class).list().stream().collect(Collectors.groupingBy(FlagPlan::flagId, Collectors.mapping(FlagPlan::planId, Collectors.toList())));
        Map<UUID, List<Decision>> decisions = jdbc.sql("""
                SELECT d.flag_id, d.outcome, d.reason, d.actor_id, d.created_at FROM fraud_decisions d JOIN fraud_flags f ON f.id = d.flag_id
                WHERE f.tutor_id = ? ORDER BY d.id DESC""").param(tutorId).query(Decision.class).list().stream().collect(Collectors.groupingBy(Decision::flagId));
        return jdbc.sql(ROW + " WHERE tutor_id = ? ORDER BY status <> 'REVIEWING', created_at DESC, id").param(tutorId).query(Row.class).list().stream()
                .map(f -> new Flag(f.id(), f.kind(), f.basis(), f.status(), f.raisedBy(), f.createdAt(), plans.getOrDefault(f.id(), List.of()),
                        decisions.getOrDefault(f.id(), List.of()))).toList();
    }

    /** Signs among the paid periods that need other services. One that does not answer only means that its sign waits for the next look. */
    public List<Sign> shared(UUID tutorId, List<PaidPlan> plans) {
        if (plans.isEmpty()) return List.of();
        Map<UUID, List<PaidPlan>> byLearner = plans.stream().collect(Collectors.groupingBy(PaidPlan::learnerId));
        List<UUID> people = new ArrayList<>(byLearner.keySet());
        people.add(tutorId);
        List<Sign> signs = new ArrayList<>();
        try {
            identity.sharedPhones(people).forEach(g -> signs.add(shared(Kind.SHARED_PHONE, "số điện thoại", tutorId, g, byLearner)));
        } catch (ApiException e) {
            log.warn("Signs of a shared phone not checked: {}", e.getMessage());
        }
        try {
            payment.sharedAccounts(people).forEach(g -> signs.add(shared(Kind.SHARED_ACCOUNT, "tài khoản nhận tiền", tutorId, g, byLearner)));
        } catch (ApiException e) {
            log.warn("Signs of a shared account not checked: {}", e.getMessage());
        }
        return signs;
    }

    /** Opens the reviews these signs and the renewals ask for. The caller holds the lock. */
    public void raise(UUID tutorId, List<Sign> signs, List<PaidPlan> plans) {
        signs.forEach(s -> raise(tutorId, s, false));
        plans.stream().collect(Collectors.groupingBy(PaidPlan::learnerId)).forEach((learner, own) -> {
            String key = Kind.DENSE_RENEWALS + ":" + learner;
            // What was already judged starts no new review: the next one needs as many new renewals.
            Set<UUID> judged = new HashSet<>(jdbc.sql("""
                    SELECT p.plan_id FROM fraud_flags f JOIN fraud_flag_plans p ON p.flag_id = f.id WHERE f.tutor_id = ? AND f.sign = ? AND f.status <> 'REVIEWING'""")
                    .params(tutorId, key).query(UUID.class).list());
            Set<UUID> dense = dense(own.stream().filter(p -> p.renewal() && !judged.contains(p.id())).toList());
            if (!dense.isEmpty()) {
                raise(tutorId, new Sign(Kind.DENSE_RENEWALS, key, "Một học viên gia hạn từ " + RENEWALS + " lần trong " + RENEWAL_WINDOW.toDays() + " ngày", dense), true);
            }
        });
    }

    private static Sign shared(Kind kind, String what, UUID tutorId, List<UUID> group, Map<UUID, List<PaidPlan>> byLearner) {
        Set<UUID> learners = new TreeSet<>(group);
        boolean withTutor = learners.remove(tutorId);
        String basis = withTutor ? "Gia sư và " + learners.size() + " học viên dùng chung " + what : learners.size() + " học viên của gia sư dùng chung " + what;
        Set<UUID> plans = learners.stream().flatMap(l -> byLearner.getOrDefault(l, List.of()).stream()).map(PaidPlan::id).collect(Collectors.toSet());
        return new Sign(kind, kind + ":" + (withTutor ? "T:" : "") + learners.stream().map(UUID::toString).collect(Collectors.joining(",")), basis, plans);
    }

    /** Every renewal that is one of at least RENEWALS within the window. plans: of one learner, by confirmedAt. */
    static Set<UUID> dense(List<PaidPlan> plans) {
        Set<UUID> found = new HashSet<>();
        for (int i = 0; i + RENEWALS <= plans.size(); i++) {
            Instant first = plans.get(i).confirmedAt();
            Instant last = plans.get(i + RENEWALS - 1).confirmedAt();
            if (Duration.between(first, last).compareTo(RENEWAL_WINDOW) <= 0) plans.subList(i, i + RENEWALS).forEach(p -> found.add(p.id()));
        }
        return found;
    }

    /**
     * Opens a review, or adds the new periods to the one that is open. again: also after an earlier decision about the same sign. Without it a dismissed
     * sign stays dismissed, and a confirmed one asks again only about periods the admin has not seen.
     */
    private void raise(UUID tutorId, Sign s, boolean again) {
        Set<UUID> plans = new HashSet<>(s.plans());
        if (!again) {
            Set<Status> before = new HashSet<>(jdbc.sql("SELECT DISTINCT status FROM fraud_flags WHERE tutor_id = ? AND sign = ?").params(tutorId, s.key()).query(Status.class).list());
            if (before.contains(Status.DISMISSED)) return;
            if (before.contains(Status.CONFIRMED)) plans.removeAll(held(tutorId).confirmed());
        }
        if (!plans.isEmpty()) open(tutorId, s.kind(), s.key(), s.basis(), null, plans);
    }

    private UUID open(UUID tutorId, Kind kind, String sign, String basis, UUID raisedBy, Collection<UUID> plans) {
        UUID id = jdbc.sql("""
                INSERT INTO fraud_flags (tutor_id, kind, sign, basis, raised_by) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tutor_id, sign) WHERE status = 'REVIEWING' DO UPDATE SET basis = excluded.basis RETURNING id""")
                .params(tutorId, kind.name(), sign, basis, raisedBy).query(UUID.class).single();
        for (UUID plan : plans) jdbc.sql("INSERT INTO fraud_flag_plans (flag_id, plan_id) VALUES (?, ?) ON CONFLICT DO NOTHING").params(id, plan).update();
        return id;
    }

    /** The profile row is locked by every writer of flags, EXP and rank, so a rank decision never slips past a flag. */
    public void lock(UUID tutorId) { jdbc.sql("SELECT 1 FROM tutor_profiles WHERE account_id = ? FOR UPDATE").param(tutorId).query(Integer.class).optional(); }

    /** An admin's own doubt, about periods of this tutor. */
    @Transactional
    public void raiseByHand(UUID tutorId, String basis, Set<UUID> plans, UUID actorId) {
        lock(tutorId);
        open(tutorId, Kind.MANUAL, Kind.MANUAL + ":" + UUID.randomUUID(), basis, actorId, plans);
    }

    /** Returns the tutor. A decision can be changed later; the same one twice cannot be made. */
    @Transactional
    public UUID decide(UUID flagId, Status outcome, String reason, UUID actorId) {
        Row flag = jdbc.sql(ROW + " WHERE id = ?").param(flagId).query(Row.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "FLAG_NOT_FOUND", "Không tìm thấy dấu hiệu này"));
        lock(flag.tutorId());
        if (jdbc.sql("UPDATE fraud_flags SET status = :to WHERE id = :id AND status <> :to").param("to", outcome.name()).param("id", flagId).update() == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "SAME_OUTCOME", "Dấu hiệu này đã có kết luận như vậy");
        }
        jdbc.sql("INSERT INTO fraud_decisions (flag_id, outcome, reason, actor_id) VALUES (?, ?, ?, ?)").params(flagId, outcome.name(), reason, actorId).update();
        return flag.tutorId();
    }
}
