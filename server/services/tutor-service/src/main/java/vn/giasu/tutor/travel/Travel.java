package vn.giasu.tutor.travel;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/** How far a tutor is from a place to study, in a straight line, and whether they travel that far. Never tells where the tutor is. */
@Component
public class Travel {
    /** A place a learner names. */
    public record Point(double lat, double lng) {}
    /** within and km are null while the tutor has set no range. km is rounded to a whole one: a finer number would point at the tutor. */
    public record Distance(boolean set, Boolean within, Integer km, Integer radiusKm) {}

    /** The distance from tutor p to (:lat, :lng); null without a range. */
    public static final String KM = "distance_km(p.match_lat, p.match_lng, :lat, :lng)";
    public static final String WITHIN = KM + " <= p.travel_radius_km";

    private final JdbcClient jdbc;

    Travel(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Optional<Distance> of(UUID tutorId, Point to) {
        return jdbc.sql("SELECT p.travel_radius_km IS NOT NULL AS set, " + WITHIN + " AS within, round(" + KM + ")::int AS km, p.travel_radius_km AS radius_km"
                        + " FROM tutor_profiles p WHERE p.account_id = :id")
                .param("id", tutorId).param("lat", to.lat()).param("lng", to.lng()).query(Distance.class).optional();
    }

    /** Null when neither is given. Only the part of the country Lumi works in: the mainland and the islands near it. */
    public static Point point(Double lat, Double lng) {
        if (lat == null && lng == null) return null;
        if (lat == null || lng == null || !(lat >= 8 && lat <= 23.5 && lng >= 102 && lng <= 109.6)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LOCATION", "Vị trí không hợp lệ hoặc nằm ngoài khu vực Lumi hỗ trợ");
        }
        return new Point(lat, lng);
    }

    /** Where someone studies must not end up in logs and browser history, so it may only come in the body. */
    public static void refuseInUrl(HttpServletRequest request) {
        String query = request.getQueryString();
        if (query != null && Arrays.stream(query.split("&")).anyMatch(p -> p.startsWith("lat=") || p.startsWith("lng="))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LOCATION_IN_URL", "Gửi vị trí trong nội dung yêu cầu (POST), không đặt trên URL");
        }
    }

    /** The rounded distances for a list, by tutor; empty without a place. */
    public Map<UUID, Integer> km(List<UUID> tutors, Point to) {
        if (to == null || tutors.isEmpty()) return Map.of();
        return jdbc.sql("SELECT p.account_id, round(" + KM + ")::int FROM tutor_profiles p WHERE p.account_id IN (:ids) AND p.match_lat IS NOT NULL")
                .param("ids", tutors).param("lat", to.lat()).param("lng", to.lng())
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getInt(2))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Which of these tutors travel to the place. */
    public List<UUID> within(Collection<UUID> tutors, Point to) {
        if (tutors.isEmpty()) return List.of();
        return jdbc.sql("SELECT p.account_id FROM tutor_profiles p WHERE p.account_id IN (:ids) AND " + WITHIN)
                .param("ids", tutors).param("lat", to.lat()).param("lng", to.lng()).query(UUID.class).list();
    }
}
