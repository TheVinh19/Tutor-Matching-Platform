/** The menu href that owns pathname: the longest one equal to it or a whole-segment prefix of it. */
export function activeHref(pathname: string, hrefs: readonly string[]): string | null {
  let best: string | null = null;
  for (const h of hrefs) {
    if ((pathname === h || pathname.startsWith(h + "/")) && h.length > (best?.length ?? -1)) best = h;
  }
  return best;
}
