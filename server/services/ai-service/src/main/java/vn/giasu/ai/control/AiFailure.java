package vn.giasu.ai.control;

import org.springframework.http.HttpStatus;
import vn.giasu.common.web.ApiException;

/** A model call that brought nothing to use. The caller decides whether to ask again. */
public class AiFailure extends RuntimeException {
    /** OFF: switched off in the meantime. UNAVAILABLE: no answer. UNFINISHED: cut off, refused by the provider or empty. BAD_FORMAT: not what was asked for. */
    public enum Kind { OFF, UNAVAILABLE, UNFINISHED, BAD_FORMAT }

    private final Kind kind;

    public AiFailure(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    /** What the person who asked is told. */
    public ApiException toApi() {
        return switch (kind) {
            case OFF -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_DISABLED", getMessage());
            case UNAVAILABLE -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI không phản hồi, vui lòng thử lại sau.");
            case UNFINISHED, BAD_FORMAT -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_BAD_FORMAT", "AI trả về kết quả không dùng được, bạn thử lại nhé.");
        };
    }
}
