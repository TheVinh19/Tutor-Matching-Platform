import assert from "node:assert/strict";
import { test } from "node:test";
import { planLabel } from "../../config/labels.ts";
import type { PlanCard, PlanStatus } from "@/types/api";
import { courseLabel, coursesOf, guardianOf, learnerTag, matches, personOf, requestsOf, turnText, weekText, type Course } from "./courses.ts";

const NOW = Date.parse("2026-12-31T09:00:00+07:00");
const past = "2026-12-01";
const future = "2027-01-26";

function plan(id: string, status: PlanStatus, more: Partial<PlanCard> = {}): PlanCard {
  const paid = !["REQUESTED", "PROPOSED", "REJECTED", "CANCELLED", "EXPIRED"].includes(status);
  return {
    id, learnerId: "l", tutorId: "t", subjectCode: "TOAN", levelCode: "THPT", mode: "ONLINE", note: "", status, paymentStatus: null, rejectReason: null, startDate: past, endDate: null,
    holdExpiresAt: null, meetLink: null, createdAt: "2026-11-01T00:00:00Z", proposedAt: null, confirmedAt: paid ? "2026-11-02T00:00:00Z" : null, closedAt: null, sessionsPerWeek: null, weeks: null,
    renewedFrom: null, renewalQualifiedAt: null, courseId: paid ? id : null, partner: { id: "t", name: null, avatarUrl: null, learner: null }, sessionCounts: {}, weekly: [], nextSession: null, placeId: null, place: null, reviewsOpen: true, ...more,
  };
}
const renewal = (id: string, of: string, status: PlanStatus, more: Partial<PlanCard> = {}) => plan(id, status, { renewedFrom: of, courseId: "p1", ...more });
const only = (...plans: PlanCard[]): Course => { const all = coursesOf(plans, NOW); assert.equal(all.length, 1); return all[0]; };

test("every state has one place and its own words for each role", () => {
  const rows: [PlanCard, "waiting" | "history" | Course["group"], string, string][] = [
    [plan("a", "REQUESTED"), "waiting", "Chờ gia sư phản hồi", "Chờ bạn trả lời"],
    [plan("a", "PROPOSED", { holdExpiresAt: "2026-12-31T10:00:00+07:00" }), "waiting", "Chờ bạn thanh toán", "Chờ học sinh thanh toán"],
    [plan("a", "PROPOSED", { holdExpiresAt: "2026-12-31T09:00:00+07:00" }), "waiting", "Hết giờ thanh toán, đang cập nhật kết quả", "Đang chờ kết quả thanh toán"],
    [plan("a", "EXPIRED"), "history", "Hết hạn giữ chỗ", "Hết hạn giữ chỗ"],
    [plan("a", "REJECTED"), "history", "Gia sư từ chối", "Bạn đã từ chối"],
    [plan("a", "CANCELLED"), "history", "Bạn đã hủy", "Học sinh đã hủy"],
    [plan("a", "CONFIRMED"), "dang-hoc", "Đang học", "Đang dạy"],
    [plan("a", "CONFIRMED", { startDate: "2026-12-31" }), "dang-hoc", "Đang học", "Đang dạy"],
    [plan("a", "CONFIRMED", { startDate: "2027-01-01" }), "sap-bat-dau", "Sắp bắt đầu", "Sắp bắt đầu"],
    [plan("a", "HET_KY_CON_NGHIA_VU"), "dang-hoc", "Còn việc cần xử lý", "Còn việc cần xử lý"],
    [plan("a", "HOAN_TAT_NGHIA_VU"), "da-ket-thuc", "Đã hoàn thành", "Đã hoàn thành"],
    [plan("a", "KET_THUC_CO_HOAN_MOT_PHAN"), "da-ket-thuc", "Đã kết thúc, có hoàn tiền", "Đã kết thúc, có hoàn tiền"],
  ];
  for (const [p, place, learner, tutor] of rows) {
    const { waiting, history } = requestsOf([p]);
    const [course] = coursesOf([p], NOW);
    assert.equal(waiting.length ? "waiting" : history.length ? "history" : course.group, place, p.status);
    assert.equal(waiting.length + history.length + coursesOf([p], NOW).length, 1, "in one place only");
    assert.deepEqual([planLabel(p, "LEARNER", NOW)[0], planLabel(p, "TUTOR", NOW)[0]], [learner, tutor]);
    if (course) assert.deepEqual([courseLabel(course, "LEARNER", NOW)[0], courseLabel(course, "TUTOR", NOW)[0]], [learner, tutor]);
  }
});

