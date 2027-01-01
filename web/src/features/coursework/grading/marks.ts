import type { HomeworkMarks } from "@/types/api";

/** "7,5" and "7.5" are 7.5; "" is null; anything else NaN. At most two decimals, like the server. */
export function parsePoints(text: string): number | null {
  const t = text.trim().replace(",", ".");
  if (!t) return null;
  return /^\d{1,3}(\.\d{1,2})?$/.test(t) ? Number(t) : NaN;
}
export const pointsText = (n: number | null | undefined) => (n === null || n === undefined ? "" : String(Math.round(n * 100) / 100).replace(".", ","));
/** In hundredths, so 0.1 + 0.2 is 0.3. */
export const sumPoints = (all: readonly number[]) => all.reduce((sum, n) => sum + Math.round(n * 100), 0) / 100;

/** total over n questions; the last one takes what the rounding left. */
export function splitEvenly(total: number, n: number): number[] {
  const each = Math.floor((total * 100) / n);
  return Array.from({ length: n }, (_, i) => (i < n - 1 ? each : Math.round(total * 100) - each * (n - 1)) / 100);
}

/** What the tutor types. points: only for the questions written in. */
export type MarkForm = { total: string; points: Record<string, string>; notes: Record<string, string>; comment: string };
type Marked = { grading: string; maxPoints: number | null; questions: { id: string; points: number | null }[] };
type Auto = { points: Record<string, number> } | null;

export const markForm = (m: HomeworkMarks | null | undefined): MarkForm => ({
  total: pointsText(m?.total), points: Object.fromEntries(Object.entries(m?.points ?? {}).map(([id, p]) => [id, pointsText(p)])), notes: { ...m?.notes }, comment: m?.comment ?? "",
});
export function marksOf(f: MarkForm, c: Marked): HomeworkMarks {
  const points = Object.entries(f.points).map(([id, p]) => [id, parsePoints(p)] as const).filter((e): e is [string, number] => e[1] !== null);
  const notes = Object.entries(f.notes).map(([id, n]) => [id, n.trim()]).filter(([, n]) => n);
  return { total: c.grading === "OVERALL" ? parsePoints(f.total) : null, points: c.grading === "PER_QUESTION" ? Object.fromEntries(points) : {}, notes: Object.fromEntries(notes), comment: f.comment.trim() };
}

/** What is wrong with the marks written so far, "" when nothing. */
export function marksError(f: MarkForm, c: Marked): string {
  const bad = (n: number | null, max: number | null) => n !== null && (Number.isNaN(n) || n > (max ?? 0));
  if (c.grading === "OVERALL" && bad(parsePoints(f.total), c.maxPoints)) return `Điểm phải từ 0 tới ${pointsText(c.maxPoints)}`;
  const at = c.grading === "PER_QUESTION" ? c.questions.findIndex((q) => bad(parsePoints(f.points[q.id] ?? ""), q.points)) : -1;
  return at < 0 ? "" : `Điểm câu ${at + 1} phải từ 0 tới ${pointsText(c.questions[at].points)}`;
}

/** What still has to be marked before the work can be given back, "" when nothing. */
export function missingMarks(f: MarkForm, c: Marked, auto: Auto, files: number): string {
  if (c.grading === "OVERALL") return parsePoints(f.total) === null ? "Chưa nhập điểm của bài" : "";
  if (c.grading === "COMMENT") return f.comment.trim() || files || Object.values(f.notes).some((n) => n.trim()) ? "" : "Hãy viết nhận xét hoặc đính kèm bài chữa";
  const at = c.questions.flatMap((q, i) => (parsePoints(f.points[q.id] ?? "") === null && auto?.points[q.id] === undefined ? [i + 1] : []));
  return at.length ? `Chưa có điểm câu ${at.join(", ")}` : "";
}

/** The sum so far: what the tutor wrote, else what the server marked. */
export const totalSoFar = (f: MarkForm, c: Marked, auto: Auto) => sumPoints(c.questions.map((q) => parsePoints(f.points[q.id] ?? "") ?? auto?.points[q.id] ?? 0).filter((n) => !Number.isNaN(n)));
