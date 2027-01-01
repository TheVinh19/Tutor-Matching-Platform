import assert from "node:assert/strict";
import { test } from "node:test";
import { addDays } from "../../../lib/week.ts";
import type { AttendanceMark, Session, SessionStatus, SlotChange } from "@/types/api";
import { exceptionsOf } from "./exceptions.ts";
import { mayMark, mayNote, phaseOf } from "./session-phase.ts";
import { notesNeeded, reportTimes } from "./report-rules.ts";
import { earlierTimes, movedFrom, pendingChangeOf, shapeOf, weeksOf, wishedGroups } from "./schedule.ts";
import { actionsOf, addCounts, nextSession, openAtFirst, opensText, progressFrom, progressOf, todoOf, whenText } from "./session-state.ts";

let serial = 0;
function session(date: string, time = "11:00", status: SessionStatus = "SCHEDULED", more: Partial<Session> = {}): Session {
  const startAt = new Date(`${date}T${time}:00+07:00`);
  return {
    id: `s${String(++serial).padStart(4, "0")}`, planId: "p", tutorId: "t", learnerId: "l", startAt: startAt.toISOString(), endAt: new Date(startAt.getTime() + 7_200_000).toISOString(), status,
    meetLink: "https://meet.example/x", cancelReason: null, cancelledBy: null, cancelledAt: null, completedAt: null, confirmDeadline: null, confirmedAt: null, autoConfirmed: false,
    disputeReason: null, offerFrom: null, offerTo: null, mode: "ONLINE", startedAt: null, lateMinutes: null, earlyEndBy: null, earlyEndNote: null, absentNote: null, absentDeadline: null,
    cancelDeadline: null, price: null, placeId: null, checking: false, reportedMinutes: null, reportDue: false, refundMinutes: null, ...more,
  };
}
/** dates: of the first week. */
const weekly = (dates: string[], weeks: number, time = "11:00") => Array.from({ length: weeks }, (_, w) => dates.map((d) => session(addDays(d, w * 7), time))).flat();
const lines = (sessions: Session[], ...rest: [Parameters<typeof shapeOf>[1]?, Parameters<typeof shapeOf>[2]?, boolean?]) =>
  shapeOf(sessions, rest[0] ?? [], rest[1], rest[2]).groups.map((g) => `${g.days.join(",")} ${g.startTime}-${g.endTime} x${g.count}`);
const at = (text: string) => Date.parse(`${text}:00+07:00`);

test("weekly times: one, two and three a week, over a month and a year", () => {
  assert.deepEqual(lines(weekly(["2026-12-30"], 4)), ["3 11:00-13:00 x4"]);
  const two = weekly(["2026-12-30", "2027-01-01"], 4);
  assert.deepEqual(lines(two), ["3,5 11:00-13:00 x8"]);
  const shape = shapeOf(two, []);
  assert.deepEqual([shape.first, shape.last, shape.minutes], [two[0].startAt, two[7].startAt, 120]);
  assert.deepEqual(lines(weekly(["2026-12-28", "2026-12-30", "2027-01-01"], 12)), ["1,3,5 11:00-13:00 x36"]);
});

test("weekly times: other hours are other lines, Monday first, Sunday last", () => {
  const all = [...weekly(["2027-01-03"], 2, "08:00"), ...weekly(["2026-12-30"], 2, "19:00"), ...weekly(["2026-12-28"], 2, "19:00")];
  assert.deepEqual(lines(all), ["1,3 19:00-21:00 x4", "7 08:00-10:00 x2"]);
});

test("a single session is weekly only when it was asked for", () => {
  const one = [session("2026-12-30")];
  assert.deepEqual([lines(one), shapeOf(one, []).odd.length], [[], 1]);
  assert.deepEqual(lines(one, [{ dayOfWeek: 3, startTime: "11:00", endTime: "13:00" }]), ["3 11:00-13:00 x1"]);
  assert.deepEqual(wishedGroups([{ dayOfWeek: 5, startTime: "11:00", endTime: "13:00" }, { dayOfWeek: 3, startTime: "11:00", endTime: "13:00" }]),
    [{ days: [3, 5], startTime: "11:00", endTime: "13:00" }]);
});

