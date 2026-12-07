package vn.giasu.ai.control;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** Picks the provider on every call, so an admin can switch without a restart. No retries. */
@Component
class RoutingAiClient implements AiClient {
    static final String MOCK_REPLY = "[Mock] Đây là câu trả lời mẫu. Đặt API key và chọn provider ở màn Cấu hình AI để dùng AI thật.";
    private static final Pattern SOURCE = Pattern.compile("^Nguồn: [^\\n]*\\n(.+?)\\n\\nCâu hỏi: ", Pattern.DOTALL | Pattern.MULTILINE);

    private final AiSettings settings;
    private final RestClient http;

    @Autowired
    RoutingAiClient(AiSettings settings, @Value("${AI_TIMEOUT_SECONDS:10}") int timeoutSeconds) {
        this(settings, RestClient.builder().requestFactory(requests(Duration.ofSeconds(timeoutSeconds))));
    }

    RoutingAiClient(AiSettings settings, RestClient.Builder http) {
        this.settings = settings;
        this.http = http.build();
    }

    private static JdkClientHttpRequestFactory requests(Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        return factory;
    }

    @Override
    public Reply complete(String prompt, Options o) {
        if (o.provider() == AiProvider.MOCK) return mock(prompt);
        String key = settings.apiKey(o.provider());
        if (key == null) throw new IllegalStateException("Thiếu API key cho provider " + o.provider());
        return switch (o.provider()) {
            case OPENAI -> {
                JsonNode body = post("https://api.openai.com/v1/chat/completions", Map.of("Authorization", "Bearer " + key),
                        Map.of("model", o.model(), "max_tokens", o.maxTokens(), "temperature", o.temperature(), "messages", message(prompt)));
                yield reply(body.at("/choices/0/message/content"), body.at("/usage/prompt_tokens"), body.at("/usage/completion_tokens"));
            }
            case GEMINI -> {
                JsonNode body = post("https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent", Map.of("x-goog-api-key", key),
                        Map.of("contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                                "generationConfig", Map.of("maxOutputTokens", o.maxTokens(), "temperature", o.temperature())), o.model());
                yield reply(body.at("/candidates/0/content/parts/0/text"), body.at("/usageMetadata/promptTokenCount"),
                        body.at("/usageMetadata/candidatesTokenCount"));
            }
            case CLAUDE -> {
                // Claude accepts temperatures up to 1 only.
                JsonNode body = post("https://api.anthropic.com/v1/messages", Map.of("x-api-key", key, "anthropic-version", "2023-06-01"),
                        Map.of("model", o.model(), "max_tokens", o.maxTokens(), "temperature", Math.min(1.0, o.temperature().doubleValue()),
                                "messages", message(prompt)));
                yield reply(body.at("/content/0/text"), body.at("/usage/input_tokens"), body.at("/usage/output_tokens"));
            }
            case MOCK -> throw new IllegalStateException("unreachable");
        };
    }

    private JsonNode post(String uri, Map<String, String> headers, Object body, Object... uriVariables) {
        JsonNode answer = http.post().uri(uri, uriVariables).headers(h -> headers.forEach(h::set)).contentType(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(JsonNode.class);
        if (answer == null) throw new IllegalStateException("Mô hình trả về rỗng");
        return answer;
    }

    private static List<Map<String, String>> message(String prompt) { return List.of(Map.of("role", "user", "content", prompt)); }

    private static Reply reply(JsonNode text, JsonNode tokensIn, JsonNode tokensOut) {
        return new Reply(text.isString() ? text.stringValue() : null, tokensIn.isNumber() ? tokensIn.intValue() : null,
                tokensOut.isNumber() ? tokensOut.intValue() : null);
    }

    /** No network, no key: a chat prompt is answered with its own source text, so the assistant works without a provider. */
    private static Reply mock(String prompt) {
        Matcher source = SOURCE.matcher(prompt);
        String text = source.find() ? source.group(1) : MOCK_REPLY;
        // Roughly 4 characters per token, so the usage figures are not empty in a demo.
        return new Reply(text, Math.ceilDiv(prompt.length(), 4), Math.ceilDiv(text.length(), 4));
    }
}
