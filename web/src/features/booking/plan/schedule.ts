import { cellOf, dayOf, mondayOf, sameBlock, toMin, toTime, type Block } from "../../../lib/week.ts";
import type { Session, SessionMove, SlotChange } from "@/types/api";

/** What a summary needs of a session; the lines of an invoice have it too. */
export type Dated = Pick<Session, "id" | "startAt" | "endAt">;

/** One weekly time and the days it is on. from, to: dates of its first and last session. */
export type SlotGroup = { days: number[]; startTime: string; endTime: string; count: number; from: string; to: string };
export type ScheduleShape = {
  groups: SlotGroup[];
  /** Sessions at a time that is no weekly one, with nothing on record that says why. */
  odd: Dated[];
  first: string | null; last: string | null;
  /** Length of every session, null when they differ. */
  minutes: number | null;
};

const minutesOf = (s: Dated) => (new Date(s.endAt).getTime() - new Date(s.startAt).getTime()) / 60_000;
export const byStart = <T extends Pick<Dated, "id" | "startAt">>(sessions: readonly T[]) =>
  [...sessions].sort((a, b) => new Date(a.startAt).getTime() - new Date(b.startAt).getTime() || a.id.localeCompare(b.id));

/** Where each moved session was first; sessions that are back at their old time are left out. */
export function movedFrom(sessions: readonly Dated[], moves: readonly SessionMove[]): Map<string, string> {
  const from = new Map<string, string>();
  for (const m of moves) if (!from.has(m.sessionId)) from.set(m.sessionId, m.fromStart);
  for (const s of sessions) if (from.get(s.id) && new Date(from.get(s.id)!).getTime() === new Date(s.startAt).getTime()) from.delete(s.id);
  return from;
}

/** The earlier times of one session, the latest first. Empty also when nothing is on record: a change of the weekly time leaves no old time per session. */
export const earlierTimes = (id: string, moves: readonly SessionMove[]) => moves.filter((m) => m.sessionId === id).reverse();

/** The open request to change the weekly time that would move this session. Until it is in force the session keeps its time. */
export const pendingChangeOf = (s: Pick<Session, "planId" | "status" | "startAt">, changes: readonly SlotChange[], now: number) =>
  changes.find((c) => {
    const cell = cellOf(s.startAt);
    return c.planId === s.planId && s.status === "SCHEDULED" && ["PENDING", "AWAITING_PAYMENT"].includes(c.status) && now < Date.parse(c.expiresAt)
      && cell.dayOfWeek === c.fromDay && cell.startTime === c.fromTime.slice(0, 5) && dayOf(s.startAt) >= c.effectiveFrom;
  }) ?? null;

/**
 * The weekly times of a period, read from its real sessions. A time counts as weekly when the learner asked for it or when two sessions
 * are on it; a moved session counts for the time it was moved from. split: the weekly times changed during the period, so days are
 * not put together: each has its own first and last date.
 */
export function shapeOf(sessions: readonly Dated[], preferred: readonly Block[], moves: readonly SessionMove[] = [], split = false): ScheduleShape {
  const from = movedFrom(sessions, moves);
  const cells: { cell: Block; sessions: { s: Dated; day: string }[] }[] = [];
  for (const s of byStart(sessions)) {
    const start = from.get(s.id) ?? s.startAt;
    const at = cellOf(start);
    const cell = { ...at, endTime: toTime(toMin(at.startTime) + minutesOf(s)) };
    const known = cells.find((c) => sameBlock(c.cell, cell));
    if (known) known.sessions.push({ s, day: dayOf(start) });
    else cells.push({ cell, sessions: [{ s, day: dayOf(start) }] });
  }
  const weekly = cells.filter((c) => c.sessions.length > 1 || preferred.some((p) => sameBlock(p, c.cell)));
  const groups: SlotGroup[] = [];
  for (const { cell, sessions: own } of weekly.sort((a, b) => a.cell.dayOfWeek - b.cell.dayOfWeek || a.cell.startTime.localeCompare(b.cell.startTime))) {
    const days = own.map((o) => o.day).sort();
    const same = split ? undefined : groups.find((g) => g.startTime === cell.startTime && g.endTime === cell.endTime);
    if (same) {
      same.days.push(cell.dayOfWeek);
      same.count += own.length;
      if (days[0] < same.from) same.from = days[0];
      if (days.at(-1)! > same.to) same.to = days.at(-1)!;
    } else {
      groups.push({ days: [cell.dayOfWeek], startTime: cell.startTime, endTime: cell.endTime, count: own.length, from: days[0], to: days.at(-1)! });
    }
  }
  const all = byStart(sessions);
  const lengths = new Set(all.map(minutesOf));
  return {
    groups, odd: cells.filter((c) => !weekly.includes(c)).flatMap((c) => c.sessions.map((o) => o.s)),
    first: all[0]?.startAt ?? null, last: all.at(-1)?.startAt ?? null, minutes: lengths.size === 1 ? [...lengths][0] : null,
  };
}

/** The same for a request without sessions yet: only the times that were asked for. */
export function wishedGroups(preferred: readonly Block[]): Pick<SlotGroup, "days" | "startTime" | "endTime">[] {
  const groups: Pick<SlotGroup, "days" | "startTime" | "endTime">[] = [];
  for (const p of [...preferred].sort((a, b) => a.dayOfWeek - b.dayOfWeek || a.startTime.localeCompare(b.startTime))) {
    const same = groups.find((g) => g.startTime === p.startTime && g.endTime === p.endTime);
    if (same) same.days.push(p.dayOfWeek);
    else groups.push({ days: [p.dayOfWeek], startTime: p.startTime, endTime: p.endTime });
  }
  return groups;
}

export type Week<T> = { monday: string; no: number; sessions: T[] };

/** Monday-to-Sunday weeks that have sessions, by the time each session is at now. Week 1 is the one the period starts in, so a week without sessions leaves a gap in the numbers. */
export function weeksOf<T extends Pick<Session, "id" | "startAt">>(sessions: readonly T[], startDate?: string | null): Week<T>[] {
  const weeks = new Map<string, T[]>();
  for (const s of byStart(sessions)) {
    const monday = mondayOf(dayOf(s.startAt));
    weeks.set(monday, [...(weeks.get(monday) ?? []), s]);
  }
  const mondays = [...weeks.keys()];
  const start = startDate ? mondayOf(startDate) : mondays[0];
  const first = start < mondays[0] ? start : mondays[0];
  return mondays.map((monday) => ({
    monday, no: Math.round((Date.parse(monday) - Date.parse(first)) / (7 * 86_400_000)) + 1, sessions: weeks.get(monday)!,
  }));
}

/** The weekly sessions of a period: distinct weekday/time among its last 7 days of sessions (after any slot change). */
export function weeklySlots(sessions: readonly Session[]): Block[] {
  const live = sessions.filter((s) => s.status !== "CANCELLED" && s.status !== "RELEASED");
  if (!live.length) return [];
  const last = Math.max(...live.map((s) => new Date(s.startAt).getTime()));
  const cells = live.filter((s) => new Date(s.startAt).getTime() > last - 7 * 86_400_000).map((s) => cellOf(s.startAt));
  return cells.filter((c, i) => cells.findIndex((o) => o.dayOfWeek === c.dayOfWeek && o.startTime === c.startTime) === i);
}
