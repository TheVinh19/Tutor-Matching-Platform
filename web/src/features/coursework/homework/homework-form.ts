import { fromInputTime, toInputTime } from "../../../lib/app-time.ts";
import { parsePoints, pointsText, sumPoints } from "../grading/marks.ts";
import type { AnswerMode, DueMode, FileRef, Homework, HomeworkContent, HomeworkGrading, SolutionPolicy, StoredFile, UsedFile } from "@/types/api";

/** Homework while it is being written: files with their names, points as typed. */
export type QuestionForm = { id: string; type: "OPEN" | "MULTIPLE_CHOICE"; content: string; options: string[]; correct: string | null; explanation: string; points: string; bankId: string | null };
export type ReferenceForm = { title: string; file: StoredFile | null; url: string | null };
export type ContentForm = {
  instructions: string; mode: AnswerMode; grading: HomeworkGrading; maxPoints: string; questions: QuestionForm[]; files: UsedFile[]; references: ReferenceForm[]; solution: string; solutionFiles: UsedFile[];
};
export const LETTERS = ["A", "B", "C", "D", "E", "F"];
export const EMPTY_HOMEWORK: HomeworkContent = { instructions: "", mode: "BOTH", grading: "OVERALL", maxPoints: 10, questions: [], files: [], references: [], solution: "", solutionFiles: [] };

/** known: the files the content names. One that is not there any more keeps its place. */
export function contentForm(c: HomeworkContent, known: readonly UsedFile[]): ContentForm {
  const file = (id: string) => known.find((f) => f.id === id) ?? { id, name: "Tệp không còn", mime: "", size: 0, note: "", purged: true };
  const files = (refs: FileRef[]) => refs.map((r) => ({ ...file(r.fileId), note: r.note ?? "" }));
  return {
    instructions: c.instructions, mode: c.mode, grading: c.grading, maxPoints: pointsText(c.maxPoints ?? 10), solution: c.solution, files: files(c.files), solutionFiles: files(c.solutionFiles),
    questions: c.questions.map((q) => ({ id: q.id, type: q.type, content: q.content, options: q.options, correct: q.correct, explanation: q.explanation ?? "", points: pointsText(q.points), bankId: q.bankId ?? null })),
    references: c.references.map((r) => ({ title: r.title, file: r.fileId ? file(r.fileId) : null, url: r.url })),
  };
}
export const refsOf = (files: readonly UsedFile[]): FileRef[] => files.map((f) => ({ fileId: f.id, ...(f.note.trim() && { note: f.note.trim() }) }));

export function contentBody(f: ContentForm): HomeworkContent {
  const confirm = f.mode === "CONFIRM";
  return {
    instructions: f.instructions.trim(), mode: f.mode, grading: confirm ? "COMMENT" : f.grading, maxPoints: confirm || f.grading === "COMMENT" ? null : parsePoints(f.maxPoints), files: refsOf(f.files), solutionFiles: refsOf(f.solutionFiles),
    questions: confirm ? [] : f.questions.map((q) => ({ id: q.id, type: q.type, content: q.content.trim(), options: q.type === "OPEN" ? [] : q.options.map((o) => o.trim()), correct: q.type === "OPEN" ? null : q.correct,
      explanation: q.explanation.trim(), points: f.grading === "PER_QUESTION" ? parsePoints(q.points) : null, bankId: q.bankId })),
    references: f.references.map((r) => ({ title: r.title.trim(), fileId: r.file?.id ?? null, url: r.url })), solution: f.solution.trim(),
  };
}

