import type { ResultItem } from "@/types/api";

/** What is typed for the points: one number, or one for each criterion when these add up to what the question is worth. */
export type Typed = { points: string; criteria: Record<string, string> };
export const byCriteria = (item: ResultItem) => item.rubric.length > 0 && Math.abs(item.rubric.reduce((sum, c) => sum + c.points, 0) - item.maxPoints) < 0.005;
export const typedOf = (item: ResultItem): Typed => ({ points: item.points?.toString() ?? "", criteria: Object.fromEntries(item.rubric.map((c) => [c.id, item.criteria?.[c.id]?.toString() ?? ""])) });
/** points is null while something is missing. */
export function given(item: ResultItem, t: Typed): { points: number | null; criteria?: Record<string, number> } {
  if (!byCriteria(item)) return { points: t.points === "" ? null : Number(t.points) };
  const all = item.rubric.map((c) => t.criteria[c.id]);
  if (all.every((v) => v === "") && t.points !== "") return { points: Number(t.points) }; // marked before without its criteria
  if (all.includes("")) return { points: null };
  return { points: Math.round(all.reduce((sum, v) => sum + Number(v) * 100, 0)) / 100, criteria: Object.fromEntries(item.rubric.map((c) => [c.id, Number(t.criteria[c.id])])) };
}
/** Nothing was typed that the server does not have. Compared as numbers: "1.50" is 1.5. */
export function sameMarks(item: ResultItem, t: Typed) {
  const now = given(item, t);
  if (now.points === null) return item.points === null && t.points === "" && Object.values(t.criteria).every((v) => v === "");
  return now.points === item.points && item.rubric.every((c) => now.criteria?.[c.id] === item.criteria?.[c.id]);
}
