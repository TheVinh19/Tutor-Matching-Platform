package vn.giasu.ai.control;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * Picks the provider on every call, so an admin can switch without a restart. No retries. Field names:
 * docs/superpowers/specs/2026-12-25-ai-provider-check.md.
 */
@Component
class RoutingAiClient implements AiClient {
    /** Older models refuse the field that keeps thinking short. */
    private static final Pattern NO_EFFORT = Pattern.compile("(gpt-4|gemini-2|claude-haiku-4-5|claude-sonnet-4-5).*");

    private final AiSettings settings;
    private final MockAi mock;
    private final Function<Duration, RestClient> http;

    @Autowired
    RoutingAiClient(AiSettings settings, MockAi mock) { this(settings, mock, network()); }

    RoutingAiClient(AiSettings settings, MockAi mock, Function<Duration, RestClient> http) {
        this.settings = settings;
        this.mock = mock;
        this.http = http;
    }

    static Function<Duration, RestClient> network() {
        HttpClient shared = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        return timeout -> {
            var requests = new JdkClientHttpRequestFactory(shared);
            requests.setReadTimeout(timeout);
            return RestClient.builder().requestFactory(requests).build();
        };
    }

    @Override
    public Reply complete(Prompt p, Options o) {
        if (o.provider() == AiProvider.MOCK) return mock.reply(p);
        String key = settings.apiKey(o.provider());
        if (key == null) throw new IllegalStateException("Thiếu API key cho provider " + o.provider());
        return switch (o.provider()) {
            case OPENAI -> openAi(p, o, key);
            case GEMINI -> gemini(p, o, key);
            case CLAUDE -> claude(p, o, key);
            case MOCK -> throw new IllegalStateException("unreachable");
        };
    }

    private Reply openAi(Prompt p, Options o, String key) {
        Map<String, Object> body = new HashMap<>(Map.of("model", o.model(), "max_completion_tokens", o.maxTokens(), "messages",
                p.system() == null ? List.of(message(p.user())) : List.of(Map.of("role", "system", "content", p.system()), message(p.user()))));
        if (o.temperature() != null) body.put("temperature", o.temperature());
        if (takesEffort(o)) body.put("reasoning_effort", "low");
        if (p.schema() != null) {
            body.put("response_format", Map.of("type", "json_schema", "json_schema", Map.of("name", "answer", "strict", true, "schema", p.schema())));
        }
        JsonNode a = post(o, "https://api.openai.com/v1/chat/completions", Map.of("Authorization", "Bearer " + key), body);
        JsonNode choice = a.at("/choices/0");
        String reason = choice.at("/message/refusal").isString() ? "refusal" : text(choice.path("finish_reason"));
        return new Reply(text(choice.at("/message/content")), stop(reason, "stop", "length"), reason, count(a.at("/usage/prompt_tokens")),
                count(a.at("/usage/completion_tokens")), count(a.at("/usage/completion_tokens_details/reasoning_tokens")));
    }

    private Reply gemini(Prompt p, Options o, String key) {
        Map<String, Object> config = new HashMap<>(Map.of("maxOutputTokens", o.maxTokens()));
        if (o.temperature() != null) config.put("temperature", o.temperature());
        if (takesEffort(o)) config.put("thinkingConfig", Map.of("thinkingLevel", "low"));
        if (p.schema() != null) config.put("responseFormat", Map.of("text", Map.of("mimeType", "APPLICATION_JSON", "schema", p.schema())));
        Map<String, Object> body = new HashMap<>(Map.of("contents", List.of(Map.of("role", "user", "parts", parts(p.user()))), "generationConfig", config));
        if (p.system() != null) body.put("system_instruction", Map.of("parts", parts(p.system())));
        JsonNode a = post(o, "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent", Map.of("x-goog-api-key", key), body, o.model());
        JsonNode candidate = a.at("/candidates/0");
        // A blocked prompt has no candidate at all.
        String reason = text(candidate.isMissingNode() ? a.at("/promptFeedback/blockReason") : candidate.path("finishReason"));
        String text = candidate.at("/content/parts").valueStream().filter(part -> !part.path("thought").asBoolean(false) && part.path("text").isString())
                .map(part -> part.path("text").stringValue()).collect(Collectors.joining());
        Integer answer = count(a.at("/usageMetadata/candidatesTokenCount"));
        Integer thinking = count(a.at("/usageMetadata/thoughtsTokenCount"));
        // Gemini counts thinking apart from the answer, but bills both as output.
        Integer out = answer == null ? thinking : thinking == null ? answer : Integer.valueOf(answer + thinking);
        return new Reply(text.isEmpty() ? null : text, stop(reason, "STOP", "MAX_TOKENS"), reason, count(a.at("/usageMetadata/promptTokenCount")), out, thinking);
    }

    /** No temperature: the current models answer any but their own with an error. */
    private Reply claude(Prompt p, Options o, String key) {
        Map<String, Object> body = new HashMap<>(Map.of("model", o.model(), "max_tokens", o.maxTokens(), "messages", List.of(message(p.user()))));
        if (p.system() != null) body.put("system", p.system());
        Map<String, Object> output = new HashMap<>();
        if (takesEffort(o)) output.put("effort", "low");
        if (p.schema() != null) output.put("format", Map.of("type", "json_schema", "schema", p.schema()));
        if (!output.isEmpty()) body.put("output_config", output);
        JsonNode a = post(o, "https://api.anthropic.com/v1/messages", Map.of("x-api-key", key, "anthropic-version", "2023-06-01"), body);
        String reason = text(a.path("stop_reason"));
        // Thinking blocks come first; the answer is the last text block.
        String text = a.path("content").valueStream().filter(b -> "text".equals(text(b.path("type")))).map(b -> text(b.path("text"))).reduce((x, y) -> y).orElse(null);
        return new Reply(text, stop(reason, "end_turn", "max_tokens"), reason, count(a.at("/usage/input_tokens")), count(a.at("/usage/output_tokens")), null);
    }

    private JsonNode post(Options o, String uri, Map<String, String> headers, Object body, Object... uriVariables) {
        JsonNode answer = http.apply(o.timeout()).post().uri(uri, uriVariables).headers(h -> headers.forEach(h::set)).contentType(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(JsonNode.class);
        if (answer == null) throw new IllegalStateException("Mô hình trả về rỗng");
        return answer;
    }

    private static boolean takesEffort(Options o) { return !NO_EFFORT.matcher(o.model()).matches(); }

    private static Stop stop(String reason, String done, String truncated) {
        return done.equals(reason) ? Stop.DONE : truncated.equals(reason) ? Stop.TRUNCATED : Stop.BLOCKED;
    }

    private static Map<String, String> message(String text) { return Map.of("role", "user", "content", text); }

    private static List<Map<String, String>> parts(String text) { return List.of(Map.of("text", text)); }

    private static String text(JsonNode n) { return n.isString() ? n.stringValue() : null; }

    private static Integer count(JsonNode n) { return n.isNumber() ? n.intValue() : null; }
}
