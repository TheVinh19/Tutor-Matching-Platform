"use client";
import { useEffect, useState } from "react";
import { appNow, everyHalfMinute } from "@/lib/app-time";

/** Business time in ms, kept up to date by everyHalfMinute: enough for buttons and labels that change at a minute. */
export function useNow() {
  const [now, setNow] = useState(appNow);
  useEffect(() => everyHalfMinute(setNow), []);
  return now;
}
