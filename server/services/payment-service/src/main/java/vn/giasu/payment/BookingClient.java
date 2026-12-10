package vn.giasu.payment;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;

/** Reads the proposal a learner is about to pay for. Booking stays the owner of plans and sessions. */
@Component
public class BookingClient {
    public record QuoteSession(UUID id, OffsetDateTime startAt) {}
    /** version: the proposal being paid for; rank: the tutor's rank when the plan was proposed (P15). sessions: still held. */
    public record Quote(UUID planId, UUID learnerId, UUID tutorId, String status, String version, OffsetDateTime holdExpiresAt,
                        String mode, Integer rank, UUID renewedFrom, List<QuoteSession> sessions) {}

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
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_SERVICE_UNAVAILABLE", "Dịch vụ lịch học tạm thời không phản hồi");
        }
    }
}