/** The first thing that keeps it from being given, "" when nothing. The server checks the same again. */
export function contentError(f: ContentForm): string {
  const questions = f.mode === "CONFIRM" ? [] : f.questions;
  if (!f.instructions.trim() && !questions.length && !f.files.length) return "Viết hướng dẫn, thêm câu hỏi hoặc đính kèm đề";
  for (const [i, q] of questions.entries()) {
    if (!q.content.trim()) return `Câu ${i + 1} chưa có nội dung`;
    if (q.type === "MULTIPLE_CHOICE" && (q.options.length < 2 || q.options.some((o) => !o.trim()))) return `Câu ${i + 1} còn lựa chọn bỏ trống`;
    if (q.type === "MULTIPLE_CHOICE" && (!q.correct || LETTERS.indexOf(q.correct) >= q.options.length)) return `Câu ${i + 1} chưa chọn đáp án đúng`;
  }
  if (f.mode === "CONFIRM" || f.grading === "COMMENT") return "";
  const max = parsePoints(f.maxPoints);
  if (max === null || Number.isNaN(max) || max < 1 || max > 100) return "Thang điểm phải từ 1 tới 100";
  if (f.grading === "OVERALL") return "";
  if (!questions.length) return "Chấm từng câu thì cần ít nhất một câu hỏi";
  const points = questions.map((q) => parsePoints(q.points));
  const at = points.findIndex((p) => !p || Number.isNaN(p));
  if (at >= 0) return `Câu ${at + 1} chưa có điểm`;
  const sum = sumPoints(points as number[]);
  return sum === max ? "" : `Tổng điểm các câu là ${pointsText(sum)}, chưa bằng thang điểm ${pointsText(max)}`;
}

/** When it is due and what comes around that. Times as in a datetime-local field. */
export type DueForm = { mode: DueMode; at: string; late: boolean; lateUntil: string };
export type SettingsForm = DueForm & { maxSubmissions: number; remind: boolean; solution: SolutionPolicy };
export const NEW_SETTINGS: SettingsForm = { mode: "NEXT_SESSION", at: "", late: false, lateUntil: "", maxSubmissions: 1, remind: true, solution: "WITH_RESULT" };

export const dueForm = (h: Homework): DueForm => ({ mode: h.dueMode, at: h.dueMode === "FIXED" && h.dueAt ? toInputTime(h.dueAt) : "", late: h.latePolicy === "ACCEPT", lateUntil: h.lateUntil ? toInputTime(h.lateUntil) : "" });
export const settingsForm = (h: Homework): SettingsForm => ({ ...dueForm(h), maxSubmissions: h.maxSubmissions, remind: h.remind, solution: h.solutionPolicy });
/** sessionId: the lesson it is due at stays the one it was. */
export const dueBody = (f: DueForm, sessionId?: string | null) => ({
  mode: f.mode, at: f.mode === "FIXED" ? fromInputTime(f.at) : undefined, sessionId: f.mode === "NEXT_SESSION" ? sessionId ?? undefined : undefined,
  late: f.mode !== "NONE" && f.late ? "ACCEPT" : "REFUSE", lateUntil: f.mode !== "NONE" && f.late ? fromInputTime(f.lateUntil) : undefined,
});
export const settingsBody = (f: SettingsForm, sessionId?: string | null) => ({ due: dueBody(f, sessionId), maxSubmissions: f.maxSubmissions, remind: f.remind, solution: f.mode === "NONE" && f.solution === "AFTER_DUE" ? "WITH_RESULT" : f.solution });

/** now: in milliseconds. */
export function dueError(f: DueForm, now: number): string {
  if (f.mode === "NONE") return "";
  const at = f.mode === "FIXED" ? Date.parse(fromInputTime(f.at) ?? "") : null;
  if (at !== null && Number.isNaN(at)) return "Chọn ngày giờ hạn nộp";
  if (at !== null && at <= now) return "Hạn nộp phải ở tương lai";
  if (f.late && f.lateUntil && at !== null && Date.parse(fromInputTime(f.lateUntil)!) <= at) return "Hạn cuối nhận bài muộn phải sau hạn nộp";
  return "";
}
export const settingsError = (f: SettingsForm, now: number) => dueError(f, now) || (Number.isInteger(f.maxSubmissions) && f.maxSubmissions >= 1 && f.maxSubmissions <= 20 ? "" : "Số lần nộp phải từ 1 tới 20");
