import { CLOSED_PLAN, MODE_LABEL, planLabel, shortId, type Tone } from "../../config/labels.ts";
import { fmtDateTime } from "../../lib/api.ts";
import { fmtShift } from "../../lib/demo-time.ts";
import { plain } from "../../lib/plain.ts";
import { dayOf, norm, shortDay } from "../../lib/week.ts";
import type { Role } from "./plan/session-state.ts";
import { wishedGroups } from "./plan/schedule.ts";
import type { Partner, PlanCard, PlanStatus } from "@/types/api";

export type CourseGroup = "dang-hoc" | "sap-bat-dau" | "da-ket-thuc";
export type Course = {
  /** Id of the first period. */
  id: string;
  /** The paid periods in the order of renewal; period n is periods[n - 1]. */
  periods: PlanCard[];
  current: PlanCard; no: number;
  group: CourseGroup;
  /** A renewal that waits for the tutor or for the payment. */
  renewal: PlanCard | null;
  /** The next paid period, while something else of the course already began. */
  upcoming: { no: number; startDate: string } | null;
  /** Numbers of the earlier periods that still have something to settle. */
  unsettled: number[];
  next: PlanCard["nextSession"];
  /** 1 to 6. shortcut: the seventh course has the color of the first, a card always says its subject and person too. */
  color: number;
};

const isClosed = (p: { status: PlanStatus }) => CLOSED_PLAN.includes(p.status);
const starts = (p: PlanCard) => p.startDate ?? "";
const WAITING: PlanStatus[] = ["REQUESTED", "PROPOSED"];
const CAME_TO_NOTHING: PlanStatus[] = ["REJECTED", "CANCELLED", "EXPIRED"];
export const isWaiting = (p: { status: PlanStatus }) => WAITING.includes(p.status);
export const cameToNothing = (p: { status: PlanStatus }) => CAME_TO_NOTHING.includes(p.status);

type Held = Pick<PlanCard, "status" | "holdExpiresAt" | "lastPayment">;
export const isHeld = (p: Held, now: number) => p.holdExpiresAt !== null && Date.parse(p.holdExpiresAt) > now;
/** "còn 5 giờ (tới T6, 01/01 14:00)" */
export const holdText = (p: Held, now: number) => `còn ${fmtShift((Date.parse(p.holdExpiresAt!) - now) / 1000)} (tới ${fmtDateTime(p.holdExpiresAt)})`;
/** Whose turn it is on a request and until when; null once nobody has to do anything. An unanswered request has no deadline to show. */
export function turnText(p: Held, role: Role, now: number): string | null {
  const learner = role === "LEARNER";
  if (p.status === "REQUESTED") return learner ? "Đến lượt gia sư trả lời. Bạn chưa phải trả tiền." : "Đến lượt bạn: nhận hoặc từ chối yêu cầu.";
  if (p.status === "PROPOSED" && learner && p.lastPayment === "verifying") return "VNPAY đang xác minh giao dịch. Vui lòng không trả lại lần nữa.";
  if (p.status === "PROPOSED" && isHeld(p, now)) {
    if (learner && p.lastPayment === "unknown") return `Chưa rõ kết quả thanh toán, hãy mở để xem trước khi trả tiền. Lịch được giữ ${holdText(p, now)}`;
    return `Đến lượt ${learner ? "bạn" : "học sinh"}: thanh toán để chốt lịch, ${holdText(p, now)}`;
  }
  return null;
}

/** The paid periods of one course by who renewed whom: a date can be changed and the demo clock can go back. */
export function periodsInOrder<T extends { status: PlanStatus; renewedFrom: string | null }>(plans: readonly T[], idOf: (p: T) => string): T[] {
  const paid = plans.filter((p) => !isWaiting(p) && !cameToNothing(p));
  const order: T[] = [];
  let next = paid.find((p) => p.renewedFrom === null);
  while (next) {
    order.push(next);
    const id = idOf(next);
    next = paid.find((p) => p.renewedFrom === id);
  }
  return order;
}

/** The started period taught now, the latest one; else the first that is not over; else the last. */
function currentOf(periods: readonly PlanCard[], today: string) {
  const byStart = [...periods].sort((a, b) => starts(a).localeCompare(starts(b)));
  return byStart.filter((p) => p.status === "CONFIRMED" && starts(p) <= today).at(-1) ?? byStart.find((p) => !isClosed(p)) ?? periods.at(-1)!;
}

