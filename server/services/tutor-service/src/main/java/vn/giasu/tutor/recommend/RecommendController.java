package vn.giasu.tutor.recommend;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.BookingClient;
import vn.giasu.tutor.PaymentClient;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;
import vn.giasu.tutor.profiles.ProfileStore.SubjectLevel;
import vn.giasu.tutor.ranks.RankFlags;
import vn.giasu.tutor.ranks.RankRules.Flag;
import vn.giasu.tutor.recommend.Recommender.Match;
import vn.giasu.tutor.recommend.Recommender.Need;
import vn.giasu.tutor.recommend.Recommender.Option;
import vn.giasu.tutor.recommend.Recommender.Price;
import vn.giasu.tutor.recommend.Recommender.Slot;
import vn.giasu.tutor.recommend.Recommender.Tutor;
import vn.giasu.tutor.search.SearchItem;
import vn.giasu.tutor.search.TutorCards;
import vn.giasu.tutor.search.TutorFilter;
import vn.giasu.tutor.travel.Travel;

/** The five tutors who suit a need best, with reasons. Loads the candidates, prices and free sessions; {@link Recommender} decides. */
@RestController
class RecommendController {
    /** mode: the study mode that fee, sessions and reasons are about. newTutorPick: shown in the place kept for a new tutor. */
    record Item(SearchItem tutor, boolean newcomer, boolean newTutorPick, Mode mode, double score, List<String> reasons, List<String> notes) {}
    record Result(List<Item> items, int candidates) {}

    /** newcomer: approved in the last 30 days (P12 label), not the same as {@link Recommender#isNew}. */
    private record History(UUID accountId, int taught, int failed, int learners, int renewals, Integer daysSinceApproval, boolean newcomer) {}

    private record Candidates(Map<UUID, History> histories, Map<UUID, Profile> profiles, Map<UUID, Set<String>> videos) {}

    /** Same period as the default length of a plan, from the earliest start date booking takes. */
    private static final int WEEKS = 4;
    private static final LocalTime FIRST_START = LocalTime.of(8, 0);
    private static final LocalTime LAST_START = LocalTime.of(20, 0);

    private final JdbcClient jdbc;
    private final ProfileStore store;
    private final RankFlags flags;
    private final BookingClient booking;
    private final PaymentClient payment;
    private final Travel travel;
    private final TutorCards cards;
    /** Several queries that must see the same profiles; ends before other services are called. */
    private final TransactionTemplate snapshot;

    RecommendController(JdbcClient jdbc, ProfileStore store, RankFlags flags, BookingClient booking, PaymentClient payment, Travel travel, TutorCards cards, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.store = store;
        this.flags = flags;
        this.booking = booking;
        this.payment = payment;
        this.travel = travel;
        this.cards = cards;
        this.snapshot = new TransactionTemplate(transactions);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setReadOnly(true);
    }

