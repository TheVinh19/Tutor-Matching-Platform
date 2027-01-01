package vn.giasu.booking.plans;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import vn.giasu.booking.TutorClient;
import vn.giasu.booking.TutorClient.Travel;
import vn.giasu.booking.plans.Plans.Plan;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Place;

/** The places a period is studied at, and who may read the whole address. Anyone else gets the ward and the distance. */
@Component
public class StudyPlaces {
    /** km: straight and rounded; null when the tutor has set no range. within: they travel that far. address: null for whoever may not read it. */
    public record PlaceView(UUID id, String ward, String province, Integer km, Boolean within, OffsetDateTime createdAt, Place address) {}
    private record Row(UUID id, UUID planId, String line, String detail, String ward, String province, double lat, double lng, Integer straightKm,
                       Boolean withinRange, OffsetDateTime createdAt) {
        Place place() { return new Place(line, detail, ward, province, lat, lng); }
    }
    private record OfPlan(UUID planId, UUID id, String ward, String province, Integer straightKm, Boolean withinRange, OffsetDateTime createdAt) {}

    /** Paid and not over: only then does the tutor need the door. */
    private static final Set<String> RUNNING = Set.of("CONFIRMED", "HET_KY_CON_NGHIA_VU");

    private final JdbcClient jdbc;
    private final TutorClient tutors;

    StudyPlaces(JdbcClient jdbc, TutorClient tutors) {
        this.jdbc = jdbc;
        this.tutors = tutors;
    }

    /** For a new period: the tutor must travel there. */
    public Travel requireReach(UUID tutorId, Place place) {
        if (place == null) throw required("Chọn địa điểm học trực tiếp");
        Travel travel = tutors.travel(tutorId, place);
        if (!travel.set()) throw new ApiException(HttpStatus.CONFLICT, "TRAVEL_RANGE_NOT_SET", "Gia sư chưa khai phạm vi dạy trực tiếp nên chưa nhận học trực tiếp được");
        if (!travel.within()) throw new ApiException(HttpStatus.CONFLICT, "OUT_OF_TRAVEL_RANGE", "Địa điểm học nằm ngoài phạm vi gia sư nhận dạy", Map.of("km", travel.km()));
        return travel;
    }

    /** Keeps the copy; the caller points the plan, the change, the sessions or the trial (planId null) at it. */
    public UUID add(UUID planId, Place p, Travel travel) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO study_places (id, plan_id, line, detail, ward, province, lat, lng, straight_km, within_range)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, planId, p.line(), p.detail(), p.ward(), p.province(), p.lat(), p.lng(), travel.km(), travel.within()).update();
        return id;
    }

    /** For a period already paid: any distance, since the tutor sees it and answers. */
    UUID add(Plan plan, Place place) { return add(plan.id(), place, tutors.travel(plan.tutorId(), place)); }

    static ApiException required(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "PLACE_REQUIRED", message); }

    /** Every place of the period, oldest first, as the caller may see it. */
    public List<PlaceView> of(Plan plan, Jwt jwt) {
        List<Row> rows = jdbc.sql("""
                SELECT id, plan_id, line, detail, ward, province, lat, lng, straight_km, within_range, created_at FROM study_places
                WHERE plan_id = ? ORDER BY created_at, id""").param(plan.id()).query(Row.class).list();
        if (rows.isEmpty()) return List.of();
        UUID me = Plans.caller(jwt);
        boolean tutor = me.equals(plan.tutorId());
        boolean full = me.equals(plan.learnerId()) || tutor && RUNNING.contains(plan.status())
                || "ADMIN".equals(jwt.getClaimAsString("role")) && jdbc.sql("SELECT count(*) FROM cases WHERE plan_id = ?").param(plan.id()).query(Long.class).single() > 0;
        return rows.stream().map(r -> {
            // While the tutor decides, the range is the one they have now: they may have changed it since the request came.
            Travel now = tutor && "REQUESTED".equals(plan.status()) ? tutors.travelNow(plan.tutorId(), r.place()) : null;
            return new PlaceView(r.id(), r.ward(), r.province(), now == null ? r.straightKm() : now.km(), now == null ? r.withinRange() : now.within(),
                    r.createdAt(), full ? r.place() : null);
        }).toList();
    }

    /** Plan to where it is studied now, never with the address. */
    Map<UUID, PlaceView> areas(Collection<UUID> planIds) {
        if (planIds.isEmpty()) return Map.of();
        return jdbc.sql("""
                SELECT p.id AS plan_id, s.id, s.ward, s.province, s.straight_km, s.within_range, s.created_at
                FROM plans p JOIN study_places s ON s.id = p.place_id WHERE p.id IN (:ids)""").param("ids", planIds).query(OfPlan.class).list().stream()
                .collect(Collectors.toMap(OfPlan::planId, a -> new PlaceView(a.id(), a.ward(), a.province(), a.straightKm(), a.withinRange(), a.createdAt(), null)));
    }
}
