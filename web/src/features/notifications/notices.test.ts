import assert from "node:assert/strict";
import { test } from "node:test";
import type { ExamView, GradingRow, LearnerHomeworkRow, MyTicket, Notice, Plan, Session, SlotChange } from "@/types/api";
import { bucketOf, groupNotices, markRead, mergeNotices, readable, refreshNotices, withNames } from "./notices.ts";
import { linkOf, liveTodos, reminderLinks, type Live } from "./todos.ts";

const notice = (id: string, type: string, refType: string | null, refId: string | null, createdAt = "2026-12-30T03:00:00Z"): Notice => ({ id, type, title: type, body: "", refType, refId, createdAt, readAt: null });
const NOW = Date.parse("2026-12-30T10:00:00+07:00");

test("stored times become readable, nothing else changes", () => {
  assert.equal(readable("Hạn 2026-12-28T22:47:17.918747865."), "Hạn 22:47 ngày 28/12/2026.");
  assert.equal(readable("Buổi 2026-12-26 08:00: bận"), "Buổi 08:00 ngày 26/12/2026: bận");
  assert.equal(readable("Từ 2027-01-13, Thứ 5"), "Từ 13/01/2027, Thứ 5");
  assert.equal(readable("lúc 2026-12-31T18:30:00Z"), "lúc 01:30 ngày 01/01/2027");
  assert.equal(readable("lúc 2026-12-31T18:30:00+07:00"), "lúc 18:30 ngày 31/12/2026");
  assert.equal(readable("Buổi 08:00 26/12/2026 → 09:00 27/12/2026"), "Buổi 08:00 ngày 26/12/2026 → 09:00 ngày 27/12/2026");
  for (const same of ["08:00 ngày 26/12/2026", "2026-02-30", "2026-13-01T10:00", "HD-2026-12-28-01", "https://x.vn/2026-12-28/a", "a?d=2026-12-28", "2026-12-28.pdf", "10000000-0000-0000-0000-000000000001", "150.000đ"]) {
    assert.equal(readable(same), same);
  }
});

test("a request names its subject instead of the codes", () => {
  const n = { ...notice("1", "PLAN_REQUESTED", "PLAN", "p"), body: "Có Học sinh gửi yêu cầu học TOAN LUYEN_THI." };
  assert.equal(withNames(n, (s, l) => `${s.toLowerCase()}/${l.toLowerCase()}`), "Có Học sinh gửi yêu cầu học toan/luyen_thi.");
  assert.equal(withNames({ ...n, type: "PLAN_REJECTED" }, () => "x"), n.body);
});

test("days are those of Vietnam", () => {
  assert.equal(bucketOf("2026-12-29T17:00:00Z", NOW), "Hôm nay"); // midnight there
  assert.equal(bucketOf("2026-12-29T16:59:59Z", NOW), "Hôm qua");
  assert.equal(bucketOf("2026-12-23T03:00:00Z", NOW), "7 ngày trước đây");
  assert.equal(bucketOf("2026-12-22T03:00:00Z", NOW), "Trước đó");
  assert.equal(bucketOf("2027-01-05T03:00:00Z", NOW), "Hôm nay");
});

test("groups: the same thing only", () => {
  const list = [
    notice("1", "SESSION_COMPLETED", "SESSION", "a"), notice("2", "SESSION_REMINDER", "SESSION", "b"), notice("3", "SESSION_REMINDER", "SESSION", "a"),
    notice("4", "PLAN_CONFIRMED", "PLAN", "p"), notice("5", "PAYMENT_RECEIVED", "PLAN", "p"), notice("6", "PLAN_PROPOSED", "PLAN", "p"), notice("7", "PAYMENT_RECEIVED", "PLAN", "p"),
    notice("8", "PLAN_PROPOSED", "PLAN", "q"), notice("9", "PAYOUT_DONE", "INCOME", null), notice("10", "PAYOUT_DONE", "INCOME", null), notice("11", "X", "TICKET", "t1"), notice("12", "X", "TICKET", "t2"),
  ];
  const groups = groupNotices(list);
  assert.deepEqual(groups.map((g) => g.notices.map((n) => n.id).join()), ["1,3", "2", "4,6", "5", "7", "8", "9", "10", "11", "12"]);
  assert.equal(new Set(groups.map((g) => g.key)).size, groups.length);
  assert.equal(groups.flatMap((g) => g.notices).length, list.length);
});