test("a moved session counts for its old weekly time and shows where it went", () => {
  const all = weekly(["2026-12-30", "2027-01-01"], 4);
  const [first, , third] = all;
  const was = { first: first.startAt, third: third.startAt };
  const move = (s: Session, date: string, time: string) => { const to = session(date, time); s.startAt = to.startAt; s.endAt = to.endAt; };
  move(first, "2026-12-31", "14:00"); // the same week
  move(third, "2027-01-12", "08:00"); // the next one
  const moves = [
    { sessionId: first.id, fromStart: was.first, movedAt: "2026-12-29T00:00:00Z" }, { sessionId: third.id, fromStart: was.third, movedAt: "2026-12-29T00:00:00Z" },
    { sessionId: third.id, fromStart: "2027-01-07T01:00:00Z", movedAt: "2026-12-30T00:00:00Z" }, // moved twice: the first place counts
  ];
  assert.deepEqual(lines(all, [], moves), ["3,5 11:00-13:00 x8"]);
  assert.deepEqual(exceptionsOf(all, moves, "ONLINE").map((e) => [e.session.id, e.was]), [[first.id, was.first], [third.id, was.third]]);
  assert.deepEqual(weeksOf(all, "2026-12-30").map((w) => [w.no, w.sessions.length]), [[1, 2], [2, 1], [3, 3], [4, 2]]);
  move(first, "2026-12-30", "11:00"); // back again: nothing to tell
  assert.equal(exceptionsOf(all, moves, "ONLINE").length, 1);
});

test("a change of the weekly time gives each time its own dates", () => {
  const all = [...weekly(["2026-12-30"], 2), ...weekly(["2027-01-14"], 2, "14:00")];
  assert.deepEqual(shapeOf(all, [], [], true).groups.map((g) => [g.days, g.from, g.to]), [[[3], "2026-12-30", "2027-01-06"], [[4], "2027-01-14", "2027-01-21"]]);
});

test("exceptions: one row per session, whatever is special about it", () => {
  const all = [session("2026-12-30"), session("2027-01-01", "11:00", "CANCELLED", { mode: "OFFLINE" }), session("2027-01-06", "11:00", "MAKEUP_PENDING"),
    session("2027-01-08", "11:00", "DISPUTED"), session("2027-01-13", "11:00", "COMPLETED_PENDING_CONFIRM"), session("2027-01-15", "11:00", "SCHEDULED", { mode: "OFFLINE" })];
  assert.deepEqual(exceptionsOf(all, [], "ONLINE").map((e) => [e.session.status, e.mode, e.old]),
    [["CANCELLED", "Trực tiếp", false], ["MAKEUP_PENDING", null, true], ["DISPUTED", null, false], ["SCHEDULED", "Trực tiếp", false]]);
});

test("weeks: every session once, numbered from the week the period starts in", () => {
  const all = weekly(["2027-01-01", "2027-01-06"], 4);
  const weeks = weeksOf(all, "2026-12-28");
  assert.deepEqual(weeks.map((w) => [w.no, w.monday, w.sessions.length]), [[1, "2026-12-28", 1], [2, "2027-01-04", 2], [3, "2027-01-11", 2], [4, "2027-01-18", 2], [5, "2027-01-25", 1]]);
  assert.deepEqual(weeks.flatMap((w) => w.sessions.map((s) => s.id)).sort(), all.map((s) => s.id).sort());
  assert.deepEqual(weeksOf([session("2027-01-13")], "2026-12-30").map((w) => w.no), [3]);
  assert.deepEqual(weeksOf([session("2027-01-03", "20:00"), session("2027-01-04", "08:00")]).map((w) => w.no), [1, 2]); // Sunday, then Monday
  assert.deepEqual(weeksOf([], "2026-12-30"), []);
});

test("progress: only accepted lessons are learned", () => {
  const of = (...statuses: SessionStatus[]) => progressOf(statuses.map((status) => ({ status })));
  assert.deepEqual(of("CONFIRMED", "CONFIRMED", "COMPLETED_PENDING_CONFIRM", "LEARNER_ABSENT", "CANCELLED", "SCHEDULED", "DISPUTED", "LOCKED"),
    { total: 8, taught: 2, waiting: 1, missed: 1, calledOff: 1, open: 2, left: 1, percent: 25 });
  assert.equal(of().percent, 0);
  // Three periods as one course.
  const course = progressFrom(addCounts([{ CONFIRMED: 8 }, { CONFIRMED: 7, CANCELLED: 1 }, { CONFIRMED: 1, SCHEDULED: 7 }]));
  assert.deepEqual([course.taught, course.total, course.calledOff, course.left], [16, 24, 1, 7]);
  assert.equal(progressFrom(addCounts([])).total, 0);
  assert.equal(of("SCHEDULED").taught, 0);
});

