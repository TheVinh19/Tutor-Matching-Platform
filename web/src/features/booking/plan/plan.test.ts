import assert from "node:assert/strict";
import { test } from "node:test";
import { addDays } from "../../../lib/week.ts";
import type { Session, SessionStatus } from "@/types/api";
import { exceptionsOf } from "./exceptions.ts";
import { shapeOf, weeksOf, wishedGroups } from "./schedule.ts";
import { actionsOf, nextSession, openAtFirst, progressOf, todoOf, whenText } from "./session-state.ts";

let serial = 0;
function session(date: string, time = "11:00", status: SessionStatus = "SCHEDULED", more: Partial<Session> = {}): Session {
  const startAt = new Date(`${date}T${time}:00+07:00`);
  return {
    id: `s${String(++serial).padStart(4, "0")}`, planId: "p", tutorId: "t", learnerId: "l", startAt: startAt.toISOString(), endAt: new Date(startAt.getTime() + 7_200_000).toISOString(), status,
    meetLink: "https://meet.example/x", cancelReason: null, cancelledBy: null, cancelledAt: null, completedAt: null, confirmDeadline: null, confirmedAt: null, autoConfirmed: false,
    disputeReason: null, offerFrom: null, offerTo: null, mode: "ONLINE", startedAt: null, lateMinutes: null, earlyEndBy: null, earlyEndNote: null, absentNote: null, absentDeadline: null,
    cancelDeadline: null, price: null, ...more,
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

test("actions are offered under the same conditions as before", () => {
  const day = "2026-12-30";
  const can = (role: "LEARNER" | "TUTOR", status: SessionStatus, time: string, more: Partial<Session> = {}) => {
    const { main, more: rest } = actionsOf(session(day, "11:00", status, more), role, at(`${day}T${time}`));
    assert.equal(new Set([...main, ...rest]).size, main.length + rest.length);
    return `${main.join(" ")} | ${rest.join(" ")}`;
  };
  assert.equal(can("LEARNER", "SCHEDULED", "10:00"), "join | detail cancel support");
  assert.equal(can("LEARNER", "SCHEDULED", "11:14"), "join | detail support");
  assert.equal(can("LEARNER", "SCHEDULED", "11:15"), "join reportTutor | detail support");
  assert.equal(can("LEARNER", "SCHEDULED", "14:00"), "reportTutor | join detail support");
  assert.equal(can("LEARNER", "SCHEDULED", "10:00", { mode: "OFFLINE" }), " | detail cancel support");
  assert.equal(can("TUTOR", "SCHEDULED", "10:00"), "join start | detail link cancel support");
  assert.equal(can("TUTOR", "SCHEDULED", "14:00"), " | join detail link support");
  assert.equal(can("TUTOR", "IN_PROGRESS", "11:05"), "join end | detail support");
  assert.equal(can("TUTOR", "IN_PROGRESS", "11:15"), "join end reportLearner | detail support");
  assert.equal(can("LEARNER", "IN_PROGRESS", "11:15"), "join | detail support");
  assert.equal(can("LEARNER", "COMPLETED_PENDING_CONFIRM", "14:00"), "confirm dispute | detail support");
  assert.equal(can("TUTOR", "COMPLETED_PENDING_CONFIRM", "14:00"), " | detail support");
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
  // Another day: no lesson buttons in the list, but on the card of the next session.
  const far = session("2027-01-06");
  assert.deepEqual(actionsOf(far, "TUTOR", at(`${day}T10:00`)).main, []);
  assert.deepEqual(actionsOf(far, "TUTOR", at(`${day}T10:00`), true).main, ["join", "start"]);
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
