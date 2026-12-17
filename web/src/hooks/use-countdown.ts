"use client";
import { useEffect, useState } from "react";
import { appNow } from "@/lib/app-time";

/** Seconds left until iso on the business clock, ticking every second. */
export function useCountdown(iso: string | null | undefined) {
  const [left, setLeft] = useState(0);
  useEffect(() => {
    if (!iso) return;
    const tick = () => setLeft(Math.max(0, Math.floor((new Date(iso).getTime() - appNow()) / 1000)));
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [iso]);
  return left;
}
