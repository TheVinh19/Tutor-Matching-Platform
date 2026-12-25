import assert from "node:assert/strict";
import { test } from "node:test";
import { fromInputTime, toInputTime } from "./app-time.ts";

test("a date and time field shows and means Vietnam time, whatever the zone of the device", () => {
  assert.equal(toInputTime("2026-12-27T17:00:00Z"), "2026-12-28T00:00");
  assert.equal(toInputTime("2026-12-26T01:30:45+07:00"), "2026-12-26T01:30");
  assert.equal(fromInputTime("2026-12-28T00:00"), "2026-12-28T00:00:00+07:00");
  assert.equal(fromInputTime(""), undefined);
});
