package vn.giasu.ai.control;

/** What a person uses AI for. Each has its own switch and daily limit per role (ai_features), except TEST, the admin's prompt test. */
public enum AiFeature { CHAT, GENERATE, EDIT, REVIEW, REPORT, PRACTICE, EXPLAIN, TEST }