test("the next session: the one going on, else the nearest that is not over", () => {
  const over = session("2026-12-30", "08:00");
  const on = session("2026-12-30", "11:00", "IN_PROGRESS");
  const later = session("2027-01-01");
  const now = at("2026-12-30T12:00");
  assert.equal(nextSession([later, over, on], now), on);
  assert.equal(nextSession([later, over, { ...on, status: "CANCELLED" }], now), later);
  assert.equal(nextSession([over, session("2027-01-02", "11:00", "MAKEUP_PENDING")], now), null);
  assert.deepEqual([whenText(later.startAt, at("2026-12-31T23:59")), whenText(later.startAt, at("2027-01-01T00:00")), whenText(later.startAt, now), whenText(on.startAt, now)],
    ["Ngày mai", "Hôm nay", "Còn 2 ngày", "Đang trong giờ học"]);
});

test("actions are offered under the conditions of booking-service", () => {
  const day = "2026-12-30";
  const can = (role: "LEARNER" | "TUTOR", status: SessionStatus, time: string, more: Partial<Session> = {}) => {
    const { main, more: rest } = actionsOf(session(day, "11:00", status, more), role, at(`${day}T${time}`));
    assert.equal(new Set([...main, ...rest]).size, main.length + rest.length);
    return `${main.join(" ")} | ${rest.join(" ")}`;
  };
  assert.equal(can("LEARNER", "SCHEDULED", "10:00"), " | detail cancel support");
  assert.equal(can("LEARNER", "SCHEDULED", "11:14"), "join | detail support");
  assert.equal(can("LEARNER", "SCHEDULED", "11:15"), "join reportTutor | detail support");
  assert.equal(can("LEARNER", "SCHEDULED", "14:00"), "reportTutor support | detail");
  assert.equal(can("LEARNER", "SCHEDULED", "10:00", { mode: "OFFLINE" }), " | detail cancel support");
  assert.equal(can("TUTOR", "SCHEDULED", "10:00"), " | detail link cancel support");
  assert.equal(can("TUTOR", "SCHEDULED", "14:00"), "support | detail link");
  assert.equal(can("TUTOR", "IN_PROGRESS", "11:05"), "join end | detail link support");
  assert.equal(can("TUTOR", "IN_PROGRESS", "11:15", { startedAt: "2026-12-30T04:10:00Z" }), "join end | detail link support"); // began at 11:10: waits until 11:25
  assert.equal(can("TUTOR", "IN_PROGRESS", "11:25", { startedAt: "2026-12-30T04:10:00Z" }), "join end reportLearner | detail link support");
  assert.equal(can("TUTOR", "IN_PROGRESS", "11:15"), "join end reportLearner | detail link support");
  assert.equal(can("LEARNER", "IN_PROGRESS", "11:15"), "join | detail support");
  assert.equal(can("LEARNER", "COMPLETED_PENDING_CONFIRM", "14:00"), "confirm dispute | detail support");
  assert.equal(can("TUTOR", "COMPLETED_PENDING_CONFIRM", "14:00"), " | detail support");
  assert.equal(can("TUTOR", "COMPLETED_PENDING_CONFIRM", "14:00", { reportDue: true }), "report | detail support");
  assert.equal(can("LEARNER", "COMPLETED_PENDING_CONFIRM", "14:00", { reportDue: true }), "confirm dispute | detail support");
  for (const role of ["LEARNER", "TUTOR"] as const) assert.equal(can(role, "PARTIAL_REFUND", "14:00", { reportedMinutes: 90 }), " | report case detail support");
  assert.equal(can("LEARNER", "LEARNER_ABSENT_PENDING", "14:00", { absentNote: "x" }), "agreeAbsent dispute | detail support");
  assert.equal(can("LEARNER", "CANCEL_REPORTED", "10:00"), "arrange | detail support");
  assert.equal(can("TUTOR", "CANCEL_REPORTED", "10:00"), " | arrange detail support");
  assert.equal(can("TUTOR", "CANCEL_REPORTED", "10:00", { offerFrom: day, offerTo: day }), "arrange | detail support");
  assert.equal(can("LEARNER", "LOCKED", "14:00"), "arrange | case detail support");
  assert.equal(can("LEARNER", "MAKEUP_PENDING", "14:00"), "arrange | case detail support");
  for (const role of ["LEARNER", "TUTOR"] as const) {
    assert.equal(can(role, "DISPUTED", "14:00", { disputeReason: "x" }), "case | detail support");
    assert.equal(can(role, "TUTOR_ABSENT_REPORTED", "14:00"), "case | detail support");
    for (const closed of ["FAILED_TUTOR", "FORFEITED", "CANCELLED"] as const) assert.equal(can(role, closed, "14:00"), " | case detail support");
    assert.equal(can(role, "CONFIRMED", "14:00"), " | detail support");
    assert.equal(can(role, "CONFIRMED", "14:00", { disputeReason: "x" }), " | case detail support");
    assert.equal(can(role, "LEARNER_ABSENT", "14:00", { absentNote: "x" }), " | detail support");
  }
});

