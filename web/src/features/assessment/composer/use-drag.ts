"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import type { Target } from "@/features/assessment/questions/groups";

/** What an element with data-drop stands for: "q:<question>", "t:<shared text>", "start:<section>", "end:<section>". */
function targetAt(x: number, y: number): Target | null {
  const element = document.elementFromPoint(x, y)?.closest<HTMLElement>("[data-drop]");
  if (!element) return null;
  const [kind, name] = element.dataset.drop!.split(":", 2);
  if (kind === "t") return { at: "before", stimulus: name };
  if (kind === "start" || kind === "end") return { at: kind, section: Number(name) };
  const { top, height } = element.getBoundingClientRect();
  return { at: y < top + height / 2 ? "before" : "after", question: name };
}

const EDGE = 90, SPEED = 14; // px from the edge of the window where the page begins to scroll, and per frame

/** Moves a question with a mouse, a pen or a finger from its handle. Esc drops nothing. */
export function useDrag(onDrop: (id: string, target: Target) => void) {
  const [drag, setDrag] = useState<{ id: string; over: Target | null } | null>(null);
  const stop = useRef<(() => void) | null>(null);
  const drop = useRef(onDrop);
  useEffect(() => { drop.current = onDrop; });
  useEffect(() => () => stop.current?.(), []);

  const start = useCallback((id: string, e: React.PointerEvent) => {
    if (e.button !== 0 || stop.current) return;
    const from = { x: e.clientX, y: e.clientY }, pointer = e.pointerId;
    let at = from, over: Target | null = null, moving = false, frame = 0;
    const look = () => {
      over = targetAt(at.x, at.y) ?? over;
      setDrag((d) => (d && JSON.stringify(d.over) === JSON.stringify(over) ? d : { id, over }));
    };
    const scroll = () => {
      const by = at.y < EDGE ? -SPEED : at.y > window.innerHeight - EDGE ? SPEED : 0;
      if (by) { window.scrollBy(0, by); look(); }
      frame = requestAnimationFrame(scroll);
    };
    const move = (m: PointerEvent) => {
      if (m.pointerId !== pointer) return;
      at = { x: m.clientX, y: m.clientY };
      if (!moving && Math.hypot(at.x - from.x, at.y - from.y) < 5) return;
      if (!moving) { moving = true; frame = requestAnimationFrame(scroll); }
      look();
    };
    const end = (drops: boolean) => {
      cancelAnimationFrame(frame);
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", up);
      window.removeEventListener("pointercancel", cancel);
      window.removeEventListener("keydown", key, true);
      stop.current = null;
      setDrag(null);
      if (drops && moving && over) drop.current(id, over);
    };
    const up = (u: PointerEvent) => { if (u.pointerId === pointer) end(true); };
    const cancel = (c: PointerEvent) => { if (c.pointerId === pointer) end(false); };
    const key = (k: KeyboardEvent) => { if (k.key === "Escape") { k.preventDefault(); k.stopPropagation(); end(false); } };
    window.addEventListener("pointermove", move);
    window.addEventListener("pointerup", up);
    window.addEventListener("pointercancel", cancel);
    window.addEventListener("keydown", key, true);
    stop.current = () => end(false);
  }, []);
  return { drag, start };
}
