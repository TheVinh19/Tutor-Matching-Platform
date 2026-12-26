package vn.giasu.care;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;

/** Internal calls about the author of a support request. Never call these while holding a transaction: the other service may be slow. */
@Component
public class Clients {
    private static final Logger log = LoggerFactory.getLogger(Clients.class);
    private static final Duration READ = Duration.ofSeconds(3);
    private static final Duration CASE = Duration.ofSeconds(5);

    public record Links(UUID planId, UUID sessionId, UUID chargeId) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CaseRef(UUID caseId, String status) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CaseState(UUID id, String status) {}
    record LinkRequest(UUID accountId, UUID planId, UUID sessionId) {}
    record TicketCaseRequest(UUID ticketId, UUID authorId, UUID sessionId, String reason) {}
    record StatusRequest(List<UUID> caseIds) {}
    record PlansRequest(List<UUID> planIds) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Settled(UUID planId, OffsetDateTime settledAt) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record BookingLinks(UUID planId, UUID sessionId) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChargeRef(UUID id, UUID planId) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record AccountName(String fullName) {}

    private final RestClient booking;
    private final RestClient bookingCases;
    private final RestClient payment;
    private final RestClient identity;
    private final RestClient tutor;

    Clients(InternalClients clients, @Value("${BOOKING_SERVICE_URL:http://localhost:8083}") String bookingUrl,
            @Value("${PAYMENT_SERVICE_URL:http://localhost:8084}") String paymentUrl, @Value("${IDENTITY_SERVICE_URL:http://localhost:8081}") String identityUrl,
            @Value("${TUTOR_SERVICE_URL:http://localhost:8082}") String tutorUrl) {
        this.booking = clients.create(bookingUrl, READ);
        this.bookingCases = clients.create(bookingUrl, CASE);
        this.payment = clients.create(paymentUrl, READ);
        this.identity = clients.create(identityUrl, READ);
        this.tutor = clients.create(tutorUrl, READ);
    }

    /** Null when none was given or the service does not answer. A tutor's name is in their profile, not in their account. */
    public String accountName(UUID accountId, String role) {
        boolean tutors = "TUTOR".equals(role);
        try {
            AccountName account = (tutors ? tutor : identity).get()
                    .uri(tutors ? "/api/v1/tutors/internal/profiles/{id}" : "/api/v1/identity/internal/accounts/{id}/support-view", accountId).retrieve().body(AccountName.class);
            return account == null ? null : account.fullName();
        } catch (RestClientException e) {
            log.warn("Name of the author not read: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** The period, lesson and invoice a request is about. All must be the account's own and belong together, else 404 without saying which. */
    public Links links(UUID accountId, UUID planId, UUID sessionId, UUID chargeId) {
        UUID plan = planId;
        try {
            if (planId != null || sessionId != null) {
                BookingLinks found = booking.post().uri("/api/v1/bookings/internal/support/links/check").body(new LinkRequest(accountId, planId, sessionId))
                        .retrieve().body(BookingLinks.class);
                plan = found == null ? null : found.planId();
            }
            if (chargeId != null) {
                ChargeRef charge = payment.get().uri("/api/v1/payments/internal/support/charges/{id}?accountId={account}", chargeId, accountId)
                        .retrieve().body(ChargeRef.class);
                UUID charged = charge == null ? null : charge.planId();
                if (plan != null && !plan.equals(charged)) throw linkNotFound();
                plan = charged;
            }
            return new Links(plan, sessionId, chargeId);
        } catch (HttpClientErrorException.NotFound e) {
            throw linkNotFound();
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "LINKS_UNAVAILABLE", "Chưa kiểm tra được kỳ học hoặc hóa đơn gắn kèm. Bạn thử lại sau, hoặc gửi yêu cầu không gắn kèm.");
        }
    }

    /**
     * Opens or joins the case of the lesson; repeating it for the same request gives the same case. A refusal is an ApiException with a 4xx
     * status. RestClientException means nobody knows whether the case was opened: ask again.
     */
    public CaseRef caseFromTicket(UUID ticketId, UUID authorId, UUID sessionId, String reason) {
        try {
            return bookingCases.post().uri("/api/v1/bookings/internal/cases/from-ticket").body(new TicketCaseRequest(ticketId, authorId, sessionId, reason))
                    .retrieve().body(CaseRef.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Không tìm thấy buổi học của yêu cầu.");
        } catch (HttpClientErrorException.Forbidden e) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_SESSION_PARTY", "Người gửi yêu cầu không thuộc buổi học này.");
        } catch (HttpClientErrorException.Conflict e) {
            if (e.getResponseBodyAsString().contains("CASE_DECIDED")) {
                throw new ApiException(HttpStatus.CONFLICT, "CASE_DECIDED", "Buổi học đã có vụ việc được kết luận. Nếu không đồng ý, bạn có thể kháng nghị ngay trong vụ việc đó.");
            }
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_NOT_PAID", "Buổi học chưa được thanh toán nên không mở được vụ việc.");
        }
    }

    /** At most 100 cases. Throws RestClientException when booking does not answer. */
    public List<CaseState> caseStatuses(List<UUID> caseIds) {
        List<CaseState> found = booking.post().uri("/api/v1/bookings/internal/cases/statuses").body(new StatusRequest(caseIds))
                .retrieve().body(new ParameterizedTypeReference<List<CaseState>>() {});
        return found == null ? List.of() : found;
    }

    /** Since when each period and all its cases are over; one that is not is left out. At most 100. Throws RestClientException when booking does not answer. */
    public Map<UUID, OffsetDateTime> settledPlans(List<UUID> planIds) {
        List<Settled> found = booking.post().uri("/api/v1/bookings/internal/support/plans/settled").body(new PlansRequest(planIds))
                .retrieve().body(new ParameterizedTypeReference<List<Settled>>() {});
        return found == null ? Map.of() : found.stream().collect(Collectors.toMap(Settled::planId, Settled::settledAt));
    }

    public JsonNode account(UUID accountId) { return look(identity, "/api/v1/identity/internal/accounts/{id}/support-view", accountId); }

    public JsonNode tutor(UUID accountId) { return look(tutor, "/api/v1/tutors/internal/profiles/{id}", accountId); }

    public JsonNode plans(UUID accountId, UUID planId) {
        return planId == null ? look(booking, "/api/v1/bookings/internal/support/plans?accountId={id}", accountId)
                : look(booking, "/api/v1/bookings/internal/support/plans?accountId={id}&planId={plan}", accountId, planId);
    }

    public JsonNode charges(UUID accountId, UUID planId, String code) {
        String uri = "/api/v1/payments/internal/support/charges?accountId={id}&code={code}";
        return planId == null ? look(payment, uri, accountId, code) : look(payment, uri + "&planId={plan}", accountId, code, planId);
    }

    public JsonNode payouts(UUID tutorId) { return look(payment, "/api/v1/payments/internal/support/payouts?tutorId={id}", tutorId); }

    private static JsonNode look(RestClient service, String uri, Object... values) {
        try {
            return service.get().uri(uri, values).retrieve().body(JsonNode.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOTHING_FOUND", "Không có dữ liệu phù hợp");
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "LOOKUP_UNAVAILABLE", "Chưa tải được, vui lòng thử lại");
        }
    }

    private static ApiException linkNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "LINK_NOT_FOUND", "Không tìm thấy kỳ học, buổi học hoặc hóa đơn gắn kèm");
    }
}
