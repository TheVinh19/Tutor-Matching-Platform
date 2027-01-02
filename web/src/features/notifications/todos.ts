import { mayUrge, type LastPayment } from "../booking/last-payment.ts";
import { deadlineOf, isOpen } from "../coursework/homework/homework-state.ts";
import { UNSETTLED, actionsOf, todoOf, type Role } from "../booking/plan/session-state.ts";
import type { ExamView, GradingRow, LearnerHomeworkRow, MyTicket, Notice, PlaceChange, Plan, Session, SessionStatus, SlotChange } from "@/types/api";

type PlanNow = Plan & { lastPayment?: LastPayment };
/** How things stand now, whatever an old notice says. */
export type Live = { plans: PlanNow[]; sessions: Session[]; changes: SlotChange[]; moves?: PlaceChange[]; tickets: MyTicket[]; /** Of a learner all of them, of a tutor those with essays to grade. */ exams?: ExamView[]; homework?: LearnerHomeworkRow[]; /** Of a tutor: handed in, not returned. */ toGrade?: GradingRow[] };
export type Link = { href: string; label: string };
/** after: what happens when the deadline passes. */
export type LiveTodo = Link & { key: string; text: string; deadline: string | null; after?: string };

const SESSION_LABEL: Partial<Record<SessionStatus, string>> = {
  COMPLETED_PENDING_CONFIRM: "Xác nhận buổi học", LEARNER_ABSENT_PENDING: "Trả lời", IN_PROGRESS: "Kết thúc buổi học", DISPUTED: "Nộp bằng chứng", TUTOR_ABSENT_REPORTED: "Nộp bằng chứng",
};
const baseOf = (role: Role) => (role === "TUTOR" ? "/tutor" : "/learner");
const sessionLabel = (s: Session, role: Role) => (UNSETTLED.includes(s.status) ? "Xếp lịch mới" : role === "TUTOR" && s.reportDue ? "Nộp báo cáo" : SESSION_LABEL[s.status] ?? "Xem buổi học");
const asked = (c: SlotChange, plan: Plan | undefined): Role | null => (!plan ? null : c.requestedBy === plan.learnerId ? "LEARNER" : "TUTOR");
const changeLink = (c: SlotChange, plan: Plan | undefined, role: Role, now: number): Link | null => {
  if (Date.parse(c.expiresAt) <= now) return null;
  if (c.status === "AWAITING_PAYMENT") return role === "LEARNER" ? { href: `/learner/plans/${c.planId}/slot-changes/${c.id}`, label: "Đóng phần chênh" } : null;
  return c.status === "PENDING" && plan && asked(c, plan) !== role ? { href: `${baseOf(role)}/plans/${c.planId}`, label: "Trả lời đề nghị" } : null;
};
/** Only the learner asks for another place, so only the tutor answers. */
const moveLink = (c: PlaceChange, role: Role, now: number): Link | null =>
  role === "TUTOR" && c.status === "PENDING" && Date.parse(c.expiresAt) > now ? { href: `/tutor/plans/${c.planId}`, label: "Trả lời đề nghị" } : null;
const planLink = (p: PlanNow, role: Role, now: number): Link | null =>
  role === "LEARNER" && p.status === "PROPOSED" && p.holdExpiresAt && Date.parse(p.holdExpiresAt) > now ? { href: `/learner/plans/${p.id}/payment`, label: mayUrge(p) ? "Thanh toán ngay" : "Xem thanh toán" }
    : role === "TUTOR" && p.status === "REQUESTED" ? { href: `/tutor/plans/${p.id}`, label: "Trả lời yêu cầu" } : null;

