import assert from "node:assert/strict";
import test from "node:test";
import type { Session, SessionStatus } from "@/types/api";
import { sessionsToday } from "./today.ts";

const s = (id: string, startAt: string, status: SessionStatus = "SCHEDULED") => ({ id, startAt, status }) as Session;

test("today goes by the calendar day in Vietnam and leaves out what does not take place", () => {
  const now = Date.parse("2026-12-30T23:30:00+07:00");
  const list = [
    s("late", "2026-12-30T20:00:00+07:00"), s("early", "2026-12-30T08:00:00+07:00", "CONFIRMED"),
    s("off", "2026-12-30T10:00:00+07:00", "CANCELLED"), s("moving", "2026-12-30T12:00:00+07:00", "MAKEUP_PENDING"),
    s("yesterday", "2026-12-29T20:00:00+07:00"), s("tomorrow", "2026-12-31T08:00:00+07:00"),
  ];
  assert.deepEqual(sessionsToday(list, now).map((x) => x.id), ["early", "late"]);
});
