import assert from "node:assert/strict";
import { mock, test } from "node:test";
import type { Session } from "@/types/api";
import { actionsOf } from "../features/booking/plan/session-state.ts";
import { appNow, everyHalfMinute, fromInputTime, setAppShift, toInputTime } from "./app-time.ts";

test("a date and time field shows and means Vietnam time, whatever the zone of the device", () => {
  assert.equal(toInputTime("2026-12-27T17:00:00Z"), "2026-12-28T00:00");
  assert.equal(toInputTime("2026-12-26T01:30:45+07:00"), "2026-12-26T01:30");
  assert.equal(fromInputTime("2026-12-28T00:00"), "2026-12-28T00:00:00+07:00");
  assert.equal(fromInputTime(""), undefined);
});

test("an open page follows the clock: buttons come and go at their minute, and at once when the demo clock moves", () => {
  const page = Object.assign(new EventTarget(), { visibilityState: "visible" });
  const store = new Map<string, string>();
  const localStorage = { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, v), removeItem: (k: string) => void store.delete(k) };
  Object.assign(globalThis, { window: Object.assign(new EventTarget(), { localStorage }), document: page });
  mock.timers.enable({ apis: ["setTimeout", "Date"], now: Date.parse("2026-12-30T10:44:12.345+07:00") });
  const session = { status: "SCHEDULED", mode: "ONLINE", meetLink: "https://meet.example/x", startAt: "2026-12-30T04:00:00Z", endAt: "2026-12-30T06:00:00Z", disputeReason: null, absentNote: null } as Session;
  let now = appNow();
  const open = () => actionsOf(session, "TUTOR", now).main.join(" ");
  const stop = everyHalfMinute((t) => { now = t; });
  try {
    assert.equal(open(), "");
    mock.timers.tick(47_654);
    assert.equal(open(), "");
    mock.timers.tick(1); // 10:45:00.000
    assert.equal(open(), "join start");
    setAppShift(2 * 3_600_000); // 12:45
    assert.equal(open(), "join start");
    mock.timers.tick(15 * 60_000 - 1);
    assert.equal(open(), "join start");
    mock.timers.tick(1); // 13:00
    assert.equal(open(), "support");
    setAppShift(3_600_000 + 10_000); // turned back to 12:00:10, no longer on a half minute of the real clock
    assert.equal(open(), "join start");
    mock.timers.tick(20_000);
    assert.equal(now, appNow());
    // Back from the background, where the timers did not run on time.
    const before = now;
    mock.timers.tick(1_000);
    page.visibilityState = "hidden";
    page.dispatchEvent(new Event("visibilitychange"));
    assert.equal(now, before);
    page.visibilityState = "visible";
    page.dispatchEvent(new Event("visibilitychange"));
    assert.equal(now, before + 1_000);
    stop();
    mock.timers.tick(600_000);
    setAppShift(0);
    assert.equal(now, before + 1_000);
  } finally {
    stop();
    mock.timers.reset();
  }
});
