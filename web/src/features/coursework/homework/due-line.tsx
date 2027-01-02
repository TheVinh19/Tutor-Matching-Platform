import { StatusBadge } from "@/components/common";
import { HOMEWORK_PROGRESS } from "@/config/labels";
import { fmtDateTime } from "@/lib/api";
import type { LearnerHomeworkRow } from "@/types/api";
import { scoreText } from "../grading/result";
import { dueTag } from "./homework-state";

/** When it has to be handed in, in the learner's words. */
export function dueText(h: Pick<LearnerHomeworkRow, "right" | "redoDueAt" | "dueAt" | "dueWaiting" | "lateUntil" | "acceptsLate">): string {
  if (h.right === "REDO") return h.redoDueAt ? `Hạn nộp bài sửa ${fmtDateTime(h.redoDueAt)}` : "Bài sửa không có hạn";
  if (h.dueWaiting) return "Hạn nộp chờ lịch mới của buổi học";
  if (!h.dueAt) return "Không có hạn nộp";
  return `Hạn nộp ${fmtDateTime(h.dueAt)}${h.acceptsLate ? (h.lateUntil ? `, nhận bài muộn tới ${fmtDateTime(h.lateUntil)}` : ", vẫn nhận bài muộn") : ""}`;
}

/** How far it is, the deadline that presses, and what it got. */
export function Badges({ h, now }: { h: LearnerHomeworkRow; now: number }) {
  const due = dueTag(h, now);
  return (
    <span className="flex flex-wrap items-center gap-1.5">
      <StatusBadge value={HOMEWORK_PROGRESS[h.progress]} />
      {due && <StatusBadge value={due} />}
      {h.latestLate && <StatusBadge value={["Nộp muộn", "warning"]} />}
      {h.score !== null && <span className="text-sm font-semibold text-heading">{scoreText(h.score, h.maxPoints)}</span>}
    </span>
  );
}
