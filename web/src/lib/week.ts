import { DAY_LABEL } from "../config/labels.ts";
import { appNow } from "./app-time.ts";

/** A weekday time range, "HH:MM". */
export type Block = { dayOfWeek: number; startTime: string; endTime: string };

/** Same rules as booking-service Schedule: 08:00-22:00, 120-minute sessions, 60-minute gap between a tutor's sessions. */
export const DAY_START = 8 * 60;
export const DAY_END = 22 * 60;
export const SESSION = 120;
export const GAP = 60;
/** Snap step of the calendar. shortcut: 30-minute snapping only; switch to 15 if quarter-hour starts are needed. */
export const STEP = 30;

export const toMin = (t: string) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5));
export const toTime = (m: number) => `${String(Math.floor(m / 60)).padStart(2, "0")}:${String(m % 60).padStart(2, "0")}`;
export const block = (dayOfWeek: number, from: number, to: number): Block => ({ dayOfWeek, startTime: toTime(from), endTime: toTime(to) });
/** API times come as "08:00:00"; also turns {dayOfWeek,startTime} session starts into 2h blocks. */
export const norm = (b: { dayOfWeek: number; startTime: string; endTime?: string }) =>
  block(b.dayOfWeek, toMin(b.startTime), b.endTime ? toMin(b.endTime) : toMin(b.startTime) + SESSION);
export const sameBlock = (a: Block, b: Block) => a.dayOfWeek === b.dayOfWeek && a.startTime === b.startTime && a.endTime === b.endTime;
/** Same day and closer than `gap` minutes (0 = plain overlap). */
export const clashes = (a: Block, b: Block, gap = 0) =>
  a.dayOfWeek === b.dayOfWeek && toMin(a.startTime) < toMin(b.endTime) + gap && toMin(b.startTime) < toMin(a.endTime) + gap;
export const inside = (outer: Block, inner: Block) =>
  outer.dayOfWeek === inner.dayOfWeek && toMin(outer.startTime) <= toMin(inner.startTime) && toMin(inner.endTime) <= toMin(outer.endTime);
/** At least one session long and inside the teaching day. */
export function fitWindow(day: number, from: number, to: number) {
  const end = Math.min(DAY_END, Math.max(to, from + SESSION));
  return block(day, Math.min(from, end - SESSION), end);
}

export const shortDay = (d: number) => DAY_LABEL[d].replace("Thứ ", "T").replace("Chủ nhật", "CN");

/** Adds a window, merging it with windows of the same day it touches or overlaps. */
export function addWindow(windows: Block[], w: Block) {
  let from = toMin(w.startTime);
  let to = toMin(w.endTime);
  const rest = windows.filter((x) => {
    const touches = x.dayOfWeek === w.dayOfWeek && toMin(x.startTime) <= to && from <= toMin(x.endTime);
    if (touches) { from = Math.min(from, toMin(x.startTime)); to = Math.max(to, toMin(x.endTime)); }
    return !touches;
  });
  return [...rest, block(w.dayOfWeek, from, to)];
}

/** "T3 09:00–11:00, T5 17:30–19:30" for summaries. */
export function describeBlocks(blocks: Block[]) {
  return [...blocks]
    .sort((a, b) => a.dayOfWeek - b.dayOfWeek || a.startTime.localeCompare(b.startTime))
    .map((b) => `${shortDay(b.dayOfWeek)} ${b.startTime}–${b.endTime}`)
    .join(", ");
}

/** Number of dated sessions the weekly blocks give between two ISO dates (inclusive). */
export function countSessions(blocks: Block[], startDate: string, endDate: string) {
  let n = 0;
  for (let d = new Date(`${startDate}T00:00:00Z`); d <= new Date(`${endDate}T00:00:00Z`); d.setUTCDate(d.getUTCDate() + 1)) {
    const dow = d.getUTCDay() || 7;
    n += blocks.filter((b) => b.dayOfWeek === dow).length;
  }
  return n;
}

/** The weekly session an instant falls on, in Vietnam time. */
export function cellOf(iso: string): Block {
  const local = new Date(new Date(iso).getTime() + 7 * 3_600_000); // Vietnam has no daylight saving
  const start = local.getUTCHours() * 60 + local.getUTCMinutes();
  return block(local.getUTCDay() || 7, start, start + SESSION);
}

/** The date in Vietnam an instant falls on, "YYYY-MM-DD". */
export const dayOf = (iso: string) => new Date(new Date(iso).getTime() + 7 * 3_600_000).toISOString().slice(0, 10);
const weekdayOf = (date: string) => new Date(`${date}T00:00:00Z`).getUTCDay() || 7;
/** The Monday of the week of a date. */
export const mondayOf = (date: string) => addDays(date, 1 - weekdayOf(date));
/** "06/01" from a date. */
export const shortDate = (date: string) => `${date.slice(8, 10)}/${date.slice(5, 7)}`;
/** "T4, 06/01" from an instant, for lists. */
export const dayText = (iso: string) => `${shortDay(weekdayOf(dayOf(iso)))}, ${shortDate(dayOf(iso))}`;
/** "Thứ 4, 06/01/2027" from an instant. */
export const longDayText = (iso: string) => `${DAY_LABEL[weekdayOf(dayOf(iso))]}, ${shortDate(dayOf(iso))}/${dayOf(iso).slice(0, 4)}`;

/** "Thứ 4, 06/01/2027" from a date. */
export const longDate = (date: string) => longDayText(`${date}T00:00:00+07:00`);

/** ISO date helpers in Vietnam time. */
export const isoToday = () => new Date(appNow()).toLocaleDateString("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" });
export const addDays = (iso: string, days: number) => {
  const d = new Date(`${iso}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
};

/**
 * What cannot be chosen in the week starting `week` (a Monday), Vietnam time: earlier dates, and those after maxDate. Today keeps only the
 * time from now (the next grid step), or is closed too once a 2h session no longer fits before 22:00.
 */
export function weekLimits(week: string, maxDate?: string, now = appNow()) {
  const vn = new Date(now + 7 * 3_600_000);
  const today = vn.toISOString().slice(0, 10);
  const minute = (Math.floor((vn.getUTCHours() * 60 + vn.getUTCMinutes()) / STEP) + 1) * STEP; // booking takes the minute after this one
  const day = vn.getUTCDay() || 7;
  const todayInWeek = addDays(week, day - 1) === today;
  const tooLate = minute > DAY_END - SESSION;
  const closed = (date: string) => date < today || (maxDate !== undefined && date > maxDate) || (date === today && tooLate);
  return {
    disabledDays: [1, 2, 3, 4, 5, 6, 7].filter((d) => closed(addDays(week, d - 1))),
    pastUntil: todayInWeek && !tooLate && minute > DAY_START ? { dayOfWeek: day, minute } : undefined,
  };
}
