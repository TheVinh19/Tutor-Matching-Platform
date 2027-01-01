import { fmtClock } from "../../../lib/api.ts";
import { appNow } from "../../../lib/app-time.ts";
import { dayOf, dayText, mondayOf } from "../../../lib/week.ts";
import { byStart, type Week } from "./schedule.ts";
import type { Session, SessionStatus } from "@/types/api";

export type Role = "LEARNER" | "TUTOR";
const MINUTE = 60_000;
export const at = (iso: string) => new Date(iso).getTime();
/** The classroom opens and the tutor can start this long before the planned time (START_EARLY of booking-service). */
export const EARLY = 15 * MINUTE;
/** Each side can say it is ready this long before (READY_EARLY). */
export const READY = 60 * MINUTE;

/** Over without a lesson, by the same list booking-service closes a period with (Plans.DONE). */
const CALLED_OFF: SessionStatus[] = ["CANCELLED", "FAILED_TUTOR", "RELEASED"];
const MISSED: SessionStatus[] = ["LEARNER_ABSENT", "FORFEITED"];
/** Accepted, or taught with minutes missing that were refunded. */
const TAUGHT: SessionStatus[] = ["CONFIRMED", "PARTIAL_REFUND"];
/** The time in startAt no longer stands: the session waits for a new one. */
export const UNSETTLED: SessionStatus[] = ["CANCEL_REPORTED", "MAKEUP_PENDING", "LOCKED"];
export const isDone = (s: Pick<Session, "status">) => TAUGHT.includes(s.status) || MISSED.includes(s.status) || CALLED_OFF.includes(s.status);

export type Progress = { total: number; taught: number; waiting: number; missed: number; calledOff: number; open: number; left: number; percent: number };

export type StatusCounts = Partial<Record<SessionStatus, number>>;
/** Only a lesson that was accepted, or judged, counts as taught; a lesson whose time has passed does not. */
export function progressOf(sessions: readonly Pick<Session, "status">[]): Progress {
  const counts: StatusCounts = {};
  for (const s of sessions) counts[s.status] = (counts[s.status] ?? 0) + 1;
  return progressFrom(counts);
}

/** The numbers of several periods as one. */
export function addCounts(all: readonly StatusCounts[]): StatusCounts {
  const sum: StatusCounts = {};
  for (const counts of all) for (const [status, n] of Object.entries(counts) as [SessionStatus, number][]) sum[status] = (sum[status] ?? 0) + n;
  return sum;
}