test("the classroom and the start button: from 15 minutes before to the planned end", () => {
  const day = "2026-12-30";
  const s = session(day);
  const main = (role: "LEARNER" | "TUTOR", now: number, of: Partial<Session> = {}) => actionsOf({ ...s, ...of }, role, now).main.filter((a) => ["join", "start", "end"].includes(a)).join(" ");
  const times: [string, number, string, string][] = [
    ["16 minutes before", at(`${day}T10:44`), "", ""], ["just before it opens", at(`${day}T10:45`) - 1, "", ""], ["15 minutes before", at(`${day}T10:45`), "join", "join start"],
    ["at the start", at(`${day}T11:00`), "join", "join start"], ["in the lesson", at(`${day}T12:00`), "join", "join start"], ["just before the end", at(`${day}T13:00`) - 1, "join", "join start"],
    ["at the end", at(`${day}T13:00`), "", ""], ["after the end", at(`${day}T13:01`), "", ""],
  ];
  for (const [when, now, learner, tutor] of times) {
    assert.deepEqual([main("LEARNER", now), main("TUTOR", now)], [learner, tutor], when);
    // Nowhere else either: not in the menu, not without a room to go to.
    for (const role of ["LEARNER", "TUTOR"] as const) {
      assert.ok(!actionsOf(s, role, now).more.includes("join"), when);
      for (const roomless of [{ mode: "OFFLINE" as const }, { meetLink: null }, { meetLink: "javascript:alert(1)" }, { meetLink: "http://meet.example/x" }]) assert.ok(!main(role, now, roomless).includes("join"), when);
    }
    assert.equal(main("TUTOR", now, { mode: "OFFLINE" }), tutor.replace("join ", ""), when);
  }
  // A lesson going on: its tutor can end it at any time, also after the planned end, when nobody joins any more.
  for (const [time, learner, tutor] of [["12:00", "join", "join end"], ["13:00", "", "end"], ["23:00", "", "end"]]) {
    assert.deepEqual([main("LEARNER", at(`${day}T${time}`), { status: "IN_PROGRESS" }), main("TUTOR", at(`${day}T${time}`), { status: "IN_PROGRESS" })], [learner, tutor], time);
  }
  const none: SessionStatus[] = ["HELD", "RELEASED", "CANCELLED", "CANCEL_REPORTED", "MAKEUP_PENDING", "LOCKED", "FORFEITED", "FAILED_TUTOR", "TUTOR_ABSENT_REPORTED", "LEARNER_ABSENT",
    "LEARNER_ABSENT_PENDING", "DISPUTED", "COMPLETED_PENDING_CONFIRM", "CONFIRMED"];
  for (const status of none) for (const role of ["LEARNER", "TUTOR"] as const) {
    const { main: shown, more } = actionsOf({ ...s, status }, role, at(`${day}T12:00`));
    assert.deepEqual([...shown, ...more].filter((a) => a === "join" || a === "start"), [], status);
  }
});

