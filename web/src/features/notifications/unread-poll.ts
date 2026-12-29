const EVERY = 30_000;
const PATIENCE = 20_000; // a question without an answer must not stop the next ones

/**
 * Asks for the number of unread notices every 30 seconds while the tab is visible, and at once when it comes back. One timer and one question
 * at a time. set: a count that came with something the person did; an answer to an older question does not replace it.
 */
export function pollUnread(ask: (signal: AbortSignal) => Promise<number>, show: (count: number) => void) {
  let timer: ReturnType<typeof setTimeout> | undefined;
  let asking = false;
  let stopped = false;
  let version = 0;
  const visible = () => document.visibilityState === "visible";
  const refresh = async () => {
    clearTimeout(timer);
    if (stopped || asking || !visible()) return;
    asking = true;
    const asked = version;
    const count = await ask(AbortSignal.timeout(PATIENCE)).catch(() => null);
    asking = false;
    if (stopped) return;
    if (count !== null && asked === version) show(count);
    if (visible()) timer = setTimeout(refresh, EVERY);
  };
  const turned = () => { if (visible()) void refresh(); else clearTimeout(timer); };
  document.addEventListener("visibilitychange", turned);
  void refresh();
  return {
    set(count: number) { if (stopped) return; version++; show(count); },
    stop() { stopped = true; clearTimeout(timer); document.removeEventListener("visibilitychange", turned); },
  };
}
