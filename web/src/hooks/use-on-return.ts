"use client";
import { useEffect, useEffectEvent } from "react";
import { SHIFT_EVENT } from "@/lib/app-time";

/** Calls again when the tab comes back and when the demo clock moves: somebody else, or another tab, can have changed something meanwhile. */
export function useOnReturn(again: () => void) {
  const run = useEffectEvent(again);
  useEffect(() => {
    const back = () => { if (document.visibilityState === "visible") run(); };
    document.addEventListener("visibilitychange", back);
    window.addEventListener(SHIFT_EVENT, back);
    return () => { document.removeEventListener("visibilitychange", back); window.removeEventListener(SHIFT_EVENT, back); };
  }, []);
}
