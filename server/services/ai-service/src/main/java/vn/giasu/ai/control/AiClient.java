package vn.giasu.ai.control;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** One model call; failures throw. Only {@link AiService} calls it, after masking, the switches and the limits. */
public interface AiClient {
    /** temperature null: the model's own. timeout: for the whole answer. */
    record Options(AiProvider provider, String model, BigDecimal temperature, int maxTokens, Duration timeout) {}

    /** system and schema are null for a plain question. data is what {@code user} was written from; only the mock provider reads it. */
    record Prompt(AiStep step, String system, String user, Map<String, ?> schema, JsonNode data) {}

    /** TRUNCATED: out of tokens. BLOCKED: refused, filtered or stopped for any other reason. */
    enum Stop { DONE, TRUNCATED, BLOCKED }

    /** reason: the provider's own word for why it stopped. Token counts are null when not reported; tokensOut includes tokensThinking. */
    record Reply(String text, Stop stop, String reason, Integer tokensIn, Integer tokensOut, Integer tokensThinking) {}

    Reply complete(Prompt prompt, Options options);
}
