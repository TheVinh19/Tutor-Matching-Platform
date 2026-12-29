import assert from "node:assert/strict";
import { test } from "node:test";
import { addMonths, monthTitle, monthWeeks, moveDay, weekday } from "./calendar.ts";

test("a month starts on Monday and holds each of its days once", () => {
  const weeks = monthWeeks("2027-01-06");
  assert.deepEqual(weeks[0], [null, null, null, null, "2027-01-01", "2027-01-02", "2027-01-03"]);
  assert.equal(weeks[1][2], "2027-01-06");
  assert.equal(weeks.flat().filter(Boolean).length, 31);
  assert.equal(monthWeeks("2028-02-10").flat().filter(Boolean).length, 29);
  assert.ok(monthWeeks("2026-11-30").every((w) => w.length === 7));
  assert.deepEqual([weekday("2027-01-06"), weekday("2027-01-03")], [3, 7]);
  assert.equal(monthTitle("2027-01-06"), "Tháng 1, 2027");
});

test("moving by month keeps the day, or takes the last one", () => {
  assert.deepEqual([addMonths("2026-12-31", 1), addMonths("2027-01-31", 1), addMonths("2027-01-15", -1)], ["2027-01-31", "2027-02-28", "2026-12-15"]);
});

test("keys move the day and stop at the first day allowed", () => {
  const min = "2026-12-30";
  const from = (key: string, day = "2027-01-06") => moveDay(day, key, min);
  assert.deepEqual([from("ArrowLeft"), from("ArrowRight"), from("ArrowUp"), from("ArrowDown")], ["2027-01-05", "2027-01-07", "2026-12-30", "2027-01-13"]);
  assert.deepEqual([from("Home"), from("End"), from("PageDown")], ["2027-01-04", "2027-01-10", "2027-02-06"]);
  assert.deepEqual([from("PageUp"), from("ArrowLeft", min), from("a")], [min, min, null]);
});

test("the day does not depend on the time zone of the browser", () => {
  const zone = process.env.TZ;
  for (const tz of ["America/Los_Angeles", "Pacific/Kiritimati", "Asia/Ho_Chi_Minh"]) {
    process.env.TZ = tz;
    assert.equal(monthWeeks("2027-01-06")[1][2], "2027-01-06");
    assert.equal(moveDay("2027-01-31", "ArrowRight", "2026-01-01"), "2027-02-01");
  }
  if (zone === undefined) delete process.env.TZ; else process.env.TZ = zone;
});
