package vn.giasu.booking.plans;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.booking.Schedule;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.booking.plans.Plans.Session;
import vn.giasu.common.time.AppTime;

/**
 * Whether a tutor can get from one lesson to the next, as a rough guess from the straight line between the two places. It only warns the
 * tutor: nobody is stopped by it, and the 60-minute gap stays the rule. It says times and minutes, never where the other lesson is.
 */
@Component
public class Travels {
    /** TIGHT: the gap looks too short. UNKNOWN: a place is missing, or one lesson is online and the tutor did not say from where. */
    public enum Verdict { TIGHT, UNKNOWN }
    /** sessionId, startAt: the lesson that was asked about (no id when it does not exist yet); otherStart: the one right before or after it that day. */
    public record Leg(UUID sessionId, OffsetDateTime startAt, OffsetDateTime otherStart, Verdict verdict, int gapMinutes, Integer needMinutes) {}
    record Stop(UUID sessionId, OffsetDateTime startAt, OffsetDateTime endAt, String mode, Double lat, Double lng) {}
    private record Point(Double lat, Double lng) {}

    /** Streets are longer than the straight line, and city traffic is slow. */
    private static final double DETOUR = 1.3;
    private static final double KM_PER_HOUR = 20;
    /** To park and to get to the door. */
    private static final int ARRIVAL_MINUTES = 10;
    /** With this much time between them, not knowing the way is nothing to tell. */
    private static final int PLENTY_MINUTES = 180;

    private final JdbcClient jdbc;

    Travels(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Minutes for this straight line, up to the next 5. */
    static int minutes(double km) { return (int) Math.ceil((km * DETOUR / KM_PER_HOUR * 60 + ARRIVAL_MINUTES) / 5) * 5; }

    static double km(double lat1, double lng1, double lat2, double lng2) {
        double a = Math.pow(Math.sin(Math.toRadians(lat2 - lat1) / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(Math.toRadians(lng2 - lng1) / 2), 2);
        return 2 * 6371 * Math.asin(Math.sqrt(Math.min(1, a)));
    }

    /** The lessons of a period at these times, in this mode and place. */
    List<Leg> planned(Plan plan, List<OffsetDateTime> starts, String mode, UUID place) {
        Point at = point(place);
        return legs(plan.tutorId(), starts.stream().map(t -> stop(null, t, mode, at)).toList(), Set.of());
    }

    /** These lessons at other times, in another mode or at another place. They are not in their own way. */
    List<Leg> moved(UUID tutorId, List<Session> sessions, List<OffsetDateTime> starts, String mode, UUID place) {
        List<Stop> stops = new ArrayList<>();
        for (int i = 0; i < sessions.size(); i++) {
            Session s = sessions.get(i);
            stops.add(stop(s.id(), starts.get(i), mode == null ? s.mode() : mode, point(place == null ? s.placeId() : place)));
        }
        return legs(tutorId, stops, sessions.stream().map(Session::id).toList());
    }

    public List<Leg> moved(Session s, OffsetDateTime start) { return moved(s.tutorId(), List.of(s), List.of(start), null, null); }

    /** Every lesson of the tutor on these days. */
    List<Leg> between(UUID tutorId, LocalDate from, LocalDate to) { return legs(tutorId, booked(tutorId, from, to, List.of()), null); }

    private static Stop stop(UUID id, OffsetDateTime start, String mode, Point at) {
        return new Stop(id, start, start.plus(Schedule.SESSION_LENGTH), mode, at.lat(), at.lng());
    }

    private Point point(UUID place) {
        return place == null ? new Point(null, null) : jdbc.sql("SELECT lat, lng FROM study_places WHERE id = ?").param(place).query(Point.class).single();
    }

    /** moved: lessons that leave the time they have now; null when the stops are all of the tutor's lessons already. */
    private List<Leg> legs(UUID tutorId, List<Stop> stops, Collection<UUID> moved) {
        List<Stop> ahead = stops.stream().filter(s -> s.startAt().isAfter(AppTime.now())).toList();
        if (ahead.isEmpty()) return List.of();
        List<Stop> all = stops;
        if (moved != null) {
            LocalDate first = ahead.stream().map(Travels::day).min(Comparator.naturalOrder()).orElseThrow();
            LocalDate last = ahead.stream().map(Travels::day).max(Comparator.naturalOrder()).orElseThrow();
            all = Stream.concat(booked(tutorId, first, last, moved).stream(), ahead.stream()).toList();
        }
        List<Leg> legs = new ArrayList<>();
        for (Stop s : ahead) {
            List<Stop> sameDay = all.stream().filter(o -> o != s && day(o).equals(day(s))).toList();
            sameDay.stream().filter(o -> o.startAt().isBefore(s.startAt())).max(Comparator.comparing(Stop::startAt)).ifPresent(o -> leg(s, o, o, s, legs));
            sameDay.stream().filter(o -> o.startAt().isAfter(s.startAt())).min(Comparator.comparing(Stop::startAt)).ifPresent(o -> leg(s, o, s, o, legs));
        }
        return legs;
    }

    private static void leg(Stop asked, Stop other, Stop before, Stop after, List<Leg> legs) {
        boolean online = "ONLINE".equals(before.mode());
        if (online && "ONLINE".equals(after.mode())) return;
        int gap = (int) Duration.between(before.endAt(), after.startAt()).toMinutes();
        if (online != "ONLINE".equals(after.mode()) || before.lat() == null || after.lat() == null) {
            if (gap < PLENTY_MINUTES) legs.add(new Leg(asked.sessionId(), asked.startAt(), other.startAt(), Verdict.UNKNOWN, gap, null));
            return;
        }
        int need = minutes(km(before.lat(), before.lng(), after.lat(), after.lng()));
        if (need > gap) legs.add(new Leg(asked.sessionId(), asked.startAt(), other.startAt(), Verdict.TIGHT, gap, need));
    }

    // shortcut: the new times held while a dearer change of mode waits for its payment (CHANGE_HELD) are left out, count them when tutors miss them.
    private List<Stop> booked(UUID tutorId, LocalDate from, LocalDate to, Collection<UUID> without) {
        return jdbc.sql("""
                SELECT s.id AS session_id, s.start_at, s.end_at, coalesce(s.mode, p.mode) AS mode, a.lat, a.lng
                FROM sessions s LEFT JOIN plans p ON p.id = s.plan_id LEFT JOIN study_places a ON a.id = s.place_id
                WHERE s.tutor_id = :tutor AND s.status IN ('HELD', 'SCHEDULED', 'IN_PROGRESS', 'TRIAL') AND s.start_at >= :from AND s.start_at < :to
                ORDER BY s.start_at""")
                .param("tutor", tutorId).param("from", from.atStartOfDay(Schedule.ZONE).toOffsetDateTime())
                .param("to", to.plusDays(1).atStartOfDay(Schedule.ZONE).toOffsetDateTime()).query(Stop.class).list().stream()
                .filter(s -> !without.contains(s.sessionId())).toList();
    }

    private static LocalDate day(Stop s) { return s.startAt().atZoneSameInstant(Schedule.ZONE).toLocalDate(); }
}
