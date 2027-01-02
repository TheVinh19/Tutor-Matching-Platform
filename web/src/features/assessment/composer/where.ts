import type { DraftIssue, DraftQuestion } from "@/types/api";

/** The part of a question the editor marks with data-field. */
export type FieldName = "content" | "points" | "answer" | "topic" | "explanation" | "reviewed";
/** Where to go for a problem: the id of an element, and the field of the question. */
export type Where = { place: string; field?: FieldName };

const FIELD: Record<string, FieldName> = {
  CONTENT_MISSING: "content", POINTS_MISSING: "points", TOPIC_MISSING: "topic", NOT_REVIEWED: "reviewed", LETTER_IN_EXPLANATION: "explanation",
  CORRECT_MISSING: "answer", OPTION_MISSING: "answer", OPTIONS_SAME: "answer", OPTION_REFERS_TO_OTHERS: "answer", PARTIAL_NEEDS_WRONG: "answer", STEPS_NEEDS_FOUR: "answer", ACCEPTED_MISSING: "answer", RUBRIC_SUM: "answer",
};

/** Null for what belongs to no place, such as a draft without questions. The server names sections and shared texts only in the sentence. */
export function whereOf(i: Pick<DraftIssue, "questionId" | "code" | "message">, questions: Pick<DraftQuestion, "id" | "position">[]): Where | null {
  if (i.questionId) {
    const field = FIELD[i.code] ?? (/lời giải/.test(i.message) ? "explanation" : /phương án/.test(i.message) ? "answer" : "content");
    return { place: `q-${i.questionId}`, field };
  }
  const section = /^Phần (\d+)/.exec(i.message)?.[1], first = /^Ngữ liệu của câu (\d+)/.exec(i.message)?.[1];
  const q = first && questions.find((x) => x.position === Number(first));
  return section ? { place: `section-${section}` } : q ? { place: `q-${q.id}` } : i.code === "SECTION_POINTS" ? { place: "section-1" } : null;
}
