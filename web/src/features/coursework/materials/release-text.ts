import type { Tone } from "../../../config/labels.ts";
import { fmtDateTime } from "../../../lib/api.ts";
import { fmtShift } from "../../../lib/demo-time.ts";
import type { ReleaseMode, Share, ShareScope } from "@/types/api";

export const MODES: { mode: ReleaseMode; label: string; needsSession?: boolean }[] = [
  { mode: "NOW", label: "Mở ngay" },
  { mode: "AT", label: "Hẹn ngày giờ" },
  { mode: "BEFORE_SESSION", label: "Trước buổi học", needsSession: true },
  { mode: "ON_START", label: "Khi buổi học bắt đầu", needsSession: true },
  { mode: "AFTER_SESSION", label: "Sau khi buổi học kết thúc", needsSession: true },
  { mode: "PRIVATE", label: "Chưa mở, chỉ mình tôi thấy" },
];
export const modesFor = (scope: ShareScope) => MODES.filter((m) => !m.needsSession || scope === "SESSION");

/** Minutes before a lesson that can be chosen. */
export const OFFSETS = [0, 30, 60, 180, 720, 1440, 2880, 10_080];
export const offsetText = (minutes: number) => (minutes ? `trước ${fmtShift(minutes * 60)}` : "đúng giờ học");

/** When the learner gets it, or why they never will. What really happened comes before what was planned. */
export function releaseText(s: Pick<Share, "mode" | "releaseAt" | "offsetMinutes" | "dueAt" | "releasedAt" | "stoppedReason" | "revokedAt">): [string, Tone] {
  if (s.revokedAt) return ["Đã thu hồi", "outline"];
  if (s.stoppedReason) return [s.stoppedReason === "CLASS_ENDED" ? "Không mở: lớp đã kết thúc" : "Không mở: buổi học đã hủy", "destructive"];
  if (s.releasedAt) return [`Đã mở ${fmtDateTime(s.releasedAt)}`, "success"];
  switch (s.mode) {
    case "PRIVATE": return ["Chỉ mình bạn thấy", "outline"];
    case "NOW": return ["Đang mở", "info"];
    case "AT": return [`Mở lúc ${fmtDateTime(s.releaseAt ?? s.dueAt)}`, "warning"];
    // Without a time the lesson is being moved: it has no hour to count from.
    case "BEFORE_SESSION": return [s.dueAt ? `Mở ${offsetText(s.offsetMinutes)}, lúc ${fmtDateTime(s.dueAt)}` : "Chờ buổi học có lịch mới", "warning"];
    case "ON_START": return ["Mở khi buổi học bắt đầu", "warning"];
    case "AFTER_SESSION": return ["Mở sau khi buổi học kết thúc", "warning"];
  }
}

/** What the learner did with it, for the tutor. */
export function viewText({ opens, downloads, readAt, firstOpenedAt, lastOpenedAt }: Share["view"]): string {
  const when = !firstOpenedAt || !lastOpenedAt ? "" : opens > 1 ? ` (lần đầu ${fmtDateTime(firstOpenedAt)}, gần nhất ${fmtDateTime(lastOpenedAt)})` : ` (${fmtDateTime(firstOpenedAt)})`;
  if (readAt) return `Đã đọc${opens ? `, mở ${opens} lần${when}` : ""}${downloads ? `, tải ${downloads} lần` : ""}`;
  return opens || downloads ? [opens && `Mở ${opens} lần${when}`, downloads && `tải ${downloads} lần`].filter(Boolean).join(", ") : "Chưa mở";
}
