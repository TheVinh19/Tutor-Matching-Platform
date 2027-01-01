import assert from "node:assert/strict";
import { test } from "node:test";
import { weekLimits } from "./week.ts";

// 2027-01-06 is a Wednesday; 10:10 in Vietnam.
const now = Date.parse("2027-01-06T03:10:00Z");

test("days before today and after the last day of a makeup cannot be chosen", () => {
  assert.deepEqual(weekLimits("2027-01-04", undefined, now), { disabledDays: [1, 2], pastUntil: { dayOfWeek: 3, minute: 630 } });
  assert.deepEqual(weekLimits("2027-01-04", "2027-01-07", now).disabledDays, [1, 2, 5, 6, 7]);
  assert.deepEqual(weekLimits("2027-01-11", "2027-01-13", now), { disabledDays: [4, 5, 6, 7], pastUntil: undefined });
});
test("a step that is starting now is already gone", () => {
  const at = (clock: string) => weekLimits("2027-01-04", undefined, Date.parse(`2027-01-06T${clock}+07:00`));
  assert.deepEqual(at("19:29:59").pastUntil, { dayOfWeek: 3, minute: 19 * 60 + 30 });
  assert.deepEqual(at("19:30:01").pastUntil, { dayOfWeek: 3, minute: 20 * 60 });
  for (const clock of ["20:00:00", "20:00:30"]) assert.deepEqual(at(clock).disabledDays, [1, 2, 3]);
});
test("today is closed once no lesson fits before the evening ends", () => {
  assert.deepEqual(weekLimits("2027-01-04", undefined, Date.parse("2027-01-06T13:10:00Z")), { disabledDays: [1, 2, 3], pastUntil: undefined });
});
