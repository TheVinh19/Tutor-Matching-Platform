import { appNow } from "../../../lib/app-time.ts";
import { dayOf, dayText, mondayOf } from "../../../lib/week.ts";
import { byStart, type Week } from "./schedule.ts";
import type { Session, SessionStatus } from "@/types/api";

export type Role = "LEARNER" | "TUTOR";
const MINUTE = 60_000;
const at = (iso: string) => new Date(iso).getTime();

/** Over without a lesson, by the same list booking-service closes a period with (Plans.DONE). */
const CALLED_OFF: SessionStatus[] = ["CANCELLED", "FAILED_TUTOR", "RELEASED"];
const MISSED: SessionStatus[] = ["LEARNER_ABSENT", "FORFEITED"];
/** The time in startAt no longer stands: the session waits for a new one. */
export const UNSETTLED: SessionStatus[] = ["CANCEL_REPORTED", "MAKEUP_PENDING", "LOCKED"];
export const isDone = (s: Pick<Session, "status">) => s.status === "CONFIRMED" || MISSED.includes(s.status) || CALLED_OFF.includes(s.status);

export type Progress = { total: number; taught: number; waiting: number; missed: number; calledOff: number; open: number; left: number; percent: number };

/** Only a lesson the learner accepted counts as taught; a lesson whose time has passed does not. */
export function progressOf(sessions: readonly Pick<Session, "status">[]): Progress {
  const count = (list: SessionStatus[]) => sessions.filter((s) => list.includes(s.status)).length;
  const total = sessions.length;
  const taught = count(["CONFIRMED"]);
  return {
    total, taught, waiting: count(["COMPLETED_PENDING_CONFIRM"]), missed: count(MISSED), calledOff: count(CALLED_OFF),
    open: count([...UNSETTLED, "LEARNER_ABSENT_PENDING", "DISPUTED", "TUTOR_ABSENT_REPORTED"]), left: count(["HELD", "SCHEDULED", "IN_PROGRESS"]),
    percent: total ? Math.floor((taught / total) * 100) : 0,
  };
}

/** The lesson going on, else the nearest one still to come; null when none is, which does not mean the period is over. */
export function nextSession<T extends Pick<Session, "id" | "status" | "startAt" | "endAt">>(sessions: readonly T[], now: number): T | null {
  const ahead = byStart(sessions).filter((s) => now < at(s.endAt));
  return ahead.find((s) => s.status === "IN_PROGRESS") ?? ahead.find((s) => s.status === "SCHEDULED") ?? null;
}

/** "Hôm nay", "Ngày mai", "Còn 5 ngày", by calendar days in Vietnam. */
export function whenText(startAt: string, now: number) {
  const days = Math.round((Date.parse(dayOf(startAt)) - Date.parse(dayOf(new Date(now).toISOString()))) / 86_400_000);
  if (now >= at(startAt)) return "Đang trong giờ học";
  return days === 0 ? "Hôm nay" : days === 1 ? "Ngày mai" : `Còn ${days} ngày`;
}

/** mine: this person has to act; otherwise it waits for somebody else. deadline is null when the session does not carry it. */
export type Todo = { text: string; mine: boolean; deadline: string | null; after?: string };

/** which: how to call the session; a place that shows its date already says "buổi này". */
export function todoOf(s: Session, role: Role, now: number, which = `buổi ${dayText(s.startAt)}`): Todo | null {
  const learner = role === "LEARNER";
  switch (s.status) {
    case "COMPLETED_PENDING_CONFIRM":
      return learner ? { text: `Xác nhận ${which} đã học`, mine: true, deadline: s.confirmDeadline, after: "Quá hạn sẽ tự xác nhận." } : null;
    case "LEARNER_ABSENT_PENDING":
      return learner ? { text: `Gia sư báo bạn vắng ${which}`, mine: true, deadline: s.absentDeadline, after: "Quá hạn coi như đồng ý." }
        : { text: `Chờ học viên trả lời việc vắng ${which}`, mine: false, deadline: s.absentDeadline };
    case "CANCEL_REPORTED": {
      const after = "Không có lịch mới thì buổi bị hủy và hoàn tiền.";
      if (learner) return s.offerFrom ? { text: `Chờ gia sư chọn ca mới cho ${which}`, mine: false, deadline: s.cancelDeadline, after }
        : { text: `Gia sư báo bận ${which}, cần xếp lịch mới`, mine: true, deadline: s.cancelDeadline, after };
      return s.offerFrom ? { text: `Chọn ca mới cho ${which} trong lịch học viên gửi`, mine: true, deadline: s.cancelDeadline, after }
        : { text: `Chờ học viên xếp lịch mới cho ${which}`, mine: false, deadline: s.cancelDeadline, after };
    }
    case "MAKEUP_PENDING":
      if (learner) return s.offerFrom ? { text: `Chờ gia sư chọn ca học bù cho ${which}`, mine: false, deadline: null } : { text: `Chọn lịch học bù cho ${which}`, mine: true, deadline: null };
      return s.offerFrom ? { text: `Chọn ca dạy bù cho ${which} trong lịch học viên gửi`, mine: true, deadline: null } : { text: `Chờ học viên chọn lịch học bù cho ${which}`, mine: false, deadline: null };
    case "LOCKED":
      return learner ? { text: `Đóng phạt để xếp lịch khác, hoặc bỏ ${which}`, mine: true, deadline: null } : { text: `Chờ học viên đóng phạt hoặc bỏ ${which}`, mine: false, deadline: null };
    case "DISPUTED":
    case "TUTOR_ABSENT_REPORTED":
      return learner ? { text: `Vụ việc về ${which} đang chờ kết luận`, mine: false, deadline: null }
        : { text: `${s.status === "DISPUTED" ? "Học sinh phản đối" : "Học sinh báo bạn không dạy"} ${which}, hãy nộp bằng chứng`, mine: true, deadline: null };
    case "IN_PROGRESS":
      if (now < at(s.endAt)) return null;
      return learner ? { text: `Chờ gia sư kết thúc ${which}`, mine: false, deadline: null } : { text: `Kết thúc ${which}: đã hết giờ học`, mine: true, deadline: null };
    case "SCHEDULED":
      if (now < at(s.endAt)) return null;
      return learner ? { text: `Gia sư chưa bắt đầu ${which} dù đã hết giờ`, mine: true, deadline: null, after: "Báo cho Lumi nếu buổi học không diễn ra." }
        : { text: `Bạn chưa bắt đầu ${which} và đã hết giờ`, mine: false, deadline: null, after: "Không bắt đầu được nữa. Liên hệ hỗ trợ nếu buổi học vẫn diễn ra." };
    default:
      return null;
  }
}