    /** POST, as a form, when the learner names a place; everything else is the same. */
    @RequestMapping(path = "/api/v1/tutors/recommendations", method = {RequestMethod.GET, RequestMethod.POST})
    Result recommend(HttpServletRequest request,
                     @RequestParam List<String> subjects,
                     @RequestParam String level,
                     @RequestParam(required = false) Mode mode,
                     @RequestParam(defaultValue = "false") boolean modeFlexible,
                     @RequestParam(required = false) Double lat,
                     @RequestParam(required = false) Double lng,
                     @RequestParam(required = false) List<Integer> ranks,
                     @RequestParam(required = false) List<@Min(1) @Max(7) Integer> day,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) List<LocalTime> from,
                     @RequestParam(required = false) @Min(1) Long budget) {
        Travel.refuseInUrl(request);
        Travel.Point place = Travel.point(lat, lng);
        Need need = need(subjects, level, mode, modeFlexible, day, from, budget);
        Candidates found = snapshot.execute(tx -> candidates(need, ranks));
        Map<UUID, History> histories = found.histories();
        Map<UUID, Profile> profiles = found.profiles();
        if (profiles.isEmpty()) return new Result(List.of(), 0);

        Set<UUID> near = place == null ? profiles.keySet() : Set.copyOf(travel.within(profiles.keySet(), place));
        List<Tutor> tutors = profiles.values().stream()
                .map(p -> tutor(p, histories.get(p.accountId()), found.videos().getOrDefault(p.accountId(), Set.of()), need, near.contains(p.accountId()))).toList();
        LocalDate today = AppTime.today();
        List<Match> ranked = Recommender.rank(need, tutors, prices(need, tutors), free(profiles.keySet(), need, today.plusDays(1)), Recommender.WEIGHTS);
        Reasons.Names names = names(need);
        List<Match> top = Recommender.top(ranked, today);
        Map<UUID, Integer> km = travel.km(top.stream().filter(m -> m.mode() == Mode.OFFLINE).map(m -> m.tutor().id()).toList(), place);
        Map<UUID, SearchItem> shown = cards.of(top.stream().map(m -> profiles.get(m.tutor().id())).toList(), km).stream()
                .collect(Collectors.toMap(SearchItem::accountId, c -> c));
        List<Item> items = top.stream().map(m -> {
            UUID id = m.tutor().id();
            return new Item(shown.get(id), histories.get(id).newcomer(), m.newTutorPick(), m.mode(), m.score(),
                    Reasons.reasons(m, need, Recommender.WEIGHTS, names), Reasons.notes(m, need, names));
        }).toList();
        return new Result(items, ranked.size());
    }

    private Need need(List<String> subjects, String level, Mode mode, boolean modeFlexible, List<Integer> day, List<LocalTime> from, Long budget) {
        List<String> distinct = subjects.stream().distinct().toList();
        if (distinct.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Cần chọn ít nhất một môn");
        if (mode == Mode.FLEX || (mode == null && modeFlexible)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Hình thức phải là ONLINE hoặc OFFLINE, và bắt buộc khi chấp nhận hình thức kia");
        }
        List<String> unknown = store.unknownCodes(distinct.stream().map(s -> new SubjectLevel(s, level)).toList());
        if (!unknown.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATALOG_CODE", "Mã danh mục không tồn tại", unknown);
        return new Need(distinct, level, mode, modeFlexible, slots(day, from), budget);
    }

    /** day[i] and from[i] are one weekly session; at most one a day, so at most seven. */
    private static List<Slot> slots(List<Integer> day, List<LocalTime> from) {
        if (day == null && from == null) return List.of();
        if (day == null || from == null || day.size() != from.size() || new HashSet<>(day).size() != day.size()
                || day.contains(null) // an empty value in the URL
                || from.stream().anyMatch(t -> t == null || t.isBefore(FIRST_START) || t.isAfter(LAST_START) || !t.equals(t.truncatedTo(ChronoUnit.MINUTES)))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SCHEDULE_FILTER", "Mỗi buổi cần đủ thứ và giờ bắt đầu, mỗi ngày một buổi 120 phút trong 08:00-22:00");
        }
        return IntStream.range(0, day.size()).mapToObj(i -> new Slot(day.get(i), from.get(i))).toList();
    }

    /** Tutors who pass the filters and can take new plans. */
    private Candidates candidates(Need need, List<Integer> ranks) {
        Map<UUID, History> histories = histories(TutorFilter.of(need.subjects(), need.level(), ranks));
        // Booking refuses new plans for a tutor whose rank is under review.
        flags.flags(histories.keySet()).forEach((id, flag) -> { if (flag == Flag.MUST_REVIEW) histories.remove(id); });
        if (histories.isEmpty()) return new Candidates(histories, Map.of(), Map.of());
        return new Candidates(histories, store.findAll(histories.keySet()).stream().collect(Collectors.toMap(Profile::accountId, p -> p)),
                videoSubjects(histories.keySet(), need));
    }

    /** Empty without a budget. A missing price is an error: leaving the fee out would change the order without the learner knowing. */
    private Map<Price, Long> prices(Need need, List<Tutor> tutors) {
        if (need.budget() == null) return Map.of();
        Map<Price, Long> prices = payment.rankPrices().stream().collect(Collectors.toMap(p -> new Price(p.rank(), p.mode()), PaymentClient.RankPrice::perSession));
        if (tutors.stream().anyMatch(t -> !prices.containsKey(new Price(t.rank(), Mode.ONLINE)) || !prices.containsKey(new Price(t.rank(), Mode.OFFLINE)))) {
            throw PaymentClient.unavailable();
        }
        return prices;
    }

    /** Mutable, by tutor. */
    private Map<UUID, History> histories(TutorFilter filter) {
        return jdbc.sql("""
                SELECT p.account_id, coalesce(st.taught_sessions, 0) AS taught, coalesce(st.tutor_fault_failed, 0) AS failed,
                       coalesce(st.distinct_learners, 0) AS learners, coalesce(st.renewals, 0) AS renewals,
                       floor(extract(epoch FROM app_now() - h.first_at) / 86400)::int AS days_since_approval,
                       coalesce(h.first_at > app_now() - interval '30 days', false) AS newcomer
                FROM tutor_profiles p LEFT JOIN tutor_stats st ON st.account_id = p.account_id
                LEFT JOIN LATERAL (SELECT min(created_at) AS first_at FROM approval_history WHERE account_id = p.account_id AND action = 'APPROVE') h ON true"""
                + filter.where()).params(filter.params())
                .query(History.class).list().stream().collect(Collectors.toMap(History::accountId, h -> h, (a, b) -> a, HashMap::new));
    }

    /** The wanted subjects each tutor has a public video of at the wanted level. */
    private Map<UUID, Set<String>> videoSubjects(Set<UUID> ids, Need need) {
        return jdbc.sql("SELECT DISTINCT v.account_id, v.subject_code FROM tutor_videos v WHERE v.account_id IN (:ids) AND v.subject_code IN (:subjects)"
                        + " AND v.level_code = :level AND " + ProfileStore.PUBLIC_VIDEO)
                .param("ids", ids).param("subjects", need.subjects()).param("level", need.level())
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getString(2))).list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toSet())));
    }

    private static Tutor tutor(Profile p, History h, Set<String> videos, Need need, boolean inReach) {
        Set<String> subjects = need.subjects().stream().filter(s -> p.subjects().contains(new SubjectLevel(s, need.level()))).collect(Collectors.toSet());
        return new Tutor(p.accountId(), p.teachingMode(), p.rank(), subjects, videos, inReach,
                h.taught(), h.failed(), h.learners(), h.renewals(), h.daysSinceApproval());
    }

    private Map<Option, Set<Slot>> free(Set<UUID> ids, Need need, LocalDate start) {
        if (need.slots().isEmpty()) return Map.of();
        return booking.freeSlots(ids, start, WEEKS, need.slots().stream().map(s -> new BookingClient.WeeklySlot(s.day(), s.from())).toList()).stream()
                .collect(Collectors.toMap(f -> new Option(f.tutorId(), f.mode()),
                        f -> f.slots().stream().map(s -> new Slot(s.dayOfWeek(), s.startTime())).collect(Collectors.toSet())));
    }

    private Reasons.Names names(Need need) {
        return new Reasons.Names(jdbc.sql("SELECT code, name FROM subjects WHERE code IN (:codes)").param("codes", need.subjects())
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getString(2))).list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                jdbc.sql("SELECT name FROM levels WHERE code = ?").param(need.level()).query(String.class).single());
    }
}
