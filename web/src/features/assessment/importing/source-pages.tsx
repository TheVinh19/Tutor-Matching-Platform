"use client";
import { useEffect, useMemo, useRef, useState } from "react";
import { ImagePlus, RotateCw, ScanText, SquareDashedMousePointer, X, ZoomIn, ZoomOut } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { Textarea } from "@/components/ui/textarea";
import { cn } from "@/lib/utils";
import { readPicture, stopOcr } from "./ocr";
import type { Originals } from "./originals";
import { PageView, placed, Region } from "./page-view";
import { linesOf } from "./pdf-blocks";
import { pageKey, toOriginal, toShown, type Box, type Page, type Turns } from "./pages";
import type { SourceBlock } from "@/types/api";

type At = Pick<Page, "fileId" | "index">;
/** A part of a page, measured on the page as it was uploaded. */
export type Cut = At & { box: Box };
const ZOOMS = [1, 1.5, 2, 3];

/** The pages an exam was read from, with the blocks of one question marked. target: names the question a part of a page can go to. */
export function SourcePages({ originals, blocks, marked, visible, target, onPicture, onText }: {
  originals: Originals; blocks: SourceBlock[]; marked: SourceBlock[]; visible: boolean; target: string | null; onPicture?: (cut: Cut) => Promise<void>; onText?: (text: string) => void;
}) {
  const room = useRef<HTMLDivElement>(null);
  const [zoom, setZoom] = useState(0);
  const [turns, setTurns] = useState<Turns>(0);
  const [cutting, setCutting] = useState(false);
  const [cut, setCut] = useState<{ page: string; box: Box } | null>(null);
  const [text, setText] = useState<string | null>(null);
  const { run, error, pending } = useAction();
  // In the order they were read; a page that was left out is not here.
  const pages = useMemo(() => [...new Map(blocks.flatMap((b) => (b.page ? [[pageKey(b.page), { ...b.page, turns, crop: null }] as const] : []))).values()], [blocks, turns]);
  const here = useRef<AbortController | null>(null);
  useEffect(() => {
    const control = here.current = new AbortController();
    return () => { control.abort(); stopOcr(); };
  }, []);
  useEffect(() => {
    const first = marked.find((b) => b.page && b.box), frame = room.current;
    if (!first || !frame?.clientHeight) return; // behind the tab: again once it is shown
    const page = frame.querySelector<HTMLElement>(`[data-page="${pageKey(first.page!)}"]`);
    if (page) frame.scrollTo({ top: page.offsetTop + toShown({ turns, crop: null }, first.box!)[1] * page.offsetHeight - 24 });
  }, [marked, turns, visible]);
  const close = () => { setCut(null); setText(null); };
  const chosen = cut && pages.find((p) => pageKey(p) === cut.page);
  const original = (): Cut => ({ fileId: chosen!.fileId, index: chosen!.index, box: toOriginal({ turns, crop: null }, cut!.box) });
  const readText = () => run(async () => {
    const picture = await originals.draw({ ...chosen!, crop: cut!.box }, 1600);
    setText(linesOf(await readPicture(picture, here.current!.signal), picture.width).map((l) => l.text).join("\n"));
  });
  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="flex flex-wrap items-center gap-1 border-b px-2 py-1">
        <Button size="icon-lg" variant="ghost" aria-label="Thu nhỏ" title="Thu nhỏ" disabled={zoom === 0} onClick={() => setZoom(zoom - 1)}><ZoomOut aria-hidden /></Button>
        <Button size="icon-lg" variant="ghost" aria-label="Phóng to" title="Phóng to" disabled={zoom === ZOOMS.length - 1} onClick={() => setZoom(zoom + 1)}><ZoomIn aria-hidden /></Button>
        <Button size="icon-lg" variant="ghost" aria-label="Xoay các trang" title="Xoay các trang" onClick={() => { close(); setTurns(((turns + 1) % 4) as Turns); }}><RotateCw aria-hidden /></Button>
        {onPicture && <Button variant={cutting ? "secondary" : "ghost"} aria-pressed={cutting} onClick={() => { close(); setCutting(!cutting); }}><SquareDashedMousePointer aria-hidden /> Khoanh vùng</Button>}
      </div>
      {cutting && (
        <div className="grid gap-2 border-b bg-muted/40 px-3 py-2 text-sm">
          {!cut ? <p role="status">Kéo một khung quanh hình hoặc công thức cần lấy.</p> : (
            <div className="flex flex-wrap items-center gap-2">
              <Button disabled={!target || pending} onClick={() => void run(async () => { await onPicture!(original()); close(); })}><ImagePlus aria-hidden /> {target ? `Đưa ảnh vào ${target}` : "Chọn câu để đưa ảnh vào"}</Button>
              <Button variant="outline" disabled={pending} onClick={() => void readText()}><ScanText aria-hidden /> {pending ? "Đang làm…" : "Đọc chữ trong vùng"}</Button>
              <Button size="icon-lg" variant="ghost" aria-label="Bỏ vùng đã khoanh" onClick={close}><X aria-hidden /></Button>
            </div>
          )}
          {text !== null && (
            <div className="grid gap-2">
              <Textarea aria-label="Chữ đọc được trong vùng" rows={3} value={text} onChange={(e) => setText(e.target.value)} />
              <Button className="w-fit" variant="outline" disabled={!target || !text.trim()} onClick={() => { onText?.(text.trim()); close(); }}>{target ? `Thêm vào cuối ${target}` : "Chọn câu để thêm chữ"}</Button>
            </div>
          )}
          <ErrorBox error={error} />
        </div>
      )}
      <div ref={room} tabIndex={0} role="group" aria-label="Các trang gốc" className="relative min-h-0 flex-1 overflow-auto bg-muted/40 p-3 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
        <div className="grid gap-3" style={{ width: `${ZOOMS[zoom] * 100}%` }}>
          {pages.map((p, i) => {
            const key = pageKey(p);
            return (
              <div key={key} data-page={key}>
                <PageView originals={originals} page={p} longest={1400 * Math.min(ZOOMS[zoom], 2)} label={`Trang ${i + 1}`}>
                  {marked.filter((b) => b.page && b.box && pageKey(b.page) === key).map((b) => <div key={b.id} aria-hidden className={cn("here absolute outline-2 outline-offset-2 outline-info", b.kind === "UNREADABLE" ? "bg-destructive/10" : "bg-warning/20")} style={placed(toShown(p, b.box!))} />)}
                  {cutting && <Region label={`Trang ${i + 1}`} value={cut?.page === key ? cut.box : null} onChange={(box) => { setText(null); setCut(box && { page: key, box }); }} />}
                </PageView>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