/** Plans linked by renewal are one course. Nothing else is put together: the same tutor and subject asked for anew is another course. */
export function coursesOf(plans: readonly PlanCard[], now: number): Course[] {
  const today = dayOf(new Date(now).toISOString());
  const chains = Map.groupBy(plans.filter((p) => p.courseId !== null), (p) => p.courseId!);
  const courses = [...chains].flatMap(([id, chain]) => {
    const periods = periodsInOrder(chain, (p) => p.id);
    return periods.length ? [{ id, chain, periods }] : [];
  });
  // By when a course was paid for, so a new one never changes the color of the others.
  const at = (c: { periods: PlanCard[] }) => c.periods[0].confirmedAt ?? c.periods[0].createdAt;
  courses.sort((a, b) => at(a).localeCompare(at(b)) || a.id.localeCompare(b.id));
  return courses.map(({ id, chain, periods }, i) => {
    const current = currentOf(periods, today);
    const no = periods.indexOf(current) + 1;
    const group = periods.every(isClosed) ? "da-ket-thuc" : periods.every((p) => starts(p) > today) ? "sap-bat-dau" : "dang-hoc";
    const ahead = periods.findIndex((p) => p.status === "CONFIRMED" && starts(p) > today);
    return {
      id, periods, current, no, group,
      renewal: chain.find(isWaiting) ?? null,
      upcoming: group === "dang-hoc" && ahead >= 0 ? { no: ahead + 1, startDate: periods[ahead].startDate! } : null,
      unsettled: periods.flatMap((p, k) => (k + 1 < no && !isClosed(p) ? [k + 1] : [])),
      next: periods.flatMap((p) => p.nextSession ?? []).sort((a, b) => a.startAt.localeCompare(b.startAt))[0] ?? null,
      color: (i % 6) + 1,
    };
  });
}

/** Everything that is not a period of a course: what waits, and what came to nothing. Newest first, as the API gives them. */
export const requestsOf = (plans: readonly PlanCard[]) => ({ waiting: plans.filter(isWaiting), history: plans.filter(cameToNothing) });

/** A course that goes on is not "sắp bắt đầu" because its next period is. */
export const courseLabel = (c: Course, role: Role, now: number): [string, Tone] =>
  c.group === "dang-hoc" && c.current.status === "CONFIRMED" ? [role === "LEARNER" ? "Đang học" : "Đang dạy", "info"] : planLabel(c.current, role, now);

/** Who this is about: the tutor, or for the tutor the one who studies. */
export function personOf(partner: Partner, role: Role): string {
  if (role === "LEARNER") return partner.name ?? "Gia sư";
  const { learner } = partner;
  const name = (learner?.kind === "CHILD" ? learner.studentName ?? (partner.name && `Con của ${partner.name}`) : partner.name) ?? "Học sinh";
  return learner?.grade ? `${name} · lớp ${learner.grade}` : name;
}
/** One learner among others in a list: older plans have no name, so the code tells them apart. */
export const learnerTag = (p: PlanCard) => (p.partner.name || p.partner.learner?.studentName ? personOf(p.partner, "TUTOR") : `Học sinh #${shortId(p.learnerId)}`);
/** The account holder, when somebody else studies. */
export const guardianOf = (partner: Partner) => (partner.learner?.kind === "CHILD" && partner.learner.studentName ? partner.name : null);

/** "T2, T4 18:00–20:00; T7 08:00–10:00" */
export const weekText = (weekly: PlanCard["weekly"]) =>
  wishedGroups(weekly.map(norm)).map((g) => `${g.days.map(shortDay).join(", ")} ${g.startTime}–${g.endTime}`).join("; ");

export type CourseFilter = { text: string; subject: string; mode: string };
/** subjectLevel: the subject in words, the way the card shows it. */
export function matches(c: Course, f: CourseFilter, subjectLevel: (p: PlanCard) => string): boolean {
  const { partner, mode, subjectCode } = c.current;
  const words = plain([subjectLevel(c.current), partner.name, partner.learner?.studentName, MODE_LABEL[mode]].filter(Boolean).join(" "));
  return (!f.subject || f.subject === subjectCode) && (!f.mode || f.mode === mode) && plain(f.text).split(/\s+/).every((w) => words.includes(w));
}
