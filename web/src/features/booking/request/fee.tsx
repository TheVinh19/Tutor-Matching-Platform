"use client";
import { Skeleton } from "@/components/common";
import { Button } from "@/components/ui/button";
import { MODE_LABEL } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtMoney } from "@/lib/api";
import { cn } from "@/lib/utils";
import { estimate, priceFrom, tuitionPath, type Price } from "./tuition";
import type { Draft } from "./request-flow";

/** The tutor's prices, loaded once where the dialog is opened from and passed down. Booking never waits for them. */
export const useTuition = (tutorId: string | null) => useLoad<Price[]>(tutorId && tuitionPath(tutorId));
export type Tuition = Pick<ReturnType<typeof useTuition>, "data" | "loading" | "reload">;

/** The prices once they are there; until then a placeholder, or a retry when they could not be loaded. Never an amount of 0. */
function Prices({ tuition, children }: { tuition: Tuition; children: (prices: Price[]) => React.ReactNode }) {
  if (tuition.data) return children(tuition.data);
  if (tuition.loading) return <span role="status"><span className="sr-only">Đang tải học phí…</span><Skeleton className="my-1 h-4 w-32" /></span>;
  return <NoPrices tuition={tuition} />;
}

export function NoPrices({ tuition }: { tuition: Tuition }) {
  return (
    <span role="status" className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm font-normal text-muted-foreground">
      Chưa tải được học phí. Bạn vẫn đặt lịch được.
      <Button size="sm" variant="outline" onClick={() => void tuition.reload()}>Thử lại</Button>
    </span>
  );
}

/** For the booking card: one price, or "Từ …" with a line per mode. */
export function PriceSummary({ tuition }: { tuition: Tuition }) {
  return (
    <Prices tuition={tuition}>
      {(prices) => (
        <>
          <span className="text-lg font-semibold text-heading tabular-nums">{priceFrom(prices)}</span>
          {prices.length > 1 && (
            <span className="block text-sm font-normal text-muted-foreground tabular-nums">{prices.map((p) => `${MODE_LABEL[p.mode]} ${fmtMoney(p.perSession)}`).join(" · ")}</span>
          )}
        </>
      )}
    </Prices>
  );
}

/** What the whole period would cost, and how that adds up. */
export function FeeEstimate({ tuition, draft, className }: { tuition: Tuition; draft: Draft; className?: string }) {
  const row = "flex items-baseline justify-between gap-4";
  return (
    <section aria-label="Học phí dự kiến" className={cn("grid gap-1.5 text-sm", className)}>
      <h3 className="font-semibold text-heading">Học phí dự kiến</h3>
      <Prices tuition={tuition}>
        {(prices) => {
          const fee = estimate(prices, draft);
          return fee === null ? <p className="text-muted-foreground">Chưa có giá cho hình thức học này.</p> : (
            <dl className="grid gap-1.5 tabular-nums" role="status">
              <div className={row}><dt className="text-muted-foreground">Mỗi buổi</dt><dd>{fmtMoney(fee.perSession)}</dd></div>
              <div className={row}><dt className="text-muted-foreground">Số buổi</dt><dd>{draft.perWeek} buổi/tuần × {draft.weeks} tuần = {fee.sessions} buổi</dd></div>
              <div className={cn(row, "border-t pt-1.5")}><dt className="font-semibold text-heading">Tổng dự kiến</dt><dd className="text-lg font-semibold text-heading">{fmtMoney(fee.total)}</dd></div>
            </dl>
          );
        }}
      </Prices>
    </section>
  );
}