test("groups: one change of the weekly times is not another", () => {
  const slot = (id: string, what: string) => notice(id, `SLOT_CHANGE_${what}`, "PLAN", "p");
  const parts = (list: Notice[]) => groupNotices(list).map((g) => g.notices.map((n) => n.id).join());
  assert.deepEqual(parts([slot("5", "REQUESTED"), slot("4", "ACCEPTED"), slot("3", "PAYMENT"), slot("2", "REQUESTED"), slot("1", "DECLINED")]), ["5", "4,3,2", "1"]);
  assert.deepEqual(parts([slot("2", "REQUESTED"), slot("1", "REQUESTED")]), ["2", "1"]);
  const place = (id: string, what: string) => notice(id, `PLACE_CHANGE_${what}`, "PLAN", "p");
  assert.deepEqual(parts([place("4", "REQUESTED"), slot("3", "REQUESTED"), place("2", "EXPIRED"), place("1", "REQUESTED")]), ["4", "3", "2,1"]);
});

test("pages are put together without doubles", () => {
  const old = [notice("b", "T", null, null, "2026-12-30T02:00:00Z"), notice("a", "T", null, null, "2026-12-30T01:00:00Z")];
  const read = { ...old[0], readAt: "2026-12-30T03:00:00Z" };
  assert.deepEqual(mergeNotices(old, [notice("c", "T", null, null, "2026-12-30T01:00:00Z"), read]).map((n) => [n.id, !!n.readAt]), [["b", true], ["c", false], ["a", false]]);
});

const plan = (id: string, status: Plan["status"], more: Partial<Plan> = {}) => ({ id, status, learnerId: "l", tutorId: "t", holdExpiresAt: null, ...more }) as Plan;
const change = (more: Partial<SlotChange>) => ({ id: "c", planId: "on", requestedBy: "l", status: "PENDING", expiresAt: "2026-12-31T00:00:00Z", ...more }) as SlotChange;
const over = { id: "s", planId: "on", status: "COMPLETED_PENDING_CONFIRM", startAt: "2026-12-30T01:00:00Z", endAt: "2026-12-30T03:00:00Z", confirmDeadline: "2026-12-30T20:00:00Z", offerFrom: null } as Session;
const live: Live = {
  plans: [plan("held", "PROPOSED", { holdExpiresAt: "2026-12-30T12:00:00Z" }), plan("late", "PROPOSED", { holdExpiresAt: "2026-12-29T12:00:00Z" }), plan("new", "REQUESTED"), plan("on", "CONFIRMED")],
  sessions: [over, { ...over, id: "done", status: "CONFIRMED" }], changes: [change({})],
  tickets: [{ id: "k", code: "HT-1", subject: "x", status: "WAITING_USER" }, { id: "k2", status: "RESOLVED" }] as MyTicket[],
};

test("the to-do list goes by how things stand, not by notices", () => {
  assert.deepEqual(liveTodos(live, "LEARNER", NOW, () => "Toán").map((t) => t.key), ["PLAN:held", "SESSION:s", "TICKET:k"]);
  assert.deepEqual(liveTodos(live, "TUTOR", NOW, () => "Toán").map((t) => t.key), ["SLOT:c", "PLAN:new", "TICKET:k"]);
  const unpaid = { ...live, changes: [change({ status: "AWAITING_PAYMENT" })] };
  assert.equal(liveTodos(unpaid, "LEARNER", NOW, () => "Toán").find((t) => t.key === "SLOT:c")?.href, "/learner/plans/on/slot-changes/c");
  assert.equal(liveTodos(unpaid, "TUTOR", NOW, () => "Toán").some((t) => t.key === "SLOT:c"), false);
});

test("exams to do and essays to grade are on the to-do list", () => {
  const exam = (id: string, state: ExamView["state"], dueAt: string | null = null) => ({ exam: { id, title: id, dueAt }, attempt: { id: `${id}-2`, no: 2 }, state }) as ExamView;
  const none = { plans: [], sessions: [], changes: [], tickets: [] };
  const mine = [exam("later", "SCHEDULED"), exam("any", "OPEN"), exam("due", "OPEN", "2026-12-31T00:00:00Z"), exam("sent", "GRADING"), exam("missed", "MISSED")];
  assert.deepEqual(liveTodos({ ...none, exams: mine }, "LEARNER", NOW, () => "").map((t) => t.href), ["/learner/exams/due", "/learner/exams/any"]);
  assert.deepEqual(liveTodos({ ...none, exams: [exam("sent", "GRADING")] }, "TUTOR", NOW, () => "").map((t) => t.href), ["/tutor/exams/sent?luot=2"]);
});

