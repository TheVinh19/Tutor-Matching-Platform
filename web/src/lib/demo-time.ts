/** Helpers for the demo clock screens (plain TS so node --test can run them). */

/** Readable gap: "2 ngày 3 giờ", "45 phút". Rounded to the minute: a +15 phút jump lands a few ms short of 900 s. */
export function fmtShift(seconds: number) {
  const total = Math.round(seconds / 60);
  const days = Math.floor(total / 1440);
  const hours = Math.floor((total % 1440) / 60);
  const minutes = total % 60;
  const parts = [days && `${days} ngày`, hours && `${hours} giờ`, !days && minutes && `${minutes} phút`].filter(Boolean);
  return parts.length ? parts.join(" ") : "dưới 1 phút";
}

/** Vietnam calendar parts of an instant. */
function vnParts(iso: string) {
  const p = Object.fromEntries(new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Ho_Chi_Minh", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
  }).formatToParts(new Date(iso)).map((x) => [x.type, x.value]));
  return { y: Number(p.year), m: Number(p.month), d: Number(p.day), minutes: Number(p.hour) * 60 + Number(p.minute) };
}

/** The next "day `day`, hh:mm" in Vietnam after `iso` (this month if still ahead, otherwise next month). */
export function nextMonthly(iso: string, day: number, hh: number, mm: number) {
  const { y, m, d, minutes } = vnParts(iso);
  const ahead = d < day || (d === day && minutes < hh * 60 + mm);
  const [ty, tm] = ahead ? [y, m] : m === 12 ? [y + 1, 1] : [y, m + 1];
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${ty}-${pad(tm)}-${pad(day)}T${pad(hh)}:${pad(mm)}:00+07:00`;
}
