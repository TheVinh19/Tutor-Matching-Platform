import { addDays } from "./week.ts";

/** Month arithmetic on "YYYY-MM-DD" in UTC, so no time zone moves a day. */
const utc = (iso: string) => new Date(`${iso}T00:00:00Z`);
const isoDay = (iso: string) => utc(iso).getUTCDay() || 7;

/** Same day of another month, or its last day when that month is shorter. */
export function addMonths(iso: string, months: number): string {
  const [year, month, day] = iso.split("-").map(Number);
  const last = new Date(Date.UTC(year, month + months, 0));
  return `${last.toISOString().slice(0, 8)}${String(Math.min(day, last.getUTCDate())).padStart(2, "0")}`;
}

/** The weeks of the month of that day, Monday first; null outside the month. */
export function monthWeeks(iso: string): (string | null)[][] {
  const first = `${iso.slice(0, 8)}01`;
  const count = (utc(addMonths(first, 1)).getTime() - utc(first).getTime()) / 86_400_000;
  const cells: (string | null)[] = Array(isoDay(first) - 1).fill(null);
  for (let i = 0; i < count; i++) cells.push(addDays(first, i));
  while (cells.length % 7) cells.push(null);
  return Array.from({ length: cells.length / 7 }, (_, i) => cells.slice(i * 7, i * 7 + 7));
}

/** Where a key moves to in the calendar, never before min; null for keys it does not use. */
export function moveDay(iso: string, key: string, min: string): string | null {
  const to: Record<string, () => string> = {
    ArrowLeft: () => addDays(iso, -1), ArrowRight: () => addDays(iso, 1), ArrowUp: () => addDays(iso, -7), ArrowDown: () => addDays(iso, 7),
    Home: () => addDays(iso, 1 - isoDay(iso)), End: () => addDays(iso, 7 - isoDay(iso)), PageUp: () => addMonths(iso, -1), PageDown: () => addMonths(iso, 1),
  };
  const day = to[key]?.();
  return day === undefined ? null : day < min ? min : day;
}

/** "Tháng 1, 2027" */
export const monthTitle = (iso: string) => `Tháng ${Number(iso.slice(5, 7))}, ${iso.slice(0, 4)}`;
/** 1 = Monday … 7 = Sunday. */
export const weekday = isoDay;
