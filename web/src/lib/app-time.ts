/**
 * Business time in the browser: real clock + the demo clock shift (profile demo; 0 otherwise). Kept in localStorage so every tab
 * and page load agrees at once. Sign-in, email codes and token expiry keep Date.now() on purpose.
 */
const KEY = "giasu_demo_shift_ms";
/** Fired on window when the shift changes in this tab (the admin page moved the clock). */
export const SHIFT_EVENT = "giasu-demo-shift";

let shiftMs = typeof window === "undefined" ? 0 : Number(window.localStorage.getItem(KEY)) || 0;

export const appNow = () => Date.now() + shiftMs;

export const appShiftMs = () => shiftMs;

/**
 * Calls tick with the business time on every half minute of it, so what opens or ends at a full minute does so on time; also at once when the
 * demo clock moves and when the tab comes back, as browsers hold timers in the background. Returns the way to stop.
 */
export function everyHalfMinute(tick: (now: number) => void) {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const plan = () => { clearTimeout(timer); timer = setTimeout(run, 30_000 - (appNow() % 30_000)); };
  const run = () => { tick(appNow()); plan(); };
  const back = () => { if (document.visibilityState === "visible") run(); };
  plan();
  window.addEventListener(SHIFT_EVENT, run);
  document.addEventListener("visibilitychange", back);
  return () => { clearTimeout(timer); window.removeEventListener(SHIFT_EVENT, run); document.removeEventListener("visibilitychange", back); };
}

/** An instant as the value of a datetime-local field, which has no time zone: Vietnam time, like every time shown in the app. */
export const toInputTime = (iso: string) => new Date(iso).toLocaleString("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" }).slice(0, 16).replace(" ", "T");
/** Back to an instant; undefined for an empty field. */
export const fromInputTime = (value: string) => (value ? `${value}:00+07:00` : undefined);

/** Stores the server's shift; returns true when it changed (the caller may reload so every view uses it). */
export function setAppShift(ms: number) {
  const changed = Math.abs(ms - shiftMs) > 1000;
  shiftMs = ms;
  if (typeof window !== "undefined") {
    if (ms) window.localStorage.setItem(KEY, String(ms));
    else window.localStorage.removeItem(KEY);
    if (changed) window.dispatchEvent(new Event(SHIFT_EVENT));
  }
  return changed;
}
