package vn.giasu.booking.plans;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.booking.IdentityClient;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.TutorClient;
import vn.giasu.booking.plans.Plans.Cell;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.common.time.AppTime;

/** What the two parties see of a plan besides the plan itself: its course, the other person, and its sessions in short. */
@Component
class PlanCards {
    /** Who studies. goal and area: only on the page of one plan, and gone once the request came to nothing. */
    record Learner(String kind, String studentName, Integer grade, String goal, String area) {}
    /** The other person. name is null when unknown: an old plan, or the service that knows it does not answer. learner: for the tutor only. */
    record Partner(UUID id, String name, String avatarUrl, Learner learner) {}
    record NextSession(UUID id, OffsetDateTime startAt, OffsetDateTime endAt, String status, String mode) {}
    /** place: the ward and the distance only. */
    record PlanCard(@JsonUnwrapped Plan plan, UUID courseId, Partner partner, Map<String, Long> sessionCounts, List<Cell> weekly, NextSession nextSession,
                    StudyPlaces.PlaceView place) {}
    /** One period of a course; a renewal that came to nothing is one too. */
    record Period(UUID planId, UUID renewedFrom, String status, LocalDate startDate, LocalDate endDate, OffsetDateTime holdExpiresAt, String rejectReason,
                  Map<String, Long> sessionCounts) {}

    private record Count(UUID planId, String status, long number) {}
    private record Lesson(UUID planId, UUID id, OffsetDateTime startAt, OffsetDateTime endAt, String status, String mode) {}
    private record Wish(UUID planId, int dayOfWeek, LocalTime startTime) {}
    private record Snapshot(UUID id, String learnerName, String learnerKind, String studentName, Integer grade, String goal, String area, UUID learnerAvatarId) {}

    /** The tutor turned it down or nobody came back to it: nothing left to prepare for. */
    private static final Set<String> CAME_TO_NOTHING = Set.of("REJECTED", "CANCELLED", "EXPIRED");

    private final JdbcClient jdbc;
    private final Plans plans;
    private final TutorClient tutors;
    private final IdentityClient identity;
    private final StudyPlaces places;

    PlanCards(JdbcClient jdbc, Plans plans, TutorClient tutors, IdentityClient identity, StudyPlaces places) {
        this.places = places;
        this.jdbc = jdbc;
        this.plans = plans;
        this.tutors = tutors;
        this.identity = identity;
    }

    /** Newest first. A fixed number of queries and calls, however many plans there are. */
    // shortcut: every plan of the person at once, page the finished ones when a tutor passes about 500.
    List<PlanCard> of(UUID person, boolean tutor, String status) {
        String mine = " WHERE p." + (tutor ? "tutor_id" : "learner_id") + " = ?";
        List<Plan> all = jdbc.sql(Plans.PLAN_SELECT + " p" + mine + " ORDER BY created_at DESC").param(person).query(Plan.class).list();
        // Before the filter: the first period of a course may have another status than the one asked for.
        Map<UUID, Plan> byId = all.stream().collect(Collectors.toMap(Plan::id, Function.identity()));
        List<Plan> shown = all.stream().filter(p -> status == null || status.equals(p.status())).toList();
        OffsetDateTime now = AppTime.now();
        Map<UUID, Map<String, Long>> counts = jdbc.sql("SELECT s.plan_id, s.status, count(*) AS number FROM sessions s JOIN plans p ON p.id = s.plan_id"
                        + mine + " AND s.status NOT IN ('RELEASED', 'CHANGE_HELD') GROUP BY s.plan_id, s.status")
                .param(person).query(Count.class).list().stream()
                .collect(Collectors.groupingBy(Count::planId, Collectors.toMap(Count::status, Count::number, (a, b) -> a, TreeMap::new)));
        // The time as a parameter: app_now() would run again for every lesson.
        // Of a long history only what weekly and next look at: the last 7 days of each period, and what is still to come.
        Map<UUID, List<Lesson>> lessons = jdbc.sql("""
                        SELECT plan_id, id, start_at, end_at, status, mode FROM (
                            SELECT s.plan_id, s.id, s.start_at, s.end_at, s.status, coalesce(s.mode, p.mode) AS mode,
                                   max(s.start_at) FILTER (WHERE s.status <> 'CANCELLED') OVER (PARTITION BY s.plan_id) AS last_start
                            FROM sessions s JOIN plans p ON p.id = s.plan_id""" + mine + """
                             AND s.status NOT IN ('RELEASED', 'CHANGE_HELD')) x
                        WHERE end_at > ? OR start_at > last_start - interval '7 days' ORDER BY start_at""")
                .params(person, now).query(Lesson.class).list().stream().collect(Collectors.groupingBy(Lesson::planId));
        Map<UUID, List<Wish>> wishes = jdbc.sql("SELECT w.plan_id, w.day_of_week, w.start_time FROM plan_preferred_slots w JOIN plans p ON p.id = w.plan_id" + mine)
                .param(person).query(Wish.class).list().stream().collect(Collectors.groupingBy(Wish::planId));
        Map<UUID, Partner> partners = partners(shown, tutor, false);
        Map<UUID, StudyPlaces.PlaceView> areas = places.areas(shown.stream().map(Plan::id).toList());
        return shown.stream().map(p -> {
            List<Lesson> own = lessons.getOrDefault(p.id(), List.of());
            return new PlanCard(p, courseOf(p, byId), partners.get(p.id()),
                    counts.getOrDefault(p.id(), Map.of()),
                    weekly(own, wishes.getOrDefault(p.id(), List.of())), next(own, now), areas.get(p.id()));
        }).toList();
    }

