package vn.giasu.ai.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import vn.giasu.ai.control.AiClient.Options;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;

/** Field names as looked up on 2026-12-25 (docs/superpowers/specs/2026-12-25-ai-provider-check.md); no provider was called for real. */
class RoutingAiClientTest {
    static final String OPENAI = "https://api.openai.com/v1/chat/completions";
    static final String GEMINI = "https://generativelanguage.googleapis.com/v1beta/models/m:generateContent";
    static final String CLAUDE = "https://api.anthropic.com/v1/messages";

    final AiSettings settings = mock(AiSettings.class);
    final RestClient.Builder http = RestClient.builder();
    final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    final RoutingAiClient client = new RoutingAiClient(settings, new MockAi(), timeout -> http.build());

    static Options options(AiProvider p, String model, String temperature) {
        return new Options(p, model, temperature == null ? null : new BigDecimal(temperature), 200, Duration.ofSeconds(5));
    }

    static Prompt plain(String text) { return new Prompt(AiStep.CHAT, null, text, null, null); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            OPENAI | https://api.openai.com/v1/chat/completions | Authorization | Bearer k | {"model":"m","max_completion_tokens":200,"reasoning_effort":"low","messages":[{"role":"system","content":"luật"},{"role":"user","content":"hi"}],"response_format":{"type":"json_schema","json_schema":{"name":"answer","strict":true,"schema":{"type":"object"}}}}
            GEMINI | https://generativelanguage.googleapis.com/v1beta/models/m:generateContent | x-goog-api-key | k | {"system_instruction":{"parts":[{"text":"luật"}]},"contents":[{"role":"user","parts":[{"text":"hi"}]}],"generationConfig":{"maxOutputTokens":200,"thinkingConfig":{"thinkingLevel":"low"},"responseFormat":{"text":{"mimeType":"APPLICATION_JSON","schema":{"type":"object"}}}}}
            CLAUDE | https://api.anthropic.com/v1/messages | x-api-key | k | {"model":"m","max_tokens":200,"system":"luật","messages":[{"role":"user","content":"hi"}],"output_config":{"effort":"low","format":{"type":"json_schema","schema":{"type":"object"}}}}
            """)
    void sendsInstructionsSchemaAndLimitsTheWayEachProviderWantsThem(AiProvider p, String url, String name, String value, String body) {
        when(settings.apiKey(p)).thenReturn("k");
        server.expect(requestTo(url)).andExpect(header(name, value)).andExpect(content().json(body, JsonCompareMode.STRICT))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        client.complete(new Prompt(AiStep.QUESTION_GENERATE, "luật", "hi", Map.of("type", "object"), null), options(p, "m", null));
        server.verify();
    }

    /** A set temperature is passed on, except to Claude, whose models refuse it; the older models refuse the limit on thinking. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            OPENAI | m                     | {"model":"m","max_completion_tokens":200,"reasoning_effort":"low","temperature":1.5,"messages":[{"role":"user","content":"hi"}]}
            OPENAI | gpt-4o-mini           | {"model":"gpt-4o-mini","max_completion_tokens":200,"temperature":1.5,"messages":[{"role":"user","content":"hi"}]}
            GEMINI | m                     | {"contents":[{"role":"user","parts":[{"text":"hi"}]}],"generationConfig":{"maxOutputTokens":200,"temperature":1.5,"thinkingConfig":{"thinkingLevel":"low"}}}
            GEMINI | gemini-2.5-flash-lite | {"contents":[{"role":"user","parts":[{"text":"hi"}]}],"generationConfig":{"maxOutputTokens":200,"temperature":1.5}}
            CLAUDE | m                     | {"model":"m","max_tokens":200,"messages":[{"role":"user","content":"hi"}],"output_config":{"effort":"low"}}
            CLAUDE | claude-haiku-4-5      | {"model":"claude-haiku-4-5","max_tokens":200,"messages":[{"role":"user","content":"hi"}]}
            CLAUDE | claude-sonnet-4-5     | {"model":"claude-sonnet-4-5","max_tokens":200,"messages":[{"role":"user","content":"hi"}]}
            """)
    void leavesOutWhatIsNotSetOrNotTaken(AiProvider p, String model, String body) {
        when(settings.apiKey(p)).thenReturn("k");
        server.expect(content().json(body, JsonCompareMode.STRICT)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        client.complete(plain("hi"), options(p, model, "1.50"));
        server.verify();
    }

    /** tokensOut always holds the thinking tokens too, because they are billed as output. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', nullValues = "-", textBlock = """
            OPENAI | {"choices":[{"finish_reason":"stop","message":{"content":"chào"}}],"usage":{"prompt_tokens":3,"completion_tokens":9,"completion_tokens_details":{"reasoning_tokens":5}}} | chào | DONE | 9 | 5
            OPENAI | {"choices":[{"finish_reason":"length","message":{"content":"chà"}}],"usage":{"prompt_tokens":3,"completion_tokens":9}} | chà | TRUNCATED | 9 | -
            OPENAI | {"choices":[{"finish_reason":"stop","message":{"content":null,"refusal":"no"}}],"usage":{"prompt_tokens":3,"completion_tokens":9}} | - | BLOCKED | 9 | -
            OPENAI | {"choices":[{"finish_reason":"content_filter","message":{"content":"ch"}}],"usage":{"prompt_tokens":3,"completion_tokens":9}} | ch | BLOCKED | 9 | -
            GEMINI | {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"nghĩ","thought":true},{"text":"chà"},{"text":"o"}]}}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":4,"thoughtsTokenCount":5}} | chào | DONE | 9 | 5
            GEMINI | {"candidates":[{"finishReason":"MAX_TOKENS"}],"usageMetadata":{"promptTokenCount":3,"thoughtsTokenCount":9}} | - | TRUNCATED | 9 | 9
            GEMINI | {"candidates":[{"finishReason":"SAFETY"}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":9}} | - | BLOCKED | 9 | -
            GEMINI | {"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"},"usageMetadata":{"promptTokenCount":3}} | - | BLOCKED | - | -
            CLAUDE | {"stop_reason":"end_turn","content":[{"type":"thinking","thinking":""},{"type":"text","text":"chào"}],"usage":{"input_tokens":3,"output_tokens":9}} | chào | DONE | 9 | -
            CLAUDE | {"stop_reason":"end_turn","content":[{"type":"text","text":"để xem"},{"type":"thinking","thinking":""},{"type":"text","text":"chào"}],"usage":{"input_tokens":3,"output_tokens":9}} | chào | DONE | 9 | -
            CLAUDE | {"stop_reason":"max_tokens","content":[{"type":"thinking","thinking":""}],"usage":{"input_tokens":3,"output_tokens":9}} | - | TRUNCATED | 9 | -
            CLAUDE | {"stop_reason":"refusal","content":[],"usage":{"input_tokens":3,"output_tokens":9}} | - | BLOCKED | 9 | -
            CLAUDE | {"stop_reason":"schema_enforcement_failed","content":[{"type":"text","text":"{"}],"usage":{"input_tokens":3,"output_tokens":9}} | { | BLOCKED | 9 | -
            """)
    void readsTextStopReasonAndTokens(AiProvider p, String json, String text, Stop stop, Integer out, Integer thinking) {
        when(settings.apiKey(p)).thenReturn("k");
        server.expect(requestTo(switch (p) { case OPENAI -> OPENAI; case GEMINI -> GEMINI; default -> CLAUDE; }))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        Reply r = client.complete(plain("hi"), options(p, "m", null));
        assertEquals(new Reply(text, stop, r.reason(), 3, out, thinking), r);
    }

    @Test
    void theProvidersOwnWordForStoppingIsKeptForTheLog() {
        when(settings.apiKey(AiProvider.GEMINI)).thenReturn("k");
        server.expect(requestTo(GEMINI)).andRespond(withSuccess("{\"promptFeedback\":{\"blockReason\":\"PROHIBITED_CONTENT\"}}", MediaType.APPLICATION_JSON));
        assertEquals("PROHIBITED_CONTENT", client.complete(plain("hi"), options(AiProvider.GEMINI, "m", null)).reason());
    }

    @Test
    void missingKeyFailsWithoutCallingOut() {
        assertThrows(IllegalStateException.class, () -> client.complete(plain("hi"), options(AiProvider.GEMINI, "m", null)));
    }

    @Test
    void aSlowProviderIsNotWaitedForLongerThanTheCallAllows() throws Exception {
        HttpServer slow = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        slow.createContext("/", e -> { try { Thread.sleep(3000); } catch (InterruptedException x) { Thread.currentThread().interrupt(); } e.close(); });
        slow.start();
        try {
            RestClient c = RoutingAiClient.network().apply(Duration.ofMillis(200));
            assertTimeout(Duration.ofSeconds(2), () -> assertThrows(ResourceAccessException.class,
                    () -> c.get().uri("http://localhost:" + slow.getAddress().getPort() + "/").retrieve().toBodilessEntity()));
        } finally {
            slow.stop(0);
        }
    }

    @Test
    void mockNeedsNoKeyAndNoNetwork() {
        assertEquals(MockAi.REPLY, client.complete(plain("hi"), options(AiProvider.MOCK, "mock", null)).text());
    }
}
