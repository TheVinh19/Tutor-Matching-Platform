"use client";
import { useRef, useState, type PointerEvent as ReactPointerEvent } from "react";
import { Check } from "lucide-react";
import { DAY_LABEL } from "@/config/labels";
import { cn } from "@/lib/utils";
import { block, DAY_END, DAY_START, fitWindow, inside, sameBlock, SESSION, shortDay, STEP, toMin, type Block } from "@/lib/week";

export * from "@/lib/week";

const DAYS = [1, 2, 3, 4, 5, 6, 7];

const HOUR_LINES = "linear-gradient(to bottom, var(--color-border) 1px, transparent 1px)";
/** Busy time, told apart from free time by more than its colour. */
export const HATCH = "repeating-linear-gradient(135deg, transparent 0 5px, var(--color-border) 5px 7px)";

/** The whole hours from the first free time to the last, or the teaching day. */
export function hoursOf(zones: Block[]) {
  if (zones.length === 0) return { from: DAY_START, to: DAY_END };
  return {
    from: Math.floor(Math.min(...zones.map((z) => toMin(z.startTime))) / 60) * 60,
    to: Math.ceil(Math.max(...zones.map((z) => toMin(z.endTime))) / 60) * 60,
  };
}

/**
 * Week calendar, 08:00-22:00. Three layers per day:
 * - zones: open areas (free time / options); with zones, everything else is shown greyed out
 * - blocks: chosen ranges (solid), clickable via onBlockClick
 * - locked: booked sessions drawn on top, read-only
 * disabledDays: weekdays (1-7) shown greyed with no interaction: dates already past or after the last one allowed.
 * pastUntil: on that weekday, time before `minute` is greyed and drawing starts no earlier (today's elapsed hours).
 * - preview: dashed ghost while drawing (draw) or hovering where place() would put a block
 * draw: press-drag on empty space to create a range. place: click inside a zone; place(day, minute) decides the block or null.
 * onEdit: blocks become editable like a calendar app: drag the body to move (also to another day), drag the top/bottom edge
 *   to resize (never under one session), ✕ or Delete key removes. Called on drop with (old, new) or (old, null).
 * onMiss: click on time outside every zone. roomy: for a wide place; full day names, kept in view while the page scrolls, only the
 *   hours of the zones, busy time hatched, a tick on the blocks.
 * Keyboard: Tab reaches a zone, the up and down arrows move the ghost, Enter places it.
 */
