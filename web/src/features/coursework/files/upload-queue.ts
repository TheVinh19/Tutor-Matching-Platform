import type { StoredFile } from "@/types/api";

export type Sending = {
  /** Stays the same for one file of the list. */ id: string; name: string; size: number;
  state: "waiting" | "sending" | "done" | "failed"; /** 100 while the server still checks the file. */ percent: number; error: string | null; file: StoredFile | null;
};
type Entry = Sending & { /** Sent along, so the same file sent again is one file. */ clientId: string; data: File; abort: AbortController | null };
type Send = (clientId: string, data: File, onProgress: (percent: number) => void, signal: AbortSignal) => Promise<StoredFile>;

/** Sends files a few at a time. One that fails does not hold the others, and only it is sent again. show: called with the list after each change. */
export function uploadQueue({ send, show, atOnce = 3, newId = () => crypto.randomUUID() }: { send: Send; show: (all: Sending[]) => void; atOnce?: number; newId?: () => string }) {
  let all: Entry[] = [];
  const tell = () => show(all.map(({ clientId: _, data: __, abort: ___, ...shown }) => shown));
  const change = (e: Entry, patch: Partial<Entry>) => { Object.assign(e, patch); tell(); };

  const next = () => {
    for (const e of all.filter((x) => x.state === "waiting").slice(0, Math.max(0, atOnce - all.filter((x) => x.state === "sending").length))) void run(e);
  };
  async function run(e: Entry) {
    const abort = new AbortController();
    change(e, { state: "sending", percent: 0, error: null, abort });
    try {
      const file = await send(e.clientId, e.data, (percent) => { if (e.abort === abort) change(e, { percent }); }, abort.signal);
      change(e, { state: "done", percent: 100, file });
    } catch (error) {
      // Its content was cleaned up after a day: that number can never be used again.
      if ((error as { code?: string }).code === "FILE_PURGED") e.clientId = newId();
      change(e, { state: "failed", error: error instanceof Error ? error.message : "Không gửi được tệp" });
    }
    next();
  }
  return {
    add(files: readonly File[]) {
      for (const data of files) all.push({ id: newId(), clientId: newId(), name: data.name, size: data.size, state: "waiting", percent: 0, error: null, file: null, data, abort: null });
      tell();
      next();
    },
    retry(id: string) {
      const e = all.find((x) => x.id === id && x.state === "failed");
      if (e) { change(e, { state: "waiting", error: null }); next(); }
    },
    remove(id: string) {
      const e = all.find((x) => x.id === id);
      all = all.filter((x) => x !== e);
      e?.abort?.abort();
      tell();
      next();
    },
    clear() {
      const old = all;
      all = [];
      old.forEach((e) => e.abort?.abort());
      tell();
    },
  };
}
export type UploadQueue = ReturnType<typeof uploadQueue>;
