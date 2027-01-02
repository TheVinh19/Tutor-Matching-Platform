package vn.giasu.ai.control;

/** What a person uses AI for. Each has its own switch and daily limit per role (ai_features), except TEST, the admin's prompt test. */
public enum AiFeature {
    CHAT, GENERATE, EDIT, REVIEW, REPORT, PRACTICE, EXPLAIN, MATERIAL, TEST, SUPPORT_REPLY, SUPPORT_SUMMARY, SUPPORT_TRIAGE, SUPPORT_FAQ;

    /**
     * Never leaves the mock provider, whatever an admin chooses (D-11): support conversations may name people the masking cannot find.
     * Opening them to a real provider is a decision of its own, made here.
     */
    public boolean mockOnly() { return name().startsWith("SUPPORT_"); }
}
