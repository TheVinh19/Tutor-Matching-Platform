import { choose, lastAnswers, received, sending, unsentAnswers, type AnswerAt, type LastAnswer, type SaveReply, type Sheet } from "./answers.ts";
import type { Saving } from "./composer/use-draft";

/** A request without a reply for this long is sent again. The server takes last answers for a minute, which is time for four tries. */
export const GIVE_UP_MS = 10_000;
export const RETRY_AFTER_MS = 5000;
/** An essay goes out when the writer pauses this long, or keeps writing for the longest time. */
export const PAUSE_MS = 1000;
export const LONGEST_MS = 10_000;

/** The attempt is closed on the server. Submitting again then returns its result. */
export const isOver = (e: unknown) => ["TIME_OVER", "ALREADY_SUBMITTED"].includes((e as { code?: string }).code ?? "");
/** The server has answered and will not say anything else next time. */
const isRefused = (e: unknown) => ((e as { status?: number }).status ?? 500) < 500;

export type AttemptState = { sheet: Sheet; saving: Saving; over: boolean; overError: Error | null };
type Server<R> = {
  save: (answers: AnswerAt[], signal: AbortSignal) => Promise<SaveReply>;
  submit: (answers: LastAnswer[], signal: AbortSignal) => Promise<R>;
};

/** Rejects like a lost connection when no reply comes in time. The request may still reach the server. */
export async function inTime<T>(call: (signal: AbortSignal) => Promise<T>): Promise<T> {
  const giveUp = new AbortController();
  const timer = setTimeout(() => giveUp.abort(new Error("Máy chủ chưa phản hồi. Kiểm tra kết nối rồi thử lại")), GIVE_UP_MS);
  try {
    return await call(giveUp.signal);
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Brings the answers of one attempt to the server. Every answer goes out as soon as it is chosen, an essay at the next pause, one request at a time. When the time is up
 * nothing can be chosen any more, and the submission carries what the server may lack until it is answered. It waits for no other request: it
 * names the choices still on their way, so the server knows which of the two is the newer one, in whatever order they arrive.
 */
export function attemptSync<R>({ save, submit, sheet, now, deadline, keep, show, done }: Server<R> & {
  sheet: Sheet;
  /** The time of the server, in milliseconds like deadline. */
  now: () => number;
  deadline: number;
  /** Stores what the server does not have yet. */
  keep: (unsent: Sheet["unsent"]) => void;
  show: (state: AttemptState) => void;
  done: (result: R) => void;
}) {
  let state: AttemptState = { sheet, saving: { kind: "saved", at: null }, over: false, overError: null };
  let running = false;
  let sendingNow: Promise<boolean> | null = null;
  let submitting: Promise<void> | null = null;
  let retry: ReturnType<typeof setTimeout> | undefined;
  let pause: ReturnType<typeof setTimeout> | undefined;
  let writingSince: number | null = null;

  const set = (patch: Partial<AttemptState>) => {
    state = { ...state, ...patch };
    if (patch.sheet) keep(patch.sheet.unsent);
    show(state);
  };
  const again = (what: () => unknown) => {
    clearTimeout(retry);
    if (running) retry = setTimeout(what, RETRY_AFTER_MS);
  };

  /** Sends until nothing is left. False when something could not be sent. */
  const send = (): Promise<boolean> => {
    clearTimeout(pause);
    writingSince = null;
    const run = async () => {
      for (;;) {
        const batch = unsentAnswers(state.sheet);
        if (batch.length === 0) return true;
        set({ sheet: sending(state.sheet, batch), saving: { kind: "saving" } });
        try {
          const reply = await inTime((signal) => save(batch, signal));
          set({ sheet: received(state.sheet, batch, reply), saving: { kind: "saved", at: now() } });
        } catch (e) {
          if (isOver(e)) {
            timeUp();
            return true;
          }
          if (isRefused(e)) set({ saving: { kind: "refused", message: (e as Error).message } });
          else {
            set({ saving: { kind: "offline" } });
            if (!state.over) again(send);
          }
          return false;
        }
      }
    };
    return (sendingNow ??= run().finally(() => { sendingNow = null; }));
  };

  /** The clock and the button must not both submit: whoever comes second waits for the same request. */
  const finish = (): Promise<void> => {
    const run = async () => {
      const result = await inTime((signal) => submit(lastAnswers(state.sheet), signal));
      set({ sheet: { ...state.sheet, unsent: {}, conflicts: {} } }); // a reply that comes later finds nothing to keep
      done(result);
    };
    return (submitting ??= run().finally(() => { submitting = null; }));
  };

  const close = async () => {
    clearTimeout(retry);
    try {
      await finish();
    } catch (e) {
      set({ overError: e as Error });
      if (!isRefused(e)) again(close);
    }
  };

  /** From here on the answers stay as they are. */
  function timeUp() {
    if (state.over) return;
    set({ over: true });
    void close();
  }

  return {
    /** Sends what was kept from before a reload. Returns how to stop. */
    start() {
      running = true;
      void (state.over ? close() : send());
      return () => {
        running = false;
        clearTimeout(retry);
        if (writingSince !== null && !state.over) void send(); // leaving for another page of the app
      };
    },
    online() { void (state.over ? close() : send()); },
    /** writing: a piece of an essay, more will follow. */
    pick(position: number, choice: string | null, writing = false) {
      if (state.over || now() >= deadline) return timeUp(); // the clock on the page may be a second late, more in a sleeping tab
      set({ sheet: choose(state.sheet, position, choice) });
      if (!writing) return void send();
      writingSince ??= now();
      clearTimeout(pause);
      pause = setTimeout(send, Math.min(PAUSE_MS, Math.max(0, writingSince + LONGEST_MS - now())));
    },
    /** The learner's button. Only what the server has counts, so everything must be there first. */
    async submit() {
      if (!(await send())) throw new Error("Còn câu trả lời chưa lưu được. Kiểm tra kết nối rồi nộp lại");
      if (Object.keys(state.sheet.conflicts).length > 0) throw new Error("Có câu được trả lời khác nhau trên hai thiết bị. Chọn câu trả lời muốn giữ rồi nộp lại");
      await finish();
    },
    timeUp,
  };
}