export function TimeGrid({ label, zones, blocks = [], locked = [], disabledDays = [], pastUntil, draw, place, onPlace, onBlockClick, onEdit, blockHint, onMiss, roomy }: {
  label: string; zones?: Block[]; blocks?: Block[]; locked?: Block[]; disabledDays?: number[]; pastUntil?: { dayOfWeek: number; minute: number };
  draw?: (b: Block) => void;
  place?: (day: number, minute: number) => Block | null; onPlace?: (b: Block) => void;
  onBlockClick?: (b: Block) => void; onEdit?: (from: Block, to: Block | null) => void; blockHint?: string;
  onMiss?: (day: number, minute: number) => void; roomy?: boolean;
}) {
  const [ghost, setGhost] = useState<Block | null>(null);
  const [spoken, setSpoken] = useState("");
  const [drag, setDrag] = useState<{ day: number; anchor: number; m: number } | null>(null);
  const [editing, setEditing] = useState<{ orig: Block; kind: "move" | "top" | "bottom"; y: number; cur: Block } | null>(null);
  const { from: first, to: last } = roomy && zones ? hoursOf(zones) : { from: DAY_START, to: DAY_END };
  const row = roomy ? (last - first <= 8 * 60 ? 24 : 16) : 20; // px per STEP
  const total = ((last - first) / STEP) * row;
  const hours = Array.from({ length: (last - first) / 60 + 1 }, (_, i) => first / 60 + i);
  const top = (t: string) => ((toMin(t) - first) / STEP) * row;
  const height = (b: Block) => ((toMin(b.endTime) - toMin(b.startTime)) / STEP) * row;
  const minuteAt = (clientY: number, column: Element) => {
    const m = first + Math.floor((clientY - column.getBoundingClientRect().top) / row) * STEP;
    return Math.min(last - STEP, Math.max(first, m));
  };
  const columns = useRef<Record<number, HTMLDivElement | null>>({});
  const dragBlock = drag && fitWindow(drag.day, Math.min(drag.anchor, drag.m), Math.max(drag.anchor, drag.m) + STEP);
  const preview = dragBlock ?? editing?.cur ?? ghost;

  const startEdit = (b: Block, kind: "move" | "top" | "bottom") => (e: ReactPointerEvent<HTMLElement>) => {
    e.stopPropagation();
    if (!onEdit || e.button !== 0) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    setEditing({ orig: b, kind, y: e.clientY, cur: b });
  };
  const moveEdit = (e: ReactPointerEvent<HTMLElement>) => {
    if (!editing) return;
    const { orig, kind } = editing;
    const delta = Math.round((e.clientY - editing.y) / row) * STEP;
    const from = toMin(orig.startTime);
    const to = toMin(orig.endTime);
    let cur: Block;
    if (kind === "top") cur = block(orig.dayOfWeek, Math.min(to - SESSION, Math.max(DAY_START, from + delta)), to);
    else if (kind === "bottom") cur = block(orig.dayOfWeek, from, Math.max(from + SESSION, Math.min(DAY_END, to + delta)));
    else {
      const day = DAYS.find((d) => {
        const r = columns.current[d]?.getBoundingClientRect();
        return r && e.clientX >= r.left && e.clientX <= r.right;
      }) ?? editing.cur.dayOfWeek;
      const start = Math.min(DAY_END - (to - from), Math.max(DAY_START, from + delta));
      cur = block(day, start, start + to - from);
    }
    if (!sameBlock(cur, editing.cur)) setEditing({ ...editing, cur });
  };
  const endEdit = () => {
    if (editing && !sameBlock(editing.orig, editing.cur)) onEdit?.(editing.orig, editing.cur);
    setEditing(null);
  };
  const floor = (d: number) => (pastUntil?.dayOfWeek === d ? pastUntil.minute : DAY_START);

  const onMove = (d: number) => (e: ReactPointerEvent<HTMLDivElement>) => {
    if (drag) setDrag({ ...drag, m: Math.max(floor(drag.day), minuteAt(e.clientY, e.currentTarget)) });
    else if (place) setGhost(place(d, minuteAt(e.clientY, e.currentTarget)));
  };

  const step = (d: number, z: Block, by: number) => {
    const from = ghost && inside(z, ghost) ? toMin(ghost.startTime) + by : toMin(z.startTime);
    const next = place?.(d, Math.min(toMin(z.endTime) - STEP, Math.max(toMin(z.startTime), from)));
    if (!next) return;
    setGhost(next);
    setSpoken(`${next.startTime}–${next.endTime}`);
  };

  return (
    <div className={roomy ? undefined : "overflow-x-auto"}
      // What is inside may be for reading only: the keyboard then scrolls the box itself.
      {...(!roomy && { tabIndex: 0, role: "region", "aria-label": label })}>
      {place && <span className="sr-only" aria-live="polite">{spoken}</span>}
      <div role="group" aria-label={label} className="grid min-w-[520px] grid-cols-[2.75rem_repeat(7,minmax(0,1fr))] gap-x-1 select-none">
        <div />
        {DAYS.map((d) => <div key={d} className={cn("pb-1 text-center text-xs font-medium text-muted-foreground", roomy && "sticky top-0 z-30 bg-white pt-1 text-sm font-semibold text-heading", disabledDays.includes(d) && "opacity-40")}>{roomy ? DAY_LABEL[d] : shortDay(d)}</div>)}
        <div className="relative" style={{ height: total }}>
          {hours.map((h) => (
            <span key={h} className="absolute right-1 -translate-y-1/2 text-[11px] text-muted-foreground" style={{ top: (h * 60 - first) / STEP * row }}>{h}:00</span>
          ))}
        </div>
        {DAYS.map((d) => disabledDays.includes(d) ? (
          <div key={d} aria-disabled title="Ngoài thời gian chọn được" className="cursor-not-allowed rounded-md border bg-muted opacity-40" style={{ height: total }} />
        ) : (
          <div key={d} ref={(el) => { columns.current[d] = el; }}
            className={cn("relative rounded-md border", zones ? "bg-muted/60" : "bg-background", draw && "cursor-crosshair touch-none")}
            style={{ height: total, backgroundImage: roomy && zones ? `${HOUR_LINES}, ${HATCH}` : HOUR_LINES, backgroundSize: `100% ${row * 2}px${roomy && zones ? ", auto" : ""}` }}
            onClick={onMiss ? (e) => { if (e.target === e.currentTarget) onMiss(d, minuteAt(e.clientY, e.currentTarget)); } : undefined}
            onPointerDown={draw ? (e) => {
              if (e.button !== 0) return;
              e.currentTarget.setPointerCapture(e.pointerId);
              const m = Math.max(floor(d), minuteAt(e.clientY, e.currentTarget));
              setDrag({ day: d, anchor: m, m });
            } : undefined}
            onPointerMove={onMove(d)}
            onPointerUp={() => { if (dragBlock) draw?.(dragBlock); setDrag(null); }}
            onPointerLeave={() => setGhost(null)}>
            {floor(d) > DAY_START && (
              <div aria-hidden title="Đã qua" className="absolute inset-x-0 top-0 z-[16] rounded-t-md bg-muted opacity-80"
                style={{ height: ((floor(d) - first) / STEP) * row }} />
            )}
            {zones?.filter((z) => z.dayOfWeek === d).map((z) => (
              <button key={z.startTime} type="button" disabled={!place} tabIndex={place ? 0 : -1}
                aria-label={`${DAY_LABEL[d]} ${z.startTime}–${z.endTime}, còn trống`}
                onKeyDown={(e) => {
                  if (!place || (e.key !== "ArrowDown" && e.key !== "ArrowUp")) return;
                  e.preventDefault();
                  step(d, z, e.key === "ArrowDown" ? STEP : -STEP);
                }}
                onBlur={() => setGhost(null)}
                // Keyboard (detail 0) places at the ghost, else at the start of the zone; pointer places where clicked.
                onClick={(e) => {
                  const b = place?.(d, e.detail !== 0 ? minuteAt(e.clientY, e.currentTarget.parentElement!) : toMin((ghost && inside(z, ghost) ? ghost : z).startTime));
                  if (b) onPlace?.(b);
                }}
                className={cn("absolute inset-x-0.5 rounded-md border border-primary/40 bg-accent/60 px-1 text-left align-top text-[10px] text-muted-foreground",
                  roomy && "flex flex-col items-start border-primary/50 bg-accent text-[11px] whitespace-nowrap lg:text-xs",
                  place && "cursor-pointer hover:bg-accent focus-visible:ring-3 focus-visible:ring-ring/50 outline-none")}
                style={{ top: top(z.startTime), height: height(z), ...(roomy && {
                  backgroundImage: "linear-gradient(to bottom, color-mix(in oklch, var(--color-primary) 15%, transparent) 1px, transparent 1px)",
                  backgroundSize: `100% ${row * 2}px`, backgroundPositionY: -(top(z.startTime) % (row * 2)),
                }) }}>
                <span className="block pt-0.5">{z.startTime}–{z.endTime}</span>
              </button>
            ))}
            {blocks.filter((b) => b.dayOfWeek === d).map((b) => (
              <div key={b.startTime} className={cn("group absolute inset-x-0.5 z-10", editing && sameBlock(editing.orig, b) && "opacity-40")}
                style={{ top: top(b.startTime), height: height(b) }}>
                <button type="button" disabled={!onBlockClick && !onEdit} title={blockHint} aria-pressed={roomy && onBlockClick ? true : undefined}
                  aria-label={`${DAY_LABEL[d]} ${b.startTime}–${b.endTime}${blockHint ? `, ${blockHint}` : ""}`}
                  onPointerDown={startEdit(b, "move")} onPointerMove={moveEdit} onPointerUp={endEdit} onPointerCancel={() => setEditing(null)}
                  onClick={() => onBlockClick?.(b)}
                  onKeyDown={(e) => { if (onEdit && (e.key === "Delete" || e.key === "Backspace")) onEdit(b, null); }}
                  className={cn("size-full overflow-hidden rounded-md bg-primary px-1 text-left align-top text-[11px] font-medium text-primary-foreground shadow-sm outline-none focus-visible:ring-3 focus-visible:ring-ring/50",
                    roomy && "flex flex-col items-center justify-center gap-1 text-center font-semibold whitespace-nowrap tabular-nums lg:text-xs focus-visible:ring-offset-2",
                    onBlockClick && "cursor-pointer hover:bg-primary/85", onEdit && "cursor-grab touch-none hover:bg-primary/85 active:cursor-grabbing")}>
                  {roomy && <Check className="size-4" aria-hidden />}
                  <span className="block pt-0.5">{b.startTime}–{b.endTime}</span>
                </button>
                {onEdit && (
                  <>
                    {(["top", "bottom"] as const).map((edge) => (
                      <div key={edge} aria-hidden className={cn("absolute inset-x-0 h-2 cursor-ns-resize touch-none", edge === "top" ? "top-0" : "bottom-0")}
                        onPointerDown={startEdit(b, edge)} onPointerMove={moveEdit} onPointerUp={endEdit} onPointerCancel={() => setEditing(null)}>
                        <span className={cn("absolute left-1/2 h-1 w-6 -translate-x-1/2 rounded-full bg-primary-foreground/70 opacity-0 group-hover:opacity-100", edge === "top" ? "top-0.5" : "bottom-0.5")} />
                      </div>
                    ))}
                    <button type="button" aria-label={`Xóa khoảng ${DAY_LABEL[d]} ${b.startTime}–${b.endTime}`}
                      onPointerDown={(e) => e.stopPropagation()} onClick={() => onEdit(b, null)}
                      className="absolute top-2.5 right-1 z-[17] grid size-5 place-items-center rounded-full bg-background/90 text-[11px] text-foreground opacity-0 shadow outline-none max-md:size-9 pointer-coarse:opacity-100 group-hover:opacity-100 focus-visible:opacity-100 focus-visible:ring-3 focus-visible:ring-ring/50">
                      ✕
                    </button>
                  </>
                )}
              </div>
            ))}
            {locked.filter((b) => b.dayOfWeek === d).map((b) => (
              <div key={`locked-${b.startTime}`} role="img" aria-label={`${DAY_LABEL[d]} ${b.startTime}–${b.endTime}, đã có buổi học`}
                className="pointer-events-none absolute inset-x-1.5 z-[15] rounded-md border border-foreground/30 bg-foreground/75 px-1 text-[11px] font-medium text-background"
                style={{ top: top(b.startTime), height: height(b) }}>
                <span className="block pt-0.5">🔒 {b.startTime}–{b.endTime}</span>
              </div>
            ))}
            {preview?.dayOfWeek === d && (
              <div aria-hidden className="pointer-events-none absolute inset-x-0.5 z-20 rounded-md border-2 border-dashed border-primary bg-primary/10 px-1 text-[11px] font-medium text-primary"
                style={{ top: top(preview.startTime), height: height(preview) }}>
                {preview.startTime}–{preview.endTime}
              </div>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
