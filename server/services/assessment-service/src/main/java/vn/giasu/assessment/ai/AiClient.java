package vn.giasu.assessment.ai;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.web.ApiError;
import vn.giasu.common.web.ApiException;

/**
 * ai-service holds the provider, the prompts, the limits and the log; assessment sends what the work needs and nothing about people. A call is
 * never sent again by itself: after a timeout it may still be running there, and would be paid for twice.
 */
@Component
public class AiClient {
    /** A code of this request only; ai-service and the model never see our ids. */
    public record Topic(String code, String name, Integer grade) {}
    public record Weight(String code, int weight) {}
    public record PlanRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, List<Topic> topics, String message) {}
    /** Null: the sentence does not say. */
    public record Plan(Integer questionCount, Integer durationMinutes, Integer easy, Integer medium, Integer hard, List<Weight> topics, String note, boolean simulated) {}
    public record Cell(String topic, int difficulty, int count) {}
    public record Spec(String subject, String level, Integer grade, List<Topic> topics, List<Cell> cells, String message) {}
    public record GenerateRequest(UUID operationId, UUID userId, String role, Spec spec, List<String> avoid) {}
    public record Question(String content, List<String> options, String correct, String explanation, String topic, int difficulty) {}
    public record Written(List<Question> items, List<Cell> missing, String provider, String model) {}
    /** One question of a draft, maybe unfinished. ref: its number at the time, q3 for the third. */
    public record Target(String ref, String content, List<String> options, String correct, String explanation, String topic, Integer difficulty) {}
    /** avoid: the other questions of the draft. */
    public record EditRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, List<Topic> topics, String action,
                              List<String> allowedFields, String instruction, List<Target> targets, List<String> avoid) {}
    /** changes: whole questions. */
    public record Edited(List<Target> changes, List<String> untouched, String provider, String model) {}
    /** topic: its name. */
    public record Item(String ref, String topic, int difficulty) {}
    public record IntentRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, List<Item> questions, String message) {}
    public record Intent(String action, List<String> refs, boolean simulated) {}
    public record ReviewRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, List<Topic> topics, String instruction,
                                List<Target> questions) {}
    public record Remark(String ref, String text) {}
    public record Reviewed(List<Remark> remarks, List<String> untouched, String provider, String model) {}

    private static final Logger log = LoggerFactory.getLogger(AiClient.class);
    /** ai-service stops by itself after 150 seconds and sends what it has. */
    private static final Duration LONGEST = Duration.ofSeconds(180);
    /** Refusals written for the person who asked. Any other error is between the services. */
    private static final Set<String> FOR_THE_PERSON = Set.of("AI_CONSENT_REQUIRED", "OPERATION_REPEATED", "OUT_OF_SCOPE", "DAILY_LIMIT", "AI_DISABLED",
            "FEATURE_DISABLED", "AI_UNAVAILABLE", "AI_BAD_FORMAT", "TOO_MANY_ITEMS");

    private final RestClient client;

    AiClient(InternalClients clients, @Value("${AI_SERVICE_URL:http://localhost:8089}") String baseUrl) {
        this.client = clients.create(baseUrl, LONGEST);
    }

    public Plan plan(PlanRequest r) { return post("/api/v1/ai/internal/questions/plan", r, Plan.class); }

    public Written generate(GenerateRequest r) { return post("/api/v1/ai/internal/questions/generate", r, Written.class); }

    public Intent intent(IntentRequest r) { return post("/api/v1/ai/internal/questions/intent", r, Intent.class); }

    public Edited edit(EditRequest r) { return post("/api/v1/ai/internal/questions/edit", r, Edited.class); }

    public Reviewed review(ReviewRequest r) { return post("/api/v1/ai/internal/questions/review", r, Reviewed.class); }

    private <T> T post(String uri, Object body, Class<T> type) {
        try {
            T answer = client.post().uri(uri).body(body).retrieve().body(type);
            if (answer != null) return answer;
            log.error("AI service sent an empty answer to {}", uri);
        } catch (RestClientResponseException e) {
            ApiError error = error(e);
            if (error != null && error.code() != null && FOR_THE_PERSON.contains(error.code())) {
                throw new ApiException(HttpStatus.valueOf(e.getStatusCode().value()), error.code(), error.message(), error.details());
            }
            log.error("AI service refused {}: {} {}", uri, e.getStatusCode(), error == null ? "" : error.code());
        } catch (RestClientException e) {
            log.warn("AI service did not answer {}: {}", uri, e.getMessage());
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI không phản hồi, vui lòng thử lại sau.");
    }

    private static ApiError error(RestClientResponseException e) {
        try {
            return e.getResponseBodyAs(ApiError.class);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