test("three periods are one course at its running period, whatever order they come in", () => {
  const c = only(renewal("p3", "p2", "CONFIRMED"), plan("p1", "HOAN_TAT_NGHIA_VU", { startDate: "2026-06-01" }), renewal("p2", "p1", "HOAN_TAT_NGHIA_VU", { startDate: "2026-09-01" }));
  assert.deepEqual([c.id, c.no, c.current.id, c.periods.map((p) => p.id), c.group], ["p1", 3, "p3", ["p1", "p2", "p3"], "dang-hoc"]);
});

test("the same people and subject asked for on their own stay two courses", () => {
  assert.deepEqual(coursesOf([plan("b", "CONFIRMED"), plan("a", "CONFIRMED")], NOW).map((c) => c.id), ["a", "b"]);
});

test("an old period with a makeup left does not hide the running one", () => {
  const c = only(renewal("p2", "p1", "CONFIRMED"), plan("p1", "HET_KY_CON_NGHIA_VU", { startDate: "2026-10-01" }));
  assert.deepEqual([c.no, c.unsettled, courseLabel(c, "TUTOR", NOW)[0]], [2, [1], "Đang dạy"]);
});

test("a renewal in every state", () => {
  const first = plan("p1", "CONFIRMED");
  assert.equal(only(renewal("p2", "p1", "REQUESTED"), first).renewal?.id, "p2");
  assert.equal(only(renewal("p2", "p1", "PROPOSED"), first).renewal?.id, "p2");
  for (const status of ["REJECTED", "CANCELLED", "EXPIRED"] as const) {
    const all = [renewal("p2", "p1", status), first];
    assert.deepEqual([only(...all).renewal, only(...all).periods.length, requestsOf(all).history.map((p) => p.id)], [null, 1, ["p2"]]);
  }
  // Paid, not begun: the course goes on, with the old period on the card while it runs and the new one after that.
  const paid = renewal("p2", "p1", "CONFIRMED", { startDate: future });
  const running = only(paid, first);
  assert.deepEqual([running.no, running.group, running.upcoming], [1, "dang-hoc", { no: 2, startDate: future }]);
  const between = only(paid, plan("p1", "HOAN_TAT_NGHIA_VU"));
  assert.deepEqual([between.no, between.group, courseLabel(between, "LEARNER", NOW)[0]], [2, "dang-hoc", "Đang học"]);
  // Asked for after the end: over until it is paid.
  assert.equal(only(renewal("p2", "p1", "PROPOSED"), plan("p1", "HOAN_TAT_NGHIA_VU")).group, "da-ket-thuc");
  // A second try after a refusal follows the period, not the refusal.
  assert.deepEqual(only(renewal("p3", "p1", "CONFIRMED"), renewal("p2", "p1", "REJECTED"), plan("p1", "HOAN_TAT_NGHIA_VU")).periods.map((p) => p.id), ["p1", "p3"]);
});

test("a new course keeps the colors of the others", () => {
  const paidOn = (id: string, day: string) => plan(id, "CONFIRMED", { confirmedAt: `2026-${day}T00:00:00Z` });
  const old = [paidOn("b", "10-01"), paidOn("a", "11-01")];
  const color = (plans: PlanCard[]) => Object.fromEntries(coursesOf(plans, NOW).map((c) => [c.id, c.color]));
  assert.deepEqual(color(old), { b: 1, a: 2 });
  assert.deepEqual(color([paidOn("0", "12-01"), ...old]), { b: 1, a: 2, 0: 3 });
  assert.equal(coursesOf(Array.from({ length: 7 }, (_, i) => paidOn(`p${i}`, `11-0${i + 1}`)), NOW)[6].color, 1);
});

