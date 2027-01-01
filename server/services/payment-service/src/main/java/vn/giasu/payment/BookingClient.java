package vn.giasu.payment;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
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

/** Reads what is being paid for and what became of it. Booking stays the owner of plans, sessions and penalties. */
@Component
public class BookingClient {
    public record QuoteSession(UUID id, OffsetDateTime startAt) {}
    /** version: the proposal being paid for; rank: the tutor's rank when the plan was proposed (P15). sessions: still held. */
    public record Quote(UUID planId, UUID learnerId, UUID tutorId, String status, String version, OffsetDateTime holdExpiresAt,
                        String mode, Integer rank, UUID renewedFrom, List<QuoteSession> sessions) {}

    public record TopUpSession(UUID id, OffsetDateTime startAt, long amount) {}
    /** An agreed slot change that costs more: status AWAITING_PAYMENT until expiresAt, the new times are held. amount: the sum of the sessions. */
    public record TopUp(UUID id, UUID planId, UUID learnerId, UUID tutorId, String status, OffsetDateTime expiresAt, String mode, long amount,
                        List<TopUpSession> sessions) {}

    /** What became of a session, or of the penalty (subjectId: the incident) of a session. version: counts up per subject. minutes: with PARTIAL, how many of 120 were missing. */
    public record Outcome(UUID subjectId, int version, String subject, UUID sessionId, UUID planId, UUID learnerId, UUID tutorId, String outcome,
                          OffsetDateTime at, LocalDate serviceDate, OffsetDateTime deadline, UUID caseId, Integer minutes, Long price) {}
    public record Known(UUID id, int version) {}

    private final RestClient client;

    BookingClient(InternalClients clients, @Value("${payment.booking-url}") String baseUrl) {
        this.client = clients.create(baseUrl);
    }

    public Quote quote(UUID planId) {
        try {
            return client.get().uri("/api/v1/bookings/internal/plans/{id}/payment-quote", planId).retrieve().body(Quote.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy kế hoạch");
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    public TopUp topUp(UUID changeId) {
        try {
            return client.get().uri("/api/v1/bookings/internal/slot-changes/{id}/payment-quote", changeId).retrieve().body(TopUp.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SLOT_CHANGE_NOT_FOUND", "Không tìm thấy đề nghị đổi giờ");
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    /** Every outcome newer than the versions given, oldest first per subject. */
    public List<Outcome> outcomes(List<Known> subjects) {
        try {
            return client.post().uri("/api/v1/bookings/internal/money-outcomes").body(Map.of("subjects", subjects)).retrieve()
                    .body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_SERVICE_UNAVAILABLE", "Dịch vụ lịch học tạm thời không phản hồi");
    }
}
