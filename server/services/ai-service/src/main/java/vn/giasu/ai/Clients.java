package vn.giasu.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;

/** Internal calls to care-service: FAQ, gaps and tickets. assessment-service calls this service and is never called back. */
@Component
public class Clients {
    private static final Logger log = LoggerFactory.getLogger(Clients.class);

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Faq(UUID id, String question, String answer, String tags) {}
    record Gap(String question, String reason, UUID accountId) {}
    public record SentTurn(String question, String answer) {}
    record TicketRequest(UUID authorId, String authorRole, String body, UUID sourceRef, List<SentTurn> turns) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TicketRef(UUID id) {}

    private final RestClient care;

    Clients(InternalClients clients, @Value("${CARE_SERVICE_URL:http://localhost:8087}") String careUrl) { this.care = clients.create(careUrl); }

    /** Null when care is unreachable, so the caller can keep its last copy. */
    public List<Faq> faqs() {
        try {
            return care.get().uri("/api/v1/care/internal/faqs").retrieve().body(new ParameterizedTypeReference<List<Faq>>() {});
        } catch (RestClientException e) {
            log.warn("FAQ not refreshed: {}", e.getMessage());
            return null;
        }
    }

    /** Best effort: a lost gap report only means staff see one unanswered question fewer. */
    public void reportGap(String question, String reason, UUID accountId) {
        try {
            care.post().uri("/api/v1/care/internal/faq-gaps").body(new Gap(question, reason, accountId)).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("FAQ gap not reported: {}", e.getMessage());
        }
    }

    /** sourceRef: what the ticket comes from; asked again with the same one, care gives back the ticket it already has. */
    public UUID openTicket(UUID authorId, String authorRole, String body, UUID sourceRef, List<SentTurn> turns) {
        try {
            TicketRef ref = care.post().uri("/api/v1/care/internal/tickets").body(new TicketRequest(authorId, authorRole, body, sourceRef, turns))
                    .retrieve().body(TicketRef.class);
            return ref == null ? null : ref.id();
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", "Bạn đang có nhiều yêu cầu hỗ trợ, vui lòng nhắn tiếp trong các yêu cầu đó hoặc thử lại sau");
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CARE_UNAVAILABLE", "Bộ phận hỗ trợ tạm thời không nhận yêu cầu, vui lòng thử lại");
        }
    }
}
