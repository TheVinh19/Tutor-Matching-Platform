import type { Tone } from "@/config/labels";
import type { LearnerHomeworkRow } from "@/types/api";

const HOUR = 3_600_000;
type Dated = Pick<LearnerHomeworkRow, "right" | "dueAt" | "dueWaiting" | "redoDueAt">;

/** What the learner works against now: the deadline for corrections if there are any. Null: none. */
export const deadlineOf = (h: Dated) => (h.right === "REDO" ? h.redoDueAt : h.dueWaiting ? null : h.dueAt);
export const isOpen = (h: Pick<LearnerHomeworkRow, "right" | "progress">) => h.right !== "NONE" && ["NOT_STARTED", "IN_PROGRESS", "REDO"].includes(h.progress);

/** "Quá hạn" and "Sắp hết hạn", apart from how far the work is. */
export function dueTag(h: Dated & Pick<LearnerHomeworkRow, "progress">, now: number): [string, Tone] | null {
  const at = deadlineOf(h);
  if (!at || !["NOT_STARTED", "IN_PROGRESS", "REDO"].includes(h.progress)) return null;
  const left = Date.parse(at) - now;
  return left < 0 ? ["Quá hạn", "destructive"] : left <= 24 * HOUR ? ["Sắp hết hạn", "warning"] : null;
}

/** To be corrected, overdue but still taken, due within a day, the rest by deadline; those without one last. Then what waits for the tutor, then what is over. */
export function inOrder(all: readonly LearnerHomeworkRow[], now: number): LearnerHomeworkRow[] {
  const at = (h: LearnerHomeworkRow) => Date.parse(deadlineOf(h) ?? "") || Infinity;
  const rank = (h: LearnerHomeworkRow) => (isOpen(h) ? (h.right === "REDO" ? 0 : at(h) < now ? 1 : at(h) - now <= 24 * HOUR ? 2 : 3) : ["SUBMITTED", "GRADING"].includes(h.progress) ? 4 : 5);
  const latest = (h: LearnerHomeworkRow) => Date.parse(h.latestAt ?? h.openedAt);
  return [...all].sort((a, b) => rank(a) - rank(b) || (rank(a) < 4 ? (at(a) === at(b) ? 0 : at(a) - at(b)) : latest(b) - latest(a)));
}

/** Words, as a teacher counts them: whatever stands between spaces. */
export const countWords = (text: string) => text.trim().split(/\s+/).filter(Boolean).length;
