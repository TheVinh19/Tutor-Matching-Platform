"use client";
import { useEffect, useRef } from "react";
import { takeReturn, type ListPart } from "@/features/tutors/list-return";

/** Back from a tutor's page: once the cards are there, scrolls to the one that was opened and focuses it, unless the person has already gone on. */
export function useListReturn(part: ListPart, ready: boolean) {
  const moved = useRef(false);
  useEffect(() => {
    const stop = () => { moved.current = true; };
    const events = ["wheel", "touchmove", "pointerdown", "keydown"] as const;
    events.forEach((e) => window.addEventListener(e, stop, { passive: true }));
    return () => events.forEach((e) => window.removeEventListener(e, stop));
  }, []);
  useEffect(() => {
    const id = ready ? takeReturn(window.location.search, part) : null;
    const card = id && !moved.current ? document.getElementById(id) : null;
    card?.scrollIntoView({ block: "center" });
    card?.querySelector("a")?.focus({ preventScroll: true });
  }, [ready, part]);
}
