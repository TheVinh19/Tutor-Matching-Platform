package vn.giasu.ai.control;

import java.util.function.Predicate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.control.AiFailure.Kind;

/** What every structured answer says first: NONE, or OUT_OF_SCOPE for a request that does not belong here, which then carries nothing else. */
public interface AiAnswer {
    String refusal();

    default boolean refused() { return "OUT_OF_SCOPE".equals(refusal()); }

    /** complete: whether an answer that is no refusal has what the work needs. Throws BAD_FORMAT for anything else. */
    static <A extends AiAnswer> A read(JsonMapper json, String text, Class<A> type, Predicate<A> complete) {
        try {
            A a = json.readValue(text, type);
            if (a != null && (a.refused() || complete.test(a))) return a;
        } catch (JacksonException e) {
            throw new AiFailure(Kind.BAD_FORMAT, "Câu trả lời không đúng định dạng: " + e.getOriginalMessage());
        }
        throw new AiFailure(Kind.BAD_FORMAT, "Câu trả lời thiếu nội dung cần có");
    }
}
