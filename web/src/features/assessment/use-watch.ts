"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { keepBooking, keptBooking, timesKey } from "@/lib/keep";
import { eventQueue, nearest, stopwatch } from "./watch";
import type { AttemptView, WatchKind } from "@/types/api";

const EVERY_MS = 60_000;
type Kept = { tabId: string; counted: Record<number, number> };

/**
 * Measures how long each question is looked at in this tab. The numbers go along with every answer saved, and by themselves when there was none for a minute.
 * active: the question being answered, which counts while the questions are behind a page of the exam. Returns what goes along with a request.
 */
export function useTimes(accountId: string, attempt: AttemptView, active: number | null) {
  const key = timesKey(accountId, attempt.attemptId);
  const [kept] = useState<Kept>(() => {
    const old = keptBooking(key) as Partial<Kept> | null;
    return typeof old?.tabId === "string" && old.counted ? (old as Kept) : { tabId: crypto.randomUUID(), counted: {} };
  });
  const [watch] = useState(() => stopwatch(kept.counted));
  const turnedTo = useRef(active), sentAt = useRef(0);
  useEffect(() => { turnedTo.current = active; }, [active]);
  const times = useCallback(() => {
    sentAt.current = performance.now();
    return { tabId: kept.tabId, seconds: watch.seconds() };
  }, [kept, watch]);

  useEffect(() => {
    sentAt.current = performance.now();
    const look = () => {
      const boxes = attempt.items.flatMap(({ position }) => {
        const box = document.getElementById(`q${position}`)?.getBoundingClientRect();
        return box ? [{ position, top: box.top, bottom: box.bottom }] : [];
      });
      watch.tick(document.visibilityState === "visible" ? nearest(boxes, innerHeight / 2, innerHeight) ?? turnedTo.current : null, performance.now());
    };
    const second = setInterval(() => {
      look();
      if (performance.now() - sentAt.current < EVERY_MS) return;
      keepBooking(key, { tabId: kept.tabId, counted: watch.counted() });
      void api(`/v1/assessments/exams/${attempt.examId}/attempts/${attempt.attemptId}/answers`, { method: "PUT", body: { answers: [], times: times() } }).catch(() => {}); // the next one carries it all
    }, 1000);
    const leave = () => { look(); keepBooking(key, { tabId: kept.tabId, counted: watch.counted() }); };
    document.addEventListener("visibilitychange", leave);
    window.addEventListener("pagehide", leave);
    return () => {
      leave();
      clearInterval(second);
      document.removeEventListener("visibilitychange", leave);
      window.removeEventListener("pagehide", leave);
    };
  }, [attempt, key, kept, times, watch]);
  return times;
}

/** Tells the tutor when this page is left, only for an exam that says so beforehand. */
export function useWatch(attempt: AttemptView, on: boolean) {
  const path = `/v1/assessments/exams/${attempt.examId}/attempts/${attempt.attemptId}/events`;
  useEffect(() => {
    if (!on) return;
    const queue = eventQueue((events) => api(path, { method: "POST", body: { events } }), appNow);
    const seen = () => queue.add(document.visibilityState === "visible" ? "SHOWN" : "HIDDEN");
    const screen = () => { if (!document.fullscreenElement) queue.add("FULLSCREEN_LEFT"); };
    const tell = (kind: WatchKind) => () => queue.add(kind);
    const lost = tell("OFFLINE"), back = tell("ONLINE");
    const again = setInterval(() => void queue.flush(), EVERY_MS);
    document.addEventListener("visibilitychange", seen);
    document.addEventListener("fullscreenchange", screen);
    window.addEventListener("offline", lost);
    window.addEventListener("online", back);
    return () => {
      clearInterval(again);
      document.removeEventListener("visibilitychange", seen);
      document.removeEventListener("fullscreenchange", screen);
      window.removeEventListener("offline", lost);
      window.removeEventListener("online", back);
    };
  }, [on, path]);
}
