import { addDays, DAY_END, DAY_START, dayOf, mondayOf, shortDate } from "../../../lib/week.ts";
import { byStart } from "../plan/schedule.ts";
import type { Session, SessionStatus } from "@/types/api";

type Timed = Pick<Session, "id" | "startAt" | "endAt">;
/** Minutes after midnight in Vietnam, wherever the browser is. */
export const minuteOf = (iso: string) => { const d = new Date(Date.parse(iso) + 7 * 3_600_000); return d.getUTCHours() * 60 + d.getUTCMinutes(); };

/** Monday to Sunday of the week a date is in. */
export const daysOfWeek = (date: string) => Array.from({ length: 7 }, (_, i) => addDays(mondayOf(date), i));
/** "28/12 – 03/01/2027" */
export const weekTitle = (date: string) => { const days = daysOfWeek(date); return `${shortDate(days[0])} – ${shortDate(days[6])}/${days[6].slice(0, 4)}`; };

/** from, to: minutes after 08:00, cut to the teaching day. lane of lanes: beside those it overlaps with. */
export type Placed<T> = { session: T; from: number; to: number; lane: number; lanes: number };

/** Where the sessions of one day stand in its column. Sessions at the same time stand side by side; the others keep the full width. */
export function placeDay<T extends Timed>(sessions: readonly T[], date: string): Placed<T>[] {
  const placed: Placed<T>[] = [];
  let group: Placed<T>[] = [];
  let ends: number[] = []; // of each lane of the group
  const close = () => { for (const p of group) p.lanes = ends.length; group = []; ends = []; };
  for (const session of byStart(sessions.filter((s) => dayOf(s.startAt) === date))) {
    const start = minuteOf(session.startAt);
    const from = Math.min(Math.max(start, DAY_START), DAY_END) - DAY_START;
    const to = Math.min(Math.max(start + (Date.parse(session.endAt) - Date.parse(session.startAt)) / 60_000, DAY_START), DAY_END) - DAY_START;
    if (group.length && ends.every((end) => end <= from)) close();
    const free = ends.findIndex((end) => end <= from);
    const lane = free < 0 ? ends.length : free;
    ends[lane] = to;
    const p = { session, from, to, lane, lanes: 1 };
    group.push(p);
    placed.push(p);
  }
  close();
  return placed;
}

/** Where the line of the present is, in minutes after 08:00; null outside the teaching day. */
export function nowLine(now: number) {
  const minute = minuteOf(new Date(now).toISOString());
  return minute >= DAY_START && minute <= DAY_END ? minute - DAY_START : null;
}

export type StatusGroup = "sap-hoc" | "cho-xu-ly" | "da-hoc" | "da-huy";
/** How a session is drawn: every look has its own words, so none is told by colour alone. */
export type Look = { group: StatusGroup; style: "plan" | "now" | "held" | "ask" | "moving" | "trouble" | "done" | "off"; label: string | null };
export const LOOK: Record<Exclude<SessionStatus, "RELEASED">, Look> = {
  SCHEDULED: { group: "sap-hoc", style: "plan", label: null },
  IN_PROGRESS: { group: "sap-hoc", style: "now", label: "Đang diễn ra" },
  HELD: { group: "sap-hoc", style: "held", label: "Giữ chỗ, chưa chốt" },
  COMPLETED_PENDING_CONFIRM: { group: "cho-xu-ly", style: "ask", label: "Chờ xác nhận" },
  LEARNER_ABSENT_PENDING: { group: "cho-xu-ly", style: "ask", label: "Báo học sinh vắng" },
  CANCEL_REPORTED: { group: "cho-xu-ly", style: "moving", label: "Chờ xếp lịch lại" },
  MAKEUP_PENDING: { group: "cho-xu-ly", style: "moving", label: "Chờ xếp lịch lại" },
  LOCKED: { group: "cho-xu-ly", style: "moving", label: "Chờ đóng phạt hoặc bỏ buổi" },
  DISPUTED: { group: "cho-xu-ly", style: "trouble", label: "Đang xử lý khiếu nại" },
  TUTOR_ABSENT_REPORTED: { group: "cho-xu-ly", style: "trouble", label: "Đang xử lý khiếu nại" },
  CONFIRMED: { group: "da-hoc", style: "done", label: "Đã học" },
  PARTIAL_REFUND: { group: "da-hoc", style: "done", label: "Đã học, hoàn một phần" },
  CANCELLED: { group: "da-huy", style: "off", label: "Đã hủy" },
  FAILED_TUTOR: { group: "da-huy", style: "off", label: "Không diễn ra" },
  LEARNER_ABSENT: { group: "da-huy", style: "off", label: "Học sinh vắng" },
  FORFEITED: { group: "da-huy", style: "off", label: "Đã mất buổi" },
};
/** The API leaves out released times; should one come it is drawn as called off. */
export const lookOf = (s: Pick<Session, "status">): Look => (s.status === "RELEASED" ? LOOK.CANCELLED : LOOK[s.status]);

/** course: a courseId. status: a group, or "hien-hanh" for all but what was called off. Empty: everything. */
export type TimetableFilter = { course: string; subject: string; status: StatusGroup | "hien-hanh" | "" };
export function fitsFilter(s: Pick<Session, "status">, plan: { courseId: string | null; subjectCode: string } | undefined, f: TimetableFilter) {
  const { group } = lookOf(s);
  return (!f.course || plan?.courseId === f.course) && (!f.subject || plan?.subjectCode === f.subject)
    && (!f.status || (f.status === "hien-hanh" ? group !== "da-huy" : group === f.status));
}

type Window = { dayOfWeek: number; startTime: string; endTime: string; effectiveFrom: string; effectiveTo: string | null };
/** The open hours of a tutor on one date, in minutes after 08:00. */
export const openOn = (windows: readonly Window[], date: string) => {
  const weekday = new Date(`${date}T00:00:00Z`).getUTCDay() || 7;
  const minute = (t: string) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5)) - DAY_START;
  return windows.filter((w) => w.dayOfWeek === weekday && w.effectiveFrom <= date && (w.effectiveTo === null || date <= w.effectiveTo))
    .map((w) => ({ from: minute(w.startTime), to: minute(w.endTime) }));
};