test("homework to do, to correct and to mark is on the to-do list", () => {
  const none = { plans: [], sessions: [], changes: [], tickets: [] };
  const work = (id: string, patch: object) => ({ id, title: id, right: "NORMAL", progress: "NOT_STARTED", dueAt: null, redoDueAt: null, dueWaiting: false, acceptsLate: false, ...patch }) as LearnerHomeworkRow;
  const mine = [work("any", {}), work("sent", { progress: "SUBMITTED" }), work("over", { right: "NONE" }), work("redo", { right: "REDO", progress: "REDO", redoDueAt: "2026-12-31T00:00:00Z" })];
  assert.deepEqual(liveTodos({ ...none, homework: mine }, "LEARNER", NOW, () => "").map((t) => `${t.label} ${t.href}`), ["Sửa bài /learner/homework/redo", "Làm bài /learner/homework/any"]);
  const handed = [{ homeworkId: "h", no: 2, title: "Đạo hàm" } as GradingRow];
  assert.deepEqual(liveTodos({ ...none, toGrade: handed }, "TUTOR", NOW, () => "").map((t) => t.href), ["/tutor/homework/h/submissions/2"]);
  assert.equal(linkOf(notice("n", "MISTAKES_DUE", "MISTAKES", null), "LEARNER", NOW, null)?.href, "/learner/mistakes?trang-thai=DUE");
  assert.equal(linkOf(notice("n", "HOMEWORK_RETURNED", "HOMEWORK", "h"), "LEARNER", NOW, null)?.href, "/learner/homework/h");
});

test("a notice asks to pay or answer only while that is still open", () => {
  const go = (type: string, refType: string | null, refId: string | null, role: "LEARNER" | "TUTOR" = "LEARNER", now: Live | null = live) => {
    const link = linkOf(notice("n", type, refType, refId), role, NOW, now);
    return link && `${link.label} ${link.href}${link.act ? " !" : ""}`;
  };
  assert.equal(go("PLAN_PROPOSED", "PLAN", "held"), "Thanh toán ngay /learner/plans/held/payment !");
  const verifying = { ...live, plans: live.plans.map((p) => ({ ...p, lastPayment: "verifying" as const })) };
  const unknown = { ...live, plans: live.plans.map((p) => ({ ...p, lastPayment: "unknown" as const })) };
  for (const now of [verifying, unknown]) assert.equal(go("PLAN_PROPOSED", "PLAN", "held", "LEARNER", now), "Xem thanh toán /learner/plans/held/payment !");
  const texts = (l: Live) => liveTodos(l, "LEARNER", NOW, () => "Toán").map((t) => t.text).join();
  assert.match(texts(unknown), /Kiểm tra thanh toán/);
  assert.match(texts(verifying), /Chờ xác minh thanh toán/);
  assert.equal(go("PLAN_PROPOSED", "PLAN", "late"), "Xem kế hoạch /learner/plans/late");
  assert.equal(go("PLAN_PROPOSED", "PLAN", "on"), "Xem kế hoạch /learner/plans/on");
  assert.equal(go("PLAN_PROPOSED", "PLAN", "held", "LEARNER", null), "Xem kế hoạch /learner/plans/held");
  assert.equal(go("PLAN_REQUESTED", "PLAN", "new", "TUTOR"), "Trả lời yêu cầu /tutor/plans/new !");
  assert.equal(go("SLOT_CHANGE_REQUESTED", "PLAN", "on", "TUTOR"), "Trả lời đề nghị /tutor/plans/on !");
  assert.equal(go("SLOT_CHANGE_REQUESTED", "PLAN", "on"), "Xem kế hoạch /learner/plans/on");
  assert.equal(go("PAYMENT_REFUNDED", "PLAN", "on"), "Xem thanh toán /learner/plans/on/payment");
  assert.equal(go("SESSION_COMPLETED", "SESSION", "s"), "Xác nhận buổi học /learner/sessions/s !");
  assert.equal(go("SESSION_COMPLETED", "SESSION", "done"), "Xem buổi học /learner/sessions/done");
  assert.equal(go("TRIAL_REQUESTED", "TRIAL", "x", "TUTOR"), "Xem buổi học thử /tutor/trials/x");
  assert.equal(go("PAYOUT_DONE", "INCOME", null, "TUTOR"), "Xem thu nhập /tutor/income");
  assert.equal(go("X", "INCOME", null), null);
  assert.equal(go("REVISION_REJECTED", "TUTOR_PROFILE", null, "TUTOR"), "Xem hồ sơ /tutor/profile");
  assert.equal(go("SUBJECT_REJECTED", "TEACHING_PROFILE", null, "TUTOR"), "Xem hồ sơ giảng dạy /tutor/teaching-profile");
  assert.equal(go("SUBJECT_REJECTED", "TEACHING_PROFILE", null), null);
  assert.equal(go("LEARNER_STRIKE", null, null), null);
});

