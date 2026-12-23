package vn.giasu.booking;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;

/** Asks payment-service, the owner of prices and of what was paid, what a session would cost in the other study mode. */
@Component
public class PaymentClient {
    /** paid: what the learner has paid for the session so far. price: what it costs in the mode asked for, at the rank of its period (G06). */
    public record ModePrice(UUID sessionId, long paid, long price) {}

    private final RestClient client;

    PaymentClient(InternalClients clients, @Value("${PAYMENT_SERVICE_URL:http://localhost:8084}") String baseUrl) {
        this.client = clients.create(baseUrl);
    }

    /** One line per session of the period that is paid and not settled. */
    public List<ModePrice> modePrices(UUID planId, String mode) {
        try {
            return client.get().uri("/api/v1/payments/internal/plans/{id}/mode-prices?mode={mode}", planId, mode).retrieve()
                    .body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_SERVICE_UNAVAILABLE", "Dịch vụ thanh toán tạm thời không phản hồi");
        }
    }
}
