/**
 * Work the server does not have yet, kept in the browser so a reload, a closed tab or a lost connection loses nothing. A key is
 * kind:account:id, so nobody sees the work of another account and signing out finds all of one's own.
 */
const KINDS = ["draft-edits", "exam"];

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
export const unsaved = (accountId: string) => keysOf(accountId).length > 0;
export const forget = (accountId: string) => keysOf(accountId).forEach((k) => localStorage.removeItem(k));

/** Whatever is stored under key, or null; the caller checks its shape. */
export function kept(key: string): unknown {
  try { return JSON.parse(localStorage.getItem(key) ?? "null"); } catch { return null; }
}
