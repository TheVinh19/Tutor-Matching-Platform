"use client";
import { useEffect, useState } from "react";

/** Seconds until another email code may be sent: 60 s after lastSent (ms), on the real clock because this is a rate limit. */
export function useResendWait(lastSent: number) {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    if (!lastSent) return;
    const deadline = Math.min(lastSent, Date.now()) + 60_000;
    function tick() {
      const remaining = Math.max(0, Math.ceil((deadline - Date.now()) / 1000));
      setSeconds(remaining);
      return remaining;
    }
    if (!tick()) return;
    const timer = window.setInterval(() => { if (!tick()) window.clearInterval(timer); }, 1000);
    return () => window.clearInterval(timer);
  }, [lastSent]);
  return seconds;
}
