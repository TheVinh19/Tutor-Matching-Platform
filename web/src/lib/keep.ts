/**
 * Work the server does not have yet, kept in the browser so a reload, a closed tab or a lost connection loses nothing. A key is
 * kind:account:id, so nobody sees the work of another account and signing out finds all of one's own.
 */
const KINDS = ["draft-edits", "exam", "homework"];

/** An empty object removes the copy. False when the browser does not let the page store anything. */
export function keep(key: string, entries: object): boolean {
  try {
    if (Object.keys(entries).length > 0) localStorage.setItem(key, JSON.stringify(entries));
    else localStorage.removeItem(key);
    return true;
  } catch {
    return false;
  }
}

function keysOf(accountId: string): string[] {
  try {
    return Array.from({ length: localStorage.length }, (_, i) => localStorage.key(i) ?? "").filter((k) => KINDS.some((kind) => k.startsWith(`${kind}:${accountId}:`)));
  } catch {
    return [];
  }
}
/** Where the learner studies (features/places/study-place.ts): one for the tab, whoever chose it. */
export const STUDY_PLACE = "study-place";

export const unsaved = (accountId: string) => keysOf(accountId).length > 0;
export function forget(accountId: string) {
  keysOf(accountId).forEach((k) => localStorage.removeItem(k));
  try {
    const own = Array.from({ length: sessionStorage.length }, (_, i) => sessionStorage.key(i) ?? "").filter((k) => [BOOKING, SEARCH, TIMES].some((kind) => k.startsWith(`${kind}:${accountId}:`)));
    [...own, STUDY_PLACE].forEach((k) => sessionStorage.removeItem(k));
  } catch { /* a browser that stores nothing has nothing to remove */ }
}

/**
 * A booking being filled in, so an expired session does not lose it. Kept for this tab only and not counted as unsaved: it costs a minute to
 * choose again (DESIGN.md, AccountMenu). operation: "new", or "renew-" and the id of the period.
 */
const BOOKING = "booking-draft";
export const bookingKey = (accountId: string, tutorId: string, operation: string) => `${BOOKING}:${accountId}:${tutorId}:${operation}`;
/** null removes it. A browser that refuses only loses the way back. */
export function keepBooking(key: string, draft: object | null) {
  try {
    if (draft) sessionStorage.setItem(key, JSON.stringify(draft));
    else sessionStorage.removeItem(key);
  } catch { /* see above */ }
}
export function keptBooking(key: string): unknown {
  try { return JSON.parse(sessionStorage.getItem(key) ?? "null"); } catch { return null; }
}

/** How long each question of an exam was looked at (features/assessment/use-watch.ts), stored like a booking. */
const TIMES = "exam-time";
export const timesKey = (accountId: string, attemptId: string) => `${TIMES}:${accountId}:${attemptId}`;

/** What was typed in the search box of a list (hooks/use-kept-text.ts): this tab only. */
const SEARCH = "list-search";
export const searchKey = (accountId: string, list: string) => `${SEARCH}:${accountId}:${list}`;
export function keepText(key: string, text: string) {
  try {
    if (text) sessionStorage.setItem(key, text);
    else sessionStorage.removeItem(key);
  } catch { /* the box then starts empty */ }
}
export function keptText(key: string): string {
  try { return sessionStorage.getItem(key) ?? ""; } catch { return ""; }
}

/** Whatever is stored under key, or null; the caller checks its shape. */
export function kept(key: string): unknown {
  try { return JSON.parse(localStorage.getItem(key) ?? "null"); } catch { return null; }
}