/** Everything that waits for this person, the nearest deadline first. */
export function liveTodos(live: Live, role: Role, now: number, name: (p: Plan) => string): LiveTodo[] {
  const base = baseOf(role);
  const planOf = (id: string) => live.plans.find((p) => p.id === id);
  const todos: LiveTodo[] = [];
  for (const p of live.plans) {
    const link = planLink(p, role, now);
    if (link) {
      todos.push({ ...link, key: `PLAN:${p.id}`, text: role === "LEARNER" ? `${mayUrge(p) ? "Thanh toán để chốt lịch" : p.lastPayment === "verifying" ? "Chờ xác minh thanh toán" : "Kiểm tra thanh toán"} ${name(p)}` : `Trả lời yêu cầu học ${name(p)}`, deadline: role === "LEARNER" ? p.holdExpiresAt : null,
        after: role === "LEARNER" ? "Quá hạn thì lịch đang giữ được trả lại." : undefined });
    }
  }
  for (const c of live.changes) {
    const plan = planOf(c.planId);
    const link = changeLink(c, plan, role, now);
    if (link) todos.push({ ...link, key: `SLOT:${c.id}`, text: `${c.status === "PENDING" ? "Trả lời đề nghị đổi giờ học" : "Đóng phần chênh để đổi giờ học"}${plan ? ` ${name(plan)}` : ""}`, deadline: c.expiresAt, after: "Quá hạn thì giữ lịch cũ." });
  }
  for (const c of live.moves ?? []) {
    const plan = planOf(c.planId);
    const link = moveLink(c, role, now);
    if (link) todos.push({ ...link, key: `PLACE:${c.id}`, text: `Trả lời đề nghị đổi địa điểm học${plan ? ` ${name(plan)}` : ""}`, deadline: c.expiresAt, after: "Quá hạn thì học ở nơi cũ." });
  }
  for (const s of live.sessions) {
    const todo = todoOf(s, role, now);
    if (todo?.mine) todos.push({ key: `SESSION:${s.id}`, text: todo.text, deadline: todo.deadline, after: todo.after, href: `${base}/sessions/${s.id}`, label: sessionLabel(s, role) });
  }
  for (const t of live.tickets) {
    if (t.status === "WAITING_USER") todos.push({ key: `TICKET:${t.id}`, text: `Trả lời yêu cầu hỗ trợ ${t.code}: ${t.subject}`, deadline: null, href: `${base}/support/${t.id}`, label: "Trả lời" });
  }
  for (const { exam, attempt, state } of live.exams ?? []) {
    const todo = { key: `EXAM:${exam.id}`, href: `${base}/exams/${exam.id}` };
    if (role === "TUTOR") { if (state === "GRADING") todos.push({ key: `EXAM:${attempt?.id}`, href: `${todo.href}?luot=${attempt?.no}`, text: `Chấm bài "${exam.title}"`, deadline: null, label: "Chấm bài" }); }
    else if (state === "IN_PROGRESS") todos.push({ ...todo, text: `Làm tiếp bài "${exam.title}"`, deadline: attempt?.deadlineAt ?? null, after: "Hết giờ bài tự nộp.", label: "Làm tiếp" });
    else if (state === "OPEN") todos.push({ ...todo, text: `Làm bài "${exam.title}"`, deadline: exam.dueAt, label: "Làm bài" });
  }
  for (const h of (role === "LEARNER" && live.homework || []).filter(isOpen)) {
    const redo = h.right === "REDO";
    todos.push({ key: `HOMEWORK:${h.id}`, text: `${redo ? "Sửa bài tập" : "Làm bài tập"} "${h.title}"`, deadline: deadlineOf(h), after: h.acceptsLate ? "Nộp sau hạn được ghi là nộp muộn." : undefined, href: `${base}/homework/${h.id}`, label: redo ? "Sửa bài" : h.progress === "IN_PROGRESS" ? "Làm tiếp" : "Làm bài" });
  }
  for (const r of live.toGrade ?? []) todos.push({ key: `HOMEWORK:${r.homeworkId}:${r.no}`, text: `Chấm bài tập "${r.title}"`, deadline: null, href: `${base}/homework/${r.homeworkId}/submissions/${r.no}`, label: "Chấm bài" });
  const at = (t: LiveTodo) => (t.deadline ? Date.parse(t.deadline) : Infinity);
  return todos.sort((a, b) => (at(a) === at(b) ? 0 : at(a) - at(b)));
}

