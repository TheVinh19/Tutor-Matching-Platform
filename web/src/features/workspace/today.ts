import { dayOf } from "../../lib/week.ts";
import { byStart } from "../booking/plan/schedule.ts";
import { UNSETTLED } from "../booking/plan/session-state.ts";
import type { Session, SessionStatus } from "@/types/api";

const NOT_HELD: SessionStatus[] = [...UNSETTLED, "HELD", "RELEASED", "CANCELLED", "FAILED_TUTOR", "FORFEITED"];
/** The sessions of today that take place or did, by time. One that was called off or waits for a new time is not one of them. */
export const sessionsToday = <T extends Pick<Session, "id" | "status" | "startAt">>(sessions: readonly T[], now: number): T[] => {
  const today = dayOf(new Date(now).toISOString());
  return byStart(sessions.filter((s) => dayOf(s.startAt) === today && !NOT_HELD.includes(s.status)));
};
