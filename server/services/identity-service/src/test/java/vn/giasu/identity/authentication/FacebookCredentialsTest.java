package vn.giasu.identity.authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.giasu.common.web.ApiException;

class FacebookCredentialsTest {
    private final FacebookCredentials credentials = new FacebookCredentials("10", "test");

    private MockRestServiceServer graph(String appId) {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(credentials, "graph", builder.build());
        server.expect(requestTo("/debug_token?input_token=sample")).andRespond(withSuccess("""
            {"data":{"is_valid":true,"app_id":"%s","user_id":"42","type":"USER"}}
            """.formatted(appId), MediaType.APPLICATION_JSON));
        return server;
    }

    @Test
    void checksApplicationBeforeFetchingProfile() {
        var server = graph("11");
        assertThatThrownBy(() -> credentials.verify("sample"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status().value()).isEqualTo(401));
        server.verify();
    }

    @Test
    void usesAppScopedSubject() {
        var server = graph("10");
        server.expect(requestTo("/me?fields=id,email,picture.width(512).height(512)")).andRespond(withSuccess("""
            {"id":"42","email":"test@example.org","picture":{"data":{"url":"https://a.fbcdn.net/x.jpg","is_silhouette":false,"width":512}}}
            """, MediaType.APPLICATION_JSON));
        assertThat(credentials.verify("sample")).isEqualTo(new FacebookCredentials.Profile("10:42", "test@example.org", "https://a.fbcdn.net/x.jpg"));
        server.verify();
    }

    @Test
    void theGreySilhouetteIsNoPicture() {
        graph("10").expect(requestTo("/me?fields=id,email,picture.width(512).height(512)")).andRespond(withSuccess("""
            {"id":"42","email":"test@example.org","picture":{"data":{"url":"https://a.fbcdn.net/x.jpg","is_silhouette":true}}}
            """, MediaType.APPLICATION_JSON));
        assertThat(credentials.verify("sample").picture()).isNull();
    }
}
