"use client";
import { useEffect, useRef, useState } from "react";
import { cn } from "@/lib/utils";
import type { Originals } from "./originals";
import type { Box, Page } from "./pages";

const A4 = Math.SQRT2;

/** One page, drawn when it comes near the screen and given back when it is far away. children lie over it, placed in parts of it. */
export function PageView({ originals, page, longest, label, children, className }: {
  originals: Originals; page: Pick<Page, "fileId" | "index" | "turns" | "crop">; longest: number; label: string; children?: React.ReactNode; className?: string;
}) {
  const box = useRef<HTMLDivElement>(null);
  const [near, setNear] = useState(false);
  const [drawn, setDrawn] = useState<{ canvas: HTMLCanvasElement } | { failed: string } | null>(null);
  const [ratio, setRatio] = useState(A4);
  const { fileId, index, turns, crop } = page;
  useEffect(() => {
    const seen = new IntersectionObserver(([e]) => setNear(e.isIntersecting), { rootMargin: "600px" });
    if (box.current) seen.observe(box.current);
    return () => seen.disconnect();
  }, []);
  useEffect(() => {
    if (!near) return;
    let gone = false;
    originals.draw({ fileId, index, turns, crop }, longest).then((canvas) => {
      if (gone) return;
      setRatio(canvas.height / canvas.width);
      setDrawn({ canvas });
    }, (e: Error) => { if (!gone) setDrawn({ failed: e.message }); });
    return () => { gone = true; setDrawn(null); };
  }, [near, originals, fileId, index, turns, crop, longest]);
  const shown = drawn && "canvas" in drawn ? drawn.canvas : null;
  return (
    <div ref={box} className={cn("relative w-full border bg-white", className)} style={{ aspectRatio: `1 / ${ratio}` }}>
      <div role="img" aria-label={label} className="size-full [&>canvas]:size-full" ref={(at) => { if (at && shown && at.firstChild !== shown) at.replaceChildren(shown); else if (at && !shown) at.replaceChildren(); }} />
      {drawn && "failed" in drawn && <p role="alert" className="absolute inset-x-0 top-2 px-2 text-center text-sm text-destructive">{drawn.failed}</p>}
      {children}
    </div>
  );
}

const STEP = 0.01, LEAST = 0.02;
const within = (v: number, max = 1) => Math.min(max, Math.max(0, v));

/** Lies over a page and takes a rectangle on it: drawn with the mouse or a finger, moved with the arrow keys and sized with Shift and the arrow keys. */
export function Region({ value, onChange, label }: { value: Box | null; onChange: (box: Box | null) => void; label: string }) {
  const area = useRef<HTMLDivElement>(null);
  const from = useRef<[number, number] | null>(null);
  const at = (e: React.PointerEvent): [number, number] => { const r = area.current!.getBoundingClientRect(); return [within((e.clientX - r.left) / r.width), within((e.clientY - r.top) / r.height)]; };
  const draw = (e: React.PointerEvent): Box | null => {
    if (!from.current) return null;
    const [x, y] = at(e), [x0, y0] = from.current;
    return [Math.min(x, x0), Math.min(y, y0), Math.abs(x - x0), Math.abs(y - y0)];
  };
  return (
    <div ref={area} tabIndex={0} role="group" aria-label={`${label}. Kéo để khoanh vùng; phím mũi tên để dời, Shift và mũi tên để đổi cỡ.`}
      className="absolute inset-0 cursor-crosshair touch-none outline-none focus-visible:ring-2 focus-visible:ring-ring"
      onPointerDown={(e) => { if (e.button !== 0) return; e.currentTarget.setPointerCapture(e.pointerId); from.current = at(e); }}
      onPointerMove={(e) => { const box = draw(e); if (box && (box[2] > LEAST || box[3] > LEAST)) onChange(box); }}
      onPointerUp={(e) => { const box = draw(e); from.current = null; if (box && (box[2] > LEAST || box[3] > LEAST)) onChange(box[2] > LEAST && box[3] > LEAST ? box : null); }}
      onPointerCancel={() => { from.current = null; }}
      onKeyDown={(e) => {
        const by = { ArrowLeft: [-STEP, 0], ArrowRight: [STEP, 0], ArrowUp: [0, -STEP], ArrowDown: [0, STEP] }[e.key];
        if (!by) return;
        e.preventDefault();
        const [x, y, w, h] = value ?? [0.25, 0.25, 0.5, 0.25];
        onChange(!value ? [x, y, w, h] : e.shiftKey ? [x, y, Math.max(LEAST, within(w + by[0], 1 - x)), Math.max(LEAST, within(h + by[1], 1 - y))] : [within(x + by[0], 1 - w), within(y + by[1], 1 - h), w, h]);
      }}>
      {value && <div aria-hidden className="absolute border-2 border-primary bg-primary/10" style={placed(value)} />}
    </div>
  );
}

export const placed = ([x, y, w, h]: Box) => ({ left: `${x * 100}%`, top: `${y * 100}%`, width: `${w * 100}%`, height: `${h * 100}%` });
