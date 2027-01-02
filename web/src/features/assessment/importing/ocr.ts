import type { Worker } from "tesseract.js";
import type { Word } from "./pdf-blocks";

let started: Promise<Worker> | null = null;

/** Ends the reader and gives its memory back. What it was reading is dropped. */
export function stopOcr() {
  void started?.then((w) => w.terminate(), () => {});
  started = null;
}

/** The words of a picture with their places in it. The reader runs in its own thread and is loaded, about 5 MB, the first time. */
export async function readPicture(picture: HTMLCanvasElement, signal?: AbortSignal): Promise<Word[]> {
  signal?.throwIfAborted(); // before the reader is loaded for nobody
  started ??= import("tesseract.js").then(({ createWorker }) => createWorker("vie", 1, { workerPath: "/ocr/worker.min.js", corePath: "/ocr", langPath: "/ocr", workerBlobURL: false, errorHandler: () => {} }));
  const stopped = new Promise<never>((_, no) => signal?.addEventListener("abort", () => no(new DOMException("", "AbortError")), { once: true }));
  let worker: Worker;
  try {
    worker = await Promise.race([started, stopped]);
  } catch (e) {
    started = null; // tried anew the next time
    throw signal?.aborted ? e : new Error("Không tải được bộ đọc chữ. Kiểm tra mạng rồi thử lại");
  }
  const { data } = await Promise.race([worker.recognize(picture, {}, { blocks: true, text: false }), stopped]);
  return (data.blocks ?? []).flatMap((b) => b.paragraphs).flatMap((p) => p.lines).flatMap((l) => l.words)
    .map(({ text, confidence, bbox: { x0, y0, x1, y1 } }) => ({ text, sure: confidence, box: [x0, y0, x1 - x0, y1 - y0] }));
}
