package vn.giasu.tutor;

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

/** Calls identity-service, the owner of accounts. */
@Component
public class IdentityClient {
    private final RestClient client;

    IdentityClient(InternalClients clients, @Value("${IDENTITY_SERVICE_URL:http://localhost:8081}") String baseUrl) {
        this.client = clients.create(baseUrl);
    }

    /** Groups of these accounts with the same phone number; never the number itself. */
    public List<List<UUID>> sharedPhones(Collection<UUID> ids) {
        try {
            return client.post().uri("/api/v1/identity/internal/accounts/shared-phones").body(Map.of("ids", ids)).retrieve().body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IDENTITY_UNAVAILABLE", "Dịch vụ tài khoản tạm thời không phản hồi");
        }
    }
}