test("before the classroom opens the next session says when it does", () => {
  const s = session("2026-12-30");
  const early = at("2026-12-30T10:44");
  assert.equal(opensText(s, "LEARNER", early), "Có thể vào lớp lúc 10:45");
  assert.equal(opensText(s, "TUTOR", early), "Có thể vào lớp và bắt đầu buổi học lúc 10:45");
  assert.equal(opensText({ ...s, mode: "OFFLINE" }, "LEARNER", early), null);
  assert.equal(opensText({ ...s, meetLink: null }, "TUTOR", early), "Có thể bắt đầu buổi học lúc 10:45");
  assert.equal(opensText(s, "LEARNER", at("2026-12-30T10:45")), null);
  assert.equal(opensText({ ...s, status: "HELD" }, "LEARNER", early), null);
});

test("a lesson nobody started: both sides reach support, the tutor is warned", () => {
  const s = session("2026-12-30");
  const now = at("2026-12-30T13:00");
  assert.deepEqual(actionsOf(s, "LEARNER", now).main, ["reportTutor", "support"]);
  assert.deepEqual(actionsOf(s, "TUTOR", now).main, ["support"]);
  assert.deepEqual([todoOf(s, "LEARNER", now)?.mine, todoOf(s, "TUTOR", now)?.mine, todoOf(s, "TUTOR", now)?.warn], [true, false, true]);
  assert.equal(todoOf(s, "TUTOR", now - 1), null);
});

test("earlier times of a session, and a change that is only asked for", () => {
  const s = session("2027-02-03", "14:00"); // moved on to another week, then to another month
  const moves = [
    { sessionId: s.id, fromStart: "2026-12-30T04:00:00Z", movedAt: "2026-12-29T00:00:00Z" }, { sessionId: "other", fromStart: "2026-12-30T04:00:00Z", movedAt: "2026-12-29T01:00:00Z" },
    { sessionId: s.id, fromStart: "2027-01-07T04:00:00Z", movedAt: "2027-01-02T00:00:00Z" },
  ];
  assert.deepEqual(earlierTimes(s.id, moves).map((m) => m.fromStart), ["2027-01-07T04:00:00Z", "2026-12-30T04:00:00Z"]);
  assert.deepEqual(earlierTimes("unknown", moves), []);
  assert.deepEqual([...movedFrom([s], moves)], [[s.id, "2026-12-30T04:00:00Z"]]);
  assert.equal(movedFrom([session("2027-02-05")], moves).size, 0); // moves of other sessions say nothing about this one
  assert.deepEqual(weeksOf([s]).map((w) => [w.monday, w.sessions.length]), [["2027-02-01", 1]]); // once, where it is now

  const change: SlotChange = { id: "c", planId: "p", requestedBy: "t", fromDay: 3, fromTime: "14:00:00", toDay: 4, toTime: "09:00:00", toMode: null, amount: 0, effectiveFrom: "2027-02-03", status: "PENDING",
    declineReason: null, expiresAt: "2027-01-02T00:00:00Z", createdAt: "2027-01-01T00:00:00Z", decidedAt: null, toPlaceId: null };
  const now = at("2027-01-01T12:00");
  assert.equal(pendingChangeOf(s, [change], now), change);
  assert.equal(pendingChangeOf(s, [{ ...change, status: "AWAITING_PAYMENT" }], now)?.id, "c");
  for (const other of [{ status: "ACCEPTED" as const }, { status: "DECLINED" as const }, { fromDay: 4 }, { fromTime: "15:00:00" }, { planId: "q" }, { effectiveFrom: "2027-02-04" }]) assert.equal(pendingChangeOf(s, [{ ...change, ...other }], now), null);
  assert.equal(pendingChangeOf(s, [change], Date.parse(change.expiresAt)), null);
  assert.equal(pendingChangeOf({ ...s, status: "CANCELLED" }, [change], now), null);
});

test("a deadline that has not started is not shown as one", () => {
  const now = at("2026-12-30T14:00");
  const todo = (more: Partial<Session>) => todoOf(session("2026-12-30", "11:00", "COMPLETED_PENDING_CONFIRM", more), "LEARNER", now);
  assert.match(todo({ confirmDeadline: null })?.after ?? "", /bắt đầu khi thông báo được gửi/);
  assert.equal(todo({ confirmDeadline: "2026-12-31T07:00:00Z", startedAt: "2026-12-30T04:00:00Z" })?.after, "Quá hạn sẽ tự xác nhận.");
  assert.match(todo({ confirmDeadline: "2026-12-31T07:00:00Z", startedAt: "2026-12-30T04:00:00Z", reportDue: true })!.after!, /chưa nộp báo cáo/); // an admin looks at it instead
  assert.match(todo({ confirmDeadline: "2026-12-31T07:00:00Z" })!.after!, /không tự xác nhận/); // handed in late: nobody saw it begin
});

