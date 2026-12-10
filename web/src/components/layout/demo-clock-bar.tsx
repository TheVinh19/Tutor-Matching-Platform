"use client";
import { useEffect, useState } from "react";
import { Clock } from "lucide-react";
import { api, fmtDateTime } from "@/lib/api";
import { appNow, appShiftMs, setAppShift, SHIFT_EVENT } from "@/lib/app-time";
import { fmtShift } from "@/lib/demo-time";
import type { DemoClock } from "@/types/api";

/**
 * Profile demo only: syncs the browser with the demo clock and, when it runs ahead, says so on every workspace page so nobody
 * mistakes it for real time. Outside profile demo the endpoint does not exist: one 404, then nothing shows and polling stops.
 */
export function DemoClockBar() {
  const [shown, setShown] = useState<{ shift: number; now: number } | null>(null);

  useEffect(() => {
    const show = () => setShown({ shift: appShiftMs() / 1000, now: appNow() });
    let timer: ReturnType<typeof setInterval> | undefined;
    const sync = () => api<DemoClock>("/v1/bookings/demo/clock").then((c) => {
      // Moved from another window (the admin's): reload so lists and timers computed with the old time are redone.
      if (setAppShift(c.shiftSeconds * 1000)) window.location.reload();
      show();
    }).catch(() => {
      setAppShift(0);
      setShown(null);
      clearInterval(timer);
    });
    void sync();
    timer = setInterval(sync, 30_000);
    window.addEventListener(SHIFT_EVENT, show);
    return () => { clearInterval(timer); window.removeEventListener(SHIFT_EVENT, show); };
  }, []);

  if (!shown || shown.shift <= 0) return null;
  return (
    <div role="status" className="flex items-center gap-2 border-b border-warning/20 bg-warning-soft px-4 py-1.5 text-sm text-heading md:px-6">
      <Clock className="size-4 shrink-0" aria-hidden />
      <span>Giờ demo: <strong>{fmtDateTime(new Date(shown.now).toISOString())}</strong> (đi trước giờ thật {fmtShift(shown.shift)})</span>
    </div>
  );
}
