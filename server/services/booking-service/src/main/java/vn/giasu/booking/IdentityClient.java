package vn.giasu.booking;

import java.time.Duration;
import java.util.Collection;
import java.util.Map;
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

/** What identity-service knows about an account. The callers decide who may see it (KN01: phone and picture only for confirmed plans). */
@Component
public class IdentityClient {
    record Contact(UUID accountId, String phone) {}

    /** What the tutor will see of a learner, as the profile says it now; every field may be null. */
    public record LearnerSnapshot(String fullName, String learnerKind, String studentName, Integer grade, String goal, String area, UUID avatarId) {
        static final LearnerSnapshot NONE = new LearnerSnapshot(null, null, null, null, null, null, null);
    }

    private static final Logger log = LoggerFactory.getLogger(IdentityClient.class);

    private final RestClient client;
    /** For what a request or a page can do without. */
    private final RestClient quick;

    IdentityClient(InternalClients clients, @Value("${IDENTITY_SERVICE_URL:http://localhost:8081}") String baseUrl) {
        this.client = clients.create(baseUrl);
        this.quick = clients.create(baseUrl, Duration.ofSeconds(3));
    }

    /** Phone of the account, or null if none is set or the account is gone. */
    public String phone(UUID accountId) {
        try {
            Contact contact = client.get().uri("/api/v1/identity/internal/accounts/{id}/contact", accountId).retrieve().body(Contact.class);
            return contact == null ? null : contact.phone();
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IDENTITY_SERVICE_UNAVAILABLE", "Dịch vụ tài khoản tạm thời không phản hồi");
        }
    }

    /** Never fails: a request is worth more than the few lines about the learner that go with it. */
    public LearnerSnapshot learnerSnapshot(UUID accountId) {
        try {
            LearnerSnapshot s = quick.get().uri("/api/v1/identity/internal/accounts/{id}/learner-snapshot", accountId).retrieve().body(LearnerSnapshot.class);
            return s == null ? LearnerSnapshot.NONE : s;
        } catch (RestClientException e) {
            log.warn("Request saved without the learner's profile: {}", e.getMessage());
            return LearnerSnapshot.NONE;
        }
    }

    /** Account to id of its picture; accounts without one, or all when identity-service does not answer, are left out. */
    public Map<UUID, UUID> avatarIds(Collection<UUID> accountIds) {
        return Lookups.all(accountIds, ids -> quick.get().uri("/api/v1/identity/internal/accounts/avatars?ids={ids}", ids).retrieve()
                .body(new ParameterizedTypeReference<>() {}));
    }

    /** This picture as JPEG, or null when the account has another one or none now. */
    public byte[] avatar(UUID accountId, UUID avatarId) {
        try {
            return client.get().uri("/api/v1/identity/internal/accounts/{id}/avatar?photo={photo}", accountId, avatarId).retrieve().body(byte[].class);
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IDENTITY_SERVICE_UNAVAILABLE", "Dịch vụ tài khoản tạm thời không phản hồi");
        }
    }
}