test("a lesson without a report waits for its tutor", () => {
  const now = at("2026-12-30T14:00");
  const s = session("2026-12-30", "11:00", "COMPLETED_PENDING_CONFIRM", { reportDue: true });
  assert.equal(todoOf(s, "TUTOR", now)?.text.startsWith("Nộp báo cáo"), true);
  assert.match(todoOf(s, "LEARNER", now)?.after ?? "", /chưa nộp báo cáo/);
  assert.equal(todoOf({ ...s, reportDue: false }, "TUTOR", now), null);
});

test("the report form starts from what happened and asks only for what is needed", () => {
  const s = session("2026-12-30", "19:00", "IN_PROGRESS", { startedAt: "2026-12-30T11:55:00Z" });
  assert.deepEqual(reportTimes(s, undefined, at("2026-12-30T23:30")), { from: "19:00", to: "21:00" }); // begun early, ended late: the planned time
  assert.deepEqual(reportTimes({ ...s, startedAt: "2026-12-30T12:20:30Z" }, undefined, at("2026-12-30T20:30")), { from: "19:20", to: "20:30" });
  const seen = { startedAt: "2026-12-30T12:00:00Z", completedAt: "2026-12-30T14:30:00Z" };
  assert.deepEqual(notesNeeded(seen, "2026-12-30T19:00:00+07:00", "2026-12-30T21:30:00+07:00"), { minutes: 150, time: false });
  assert.deepEqual(notesNeeded(seen, "2026-12-30T19:10:00+07:00", "2026-12-30T21:20:00+07:00"), { minutes: 130, time: false });
  assert.equal(notesNeeded(seen, "2026-12-30T19:11:00+07:00", "2026-12-30T21:30:00+07:00").time, true);
  assert.equal(notesNeeded({ ...seen, startedAt: null }, "2026-12-30T19:00:00+07:00", "2026-12-30T21:30:00+07:00").time, true);
  assert.equal(notesNeeded(seen, "2026-12-30T21:00:00+07:00", "2026-12-30T19:00:00+07:00").minutes, -120);
  assert.deepEqual(notesNeeded(seen, "2026-12-30T19:00:00+07:00", "2026-12-30T21:30:00+07:00", 20), { minutes: 130, time: false }); // breaks are not taught
});

test("what waits for whom", () => {
  const now = at("2026-12-30T14:00");
  const mine = (status: SessionStatus, more: Partial<Session> = {}, date = "2026-12-30") => {
    const s = session(date, "11:00", status, more);
    return [todoOf(s, "LEARNER", now)?.mine ?? null, todoOf(s, "TUTOR", now)?.mine ?? null];
  };
  assert.deepEqual(mine("COMPLETED_PENDING_CONFIRM"), [true, null]);
  assert.deepEqual(mine("LEARNER_ABSENT_PENDING"), [true, false]);
  assert.deepEqual(mine("CANCEL_REPORTED"), [true, false]);
  assert.deepEqual(mine("CANCEL_REPORTED", { offerFrom: "2027-01-01" }), [false, true]);
  assert.deepEqual(mine("MAKEUP_PENDING", { offerFrom: "2027-01-01" }), [false, true]);
  assert.deepEqual(mine("LOCKED"), [true, false]);
  assert.deepEqual(mine("DISPUTED"), [false, true]);
  assert.deepEqual(mine("SCHEDULED"), [true, false]);
  assert.deepEqual(mine("IN_PROGRESS"), [false, true]);
  assert.deepEqual(mine("SCHEDULED", {}, "2027-01-01"), [null, null]);
  assert.deepEqual(mine("CONFIRMED"), [null, null]);
});

test("weeks open at first", () => {
  const all = weekly(["2027-01-06"], 4);
  const open = (now: string, focus?: string) => openAtFirst(weeksOf(all), "LEARNER", at(now), focus);
  assert.deepEqual(open("2026-12-30T10:00"), ["2027-01-04"]); // not begun: the first one
  assert.deepEqual(open("2027-01-11T10:00", all[3].id), ["2027-01-04", "2027-01-11", "2027-01-25"]); // the first was never started, the last was asked for
  for (const s of all) s.status = "CONFIRMED";
  assert.deepEqual(open("2027-01-11T10:00"), []);
  assert.deepEqual(open("2027-01-11T10:00", all[1].id), ["2027-01-11"]);
});

