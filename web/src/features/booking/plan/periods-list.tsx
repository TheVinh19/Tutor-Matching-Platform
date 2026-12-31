"use client";
import Link from "next/link";
import { StatusBadge } from "@/components/common";
import { planLabel } from "@/config/labels";
import { fmtDate } from "@/lib/api";
import type { Period } from "@/types/api";
import { periodsInOrder } from "../courses";
import type { Role } from "./session-state";

/** Every period of a course and every renewal that came to nothing, with the reason the tutor gave. */
export function PeriodsList({ periods, planId, role, now }: { periods: Period[]; planId: string; role: Role; now: number }) {
  const paid = periodsInOrder(periods, (p) => p.planId);
  return (
    <ul className="divide-y rounded-xl border bg-card">
      {periods.map((p) => {
        const no = paid.indexOf(p) + 1;
        return (
          <li key={p.planId} className="grid gap-1 px-4 py-3 text-sm">
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <span className="font-semibold text-heading">{no ? `Kỳ ${no}` : "Gia hạn"}</span>
              <StatusBadge value={planLabel(p, role, now)} />
              {p.planId === planId ? <span className="ml-auto text-muted-foreground">Đang xem</span>
                : <Link href={`/${role === "TUTOR" ? "tutor" : "learner"}/plans/${p.planId}`} className="max-md:tap max-md:min-w-9 ml-auto font-medium text-primary hover:underline" aria-label={`Xem ${no ? `kỳ ${no}` : `gia hạn từ ${fmtDate(p.startDate)}`}`}>Xem</Link>}
            </div>
            {p.startDate && p.endDate && <p className="text-muted-foreground tabular-nums">{fmtDate(p.startDate)} – {fmtDate(p.endDate)}</p>}
            {p.rejectReason && <p className="wrap-anywhere">Lý do: {p.rejectReason}</p>}
          </li>
        );
      })}
    </ul>
  );
}
