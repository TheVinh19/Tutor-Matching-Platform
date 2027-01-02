"use client";
import { useEffect } from "react";

/** Brings what the address points at (#q3) into view once it is there: the browser looks for it before the page has loaded it. */
export function useHashTarget(ready: boolean) {
  useEffect(() => {
    if (ready && window.location.hash) document.getElementById(window.location.hash.slice(1))?.scrollIntoView({ block: "start" });
  }, [ready]);
}
