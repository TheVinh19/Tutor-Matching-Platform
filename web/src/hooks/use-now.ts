"use client";
import { useEffect, useState } from "react";
import { appNow } from "@/lib/app-time";

/** Business time in ms, renewed every half minute: enough for buttons and labels that change at a minute. */
export function useNow() {
  const [now, setNow] = useState(appNow);
  useEffect(() => {
    const timer = setInterval(() => setNow(appNow()), 30_000);
    return () => clearInterval(timer);
  }, []);
  return now;
}
