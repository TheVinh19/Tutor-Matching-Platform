import { fmtClock } from "../../../lib/api.ts";
import type { Session, SessionReport } from "@/types/api";

const MINUTE = 60_000;
/** Up to this far from the server's time a reported time needs no explanation (Reports.CLOSE of booking-service). */
const CLOSE = 10 * MINUTE;

/** What the form starts with: the version being corrected, else the planned lesson as far as it was really held. */
export function reportTimes(s: Pick<Session, "startAt" | "endAt" | "startedAt" | "completedAt">, last: SessionReport | undefined, now: number) {
  if (last) return { from: fmtClock(last.actualStart), to: fmtClock(last.actualEnd) };
  const start = Math.max(Date.parse(s.startAt), Date.parse(s.startedAt ?? s.startAt));
  const end = Math.min(Date.parse(s.endAt), s.completedAt ? Date.parse(s.completedAt) : now);
  return { from: fmtClock(new Date(start).toISOString()), to: fmtClock(new Date(Math.max(start, end)).toISOString()) };
}

/** Whole minutes taught without the breaks, and whether the tutor has to say why these are not the times the server saw. */
export function notesNeeded(s: Pick<Session, "startedAt" | "completedAt">, from: string, to: string, breakMinutes = 0) {
  const far = (said: string, seen: string | null) => !seen || Math.abs(Date.parse(said) - Date.parse(seen)) > CLOSE;
  return { minutes: Math.floor((Date.parse(to) - Date.parse(from)) / MINUTE) - breakMinutes, time: far(from, s.startedAt) || far(to, s.completedAt) };
}
