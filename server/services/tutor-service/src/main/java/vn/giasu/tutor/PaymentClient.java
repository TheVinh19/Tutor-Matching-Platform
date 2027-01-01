package vn.giasu.tutor;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.profiles.ProfileStore.Mode;

/** Calls payment-service, the owner of the tuition table (P15). */
@Component
public class PaymentClient {
    /** perSession: VND for 120 minutes. */
    public record RankPrice(int rank, Mode mode, long perSession) {}

    private final RestClient client;
    private final RestClient quick;

    PaymentClient(InternalClients clients, @Value("${PAYMENT_SERVICE_URL:http://localhost:8084}") String baseUrl) {
        this.client = clients.create(baseUrl);
        this.quick = clients.create(baseUrl, Duration.ofSeconds(2));
    }

    public List<RankPrice> rankPrices() { return rankPrices(client); }

    /** The same for a page that does without them rather than wait. */
    public List<RankPrice> rankPricesSoon() { return rankPrices(quick); }

    private static List<RankPrice> rankPrices(RestClient client) {
        try {
            List<RankPrice> prices = client.get().uri("/api/v1/payments/internal/rank-prices").retrieve().body(new ParameterizedTypeReference<>() {});
            if (prices == null) throw unavailable();
            return prices;
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    /** Groups of these people whose money goes to the same account; never the account itself. */
    public List<List<UUID>> sharedAccounts(Collection<UUID> ids) {
        try {
            return client.post().uri("/api/v1/payments/internal/shared-accounts").body(Map.of("ids", ids)).retrieve().body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    public static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_SERVICE_UNAVAILABLE", "Dịch vụ thanh toán tạm thời không phản hồi");
    }
}
