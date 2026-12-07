package vn.giasu.ai.control;

public enum AiProvider {
    OPENAI("gpt-4o-mini"), GEMINI("gemini-flash-latest"), CLAUDE("claude-haiku-5-5"), MOCK("mock");

    private final String defaultModel;

    AiProvider(String defaultModel) { this.defaultModel = defaultModel; }

    public String defaultModel() { return defaultModel; }
}
