package vn.giasu.ai.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.giasu.ai.control.AiClient.Options;
import vn.giasu.ai.control.AiClient.Reply;

class RoutingAiClientTest {
    final AiSettings settings = mock(AiSettings.class);
    final RestClient.Builder http = RestClient.builder();
    final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    final RoutingAiClient client = new RoutingAiClient(settings, http);

    static Options options(AiProvider p) { return new Options(p, "m", new BigDecimal("1.50"), 200); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            OPENAI | https://api.openai.com/v1/chat/completions | Authorization | Bearer k | $.temperature | 1.5 | {"choices":[{"message":{"content":"chào"}}],"usage":{"prompt_tokens":3,"completion_tokens":4}}
            GEMINI | https://generativelanguage.googleapis.com/v1beta/models/m:generateContent | x-goog-api-key | k | $.generationConfig.temperature | 1.5 | {"candidates":[{"content":{"parts":[{"text":"chào"}]}}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":4}}
            CLAUDE | https://api.anthropic.com/v1/messages | x-api-key | k | $.temperature | 1.0 | {"content":[{"text":"chào"}],"usage":{"input_tokens":3,"output_tokens":4}}
            """)
    void readsEachProvidersReply(AiProvider p, String url, String name, String value, String path, double temperature, String json) {
        when(settings.apiKey(p)).thenReturn("k");
        server.expect(requestTo(url)).andExpect(header(name, value)).andExpect(jsonPath(path).value(temperature))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        assertEquals(new Reply("chào", 3, 4), client.complete("hi", options(p)));
    }

    @Test
    void missingKeyFailsWithoutCallingOut() {
        assertThrows(IllegalStateException.class, () -> client.complete("hi", options(AiProvider.GEMINI)));
    }

    @Test
    void mockAnswersChatFromItsSource() {
        assertEquals("Dòng 1\nDòng 2", client.complete("Bạn là...\n\nNguồn: Tiêu đề\nDòng 1\nDòng 2\n\nCâu hỏi: gì?", options(AiProvider.MOCK)).text());
        assertEquals(RoutingAiClient.MOCK_REPLY, client.complete("hi", options(AiProvider.MOCK)).text());
    }
}