test("a reminder opens the classroom only while the lesson is still to come and the door is open", () => {
  const next = { ...over, id: "next", status: "SCHEDULED", mode: "ONLINE", meetLink: "https://meet.example/x", startAt: "2026-12-30T03:10:00Z", endAt: "2026-12-30T05:00:00Z", disputeReason: null, absentNote: null } as Session;
  const of = (s: Session, type = "SESSION_REMINDER", now = NOW) => reminderLinks(notice("n", type, "SESSION", "next"), "LEARNER", now, { ...live, sessions: [s] });
  assert.deepEqual(of(next), { room: "https://meet.example/x", support: "/learner/support?plan=on&session=next" });
  assert.equal(of(next, "SESSION_REMINDER", NOW - 20 * 60_000)?.room, null); // 30 minutes before: not open yet
  assert.equal(of({ ...next, mode: "OFFLINE", meetLink: null })?.room, null);
  assert.equal(of({ ...next, status: "CANCELLED" }), null);
  assert.equal(of(next, "SESSION_COMPLETED"), null);
});

test("marking reads only what was there when it was asked for", () => {
  const [b, a] = [notice("b", "T", null, null), { ...notice("a", "T", null, null), readAt: "x" }];
  const sent = new Set([b, a].map((n) => n.id));
  const list = markRead([notice("new", "T", null, null), b, a], sent, NOW); // "new" came in before the answer
  assert.deepEqual(list.map((n) => n.readAt), [null, new Date(NOW).toISOString(), "x"]);
});

test("asking the first page again keeps the loaded ones and what is known to be read", () => {
  const at = (id: string, hour: number, readAt: string | null = null) => ({ ...notice(id, "T", null, null, `2026-12-30T0${hour}:00:00Z`), readAt });
  const list = [at("d", 4), at("c", 3, "x"), at("b", 2), at("a", 1)];
  const now = NOW;
  const show = (r: Notice[] | null) => r?.map((n) => n.id + (n.readAt ? "+" : "-")).join(" ");
  // d was read elsewhere; c was read here after this page was asked for.
  assert.equal(show(refreshNotices(list, [at("e", 5), at("d", 4, "y"), at("c", 3)], { unreadOnly: false, allRead: false, full: true, now })), "e- d+ c+ b- a-");
  // Unread ones only: d is missing within reach of the page, a is beyond it.
  assert.equal(show(refreshNotices(list, [at("e", 5), at("b", 2)], { unreadOnly: true, allRead: false, full: true, now })), "e- d+ c+ b- a-");
  assert.equal(show(refreshNotices(list, [at("e", 5), at("b", 2)], { unreadOnly: true, allRead: false, full: false, now })), "e- d+ c+ b- a+");
  assert.equal(show(refreshNotices(list, [at("d", 4, "y")], { unreadOnly: false, allRead: true, full: true, now })), "d+ c+ b+ a+");
  // A whole page of new ones: some between them and the list may be missing.
  assert.equal(refreshNotices(list, [at("g", 7), at("f", 6)], { unreadOnly: false, allRead: false, full: true, now }), null);
});

test("a notice about material opens the materials of that class on both sides", () => {
  const about = { id: "1", type: "MATERIAL_RELEASED", title: "", body: "", refType: "MATERIAL", refId: "p1", createdAt: "2027-01-02T00:00:00Z", readAt: null };
  assert.equal(linkOf(about, "LEARNER", 0, null)?.href, "/learner/plans/p1?tab=tai-lieu");
  assert.equal(linkOf(about, "TUTOR", 0, null)?.href, "/tutor/plans/p1?tab=tai-lieu");
});
