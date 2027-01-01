import type { HomeworkDraft, UsedFile } from "@/types/api";
import { inTime } from "../../assessment/attempt-sync.ts";

export const PAUSE_MS = 1000;
export const LONGEST_MS = 10_000;
export const RETRY_MS = 5000;

export type Work = { answers: Record<string, string>; text: string; files: UsedFile[] };
/** What the browser kept: the work, and the revision of the server it was written on. */
export type KeptWork = Work & { revision: number };
export type DraftSaving = { kind: "saved"; at: string | null } | { kind: "saving" } | { kind: "offline" } | { kind: "refused"; message: string };
/** theirs: the draft was changed in another place; nothing is sent until the learner chooses. */
export type DraftState = { work: Work; revision: number; saving: DraftSaving; theirs: HomeworkDraft | null };

const workOf = (d: Work): Work => ({ answers: d.answers, text: d.text, files: d.files });
/** Empty answers and the order they were written in do not matter; the order of the files does. */
const sameWork = (a: Work, b: Work) => {
  const plain = (w: Work) => JSON.stringify([Object.entries(w.answers).filter(([, v]) => v).sort(([x], [y]) => x.localeCompare(y)), w.text, w.files.map((f) => [f.id, f.note])]);
  return plain(a) === plain(b);
};
/** Whatever the browser gives back, or null when it is not a piece of work. */
export function readKept(v: unknown): KeptWork | null {
  const k = v as KeptWork | null;
  return k && typeof k === "object" && typeof k.revision === "number" && typeof k.text === "string" && k.answers && typeof k.answers === "object" && Array.isArray(k.files) ? k : null;
}

/** Tabs share one place in the browser: what this tab wrote or found there is removed once the server has it, never what another tab put there since. */
export function keeper(read: () => unknown, write: (work: KeptWork | null) => void) {
  let mine = JSON.stringify(read());
  return (work: KeptWork | null) => {
    if (work) mine = JSON.stringify(work);
    else if (JSON.stringify(read()) !== mine) return;
    write(work);
  };
}

/** One id for each piece of work: pressed again without an answer it is the same submission, changed since it is another one. */
export function idPer(newId: () => string = () => crypto.randomUUID()) {
  let last = { work: "", id: "" };
  return (work: string) => (last.work === work ? last : (last = { work, id: newId() })).id;
}

/**
 * Brings the draft of one homework to the server: at the next pause, or after ten seconds of writing, one request at a time. Until the server has it, it stays
 * in the browser. save rejects with code DRAFT_CHANGED and the draft of the server in details when it was changed in another place.
 */
export function draftSync({ save, draft, kept, keep, show }: {
  save: (revision: number, work: Work, signal: AbortSignal) => Promise<HomeworkDraft>; draft: HomeworkDraft; kept: KeptWork | null; /** null: nothing is left to keep. */ keep: (work: KeptWork | null) => void; show: (state: DraftState) => void;
}) {
  const mine = kept && !sameWork(kept, draft) ? kept : null;
  let state: DraftState = { work: workOf(mine ?? draft), revision: draft.revision, saving: { kind: "saved", at: draft.savedAt }, theirs: mine && mine.revision !== draft.revision ? draft : null };
  let unsent = !!mine;
  let sendingNow: Promise<boolean> | null = null;
  let pause: ReturnType<typeof setTimeout> | undefined;
  let retry: ReturnType<typeof setTimeout> | undefined;
  let writingSince: number | null = null;
  let running = false;
  if (kept && !mine) keep(null);

  const set = (patch: Partial<DraftState>) => { state = { ...state, ...patch }; show(state); };
  const stop = () => { clearTimeout(pause); clearTimeout(retry); writingSince = null; };

  /** Sends until nothing is left. False when something could not be sent. */
  const send = (): Promise<boolean> => {
    stop();
    const run = async () => {
      while (unsent) {
        if (state.theirs) return false;
        const work = state.work;
        unsent = false;
        set({ saving: { kind: "saving" } });
        try {
          const reply = await inTime((signal) => save(state.revision, work, signal));
          set({ revision: reply.revision, saving: { kind: "saved", at: reply.savedAt } });
          keep(unsent ? { ...state.work, revision: state.revision } : null);
        } catch (e) {
          unsent = true;
          const { code, status, details } = e as { code?: string; status?: number; details?: HomeworkDraft };
          if (code === "DRAFT_CHANGED" && details) set({ theirs: details, saving: { kind: "saved", at: details.savedAt } });
          else if ((status ?? 500) < 500) set({ saving: { kind: "refused", message: (e as Error).message } });
          else {
            set({ saving: { kind: "offline" } });
            if (running) retry = setTimeout(send, RETRY_MS);
          }
          return false;
        }
      }
      return true;
    };
    return (sendingNow ??= run().finally(() => { sendingNow = null; }));
  };

  return {
    state: () => state,
    /** Returns how to stop. */
    start() {
      running = true;
      if (unsent) void send();
      return () => { running = false; const writing = writingSince !== null; stop(); if (writing) void send(); };
    },
    online() { if (unsent) void send(); },
    edit(change: (work: Work) => Work) {
      const work = change(state.work);
      unsent = true;
      keep({ ...work, revision: state.revision });
      set({ work });
      if (state.theirs || !running) return;
      const now = Date.now();
      writingSince ??= now;
      clearTimeout(pause);
      pause = setTimeout(send, Math.min(PAUSE_MS, Math.max(0, writingSince + LONGEST_MS - now)));
    },
    choose(whose: "mine" | "theirs") {
      const { theirs } = state;
      if (!theirs) return;
      if (whose === "theirs") {
        unsent = false;
        keep(null);
        set({ work: workOf(theirs), revision: theirs.revision, theirs: null, saving: { kind: "saved", at: theirs.savedAt } });
      } else {
        unsent = true;
        set({ revision: theirs.revision, theirs: null });
        keep({ ...state.work, revision: theirs.revision });
        void send();
      }
    },
    /** True once the server has everything. */
    async flush() {
      if (sendingNow) await sendingNow;
      return !state.theirs && (!unsent || (await send()));
    },
  };
}
