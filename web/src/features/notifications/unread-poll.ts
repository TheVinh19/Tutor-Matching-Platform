const EVERY = 30_000;
const PATIENCE = 20_000; // a question without an answer must not stop the next ones

/**
 * Asks for the number of unread notices every 30 seconds while the tab is visible, and at once when it comes back. One timer and one question
 * at a time. set: a count that came with something the person did; an answer to an older question does not replace it.
 */
export function pollUnread(ask: (signal: AbortSignal) => Promise<number>, show: (count: number) => void) {
  let timer: ReturnType<typeof setTimeout> | undefined;
  let question: AbortController | null = null;
  let stopped = false;
  const visible = () => document.visibilityState === "visible";
  /** No timer and no open question; the answer to a dropped one is not looked at. */
  const rest = () => { clearTimeout(timer); question?.abort(); question = null; };
  const later = () => { if (visible()) timer = setTimeout(refresh, EVERY); };
  const refresh = async () => {
    if (stopped || question || !visible()) return;
    clearTimeout(timer);
    const own = question = new AbortController();
    timer = setTimeout(() => own.abort(), PATIENCE);
    const count = await ask(own.signal).catch(() => null);
    if (question !== own) return;
    rest();
    if (count !== null) show(count);
    later();
  };
  const turned = () => { if (visible()) void refresh(); else rest(); };
  document.addEventListener("visibilitychange", turned);
  void refresh();
  return {
    set(count: number) { if (stopped) return; rest(); show(count); later(); },
    stop() { stopped = true; rest(); document.removeEventListener("visibilitychange", turned); },
  };
}
