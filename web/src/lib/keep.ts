/** Work the server does not have yet, kept in the browser so a reload, a closed tab or a lost connection loses nothing. */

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

/** Whatever is stored under key, or null; the caller checks its shape. */
export function kept(key: string): unknown {
  try { return JSON.parse(localStorage.getItem(key) ?? "null"); } catch { return null; }
}
