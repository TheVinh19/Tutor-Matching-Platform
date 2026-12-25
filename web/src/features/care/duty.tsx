"use client";
import { createContext, useCallback, useContext, useEffect, useState } from "react";
import { api } from "@/lib/api";
import type { DutyCounts } from "@/types/api";

type Duty = { counts: DutyCounts | null; cases: number | null; setAccepting: (accepting: boolean) => Promise<void>; refresh: () => void };
const DutyContext = createContext<Duty>({ counts: null, cases: null, setAccepting: async () => {}, refresh: () => {} });
export const useDuty = () => useContext(DutyContext);

/**
 * Around every page of customer care staff: tells care-service once a minute that this person is here, which also brings the numbers for the
 * menu and the overview. cases stays null while booking-service does not answer; everything else goes on.
 */
export function DutyProvider({ on, children }: { on: boolean; children: React.ReactNode }) {
  const [counts, setCounts] = useState<DutyCounts | null>(null);
  const [cases, setCases] = useState<number | null>(null);
  const ping = useCallback(async (accepting?: boolean) => setCounts(await api<DutyCounts>("/v1/care/support/presence", { method: "POST", body: { accepting } })), []);
  const refresh = useCallback(() => {
    ping().catch(() => {});
    api<{ waiting: number }>("/v1/bookings/support/cases/count").then((r) => setCases(r.waiting), () => setCases(null));
  }, [ping]);
  useEffect(() => {
    if (!on) return;
    refresh();
    const timer = setInterval(refresh, 60_000);
    return () => clearInterval(timer);
  }, [on, refresh]);
  return <DutyContext value={{ counts, cases, setAccepting: ping, refresh }}>{children}</DutyContext>;
}
