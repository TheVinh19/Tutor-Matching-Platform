import test from "node:test";
import assert from "node:assert/strict";
import { fmtShift, nextMonthly } from "./demo-time.ts";

test("day 8 still ahead this month", () => assert.equal(nextMonthly("2026-12-05T03:00:00Z", 8, 23, 59), "2026-12-08T23:59:00+07:00"));
test("past day 8 goes to next month, December rolls the year", () =>
  assert.equal(nextMonthly("2026-12-09T03:00:00Z", 8, 23, 59), "2027-01-08T23:59:00+07:00"));
test("uses the Vietnam date, not UTC: 7 Dec 18:00Z is already 8 Dec 01:00 in Vietnam", () =>
  assert.equal(nextMonthly("2026-12-07T18:00:00Z", 8, 23, 59), "2026-12-08T23:59:00+07:00"));
test("exactly at the target time moves to next month", () =>
  assert.equal(nextMonthly("2026-12-09T17:00:00Z", 10, 0, 0), "2027-01-10T00:00:00+07:00"));
test("shift reads in days and hours", () => {
  assert.equal(fmtShift(2 * 86400 + 3 * 3600 + 120), "2 ngày 3 giờ");
  assert.equal(fmtShift(45 * 60), "45 phút");
  assert.equal(fmtShift(899), "15 phút");
  assert.equal(fmtShift(10), "dưới 1 phút");
});
