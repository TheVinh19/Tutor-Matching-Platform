import type { WatchKind } from "@/types/api";

export type WatchEvent = { clientId: string; kind: WatchKind; at: string };
type Box = { position: number; top: number; bottom: number };

/** Longer between two ticks means that the device slept or the page stood still. */
const GAP_MS = 5000;
const MAX_AT_ONCE = 50;

/** The question the learner looks at: the one over the middle of the window, else the closest that can be seen. */
export function nearest(boxes: Box[], middle: number, height: number): number | null {
  let best: number | null = null, least = Infinity;
  for (const { position, top, bottom } of boxes) {
    if (bottom <= top || bottom <= 0 || top >= height) continue;
    const away = Math.max(top - middle, middle - bottom, 0);
    if (away < least) { best = position; least = away; }
  }
  return best;
}

/** Counts up how long each question was looked at in this tab, in milliseconds. counted: from before a reload. */
export function stopwatch(counted: Record<number, number>) {
  const all = { ...counted };
  let last: { position: number | null; at: number } | null = null;
  return {
    /** position: what is looked at from now on, null for nothing. */
    tick(position: number | null, at: number) {
      if (last?.position != null && at > last.at && at - last.at <= GAP_MS) all[last.position] = (all[last.position] ?? 0) + at - last.at;
      last = { position, at };
    },
    counted: () => all,
    /** Whole seconds, everything so far. */
    seconds: (): Record<number, number> => Object.fromEntries(Object.entries(all).map(([p, ms]) => [p, Math.floor(ms / 1000)])),
  };
}

/** Tells the server what happened, oldest first. What cannot be sent goes along with the next event or flush. */
// shortcut: events wait in memory, so those of a tab closed while offline are lost, keep them in sessionStorage if tutors miss them.
export function eventQueue(send: (events: WatchEvent[]) => Promise<unknown>, now: () => number) {
  let waiting: WatchEvent[] = [];
  let running: Promise<void> | null = null;
  const run = async () => {
    while (waiting.length > 0) {
      const batch = waiting.slice(0, MAX_AT_ONCE);
      try {
        await send(batch);
      } catch (e) {
        const status = (e as { status?: number }).status ?? 0;
        if (status < 400 || status >= 500) return; // not answered: try again later
      }
      waiting = waiting.slice(batch.length);
    }
  };
  const flush = () => (running ??= run().finally(() => { running = null; }));
  return {
    add(kind: WatchKind) {
      waiting.push({ clientId: crypto.randomUUID(), kind, at: new Date(now()).toISOString() });
      void flush();
    },
    flush,
  };
}