export type SessionAction = "join" | "start" | "end" | "confirm" | "agreeAbsent" | "dispute" | "reportLearner" | "reportTutor" | "arrange" | "case"
  | "link" | "cancel" | "detail" | "support";

/** What this role can do with a session now. main: buttons; more: the menu. soon: the session shown as the next one, whose buttons are there early. */
export function actionsOf(s: Session, role: Role, now: number, soon = false): { main: SessionAction[]; more: SessionAction[] } {
  const main: SessionAction[] = [];
  const more: SessionAction[] = [];
  const learner = role === "LEARNER";
  const start = at(s.startAt);
  const waited = now >= start + 15 * MINUTE; // P11: the other side's absence can be reported 15 minutes after the planned start
  const near = now < at(s.endAt) && (soon || dayOf(s.startAt) === dayOf(new Date(now).toISOString()));

  if (s.mode === "ONLINE" && s.meetLink && ["HELD", "SCHEDULED", "IN_PROGRESS"].includes(s.status)) (near && s.status !== "HELD" ? main : more).push("join");
  if (!learner && s.status === "SCHEDULED" && near) main.push("start");
  if (!learner && s.status === "IN_PROGRESS") {
    main.push("end");
    if (waited) main.push("reportLearner");
  }
  if (learner && s.status === "SCHEDULED" && waited) main.push("reportTutor");
  if (learner && s.status === "COMPLETED_PENDING_CONFIRM") main.push("confirm", "dispute");
  if (learner && s.status === "LEARNER_ABSENT_PENDING") main.push("agreeAbsent", "dispute");
  if (UNSETTLED.includes(s.status)) (learner || (s.offerFrom && s.status !== "LOCKED") ? main : more).push("arrange");
  if (["DISPUTED", "TUTOR_ABSENT_REPORTED"].includes(s.status)) main.push("case");
  // A makeup nobody arranged, or a late appeal, is decided as a case too.
  else if (["FAILED_TUTOR", "FORFEITED", "CANCELLED", "LOCKED", "MAKEUP_PENDING"].includes(s.status) || s.disputeReason !== null
    || (s.absentNote !== null && s.status !== "LEARNER_ABSENT_PENDING" && s.status !== "LEARNER_ABSENT")) more.push("case");
  more.push("detail");
  if (!learner && s.mode === "ONLINE" && ["SCHEDULED", "HELD"].includes(s.status)) more.push("link");
  if (s.status === "SCHEDULED" && now < start) more.push("cancel");
  more.push("support");
  return { main, more };
}

/** Weeks open at first: the one asked for, those with something to do, and this week, or the week of the next session while none is this week. */
export function openAtFirst(weeks: readonly Week<Session>[], role: Role, now: number = appNow(), focus?: string | null): string[] {
  const all = weeks.flatMap((w) => w.sessions);
  const today = mondayOf(dayOf(new Date(now).toISOString()));
  const over = all.every(isDone);
  const next = nextSession(all, now);
  const main = over ? undefined : weeks.some((w) => w.monday === today) ? today : next ? mondayOf(dayOf(next.startAt)) : undefined;
  return weeks.filter((w) => w.monday === main || w.sessions.some((s) => s.id === focus || todoOf(s, role, now)?.mine)).map((w) => w.monday);
}
