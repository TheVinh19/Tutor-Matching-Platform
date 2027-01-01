"use client";
import { useCallback, useEffect, useMemo, useState } from "react";
import { useLoad } from "@/hooks/use-load";
import { useOnReturn } from "@/hooks/use-on-return";
import { api, ApiError } from "@/lib/api";
import type { Charge, PlanCard } from "@/types/api";
import { paymentOf, type LastPayment } from "./last-payment";
import type { Role } from "./plan/session-state";

/** How the last payment of plans that wait for one went. Booking does not know it. A plan that is not in the answer is still being asked about. */
export function useLastPayments(planIds: string[]): { payments: Record<string, LastPayment>; reload: () => void } {
  const [payments, setPayments] = useState<Record<string, LastPayment>>({});
  const [round, setRound] = useState(0);
  const ids = planIds.join();
  const reload = useCallback(() => setRound((n) => n + 1), []);
  useOnReturn(reload);
  useEffect(() => {
    let gone = false;
    void Promise.all((ids ? ids.split(",") : []).map(async (id) => [id, await api<Charge>(`/v1/payments/plans/${id}/charge`).then(paymentOf, (e: unknown) =>
      (e instanceof ApiError && e.code === "NO_CHARGE" ? "none" : "unknown"))] as const)).then((all) => { if (!gone) setPayments(Object.fromEntries(all)); });
    return () => { gone = true; };
  }, [ids, round]);
  return { payments, reload };
}

/** My plans; of a learner, those that wait for a payment know how the last one went. */
export function useMyPlans(role: Role) {
  const plans = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  const waiting = role === "LEARNER" ? (plans.data ?? []).filter((p) => p.status === "PROPOSED").map((p) => p.id) : [];
  const { payments, reload: reloadPayments } = useLastPayments(waiting);
  const data = useMemo(() => plans.data && plans.data.map((p) => (role === "LEARNER" && p.status === "PROPOSED" ? { ...p, lastPayment: payments[p.id] ?? "unknown" } : p)), [plans.data, payments, role]);
  const { reload: reloadPlans } = plans;
  const reload = useCallback(async () => { reloadPayments(); await reloadPlans(); }, [reloadPayments, reloadPlans]);
  useOnReturn(() => void reloadPlans()); // the payments re-ask by themselves
  return { ...plans, data, reload };
}
