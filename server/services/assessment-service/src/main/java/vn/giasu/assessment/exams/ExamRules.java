package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;

/** What decides who may take an exam again and when something opens. answersOpened: they were open once, if only for a moment. */
record ExamRules(OffsetDateTime openAt, OffsetDateTime dueAt, OffsetDateTime cancelledAt, OffsetDateTime endedAt, boolean answersOpened, int maxAttempts, String retakeRule,
                 Double retakeBelow, int retakeWaitMinutes, String officialRule, String scorePolicy, String answerPolicy, String explanationPolicy) {}
