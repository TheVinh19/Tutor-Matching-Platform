package vn.giasu.tutor.search;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.BookingClient;
import vn.giasu.tutor.PaymentClient;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;

/** Fills in the cards of one page of tutors. Call it after paging and outside a transaction: it asks payment-service and booking-service. */
@Component
public class TutorCards {
    private record Facts(UUID accountId, int reviews, int taught, boolean newcomer) {}

    /** The default length of a plan, from the earliest start date booking takes. */
    private static final int WEEKS = 4;

    private final JdbcClient jdbc;
    private final BookingClient booking;
    private final PaymentClient payment;
    private final ExecutorService calls = Executors.newVirtualThreadPerTaskExecutor();

    TutorCards(JdbcClient jdbc, BookingClient booking, PaymentClient payment) {
        this.jdbc = jdbc;
        this.booking = booking;
        this.payment = payment;
    }

    /** In the order of tutors. km: by tutor, nothing for one whose distance does not matter. */
    public List<SearchItem> of(List<Profile> tutors, Map<UUID, Integer> km) {
        if (tutors.isEmpty()) return List.of();
        List<UUID> ids = tutors.stream().map(Profile::accountId).toList();
        // A card without a price or free days is still a card, so these two never fail the page.
        CompletableFuture<List<PaymentClient.RankPrice>> prices = ask(payment::rankPricesSoon);
        CompletableFuture<List<BookingClient.FreeDays>> days = ask(() -> booking.freeDays(ids, AppTime.today().plusDays(1), WEEKS));
        Map<UUID, Facts> facts = jdbc.sql("""
                SELECT p.account_id, coalesce(st.taught_sessions, 0) AS taught,
                       (SELECT count(*) FROM reviews r WHERE r.tutor_id = p.account_id AND NOT r.hidden AND NOT r.excluded) AS reviews,
                       coalesce((SELECT min(h.created_at) FROM approval_history h WHERE h.account_id = p.account_id AND h.action = 'APPROVE') > app_now() - interval '30 days', false) AS newcomer
                FROM tutor_profiles p LEFT JOIN tutor_stats st ON st.account_id = p.account_id WHERE p.account_id IN (:ids)""")
                .param("ids", ids).query(Facts.class).list().stream().collect(Collectors.toMap(Facts::accountId, Function.identity()));
        List<PaymentClient.RankPrice> allPrices = prices.join();
        List<BookingClient.FreeDays> allDays = days.join();
        return tutors.stream().map(p -> {
            Facts f = facts.get(p.accountId());
            List<Mode> modes = p.teachingMode() == Mode.FLEX ? List.of(Mode.ONLINE, Mode.OFFLINE) : List.of(p.teachingMode());
            return new SearchItem(p.accountId(), p.fullName(), p.content().bio(), p.teachingMode(), p.rank(), p.subjects(),
                    p.reach() == null ? null : p.reach().ward(), p.reach() == null ? null : p.reach().province(), km.get(p.accountId()),
                    ProfileStore.photoUrl(p.content().avatarId()), p.content().headline(), f.reviews(), f.taught(), f.newcomer(),
                    fees(allPrices, p.rank(), modes), freeDays(allDays, p.accountId(), modes));
        }).toList();
    }

    /** null unless every mode has a price: half a price list would look like the whole one. */
    private static List<SearchItem.Fee> fees(List<PaymentClient.RankPrice> prices, int rank, List<Mode> modes) {
        if (prices == null) return null;
        List<SearchItem.Fee> fees = modes.stream().flatMap(m -> prices.stream().filter(p -> p.rank() == rank && p.mode() == m).map(p -> new SearchItem.Fee(m, p.perSession()))).toList();
        return fees.size() == modes.size() ? fees : null;
    }

    private static List<SearchItem.FreeDays> freeDays(List<BookingClient.FreeDays> days, UUID tutor, List<Mode> modes) {
        if (days == null) return null;
        return modes.stream().map(m -> new SearchItem.FreeDays(m, days.stream().filter(d -> d.tutorId().equals(tutor) && d.mode() == m)
                .findFirst().map(BookingClient.FreeDays::days).orElse(List.of()))).toList();
    }

    /** null when the service does not answer. */
    private <T> CompletableFuture<T> ask(Supplier<T> call) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return call.get();
            } catch (ApiException e) {
                return null;
            }
        }, calls);
    }
}
