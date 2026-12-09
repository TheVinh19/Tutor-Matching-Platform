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
