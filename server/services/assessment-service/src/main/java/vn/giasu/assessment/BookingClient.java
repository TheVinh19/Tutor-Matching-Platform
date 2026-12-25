package vn.giasu.assessment;

import java.util.List;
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

/** Booking owns plans; assessment only reads who teaches whom, which subject/level and the renewal link. */
@Component
public class BookingClient {
    public record PlanSummary(UUID id, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, UUID renewedFrom) {}

    private final RestClient client;

    BookingClient(InternalClients clients, @Value("${BOOKING_SERVICE_URL:http://localhost:8083}") String baseUrl) {
        this.client = clients.create(baseUrl);
    }

    public PlanSummary plan(UUID planId) {
        return read("/api/v1/bookings/internal/plans/{id}/summary", planId, new ParameterizedTypeReference<>() {});
    }

    /** The period and every period before and after it by renewal, oldest first. All have the same learner, tutor, subject and level. */
    public List<PlanSummary> chain(UUID planId) {
        return read("/api/v1/bookings/internal/plans/{id}/chain", planId, new ParameterizedTypeReference<>() {});
    }

    private <T> T read(String uri, UUID planId, ParameterizedTypeReference<T> type) {
        try {
            T body = client.get().uri(uri, planId).retrieve().body(type);
            if (body == null) throw notFound();
            return body;
        } catch (HttpClientErrorException.NotFound e) {
            throw notFound();
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "Dịch vụ lịch học tạm thời không phản hồi");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy kỳ học");
    }
}
