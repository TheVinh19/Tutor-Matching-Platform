"use client";
import Link from "next/link";
import { StatusBadge } from "@/components/common";
import { planLabel } from "@/config/labels";
import { fmtDate } from "@/lib/api";
import type { Period } from "@/types/api";
import { periodsInOrder } from "../courses";
import { PlanProgress } from "./plan-overview";
import { addCounts, progressFrom, type Role } from "./session-state";

/** How far the whole course is, then every period of it with its money, and every renewal that came to nothing with the reason the tutor gave. */
export function PeriodsList({ periods, planId, role, now }: { periods: Period[]; planId: string; role: Role; now: number }) {
  const money = role === "TUTOR" ? "Thu nhập" : "Học phí";
  const paid = periodsInOrder(periods, (p) => p.planId);
  const progress = progressFrom(addCounts(paid.map((p) => p.sessionCounts)));
  const base = `/${role === "TUTOR" ? "tutor" : "learner"}/plans`;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {progress.total > 0 && (
        <section aria-labelledby="ca-khoa" className="grid gap-2 rounded-xl border bg-card px-4 py-3">
          <h2 id="ca-khoa" className="font-semibold text-heading">Tiến độ cả khóa học</h2>
          <PlanProgress progress={progress} />
        </section>
      )}
      <ul className="divide-y rounded-xl border bg-card">
        {periods.map((p) => {
          const no = paid.indexOf(p) + 1;
          return (
            <li key={p.planId} className="grid gap-1 px-4 py-3 text-sm">
              <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                <span className="font-semibold text-heading">{no ? `Kỳ ${no}` : "Gia hạn"}</span>
                <StatusBadge value={planLabel(p, role, now)} />
                {p.planId === planId ? <span className="ml-auto text-muted-foreground">Đang xem</span>
                  : <Link href={`${base}/${p.planId}`} className="max-md:tap max-md:min-w-9 ml-auto font-medium text-primary hover:underline" aria-label={`Xem ${no ? `kỳ ${no}` : `gia hạn từ ${fmtDate(p.startDate)}`}`}>Xem</Link>}
              </div>
              {p.startDate && p.endDate && <p className="text-muted-foreground tabular-nums">{fmtDate(p.startDate)} – {fmtDate(p.endDate)}</p>}
              {no > 0 && <Link href={`${base}/${p.planId}?tab=hoc-phi`} className="max-md:tap w-fit font-medium text-primary hover:underline" aria-label={`${money} kỳ ${no}`}>{money}</Link>}
              {p.rejectReason && <p className="wrap-anywhere">Lý do: {p.rejectReason}</p>}
            </li>
          );
        })}
      </ul>
    </div>
  );
}
