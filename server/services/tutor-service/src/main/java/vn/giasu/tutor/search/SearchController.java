package vn.giasu.tutor.search;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.BookingClient;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;
import vn.giasu.tutor.travel.Travel;

/**
 * P01 search: many subjects (match at least one, each tutor once), level, ranks, mode, place, weekly schedule.
 * No price filter and no ranking algorithm: the learner picks one of the plain orders in {@link Sort}. Best matches: recommend package.
 */
@RestController
class SearchController {
    record Page(List<SearchItem> items, int page, int size, long total) {}

    /** Applied to the whole filtered result before paging; name then id breaks ties, so no tutor is repeated or lost between pages. */
    enum Sort {
        NAME(""),
        POPULAR("coalesce(st.recent_learners, 0) DESC, "),
        NEWEST("(SELECT min(h.created_at) FROM approval_history h WHERE h.account_id = p.account_id AND h.action = 'APPROVE') DESC NULLS LAST, "),
        EXPERIENCE("coalesce(st.taught_sessions, 0) DESC, "),
        RANK_DESC("p.rank DESC, "),
        RANK_ASC("p.rank, "),
        NEAREST(Travel.KM + ", ");

        final String orderBy;

        Sort(String key) { this.orderBy = " ORDER BY " + key + "p.full_name, p.account_id"; }
    }

    private final JdbcClient jdbc;
    private final ProfileStore store;
    private final BookingClient booking;
    private final Travel travel;
    private final TutorCards cards;

    SearchController(JdbcClient jdbc, ProfileStore store, BookingClient booking, Travel travel, TutorCards cards) {
        this.jdbc = jdbc;
        this.store = store;
        this.booking = booking;
        this.travel = travel;
        this.cards = cards;
    }

    /** POST, as a form, when the learner names a place; everything else is the same. */
    @RequestMapping(path = "/api/v1/tutors/search", method = {RequestMethod.GET, RequestMethod.POST})
    Page search(HttpServletRequest request, @RequestParam(required = false) List<String> subjects,
                @RequestParam(required = false) String level,
                @RequestParam(required = false) List<Integer> ranks,
                @RequestParam(required = false) Mode mode,
                @RequestParam(required = false) Double lat,
                @RequestParam(required = false) Double lng,
                @RequestParam(required = false) List<@Min(1) @Max(7) Integer> day,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) List<LocalTime> from,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) List<LocalTime> to,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
                @RequestParam(defaultValue = "NAME") Sort sort,
                @RequestParam(defaultValue = "0") @Min(0) int page,
                @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        Travel.refuseInUrl(request);
        // Only lessons in person have a place.
        Travel.Point place = mode == Mode.OFFLINE ? Travel.point(lat, lng) : null;
        if (sort == Sort.NEAREST && place == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LOCATION_REQUIRED", "Chọn học trực tiếp và địa điểm học để xếp theo khoảng cách");
        }
        TutorFilter base = TutorFilter.of(subjects, level, ranks);
        StringBuilder where = new StringBuilder(base.where());
        Map<String, Object> params = new HashMap<>(base.params());

        // Learner wants ONLINE -> ONLINE or FLEX tutors; OFFLINE -> OFFLINE or FLEX; FLEX -> anyone.
        if (mode != null && mode != Mode.FLEX) {
            where.append(" AND p.teaching_mode IN (:modes)");
            params.put("modes", List.of(mode.name(), Mode.FLEX.name()));
        }
        // A tutor who has not set a range is left out: nobody knows whether they would come.
        if (place != null) {
            where.append(" AND ").append(Travel.WITHIN);
            params.put("lat", place.lat());
            params.put("lng", place.lng());
        }
        // Each (day[i], from[i], to[i]) is one weekly session; the tutor must be free for all of them.
        if (day != null || from != null || to != null) {
            int n = day == null ? -1 : day.size();
            if (n < 1 || n > 7 || from == null || to == null || from.size() != n || to.size() != n
                    || java.util.stream.IntStream.range(0, n).anyMatch(i -> !from.get(i).isBefore(to.get(i)))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SCHEDULE_FILTER", "Lọc theo lịch cần đủ thứ, giờ bắt đầu < giờ kết thúc (tối đa 7 buổi)");
            }
            LocalDate start = fromDate != null ? fromDate : AppTime.today();
            LocalDate end = toDate != null ? toDate : start;
            if (end.isBefore(start)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SCHEDULE_FILTER", "Ngày kết thúc trước ngày bắt đầu");
            }
            Mode wanted = mode == Mode.FLEX ? null : mode;
            List<UUID> available = new ArrayList<>(booking.tutorsAvailable(day.get(0), from.get(0), to.get(0), start, end, wanted));
            for (int i = 1; i < n && !available.isEmpty(); i++) {
                available.retainAll(booking.tutorsAvailable(day.get(i), from.get(i), to.get(i), start, end, wanted));
            }
            if (available.isEmpty()) return new Page(List.of(), page, size, 0);
            where.append(" AND p.account_id IN (:available)");
            params.put("available", available);
        }

        long total = jdbc.sql("SELECT count(*) FROM tutor_profiles p" + where).params(params).query(Long.class).single();
        List<Profile> rows = jdbc.sql("SELECT p.* FROM tutor_profiles p LEFT JOIN tutor_stats st ON st.account_id = p.account_id" + where
                + sort.orderBy + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", size).param("offset", (long) page * size).query(store::row).list();
        Map<UUID, Integer> km = travel.km(rows.stream().map(Profile::accountId).toList(), place);
        return new Page(cards.of(store.withDetails(rows), km), page, size, total);
    }
}