    /** The other party of one plan for the caller, null for an admin. */
    Partner partnerOf(Plan plan, UUID caller) {
        boolean tutor = caller.equals(plan.tutorId());
        return tutor || caller.equals(plan.learnerId()) ? partners(List.of(plan), tutor, true).get(plan.id()) : null;
    }

    List<Period> periods(UUID planId) {
        List<Plan> chain = plans.chain(planId);
        Map<UUID, Map<String, Long>> counts = jdbc.sql("SELECT plan_id, status, count(*) AS number FROM sessions WHERE plan_id IN (:ids) AND status NOT IN ('RELEASED', 'CHANGE_HELD') GROUP BY plan_id, status")
                .param("ids", chain.stream().map(Plan::id).toList()).query(Count.class).list().stream()
                .collect(Collectors.groupingBy(Count::planId, Collectors.toMap(Count::status, Count::number)));
        return chain.stream().map(p -> new Period(p.id(), p.renewedFrom(), p.status(), p.startDate(), p.endDate(), p.holdExpiresAt(), p.rejectReason(),
                counts.getOrDefault(p.id(), Map.of()))).toList();
    }

    /** A course is the periods linked by renewal, known by the first of them; a new request is none until it is paid. Never guessed from names or subjects. */
    private static UUID courseOf(Plan plan, Map<UUID, Plan> byId) {
        if (plan.renewedFrom() == null) return Plans.AGREED.contains(plan.status()) ? plan.id() : null;
        Plan first = plan;
        while (first.renewedFrom() != null) first = byId.get(first.renewedFrom()); // a renewal has the same two people, so it is in the map
        return first.id();
    }

    /** The weekly times: distinct ones in the last 7 days of the period, as weeklySlots of the web; without sessions the ones the learner asked for. */
    private static List<Cell> weekly(List<Lesson> lessons, List<Wish> wishes) {
        List<OffsetDateTime> live = lessons.stream().filter(s -> !"CANCELLED".equals(s.status())).map(Lesson::startAt).toList();
        var cells = live.isEmpty() ? wishes.stream().map(w -> new Cell(w.dayOfWeek(), w.startTime()))
                : live.stream().filter(live.getLast().minus(Duration.ofDays(7))::isBefore).map(t -> t.atZoneSameInstant(Schedule.ZONE))
                        .map(t -> new Cell(t.getDayOfWeek().getValue(), t.toLocalTime()));
        return cells.distinct().sorted(Comparator.comparing(Cell::dayOfWeek).thenComparing(Cell::startTime)).toList();
    }

    /** The lesson going on, else the nearest one to come: nextSession of the web. */
    private static NextSession next(List<Lesson> lessons, OffsetDateTime now) {
        List<Lesson> ahead = lessons.stream().filter(s -> now.isBefore(s.endAt())).toList();
        return ahead.stream().filter(s -> "IN_PROGRESS".equals(s.status())).findFirst()
                .or(() -> ahead.stream().filter(s -> "SCHEDULED".equals(s.status())).findFirst())
                .map(s -> new NextSession(s.id(), s.startAt(), s.endAt(), s.status(), s.mode())).orElse(null);
    }

    private Map<UUID, Partner> partners(List<Plan> plans, boolean tutor, boolean details) {
        Map<UUID, Partner> partners = new HashMap<>();
        if (plans.isEmpty()) return partners;
        if (!tutor) {
            Map<UUID, TutorClient.Card> cards = tutors.cards(plans.stream().map(Plan::tutorId).toList());
            for (Plan p : plans) {
                TutorClient.Card card = cards.get(p.tutorId());
                partners.put(p.id(), card == null ? new Partner(p.tutorId(), null, null, null) : new Partner(p.tutorId(), card.fullName(), card.avatarUrl(), null));
            }
            return partners;
        }
        Map<UUID, Snapshot> snapshots = jdbc.sql("SELECT id, learner_name, learner_kind, student_name, grade, goal, area, learner_avatar_id FROM plans WHERE id IN (:ids)")
                .param("ids", plans.stream().map(Plan::id).toList()).query(Snapshot.class).list().stream().collect(Collectors.toMap(Snapshot::id, Function.identity()));
        Map<UUID, UUID> avatars = identity.avatarIds(plans.stream().filter(p -> Plans.AGREED.contains(p.status())).map(Plan::learnerId).toList());
        for (Plan p : plans) {
            Snapshot s = snapshots.get(p.id());
            boolean open = details && !CAME_TO_NOTHING.contains(p.status());
            Learner learner = new Learner(s.learnerKind(), s.studentName(), s.grade(), open ? s.goal() : null, open ? s.area() : null);
            // Only the picture from when the request was sent: a new one may show another child.
            UUID now = Plans.AGREED.contains(p.status()) ? avatars.get(p.learnerId()) : null;
            UUID avatar = now != null && now.equals(s.learnerAvatarId()) ? now : null;
            partners.put(p.id(), new Partner(p.learnerId(), s.learnerName(),
                    avatar == null ? null : "/v1/bookings/plans/" + p.id() + "/learner-avatar?v=" + avatar, learner));
        }
        return partners;
    }
}
