package vn.giasu.tutor;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.profiles.ProfileStore.Mode;

/** Calls booking-service internal API. Booking owns schedules and plans; tutor only reads. */
@Component
public class BookingClient {
    /** reviewsOpen: false when a whole lesson was given back (P07) or the period was a test (P13). */
    public record PlanEligibility(UUID planId, UUID learnerId, UUID tutorId, String status, Instant closedAt, boolean reviewsOpen) {}
    /** One qualifying fact for EXP; key is unique per tutor (session:/period:/renewal: + id). */
    public record ExpEvent(String key, String type, int points, String refType, UUID refId, Instant occurredAt) {}
    public record ExpStats(int taughtSessions, int tutorFaultFailed, int distinctLearners, int renewals, int openIssues, int recentLearners) {}
    public record WeeklySlot(int dayOfWeek, LocalTime startTime) {}
    /** A tutor and mode with no free session has no entry. */
    public record FreeSlots(UUID tutorId, Mode mode, List<WeeklySlot> slots) {}
    /** Weekdays (1-7); a tutor and mode with none has no entry. */
    public record FreeDays(UUID tutorId, Mode mode, List<Integer> days) {}
    public record PaidPlan(UUID id, UUID learnerId, boolean renewal, Instant confirmedAt) {}
    /** frozen: keys of the periods under review, whose EXP stands still. testPlans: count for nothing, left out of the rest already. */
    public record ExpSources(List<ExpEvent> events, ExpStats stats, List<String> frozen, List<PaidPlan> plans, List<UUID> testPlans) {}

    /** excluded: periods to leave out like test ones. reviewing: periods to freeze. */
    public ExpSources expSources(UUID tutorId, Collection<UUID> excluded, Collection<UUID> reviewing) {
        try {
            return client.post().uri("/api/v1/bookings/internal/tutors/{id}/exp-sources", tutorId).body(Map.of("excluded", excluded, "reviewing", reviewing)).retrieve().body(ExpSources.class);
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    /** Tutors with something changed in booking since then. */
    public List<UUID> changedTutors(Instant since) {
        try {
            return client.get().uri("/api/v1/bookings/internal/tutors/changed?since={since}", since).retrieve().body(new ParameterizedTypeReference<List<UUID>>() {});
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private final RestClient client;
    /** For what a page does without rather than wait. */
    private final RestClient quick;

    BookingClient(InternalClients clients, @Value("${BOOKING_SERVICE_URL:http://localhost:8083}") String baseUrl) {
        this.client = clients.create(baseUrl);
        this.quick = clients.create(baseUrl, Duration.ofSeconds(2));
    }

    /** Tutors whose weekly availability covers the weekday/time window for the whole date range. mode: null for any study mode. */
    public List<UUID> tutorsAvailable(int dayOfWeek, LocalTime from, LocalTime to, LocalDate fromDate, LocalDate toDate, Mode mode) {
        try {
            return client.get().uri(u -> u.path("/api/v1/bookings/internal/availability/tutors")
                            .queryParam("day", dayOfWeek).queryParam("from", from).queryParam("to", to)
                            .queryParam("fromDate", fromDate).queryParam("toDate", toDate).queryParamIfPresent("mode", Optional.ofNullable(mode)).build())
                    .retrieve().body(new ParameterizedTypeReference<List<UUID>>() {});
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    /** Which of these weekly 120-minute sessions each tutor can teach in each mode, every week of [fromDate, fromDate + weeks). */
    public List<FreeSlots> freeSlots(Collection<UUID> tutorIds, LocalDate fromDate, int weeks, List<WeeklySlot> slots) {
        try {
            return client.post().uri("/api/v1/bookings/internal/availability/match")
                    .body(Map.of("tutorIds", tutorIds, "fromDate", fromDate, "weeks", weeks, "slots", slots))
                    .retrieve().body(new ParameterizedTypeReference<List<FreeSlots>>() {});
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    /** The weekdays on which each tutor has room for a session every week of [fromDate, fromDate + weeks), at most 50 tutors. */
    public List<FreeDays> freeDays(Collection<UUID> tutorIds, LocalDate fromDate, int weeks) {
        try {
            List<FreeDays> days = quick.post().uri("/api/v1/bookings/internal/availability/days")
                    .body(Map.of("tutorIds", tutorIds, "fromDate", fromDate, "weeks", weeks))
                    .retrieve().body(new ParameterizedTypeReference<>() {});
            if (days == null) throw unavailable();
            return days;
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    public Optional<PlanEligibility> planEligibility(UUID planId) {
        try {
            return Optional.ofNullable(client.get().uri("/api/v1/bookings/internal/plans/{id}/review-eligibility", planId)
                    .retrieve().body(PlanEligibility.class));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "Dịch vụ lịch học tạm thời không phản hồi");
    }
}
