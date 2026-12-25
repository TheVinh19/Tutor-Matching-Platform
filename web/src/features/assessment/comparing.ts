import type { ExamComparison } from "@/types/api";

/** The server compares at most this many exams at once. */
export const MAX_COMPARED = 6;

/** ids from the first submitted exam to the last. Too many of them: the starting point and the latest ones. */
export const defaultPick = (ids: string[]) => (ids.length <= MAX_COMPARED ? ids : [ids[0], ...ids.slice(1 - MAX_COMPARED)]);

/** Percentage points with their sign: "+30", "−12,5". */
export const signed = (n: number) => `${n > 0 ? "+" : n < 0 ? "−" : ""}${Math.abs(n).toLocaleString("vi-VN")}`;

/** Color of exam i of n (2 to 6): one ramp from the oldest (light) to the newest (dark), spread so that a few exams lie far apart. */
export const chartColor = (i: number, n: number) => `var(--chart-${1 + Math.round((i * Math.min(5, n + 1)) / (n - 1))})`;

/** One sentence for each kind of warning. */
export function warningTexts(warnings: ExamComparison["warnings"]) {
  const exams = (code: string) => warnings.filter((w) => w.code === code && w.exam !== null).map((w) => w.exam! + 1).join(", ");
  const [harder, easier] = [exams("HARDER"), exams("EASIER")];
  return [
    warnings.some((w) => w.code === "DIFFERENT_TOPICS")
      && "Các bài có phạm vi khác nhau nên không so tổng điểm, chỉ so những chủ đề có trong mọi bài. Muốn so cả bài, hãy chọn các bài cùng phạm vi.",
    harder && `Bài ${harder} khó hơn bài 1 nên điểm chỉ để tham khảo. Độ khó trung bình ở cuối bảng số liệu.`,
    easier && `Bài ${easier} dễ hơn bài 1 nên điểm chỉ để tham khảo. Độ khó trung bình ở cuối bảng số liệu.`,
  ].filter((t) => !!t) as string[];
}
