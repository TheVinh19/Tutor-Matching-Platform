"use client";
import { useEffect, useRef, useState } from "react";
import { readPicture, stopOcr } from "./ocr";
import { Originals } from "./originals";
import { MAX_PAGES, pageKey, type Page } from "./pages";
import { blocksOf, linesOf, withFigures, type PageRead } from "./pdf-blocks";
import type { SourceBlock } from "@/types/api";

/** How large a page is drawn to be read: about 200 dots to the inch of A4. */
const TO_READ = 2400;
export type PageState = { state: "reading" | "read" | "failed"; by?: "text" | "picture"; message?: string };
export type PageTool = ReturnType<typeof usePages>;

/** Files that stay open as long as the page that shows them. */
export function useOriginals(): Originals | null {
  const [originals, setOriginals] = useState<Originals | null>(null);
  useEffect(() => {
    const opened = new Originals();
    setOriginals(opened);
    return () => opened.close();
  }, []);
  return originals;
}

/** The pages of some files: put in order by the tutor, then read one after the other in this browser. */
export function usePages(files: { id: string }[]) {
  const originals = useOriginals();
  const [pages, setPages] = useState<Page[]>([]);
  const [states, setStates] = useState<Record<string, PageState>>({});
  const [loadError, setLoadError] = useState<Error | null>(null);
  const [round, setRound] = useState(0);
  const [running, setRunning] = useState(false);
  const reads = useRef(new Map<string, PageRead>());
  const stop = useRef<AbortController | null>(null);

  useEffect(() => () => { stop.current?.abort(); stopOcr(); }, []);

  const ids = files.map((f) => f.id).join(" ");
  useEffect(() => {
    if (!originals) return;
    let gone = false;
    void (async () => {
      try {
        const all = await Promise.all(ids.split(" ").filter(Boolean).map(async (fileId) => Array.from({ length: await originals.pages(fileId) }, (_, index): Page => ({ fileId, index, turns: 0, crop: null, removed: false, ocr: false }))));
        if (gone) return;
        setLoadError(null);
        setPages((before) => {
          const now = all.flat(), known = new Set(before.map(pageKey)), wanted = new Set(now.map(pageKey));
          const kept = before.filter((p) => wanted.has(pageKey(p)));
          let room = MAX_PAGES - kept.filter((p) => !p.removed).length;
          return [...kept, ...now.filter((p) => !known.has(pageKey(p))).map((p) => ({ ...p, removed: room-- <= 0 }))];
        });
      } catch (e) {
        if (!gone) setLoadError(e as Error);
      }
    })();
    return () => { gone = true; };
  }, [originals, ids, round]);

  const forget = (key: string) => { reads.current.delete(key); setStates(({ [key]: _, ...rest }) => rest); };
  /** Another look at the page means it is read again. */
  const change = (key: string, fields: Partial<Page>) => {
    if (!("removed" in fields)) forget(key);
    setPages((all) => all.map((p) => (pageKey(p) === key ? { ...p, ...fields } : p)));
  };

  async function readPage(page: Page, signal: AbortSignal): Promise<[PageRead, PageState["by"]]> {
    const layer = page.ocr ? null : await originals!.text(page);
    if (layer) return [{ page, width: layer.width, height: layer.height, lines: withFigures(linesOf(layer.words, layer.width), layer.figures) }, "text"];
    const picture = await originals!.draw(page, TO_READ);
    signal.throwIfAborted();
    return [{ page, width: picture.width, height: picture.height, lines: linesOf(await readPicture(picture, signal), picture.width) }, "picture"];
  }

  /** Reads what is not read yet. Null when it was stopped or a page failed; what is read by then is kept. */
  async function read(): Promise<SourceBlock[] | null> {
    const wanted = pages.filter((p) => !p.removed), control = new AbortController();
    stop.current = control;
    setRunning(true);
    let failed = false;
    try {
      for (const page of wanted) {
        const key = pageKey(page);
        if (reads.current.has(key)) continue;
        setStates((s) => ({ ...s, [key]: { state: "reading" } }));
        try {
          const [result, by] = await readPage(page, control.signal);
          control.signal.throwIfAborted();
          reads.current.set(key, result);
          setStates((s) => ({ ...s, [key]: { state: "read", by } }));
        } catch (e) {
          if (control.signal.aborted) { forget(key); return null; }
          failed = true;
          setStates((s) => ({ ...s, [key]: { state: "failed", message: e instanceof Error ? e.message : "Không đọc được trang này" } }));
        }
      }
      return failed ? null : blocksOf(wanted.map((p) => ({ ...reads.current.get(pageKey(p))!, page: p })));
    } finally {
      stopOcr();
      setRunning(false);
    }
  }

  return { originals, pages, setPages, change, forget, states, running, loadError, reload: () => setRound((n) => n + 1), read, stop: () => stop.current?.abort() };
}
