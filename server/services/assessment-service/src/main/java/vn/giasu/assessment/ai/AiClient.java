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
    /** How the learner last did in a topic. */
    public record Past(String code, double percent, String trend) {}
    /** results, and learnerId, whose they are: for the next exam after earlier ones; both empty otherwise. */
    public record PlanRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, List<Topic> topics, String message,
                              List<Past> results, UUID learnerId) {}
    /** Null: the sentence does not say. */
    public record Plan(Integer questionCount, Integer durationMinutes, Integer easy, Integer medium, Integer hard, List<Weight> topics, String note, boolean simulated) {}
    public record Cell(String topic, int difficulty, int count) {}
    public record Spec(String subject, String level, Integer grade, List<Topic> topics, List<Cell> cells, String message) {}
    public record GenerateRequest(UUID operationId, UUID userId, String role, Spec spec, List<String> avoid) {}
    public record Question(String content, List<String> options, String correct, String explanation, String topic, int difficulty) {}
    public record Written(List<Question> items, List<Cell> missing, String provider, String model) {}
    /** One question of a draft, maybe unfinished. ref: its number at the time, q3 for the third. */
    /** topic: a code such as t1, never a name. */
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
    /** correct: empty when an essay is among the questions. */
    public record Result(Integer correct, int total, double percent) {}
    /** results: one per exam, null where it has no question of the topic. */
    public record TopicLine(String code, String name, List<Result> results, Double change, String trend) {}
    /** exam: its number, from 1. chosen and correct: the texts of the options. */
    public record Wrong(String code, String topic, int exam, String content, String chosen, String correct, String explanation) {}
    /** learnerId: only for ai-service to check that the results may go out. */
    public record ReportRequest(UUID operationId, UUID userId, String role, UUID learnerId, String subject, String level, int exams, List<TopicLine> topics,
                                List<Wrong> questions, String instruction) {}
    public record Finding(String topic, String text, List<String> evidence) {}
    public record Report(List<Finding> strengths, List<Finding> weaknesses, List<String> advice, String summary, String provider, String model) {}
    public record Turn(String question, String answer) {}
    /** learnerId: whose answer it is, when the tutor asks. message: a follow-up; empty when the answer itself is to be explained. */
    public record ExplainRequest(UUID operationId, UUID userId, String role, UUID learnerId, String subject, String level, Integer grade, Target question,
                                 String chosen, List<Turn> history, String message) {}
    /** sourceText: what the tutor pasted or chose. Nothing of a class, a learner or the private notes of a template. */
    public record MaterialRequest(UUID operationId, UUID userId, String role, String kind, String subject, String level, String topic, String ability, String goals, Integer minutes,
                                  String place, String form, Integer easy, Integer medium, Integer hard, String extra, String source) {}
    public record Part(String name, int minutes, String content, String method) {}
    public record Exercise(String type, String content, List<String> options, String correct, String explanation, int difficulty) {}
    public record Material(String text, List<String> goals, String preparation, List<Part> parts, String examples, String practice, String answers, List<Exercise> questions,
                           String provider, String model) {}
    /** One question out of the notebook of mistakes, in words. correct: the answer itself, never a letter. explanation: empty while it is closed. */
    public record Asked(String type, String content, String passage, List<String> options, String correct, String explanation) {}
    /** answer, working, message: the learner's own words. */
    public record AnalyseRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, Asked question, String answer, String working, String message) {}
    public record Analysis(List<String> observed, List<String> possible, String ask, List<String> steps, List<String> review, String provider, String model) {}
    /** difficulty: of each question wanted. avoid: what the learner has practised. */
    public record SimilarRequest(UUID operationId, UUID userId, String role, String subject, String level, Integer grade, String topic, Asked question, List<Integer> difficulty, List<String> avoid) {}
    public record Similar(List<Question> items, int missing, String provider, String model) {}
    public record Explained(String text, String provider, String model, boolean simulated) {}

    private static final Logger log = LoggerFactory.getLogger(AiClient.class);
    /** ai-service stops by itself after 150 seconds and sends what it has. */
    private static final Duration LONGEST = Duration.ofSeconds(180);
    /** Refusals written for the person who asked. Any other error is between the services. */
    private static final Set<String> FOR_THE_PERSON = Set.of("AI_BLOCKED", "AI_CONSENT_REQUIRED", "LEARNER_CONSENT_REQUIRED", "OPERATION_REPEATED", "OUT_OF_SCOPE",
            "DAILY_LIMIT", "AI_DISABLED", "FEATURE_DISABLED", "AI_UNAVAILABLE", "AI_BAD_FORMAT", "TOO_MANY_ITEMS");

    private final RestClient client;

    AiClient(InternalClients clients, @Value("${AI_SERVICE_URL:http://localhost:8089}") String baseUrl) {
        this.client = clients.create(baseUrl, LONGEST);
    }

    public Plan plan(PlanRequest r) { return post("/api/v1/ai/internal/questions/plan", r, Plan.class); }

    public Written generate(GenerateRequest r) { return post("/api/v1/ai/internal/questions/generate", r, Written.class); }

    public Intent intent(IntentRequest r) { return post("/api/v1/ai/internal/questions/intent", r, Intent.class); }

    public Edited edit(EditRequest r) { return post("/api/v1/ai/internal/questions/edit", r, Edited.class); }

    public Reviewed review(ReviewRequest r) { return post("/api/v1/ai/internal/questions/review", r, Reviewed.class); }

    public Report report(ReportRequest r) { return post("/api/v1/ai/internal/reports/write", r, Report.class); }

    public Explained explain(ExplainRequest r) { return post("/api/v1/ai/internal/questions/explain", r, Explained.class); }

    public Material material(MaterialRequest r) { return post("/api/v1/ai/internal/materials/write", r, Material.class); }

    public Analysis analyse(AnalyseRequest r) { return post("/api/v1/ai/internal/mistakes/analyse", r, Analysis.class); }

    public Similar similar(SimilarRequest r) { return post("/api/v1/ai/internal/mistakes/similar", r, Similar.class); }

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
