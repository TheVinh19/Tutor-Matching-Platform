package vn.giasu.identity.authentication;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.web.ApiException;

@Component
public class FacebookCredentials {
    /** picture: address of the one they chose at Facebook, null while they have the grey silhouette. */
    public record Profile(String subject, String email, String picture) {}
    record DebugResponse(Token data) {}
    record Token(String app_id, String user_id, boolean is_valid, String type) {}
    record User(String id, String email, Picture picture) {}
    record Picture(PictureData data) {}
    record PictureData(String url, boolean is_silhouette) {}

    private final RestClient graph;
    private final String appId;
    private final String secret;

    FacebookCredentials(@Value("${FACEBOOK_APP_ID:}") String appId,
                        @Value("${FACEBOOK_APP_SECRET:}") String secret) {
        this.appId = appId.strip();
        this.secret = secret.strip();
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(4));
        factory.setReadTimeout(Duration.ofSeconds(6));
        graph = RestClient.builder().baseUrl("https://graph.facebook.com/v24.0").requestFactory(factory).build();
    }

    public Profile verify(String credential) {
        if (appId.isEmpty() || secret.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "FACEBOOK_DISABLED", "Đăng nhập Facebook chưa được cấu hình");
        }
        try {
            var result = graph.get().uri("/debug_token?input_token={token}", credential)
                    .headers(h -> h.setBearerAuth(appId + "|" + secret)).retrieve().body(DebugResponse.class);
            Token token = result == null ? null : result.data();
            if (token == null || !token.is_valid() || !appId.equals(token.app_id()) || !"USER".equals(token.type())
                    || token.user_id() == null || !token.user_id().matches("[0-9]{1,50}")) throw invalid();
            User user = graph.get().uri("/me?fields=id,email,picture.width(512).height(512)").headers(h -> h.setBearerAuth(credential))
                    .retrieve().body(User.class);
            if (user == null || !token.user_id().equals(user.id())) throw invalid();
            PictureData picture = user.picture() == null ? null : user.picture().data();
            return new Profile(appId + ":" + user.id(), user.email(), picture == null || picture.is_silhouette() ? null : picture.url());
        } catch (HttpClientErrorException ex) {
            throw invalid();
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "FACEBOOK_UNAVAILABLE", "Không kết nối được Facebook. Vui lòng thử lại.");
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_FACEBOOK_CREDENTIAL", "Phiên Facebook không hợp lệ. Vui lòng đăng nhập lại.");
    }
}
