package vn.giasu.ai.control;

import java.math.BigDecimal;

/** One model call; failures throw. Only {@link AiService} calls it, after masking, the on/off switch and the daily limit. */
public interface AiClient {
    record Options(AiProvider provider, String model, BigDecimal temperature, int maxTokens) {}

    /** Token counts are null when the provider does not report them. */
    record Reply(String text, Integer tokensIn, Integer tokensOut) {}

    Reply complete(String prompt, Options options);
}
