package vn.giasu.assessment;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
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

/** Booking owns plans; assessment only reads who teaches whom, which subject/level and the renewal link. */
@Component
public class BookingClient {
    public record PlanSummary(UUID id, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, UUID renewedFrom) {}
    /** taught: the tutor reported this lesson at its present time. */
    public record ClassSession(UUID id, OffsetDateTime startAt, OffsetDateTime endAt, String status, boolean taught) {}
    /** courseId: the first period of its renewals. caseOpen: an admin still has to judge a lesson of it. */
    public record ClassView(UUID planId, UUID courseId, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, LocalDate startDate,
                            LocalDate endDate, OffsetDateTime closedAt, boolean caseOpen, List<ClassSession> sessions) {}

    private final RestClient client;
    /** Asked while a database connection is held, so it must not wait long. */
    private final RestClient quick;

    BookingClient(InternalClients clients, @Value("${BOOKING_SERVICE_URL:http://localhost:8083}") String baseUrl) {
        this.client = clients.create(baseUrl);
        this.quick = clients.create(baseUrl, Duration.ofSeconds(5));
    }

    public PlanSummary plan(UUID planId) {
        return read("/api/v1/bookings/internal/plans/{id}/summary", planId, new ParameterizedTypeReference<>() {});
    }

    /** The period and every period before and after it by renewal, oldest first. All have the same learner, tutor, subject and level. */
    public List<PlanSummary> chain(UUID planId) {
        return read("/api/v1/bookings/internal/plans/{id}/chain", planId, new ParameterizedTypeReference<>() {});
    }

    /** Empty when booking does not know the period. */
    public Optional<ClassView> classView(UUID planId) {
        try {
            return Optional.ofNullable(quick.get().uri("/api/v1/bookings/internal/plans/{id}/class", planId).retrieve().body(ClassView.class));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private <T> T read(String uri, UUID planId, ParameterizedTypeReference<T> type) {
        try {
            T body = client.get().uri(uri, planId).retrieve().body(type);
            if (body == null) throw notFound();
            return body;
        } catch (HttpClientErrorException.NotFound e) {
            throw notFound();
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "Dịch vụ lịch học tạm thời không phản hồi");
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "Không tìm thấy kỳ học");
    }
}