/** The same from numbers alone, for a list of plans that comes without its sessions. */
export function progressFrom(counts: StatusCounts): Progress {
  const count = (list: SessionStatus[]) => list.reduce((n, status) => n + (counts[status] ?? 0), 0);
  const total = Object.values(counts).reduce((n, x) => n + x, 0);
  const taught = count(TAUGHT);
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
export type Todo = { text: string; mine: boolean; deadline: string | null; after?: string; /** Nothing to press, but it must not be overlooked. */ warn?: boolean };

/** The deadline counts from the moment the notice is delivered; until then there is none. */
const NOT_YET = "Hạn 24 giờ bắt đầu khi thông báo được gửi tới bạn.";

/** Nobody saw it begin, so silence does not accept it. */
export const NOT_STARTED = "Buổi không có giờ bắt đầu nên không tự xác nhận, quá hạn Lumi sẽ kiểm tra.";

/** which: how to call the session; a place that shows its date already says "buổi này". */
/** What happens to a taught lesson the learner says nothing about (HoldJobs.autoConfirm of booking-service). */
export const unanswered = (s: Pick<Session, "reportDue" | "startedAt">) =>
  s.reportDue ? "Gia sư chưa nộp báo cáo nên buổi không tự xác nhận." : s.startedAt ? "Quá hạn sẽ tự xác nhận." : NOT_STARTED;

export function todoOf(s: Session, role: Role, now: number, which = `buổi ${dayText(s.startAt)}`): Todo | null {
  const learner = role === "LEARNER";
  switch (s.status) {
    case "COMPLETED_PENDING_CONFIRM":
      return learner ? { text: `Xác nhận ${which} đã học`, mine: true, deadline: s.confirmDeadline, after: s.confirmDeadline || s.reportDue ? unanswered(s) : NOT_YET }
        : s.reportDue ? { text: `Nộp báo cáo ${which}`, mine: true, deadline: null, after: "Chưa có báo cáo thì buổi không được tự nghiệm thu." } : null;
    case "LEARNER_ABSENT_PENDING":
      return learner ? { text: `Gia sư báo bạn vắng ${which}`, mine: true, deadline: s.absentDeadline, after: s.absentDeadline ? "Quá hạn coi như đồng ý." : NOT_YET }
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
        // Without the learner's objection the tutor or support opened it.
        : { text: `${s.status !== "DISPUTED" ? `Học sinh báo bạn không dạy ${which}` : s.disputeReason ? `Học sinh phản đối ${which}` : `Vụ việc về ${which} đang mở`}, hãy nộp bằng chứng`, mine: true, deadline: null };
    case "IN_PROGRESS":
      if (now < at(s.endAt)) return null;
      return learner ? { text: `Chờ gia sư kết thúc ${which}`, mine: false, deadline: null } : { text: `Kết thúc ${which}: đã hết giờ học`, mine: true, deadline: null };
    case "SCHEDULED":
      if (now < at(s.endAt)) return null;
      return learner ? { text: `Gia sư chưa bắt đầu ${which} dù đã hết giờ`, mine: true, deadline: null, after: "Báo cho Lumi nếu buổi học không diễn ra." }
        : { text: `Đã quá giờ ${which}, bạn không thể bắt đầu buổi học nữa`, mine: false, deadline: null, after: "Buổi học đã diễn ra mà bạn quên bấm bắt đầu? Mở buổi học để nộp báo cáo muộn hoặc liên hệ hỗ trợ.", warn: true };
    default:
      return null;
  }
}

export type SessionAction = "join" | "start" | "end" | "confirm" | "agreeAbsent" | "dispute" | "reportLearner" | "reportTutor" | "arrange" | "case"
  | "placeProblem" | "report" | "link" | "cancel" | "detail" | "support";

type Timed = Pick<Session, "status" | "mode" | "meetLink" | "startAt" | "endAt">;
const hasRoom = (s: Timed) => s.mode === "ONLINE" && /^https:\/\/\S+$/.test(s.meetLink ?? "");
/** From 15 minutes before the planned start until the planned end, which is already outside. */
const inClassTime = (s: Timed, now: number) => at(s.startAt) - EARLY <= now && now < at(s.endAt);

/** Before the classroom opens: when it will, for the card of the next session. */
export function opensText(s: Timed, role: Role, now: number): string | null {
  const opens = at(s.startAt) - EARLY;
  const can = [hasRoom(s) && "vào lớp", role === "TUTOR" && "bắt đầu buổi học"].filter(Boolean).join(" và ");
  return s.status === "SCHEDULED" && now < opens && can ? `Có thể ${can} lúc ${fmtClock(new Date(opens).toISOString())}` : null;
}

/** What this role can do with a session now. main: buttons; more: the menu. */
export function actionsOf(s: Session, role: Role, now: number): { main: SessionAction[]; more: SessionAction[] } {
  const main: SessionAction[] = [];
  const more: SessionAction[] = [];
  const learner = role === "LEARNER";
  const start = at(s.startAt);
  const waited = now >= start + 15 * MINUTE; // P11: the other side's absence can be reported 15 minutes after the planned start, by a tutor who began late 15 minutes after that
  const neverBegun = s.status === "SCHEDULED" && now >= at(s.endAt);

  if (["SCHEDULED", "IN_PROGRESS"].includes(s.status) && hasRoom(s) && inClassTime(s, now)) main.push("join");
  if (!learner && s.status === "SCHEDULED" && inClassTime(s, now)) main.push("start");
  if (!learner && s.status === "IN_PROGRESS") {
    main.push("end");
    if (now >= Math.max(start, s.startedAt ? at(s.startedAt) : 0) + 15 * MINUTE) main.push("reportLearner");
  }
  if (learner && s.status === "SCHEDULED" && waited) main.push("reportTutor");
  if (learner && s.status === "COMPLETED_PENDING_CONFIRM") main.push("confirm", "dispute");
  if (!learner && s.status === "COMPLETED_PENDING_CONFIRM" && s.reportDue) main.push("report");
  else if (s.reportedMinutes !== null) more.push("report");
  if (learner && s.status === "LEARNER_ABSENT_PENDING") main.push("agreeAbsent", "dispute");
  if (UNSETTLED.includes(s.status)) (learner || (s.offerFrom && s.status !== "LOCKED") ? main : more).push("arrange");
  if (["DISPUTED", "TUTOR_ABSENT_REPORTED"].includes(s.status)) main.push("case");
  // A makeup nobody arranged, or a late appeal, is decided as a case too.
  else if (["FAILED_TUTOR", "PARTIAL_REFUND", "FORFEITED", "CANCELLED", "LOCKED", "MAKEUP_PENDING"].includes(s.status) || s.disputeReason !== null
    || (s.absentNote !== null && s.status !== "LEARNER_ABSENT_PENDING" && s.status !== "LEARNER_ABSENT")) more.push("case");
  more.push("detail");
  if (!learner && s.mode === "OFFLINE" && (s.status === "IN_PROGRESS" || (s.status === "SCHEDULED" && !neverBegun))) more.push("placeProblem");
  if (!learner && s.mode === "ONLINE" && ["SCHEDULED", "HELD", "IN_PROGRESS"].includes(s.status)) more.push("link");
  if (s.status === "SCHEDULED" && now < start) more.push("cancel");
  (neverBegun ? main : more).push("support");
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