test("only the tutor reports a problem with the place, and only of a lesson in person that is not over", () => {
  const s = session("2027-01-06", "11:00", "SCHEDULED", { mode: "OFFLINE" });
  const can = (role: "LEARNER" | "TUTOR", time: string, of: Partial<Session> = {}) => actionsOf({ ...s, ...of }, role, at(`2027-01-06T${time}`)).more.includes("placeProblem");
  assert.deepEqual([can("TUTOR", "09:00"), can("TUTOR", "11:30"), can("TUTOR", "13:30", { status: "IN_PROGRESS" })], [true, true, true]);
  assert.deepEqual([can("LEARNER", "11:30"), can("TUTOR", "13:30"), can("TUTOR", "11:30", { mode: "ONLINE" }), can("TUTOR", "11:30", { status: "DISPUTED" })], [false, false, false, false]);
  const told = (more: Partial<Session>) => todoOf({ ...s, status: "DISPUTED", ...more }, "TUTOR", at("2027-01-06T12:00"))!.text;
  assert.match(told({ disputeReason: "x" }), /Học sinh phản đối/);
  assert.doesNotMatch(told({}), /Học sinh/);
});

test("where a lesson stands, minute by minute", () => {
  const s = session("2026-12-30");
  const marks = (...who: ("LEARNER" | "TUTOR")[]): AttendanceMark[] => who.map((party) => ({ party, kind: "PRESENT", at: s.startAt, onBehalfOf: null }));
  const of = (time: string, role: "LEARNER" | "TUTOR" = "TUTOR", more: Partial<Session> = {}, said: AttendanceMark[] = []) => phaseOf({ ...s, ...more }, said, role, at(`2026-12-30T${time}`));
  assert.deepEqual(["09:59", "10:00", "10:45", "11:00", "12:59", "13:00"].map((t) => [of(t).phase, of(t).title]), [
    ["BEFORE", "Buổi học sắp tới"], ["BEFORE", "Chuẩn bị vào học"], ["BEFORE", "Sắp vào học"], ["DURING", "Đã đến giờ học"], ["DURING", "Đã đến giờ học"], ["AFTER", "Đã qua giờ học mà chưa bắt đầu"]]);
  assert.deepEqual(["09:59", "10:00", "10:45", "13:00", "13:01"].map((t) => mayMark(s, at(`2026-12-30T${t}`)).join(" ")), ["", "READY", "READY PRESENT", "READY PRESENT", ""]);
  assert.deepEqual([mayMark({ ...s, status: "CONFIRMED" }, at("2026-12-30T12:00")), mayNote(s, at("2026-12-30T09:59")), mayNote(s, at("2026-12-31T13:00")), mayNote(s, at("2026-12-31T13:01"))], [[], false, true, false]);
  // A late report needs both of them, and only the tutor hands it in.
  assert.deepEqual([of("13:00").lateReport, of("13:00", "TUTOR", {}, marks("TUTOR")).lateReport, of("13:00", "TUTOR", {}, marks("TUTOR", "LEARNER")).lateReport, of("13:00", "LEARNER", {}, marks("TUTOR", "LEARNER")).lateReport, of("12:59", "TUTOR", {}, marks("TUTOR", "LEARNER")).lateReport],
    [undefined, undefined, true, undefined, undefined]);
  assert.equal(of("13:00", "TUTOR", { status: "IN_PROGRESS" }).title, "Đã hết giờ học");
  for (const status of ["HELD", "RELEASED", "CANCEL_REPORTED", "MAKEUP_PENDING", "LOCKED", "CANCELLED", "FAILED_TUTOR", "FORFEITED", "LEARNER_ABSENT"] as const) assert.equal(of("12:00", "LEARNER", { status }).phase, "HALTED", status);
  for (const status of ["COMPLETED_PENDING_CONFIRM", "CONFIRMED", "PARTIAL_REFUND", "DISPUTED", "TUTOR_ABSENT_REPORTED", "LEARNER_ABSENT_PENDING"] as const) assert.equal(of("14:00", "LEARNER", { status }).phase, "AFTER", status);
});
