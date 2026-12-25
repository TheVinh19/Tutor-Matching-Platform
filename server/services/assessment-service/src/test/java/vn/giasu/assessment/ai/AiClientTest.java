package vn.giasu.assessment.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.ai.AiClient.Cell;
import vn.giasu.assessment.ai.AiClient.GenerateRequest;
import vn.giasu.assessment.ai.AiClient.PlanRequest;
import vn.giasu.assessment.ai.AiClient.Spec;
import vn.giasu.assessment.ai.AiClient.Topic;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.web.ApiException;

/** What goes to ai-service and what a tutor is told when it refuses. */
class AiClientTest {
    static final UUID OPERATION = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID TUTOR = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final GenerateRequest REQUEST = new GenerateRequest(OPERATION, TUTOR, "TUTOR",
            new Spec("TOAN", "THCS", 9, List.of(new Topic("t1", "Căn bậc hai", 9)), List.of(new Cell("t1", 2, 3)), "thực tế"), List.of("Câu cũ"));

    HttpServer server;
    AiClient client;
    volatile int status = 200;
    volatile String answer = "";
    volatile String path;
    volatile String sent;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            path = exchange.getRequestURI().getPath();
            sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new AiClient(new InternalClients(new JwtIssuer(new SecretKeySpec(new byte[32], "HmacSHA256")), "assessment-service"),
                "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void asksForQuestionsInTheFormAiServiceReads() {
        answer = """
                {"items":[{"content":"$1+1$","options":["1","2","3","4"],"correct":"B","explanation":"Vì vậy","topic":"t1","difficulty":2}],
                 "missing":[{"topic":"t1","difficulty":2,"count":2}],"provider":"MOCK","model":"mock","simulated":true}""";
        var written = client.generate(REQUEST);
        assertEquals("/api/v1/ai/internal/questions/generate", path);
        assertEquals(JsonMapper.shared().readTree("""
                {"operationId":"00000000-0000-0000-0000-00000000000a","userId":"00000000-0000-0000-0000-00000000000b","role":"TUTOR",
                 "spec":{"subject":"TOAN","level":"THCS","grade":9,"topics":[{"code":"t1","name":"Căn bậc hai","grade":9}],
                         "cells":[{"topic":"t1","difficulty":2,"count":3}],"message":"thực tế"},"avoid":["Câu cũ"]}"""), JsonMapper.shared().readTree(sent));
        assertEquals("B", written.items().getFirst().correct());
        assertEquals(List.of(new Cell("t1", 2, 2)), written.missing());
        assertEquals("MOCK", written.provider());
    }

    @Test
    void readsTheSettingsMadeFromASentence() {
        answer = """
                {"questionCount":30,"durationMinutes":null,"easy":40,"medium":40,"hard":20,"topics":[{"code":"t1","weight":2}],"note":null,"simulated":true}""";
        var plan = client.plan(new PlanRequest(OPERATION, TUTOR, "TUTOR", "TOAN", "THCS", null, List.of(new Topic("t1", "Căn bậc hai", 9)), "30 câu", List.of(), null));
        assertEquals("/api/v1/ai/internal/questions/plan", path);
        assertTrue(sent.contains("\"message\":\"30 câu\"") && sent.contains("\"grade\":null"), sent);
        assertEquals(30, plan.questionCount());
        assertEquals("t1", plan.topics().getFirst().code());
    }

    @ParameterizedTest
    @CsvSource({"403, AI_BLOCKED", "403, AI_CONSENT_REQUIRED", "409, OPERATION_REPEATED", "422, OUT_OF_SCOPE", "429, DAILY_LIMIT", "503, AI_DISABLED", "503, FEATURE_DISABLED",
            "503, AI_BAD_FORMAT", "503, AI_UNAVAILABLE", "400, TOO_MANY_ITEMS"})
    void aRefusalMeantForTheTutorIsPassedOn(int code, String reason) {
        status = code;
        answer = "{\"code\":\"" + reason + "\",\"message\":\"Lý do\",\"details\":{\"resetAt\":\"2026-12-26T00:00:00+07:00\"},\"requestId\":\"1\"}";
        ApiException e = assertThrows(ApiException.class, () -> client.generate(REQUEST));
        assertEquals(List.of(code, reason, "Lý do"), List.of(e.status().value(), e.code(), e.getMessage()));
        assertEquals(Map.of("resetAt", "2026-12-26T00:00:00+07:00"), e.details());
    }

    /** A 401 between two services must not look like the tutor's own session has ended. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            401 | {"code":"UNAUTHORIZED","message":"Chưa đăng nhập"}
            403 | {"code":"FORBIDDEN","message":"Không có quyền"}
            400 | {"code":"VALIDATION_FAILED","message":"Dữ liệu không hợp lệ"}
            500 | {"code":"INTERNAL_ERROR","message":"Lỗi hệ thống"}
            502 | <html>Bad gateway</html>
            503 |
            200 | nothing
            200 |
            """)
    void anythingElseIsAiBeingUnavailable(int code, String body) {
        status = code;
        answer = body == null ? "" : body;
        ApiException e = assertThrows(ApiException.class, () -> client.generate(REQUEST));
        assertEquals("503 AI_UNAVAILABLE", e.status().value() + " " + e.code());
    }

    @Test
    void aServiceThatIsDownIsAiBeingUnavailable() {
        server.stop(0);
        assertEquals("AI_UNAVAILABLE", assertThrows(ApiException.class, () -> client.generate(REQUEST)).code());
    }
}