/** What a reminder offers next to the lesson's page: the classroom while it is open to this person, and help about this lesson. */
export function reminderLinks(n: Notice, role: Role, now: number, live: Live | null): { room: string | null; support: string } | null {
  const s = n.type === "SESSION_REMINDER" ? live?.sessions.find((x) => x.id === n.refId) : undefined;
  if (!s || s.status !== "SCHEDULED" && s.status !== "IN_PROGRESS") return null;
  return { room: actionsOf(s, role, now).main.includes("join") ? s.meetLink : null, support: `${baseOf(role)}/support?plan=${s.planId}&session=${s.id}` };
}

/** Where a notice leads. It asks for an action only while that action is still open; live is null until it is known. */
export function linkOf(n: Notice, role: Role, now: number, live: Live | null): (Link & { act: boolean }) | null {
  const base = baseOf(role);
  const see = (href: string, label: string) => ({ href, label, act: false });
  const id = n.refId;
  if (n.refType === "INCOME") return role === "TUTOR" ? see("/tutor/income", "Xem thu nhập") : null;
  if (n.refType === "PROFILE") return see(role === "TUTOR" ? "/tutor/profile?tab=nhan-tien" : "/learner/profile?tab=thanh-toan", "Xem tài khoản nhận tiền");
  // What an admin decided about a tutor: an edit shows on the profile page, everything else is reviewed on the teaching page.
  if (n.refType === "TUTOR_PROFILE") return role === "TUTOR" ? see("/tutor/profile", "Xem hồ sơ") : null;
  if (n.refType === "TEACHING_PROFILE") return role === "TUTOR" ? see("/tutor/teaching-profile", "Xem hồ sơ giảng dạy") : null;
  if (n.refType === "MISTAKES") return see("/learner/mistakes?trang-thai=DUE", "Xem câu cần ôn");
  if (!id) return null;
  switch (n.refType) {
    case "PLAN": {
      if (role === "LEARNER" && /^(PAYMENT|REFUND)_/.test(n.type)) return see(`/learner/plans/${id}/payment`, "Xem thanh toán");
      const plan = live?.plans.find((p) => p.id === id);
      const change = n.type.startsWith("SLOT_CHANGE_") ? live?.changes.find((c) => c.planId === id) : undefined;
      const move = n.type.startsWith("PLACE_CHANGE_") ? live?.moves?.find((c) => c.planId === id) : undefined;
      const link = change ? changeLink(change, plan, role, now) : move ? moveLink(move, role, now) : plan && n.type.startsWith("PLAN_") ? planLink(plan, role, now) : null;
      return link ? { ...link, act: true } : see(`${base}/plans/${id}`, "Xem kế hoạch");
    }
    case "SESSION": {
      const s = live?.sessions.find((x) => x.id === id);
      // A lesson that never began can be reported, but this may be the reminder of it: no push.
      const act = !!s && s.status !== "SCHEDULED" && !!todoOf(s, role, now)?.mine;
      return { href: `${base}/sessions/${id}`, label: act ? sessionLabel(s, role) : "Xem buổi học", act };
    }
    case "TRIAL": return see(`${base}/trials/${id}`, "Xem buổi học thử");
    case "EXAM": return see(`${base}/exams/${id}`, "Xem bài kiểm tra");
    case "PROGRESS": return see(`${base}/plans/${id}/progress`, "Xem báo cáo");
    case "MATERIAL": return see(`${base}/plans/${id}?tab=tai-lieu`, "Xem tài liệu");
    case "HOMEWORK": return see(`${base}/homework/${id}`, "Xem bài tập");
    case "TICKET": return see(`${base}/support/${id}`, "Xem hội thoại");
    case "CASE": return see(`${base}/cases/${id}`, "Xem vụ việc");
    default: return null;
  }
}
