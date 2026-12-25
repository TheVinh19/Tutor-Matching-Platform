package vn.giasu.common.security;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * RestClient for service-to-service calls to /api/v1/{svc}/internal/** (blocked at the gateway).
 * Each request carries a fresh 5-minute JWT with role SERVICE, signed with the shared JWT_SECRET.
 */
public class InternalClients {
    public static final String SERVICE_ROLE = "SERVICE";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);
    private final JwtIssuer issuer;
    private final String serviceName;

    public InternalClients(JwtIssuer issuer, String serviceName) {
        this.issuer = issuer;
        this.serviceName = serviceName;
    }

    /** Waits at most 30 seconds for an answer: with no limit one stuck service would hold the threads of all that call it. */
    public RestClient create(String baseUrl) {
        return create(baseUrl, READ_TIMEOUT);
    }

    /** For work known to take longer, or a caller that cannot wait that long. */
    public RestClient create(String baseUrl, Duration readTimeout) {
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requests.setReadTimeout(readTimeout);
        UUID serviceId = UUID.nameUUIDFromBytes(serviceName.getBytes(StandardCharsets.UTF_8));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requests)
                .requestInterceptor((request, body, execution) -> {
                    String token = issuer.issue(serviceId, SERVICE_ROLE, serviceName, Duration.ofMinutes(5)).getTokenValue();
                    request.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                    return execution.execute(request, body);
                })
                .build();
    }
}
