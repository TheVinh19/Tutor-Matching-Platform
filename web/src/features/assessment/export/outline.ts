import { LETTERS, said } from "../questions/answer-code.ts";
import { divided, grouped, numberOf } from "../questions/groups.ts";
import type { ExamExport, ExportItem, QuestionType } from "@/types/api";

const ROMAN = ["I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII"];
/** Said after the number of a question, so that the import knows its type again (ExamSplitter.stated). */
export const TYPE_REMARK: Record<QuestionType, string> = { MULTIPLE_CHOICE: "", MULTI_SELECT: "(Chọn nhiều đáp án)", TRUE_FALSE: "(Đúng/Sai)", SHORT_ANSWER: "(Trả lời ngắn)", ESSAY: "(Tự luận)" };

const round = (n: number) => Math.round(n * 100) / 100;
export const points = (n: number) => `${String(round(n)).replace(".", ",")} điểm`;

/** "PHẦN I. Trắc nghiệm (3 điểm)"; empty for an exam that is one nameless list worth 10. */
export function sectionHead(exam: ExamExport, index: number, items: ExportItem[]): string {
  const total = (list: ExportItem[]) => round(list.reduce((sum, q) => sum + q.maxPoints, 0)), { title } = exam.sections[index];
  if (!divided(exam) && total(items) === 10) return "";
  const named = /^(phần|part)\s/i.test(title) ? title : `PHẦN ${ROMAN[index] ?? index + 1}. ${title}`.trim();
  return /[([]\s*[\d.,]+\s*(điểm|đ|points?|pts?)\s*[)\]]/i.test(named) ? named : `${named} (${points(total(items))})`;
}
/** Whether the questions of a section have to say what each is worth. */
export const unequal = (items: ExportItem[]) => items.some((q) => q.type === "ESSAY" || round(q.maxPoints) !== round(items[0].maxPoints));

/** The table of answers, section by section where there are several: on the pages of an exam each may begin with 1 again. */
export const keysOf = (exam: ExamExport) => grouped(exam, exam.questions).map(({ items }, i) => ({
  head: exam.sections.length > 1 ? sectionHead(exam, i, items) : "", answers: items.map((q) => [numberOf(q.position, q.paper), answerOf(q)] as const).filter((a): a is [number, string] => a[1] !== null),
})).filter((s) => s.answers.length > 0);
/** The answer as it stands in the table at the end; null for an essay and while the tutor has not chosen one. */
function answerOf({ type, key }: ExportItem): string | null {
  if (type === "SHORT_ANSWER") return key?.accepted[0]?.value ?? null;
  if (!key?.correct || type === "ESSAY") return null;
  return type === "TRUE_FALSE" ? [...LETTERS].filter((l) => key.correct!.includes(l)).map((l) => `${l.toLowerCase()}) ${said(key.correct, l) ? "Đ" : "S"}`).join("  ") : [...key.correct].join(", ");
}

/** Said above a text that several questions share; the import knows it by these words (ExamSplitter.SHARED). */
export const sharedFor = (items: ExportItem[]) => `Đọc nội dung sau và trả lời các câu từ ${items[0].position} đến ${items.at(-1)!.position}.`;
