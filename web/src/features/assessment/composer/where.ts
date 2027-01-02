import type { DraftIssue, DraftQuestion } from "@/types/api";

/** The part of a question the editor marks with data-field. */
export type FieldName = "content" | "points" | "answer" | "topic" | "explanation" | "reviewed" | "problems";
/** Where to go for a problem: the id of an element, the field of the question and the option in it. */
export type Where = { place: string; field?: FieldName; /** The letter shown at it. */ option?: string };

const FIELD: Record<string, FieldName> = {
  CONTENT_MISSING: "content", POINTS_MISSING: "points", TOPIC_MISSING: "topic", NOT_REVIEWED: "reviewed", CONTENT_TOO_LONG: "content", UNRESOLVED: "problems", LETTER_IN_EXPLANATION: "explanation",
  CORRECT_MISSING: "answer", OPTION_MISSING: "answer", OPTIONS_SAME: "answer", OPTION_REFERS_TO_OTHERS: "answer", PARTIAL_NEEDS_WRONG: "answer", STEPS_NEEDS_FOUR: "answer", ACCEPTED_MISSING: "answer", RUBRIC_SUM: "answer",
};

/** Null for what belongs to no place, such as a draft without questions. The server names sections and shared texts only in the sentence. */
export function whereOf(i: Pick<DraftIssue, "questionId" | "code" | "message">, questions: Pick<DraftQuestion, "id" | "position" | "stimulusId">[]): Where | null {
  if (i.questionId) {
    const field = FIELD[i.code] ?? (/lời giải/.test(i.message) ? "explanation" : /phương án/.test(i.message) ? "answer" : "content");
    const option = field === "answer" ? /phương án ([A-J])(?!\p{L})/iu.exec(i.message)?.[1] : undefined;
    return { place: `q-${i.questionId}`, field, ...(option && { option }) };
  }
  const section = /^Phần (\d+)/.exec(i.message)?.[1], first = /^Ngữ liệu của câu (\d+)/.exec(i.message)?.[1];
  const q = first && questions.find((x) => x.position === Number(first));
  return section ? { place: `section-${section}` } : q ? { place: `text-${q.stimulusId}` } : i.code === "SECTION_POINTS" ? { place: "section-1" } : null;
}
