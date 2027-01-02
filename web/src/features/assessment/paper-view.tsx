"use client";
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight, FileText, ListChecks, ZoomIn, ZoomOut } from "lucide-react";
import { Button } from "@/components/ui/button";
import { fileSrc } from "@/features/coursework/files/files";
import { cn } from "@/lib/utils";
import { placed } from "./importing/page-view";
import type { Box } from "./importing/pages";

/** The page shown, counted from 1, and the place on it to bring into view. */
type At = { page: number; box?: Box | null };
export type PaperState = ReturnType<typeof usePaper>;

/** Which page is open and, where there is room for only one of the two, whether the pages or the sheet are in front. */
export function usePaper() {
  const [at, setAt] = useState<At>({ page: 1 });
  const [front, setFront] = useState(false);
  const left = useRef(0); // where the sheet was scrolled to
  const open = useCallback((next?: At) => {
    if (next) setAt({ ...next });
    left.current = window.scrollY;
    setFront(true);
  }, []);
  const close = useCallback(() => setFront(false), []);
  useLayoutEffect(() => { if (front) return () => window.scrollTo(0, left.current); }, [front]);
  return { at, show: setAt, front, open, close };
}

const MOST = 4;

/**
 * The pages of an exam and, as children, its answer sheet: side by side, or on a narrow screen one over the other, each staying where it was.
 * It ends the page: its foot reaches into the space kept free there, so the pages stay in view to the last question.
 * bar: what else stands above the page. over: lies on the page. instead: takes the place of the page.
 */
export function PaperSplit({ pages, paper: { at, show, front, open, close }, bar, over, instead, children }: {
  pages: string[]; paper: PaperState; bar?: React.ReactNode; over?: React.ReactNode; instead?: React.ReactNode; children: React.ReactNode;
}) {
  const room = useRef<HTMLDivElement>(null), picture = useRef<HTMLImageElement>(null);
  const [zoom, setZoom] = useState(1);
  const scroll = useRef<{ left: number; top: number } | null>(null);
  const pinch = useRef<{ zoom: number; apart: number } | null>(null);
  const [failed, setFailed] = useState<string | null>(null);
  const [round, setRound] = useState(0);
  const page = Math.min(at.page, pages.length), file = pages[page - 1];

  /** x, y: the point that stays where it is, from the corner of the view. */
  const zoomTo = (next: number, x?: number, y?: number) => {
    const el = room.current!, to = Math.min(MOST, Math.max(1, next)), by = to / zoom, px = x ?? el.clientWidth / 2, py = y ?? el.clientHeight / 2;
    scroll.current = { left: (el.scrollLeft + px) * by - px, top: (el.scrollTop + py) * by - py };
    setZoom(to);
  };
  useLayoutEffect(() => { if (scroll.current) room.current?.scrollTo(scroll.current); scroll.current = null; }, [zoom]);
  const settle = useCallback(() => {
    const img = picture.current;
    if (img) room.current?.scrollTo({ left: at.box ? at.box[0] * img.offsetWidth - 16 : 0, top: at.box ? at.box[1] * img.offsetHeight - 16 : 0 });
  }, [at]);
  useEffect(settle, [settle]);
  const next = pages[page];
  useEffect(() => { if (next) new Image().src = fileSrc(next); }, [next]); // ready before it is asked for

  const fingers = (e: React.TouchEvent) => {
    const [a, b] = [e.touches[0], e.touches[1]], frame = room.current!.getBoundingClientRect();
    return { apart: Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY), x: (a.clientX + b.clientX) / 2 - frame.left, y: (a.clientY + b.clientY) / 2 - frame.top };
  };
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 lg:-mb-20 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
      <section aria-label="Trang đề" className={cn("flex flex-col overflow-hidden bg-white max-lg:fixed max-lg:inset-x-0 max-lg:top-14 max-lg:bottom-0 max-lg:z-20 lg:sticky lg:top-44 lg:h-[calc(100dvh-12rem)] lg:rounded-lg lg:border", !front && "max-lg:invisible max-lg:**:transition-none")}>
        {instead || <>
          <div className="flex flex-wrap items-center gap-1 border-b px-2 py-1 text-sm">
            <Button size="icon-lg" variant="ghost" aria-label="Trang trước" title="Trang trước" disabled={page <= 1} onClick={() => show({ page: page - 1 })}><ChevronLeft aria-hidden /></Button>
            <span role="status" className="tabular-nums">Trang {page}/{pages.length}</span>
            <Button size="icon-lg" variant="ghost" aria-label="Trang sau" title="Trang sau" disabled={page >= pages.length} onClick={() => show({ page: page + 1 })}><ChevronRight aria-hidden /></Button>
            <Button size="icon-lg" variant="ghost" aria-label="Thu nhỏ" title="Thu nhỏ" disabled={zoom <= 1} onClick={() => zoomTo(zoom / 1.5)}><ZoomOut aria-hidden /></Button>
            <Button size="icon-lg" variant="ghost" aria-label="Phóng to" title="Phóng to" disabled={zoom >= MOST} onClick={() => zoomTo(zoom * 1.5)}><ZoomIn aria-hidden /></Button>
            {bar}
          </div>
          <div ref={room} tabIndex={0} role="group" aria-label={`Trang ${page}, cuộn để xem`} className="min-h-0 flex-1 touch-pan-x touch-pan-y overflow-auto overscroll-contain bg-muted/40 pb-16 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-inset lg:pb-0"
            onTouchStart={(e) => { pinch.current = e.touches.length === 2 ? { zoom, apart: fingers(e).apart } : null; }}
            onTouchMove={(e) => { if (!pinch.current || e.touches.length !== 2) return; const now = fingers(e); zoomTo((pinch.current.zoom * now.apart) / pinch.current.apart, now.x, now.y); }}
            onTouchEnd={() => { pinch.current = null; }}>
            <div className="relative" style={{ width: `${zoom * 100}%` }}>
              {failed === file ? (
                <div role="alert" className="grid justify-items-center gap-2 p-6 text-sm">Không tải được trang này. <Button variant="outline" onClick={() => { setFailed(null); setRound(round + 1); }}>Thử lại</Button></div>
              // A picture of any size from our own server, kept as sharp as it is.
              // eslint-disable-next-line @next/next/no-img-element
              ) : <img key={`${file}-${round}`} ref={picture} src={fileSrc(file)} alt={`Trang ${page} của đề`} draggable={false} onLoad={settle} onError={() => setFailed(file)} className="block min-h-40 w-full bg-white" />}
              {at.box && !over && <div aria-hidden className="pointer-events-none absolute outline-2 outline-offset-2 outline-info" style={placed(at.box)} />}
              {over}
            </div>
          </div>
        </>}
      </section>
      <div className={cn("min-w-0 lg:pb-20", front && "max-lg:invisible")}>{children}</div>
      <Button size="lg" className="fixed bottom-4 left-4 z-30 h-12 rounded-full px-4 shadow-[0_8px_24px_rgb(29_59_83/0.25)] lg:hidden" onClick={() => (front ? close() : open())}>
        {front ? <><ListChecks aria-hidden /> Về phiếu trả lời</> : <><FileText aria-hidden /> Xem trang đề</>}
      </Button>
    </div>
  );
}
