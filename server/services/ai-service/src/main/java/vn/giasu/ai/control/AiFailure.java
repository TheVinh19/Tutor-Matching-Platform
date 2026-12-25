package vn.giasu.ai.control;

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
}