test("names: the one who studies for the tutor, nobody is guessed", () => {
  const partner = (learner: Partial<NonNullable<PlanCard["partner"]["learner"]>> | null, name: string | null = "Nguyễn Thị Hoa") =>
    ({ id: "l", name, avatarUrl: null, learner: learner && { kind: null, studentName: null, grade: null, goal: null, area: null, ...learner } });
  assert.equal(personOf(partner({ kind: "CHILD", studentName: "An", grade: 8 }), "TUTOR"), "An · lớp 8");
  assert.equal(guardianOf(partner({ kind: "CHILD", studentName: "An" })), "Nguyễn Thị Hoa");
  assert.equal(personOf(partner({ kind: "CHILD" }), "TUTOR"), "Con của Nguyễn Thị Hoa");
  assert.equal(guardianOf(partner({ kind: "CHILD" })), null);
  assert.equal(personOf(partner({ kind: "SELF", grade: 11 }), "TUTOR"), "Nguyễn Thị Hoa · lớp 11");
  assert.equal(personOf(partner({}, null), "TUTOR"), "Học sinh");
  assert.equal(personOf(partner(null, null), "LEARNER"), "Gia sư");
  const tag = (p: PlanCard["partner"]) => learnerTag({ partner: p, learnerId: "00000000-0000-0000-0000-000000000004" } as PlanCard);
  assert.deepEqual([tag(partner({ grade: 11 })), tag(partner({ kind: "CHILD", studentName: "An" }, null)), tag(partner(null, null))], ["Nguyễn Thị Hoa · lớp 11", "An", "Học sinh #00000004"]);
});

test("search ignores accents and needs every word", () => {
  const [c] = coursesOf([plan("a", "CONFIRMED", { partner: { id: "t", name: "Trần Thị Bình", avatarUrl: null, learner: null } })], NOW);
  const found = (text: string, more = {}) => matches(c, { text, subject: "", mode: "", ...more }, () => "Toán THPT");
  assert.deepEqual([found(""), found("binh toan"), found("Bình lý"), found("", { mode: "OFFLINE" }), found("", { subject: "TOAN" })], [true, true, false, false, true]);
});

test("weekly times in one line", () => {
  const at = (dayOfWeek: number, startTime: string) => ({ dayOfWeek, startTime });
  assert.equal(weekText([at(2, "18:00:00"), at(4, "18:00:00"), at(7, "08:00:00")]), "T3, T5 18:00–20:00; CN 08:00–10:00");
  assert.equal(weekText([]), "");
});

test("a request says whose turn it is, with a deadline only when there is one", () => {
  const held = plan("a", "PROPOSED", { holdExpiresAt: "2026-12-31T14:00:00+07:00" });
  assert.match(turnText(plan("a", "REQUESTED"), "LEARNER", NOW)!, /^Đến lượt gia sư/);
  assert.match(turnText(plan("a", "REQUESTED"), "TUTOR", NOW)!, /^Đến lượt bạn/);
  assert.match(turnText(held, "LEARNER", NOW)!, /^Đến lượt bạn: thanh toán để chốt lịch, còn 5 giờ/);
  assert.match(turnText({ ...held, lastPayment: "verifying" }, "LEARNER", NOW)!, /không trả lại/);
  assert.match(turnText(held, "TUTOR", NOW)!, /^Đến lượt học sinh/);
  for (const p of [plan("a", "PROPOSED", { holdExpiresAt: "2026-12-31T09:00:00+07:00" }), plan("a", "EXPIRED"), plan("a", "CONFIRMED")]) assert.equal(turnText(p, "LEARNER", NOW), null);
});
