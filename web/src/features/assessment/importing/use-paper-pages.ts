"use client";
import { useEffect, useRef, useState } from "react";
import { sendFile } from "@/features/coursework/files/uploader";
import { pictureFile, type Originals } from "./originals";
import { MAX_PAGES, toShown, type Box, type Shape } from "./pages";
import { reshaped } from "./paper";
import { useOriginals } from "./use-pages";
import type { DraftStore } from "../composer/use-draft";
import type { DraftQuestion } from "@/types/api";

/** How a page for learners is made: this page of this file, turned, cropped, and black where masks (places of the page as it is in the file) are. */
export type Drawn = Shape & { from: { fileId: string; index: number }; masks: Box[] };

/** The longer side of a page that learners get, in dots: small print stays sharp when they zoom in. */
const LONGEST = 2200;

/** The pages of an exam taken on them. Learners get pictures drawn here, never the file, which stays on this device. */
export function usePaperPages(store: DraftStore) {
  const originals = useOriginals();
  const drawn = useRef(new Map<string, Drawn>()); // of the pages made since the composer was opened: what was covered can be uncovered
  const stop = useRef<AbortController | null>(null);
  const [doing, setDoing] = useState<string | null>(null);
  useEffect(() => {
    const leaving = new AbortController();
    stop.current = leaving;
    return () => leaving.abort();
  }, []);

  const pages = store.draft?.paper?.pages ?? [];
  const send = async (canvas: HTMLCanvasElement, name: string) => (await sendFile(crypto.randomUUID(), await pictureFile(canvas, name), () => {}, stop.current!.signal)).id;
  const working = async <T,>(what: string, task: () => Promise<T>) => {
    setDoing(what);
    try { return await task(); } finally { setDoing(null); }
  };
  const whole = (fileId: string): Drawn => ({ from: { fileId, index: 0 }, turns: 0, crop: null, masks: [] });
  /** How the page was made; of a page from an earlier visit only the picture itself is left. */
  const made = (fileId: string) => drawn.current.get(fileId) ?? whole(fileId);

  const add = (files: File[]) => working("Đang mở tệp…", async () => {
    const all = (await Promise.all(files.map(async (file) => {
      const id = originals!.add(file);
      return Array.from({ length: await originals!.pages(id) }, (_, index) => ({ fileId: id, index }));
    }))).flat();
    if (pages.length + all.length > MAX_PAGES) throw new Error(`Mỗi đề có tối đa ${MAX_PAGES} trang, tệp vừa chọn có ${all.length} trang. Hãy tách riêng phần đề cần dùng rồi chọn lại`);
    const sent: string[] = [];
    for (const from of all) {
      setDoing(`Đang xử lý trang ${sent.length + 1}/${all.length}…`);
      const page: Drawn = { ...whole(""), from }, id = await send(await draw(originals!, page), `trang-${pages.length + sent.length + 1}.jpg`);
      drawn.current.set(id, page);
      sent.push(id);
    }
    await store.paper.pages([...pages, ...sent.map((fileId) => ({ fileId }))]);
  });

  /** The page made another way takes the place of the old one; the pictures of its questions are cut anew, for they may show what is covered now. */
  const redraw = (fileId: string, next: Drawn, questions: DraftQuestion[]) => working("Đang lưu trang…", async () => {
    const no = pages.findIndex((p) => p.fileId === fileId) + 1, canvas = await draw(originals!, next);
    const page = await send(canvas, `trang-${no}.jpg`);
    const cuts: { q: DraftQuestion; box: Box | null; file: string | null }[] = [];
    for (const q of questions) {
      const place = q.body.paper;
      if (place?.page !== no || !place.box) continue;
      const box = reshaped(made(fileId), next, place.box);
      cuts.push({ q, box, file: box && (await send(cutOut(canvas, box), `cau-${place.no}.jpg`)) });
    }
    await store.paper.pages(pages.map((p) => (p.fileId === fileId ? { fileId: page, replaces: fileId } : p)));
    drawn.current.set(page, next);
    for (const { q, box, file } of cuts) await store.paper.region(q.id, file, box);
  });

  /** box: the question on its page, which is the one shown. */
  const frame = (q: DraftQuestion, page: number, box: Box) => working("Đang lưu vùng…", async () => {
    const picture = await originals!.draw({ ...whole("").from, fileId: pages[page - 1].fileId, turns: 0, crop: null }, LONGEST);
    const file = await send(cutOut(picture, box), `cau-${q.body.paper!.no}.jpg`);
    if (q.body.paper!.page !== page) store.edit(q.id, { body: { ...q.body, paper: { ...q.body.paper!, page, box: null } } });
    await store.paper.region(q.id, file, box);
  });
  return { originals, pages, doing, made, add, redraw, frame };
}
export type PaperPages = ReturnType<typeof usePaperPages>;

async function draw(originals: Originals, page: Drawn): Promise<HTMLCanvasElement> {
  const canvas = await originals.draw({ ...page.from, turns: page.turns, crop: page.crop }, LONGEST);
  const pen = canvas.getContext("2d")!;
  pen.setTransform(1, 0, 0, 1, 0, 0);
  pen.fillStyle = "#000";
  for (const mask of page.masks) {
    const [x, y, w, h] = toShown(page, mask), left = Math.floor(x * canvas.width), top = Math.floor(y * canvas.height);
    pen.fillRect(left, top, Math.ceil((x + w) * canvas.width) - left, Math.ceil((y + h) * canvas.height) - top);
  }
  return canvas;
}

function cutOut(page: HTMLCanvasElement, [x, y, w, h]: Box): HTMLCanvasElement {
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(w * page.width));
  canvas.height = Math.max(1, Math.round(h * page.height));
  canvas.getContext("2d")!.drawImage(page, x * page.width, y * page.height, w * page.width, h * page.height, 0, 0, canvas.width, canvas.height);
  return canvas;
}
