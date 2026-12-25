package vn.giasu.care;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;

/** Internal calls to booking: a case from a support ticket. */
@Component
public class Clients {
    record TicketCaseRequest(UUID ticketId, UUID authorId, UUID sessionId, String reason) {}
    record CaseRef(UUID caseId) {}

    private final RestClient booking;

    Clients(InternalClients clients, @Value("${BOOKING_SERVICE_URL:http://localhost:8083}") String bookingUrl) {
        this.booking = clients.create(bookingUrl);
    }

    public UUID caseFromTicket(UUID ticketId, UUID authorId, UUID sessionId, String reason) {
        try {
            CaseRef ref = booking.post().uri("/api/v1/bookings/internal/cases/from-ticket").body(new TicketCaseRequest(ticketId, authorId, sessionId, reason))
                    .retrieve().body(CaseRef.class);
            return ref == null ? null : ref.caseId();
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Không tìm thấy buổi học của phiếu");
        } catch (HttpClientErrorException.Forbidden e) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_SESSION_PARTY", "Người gửi phiếu không thuộc buổi học này");
        } catch (HttpClientErrorException.Conflict e) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_NOT_PAID", "Buổi chưa được thanh toán nên không mở được vụ việc");
        } catch (RestClientException e) {
            throw unavailable("BOOKING_UNAVAILABLE", "Dịch vụ lịch học tạm thời không phản hồi");
        }
    }

    private static ApiException unavailable(String code, String message) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }
}
