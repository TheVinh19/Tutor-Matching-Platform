import assert from "node:assert/strict";
import test from "node:test";
import type { Session, SessionStatus } from "@/types/api";
import { daysOfWeek, fitsFilter, nowLine, openOn, placeDay, weekTitle } from "./layout.ts";

const s = (id: string, start: string, end: string, date = "2026-12-30") => ({ id, startAt: `${date}T${start}:00+07:00`, endAt: `${date}T${end}:00+07:00` }) as Session;
const spots = (list: Session[], date = "2026-12-30") => placeDay(list, date).map((p) => [p.session.id, p.from, p.to, `${p.lane + 1}/${p.lanes}`]);

test("a session is as tall as it is long and stands at its hour", () => {
  assert.deepEqual(spots([s("b", "18:00", "20:00"), s("a", "08:00", "10:00"), s("c", "20:30", "22:00")]), [["a", 0, 120, "1/1"], ["b", 600, 720, "1/1"], ["c", 750, 840, "1/1"]]);
  assert.deepEqual(spots([s("early", "07:00", "09:00"), s("late", "21:00", "23:00")]), [["early", 0, 60, "1/1"], ["late", 780, 840, "1/1"]]);
});

test("sessions at the same time stand side by side, the others keep the full width", () => {
  assert.deepEqual(spots([s("a", "08:00", "10:00"), s("b", "09:00", "11:00"), s("c", "10:00", "12:00"), s("d", "12:00", "14:00")]),
    [["a", 0, 120, "1/2"], ["b", 60, 180, "2/2"], ["c", 120, 240, "1/2"], ["d", 240, 360, "1/1"]]);
});

test("a week can cross the new year", () => {
  assert.deepEqual(daysOfWeek("2027-01-01"), ["2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03"]);
  assert.equal(weekTitle("2026-12-30"), "28/12 – 03/01/2027");
});

test("days and hours are those of Vietnam wherever the browser is", () => {
  const was = process.env.TZ;
  for (const zone of ["America/Los_Angeles", "Pacific/Auckland"]) {
    process.env.TZ = zone;
    assert.deepEqual(spots([s("a", "08:00", "10:00")]), [["a", 0, 120, "1/1"]]);
    assert.deepEqual(spots([{ ...s("a", "08:00", "10:00"), startAt: "2026-12-30T01:00:00Z", endAt: "2026-12-30T03:00:00Z" }]), [["a", 0, 120, "1/1"]]);
    assert.equal(nowLine(Date.parse("2026-12-30T15:20:00+07:00")), 440);
    assert.equal(nowLine(Date.parse("2026-12-30T23:00:00+07:00")), null);
    assert.equal(daysOfWeek("2026-12-30")[0], "2026-12-28");
  }
  if (was === undefined) delete process.env.TZ; else process.env.TZ = was;
});

test("filters by course, subject and state", () => {
  const at = (status: SessionStatus) => ({ status });
  const plan = { courseId: "c", subjectCode: "TOAN" };
  const all = { course: "", subject: "", status: "" } as const;
  assert.equal(fitsFilter(at("CANCELLED"), undefined, all), true);
  assert.equal(fitsFilter(at("CANCELLED"), plan, { ...all, status: "hien-hanh" }), false);
  assert.equal(fitsFilter(at("LOCKED"), plan, { ...all, status: "hien-hanh" }), true);
  assert.equal(fitsFilter(at("HELD"), plan, { ...all, status: "sap-hoc", course: "c", subject: "TOAN" }), true);
  assert.equal(fitsFilter(at("HELD"), plan, { ...all, course: "other" }), false);
  assert.equal(fitsFilter(at("HELD"), { courseId: null, subjectCode: "LY" }, { ...all, subject: "TOAN" }), false);
});

test("open hours count from the day they start to the day they end", () => {
  const windows = [{ dayOfWeek: 3, startTime: "08:00:00", endTime: "12:00:00", effectiveFrom: "2026-12-01", effectiveTo: "2026-12-31" }];
  assert.deepEqual(openOn(windows, "2026-12-30"), [{ from: 0, to: 240 }]);
  assert.deepEqual(openOn(windows, "2027-01-06"), []);
  assert.deepEqual(openOn(windows, "2026-12-31"), []);
});
