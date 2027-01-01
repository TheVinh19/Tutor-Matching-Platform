"use client";
import Link from "next/link";
import { Button, buttonVariants } from "@/components/ui/button";
import { ErrorBox } from "@/components/common";
import type { useLoad } from "@/hooks/use-load";
import type { Charge } from "@/types/api";

/**
 * In place of paying again, when VNPAY took the money and then stopped to look into it (isUnverified): a second payment could take the money
 * twice. from: where the invoice was loaded; onReload: what else to read again. Reloading only reads what Lumi knows: nobody asks VNPAY again about an invoice it has closed.
 */
export function Unverified({ charge, from, onReload, children }: { charge: Pick<Charge, "code" | "planId">; from: Pick<ReturnType<typeof useLoad>, "loading" | "error" | "reload">; onReload?: () => unknown; children?: React.ReactNode }) {
  return (
    <div className="grid gap-3 rounded-lg bg-warning-soft p-3 text-sm">
      <p role="status" className="font-semibold text-warning">Chưa rõ kết quả thanh toán. Vui lòng không trả lại lần nữa.</p>
      <p>VNPAY đang xác minh giao dịch của hóa đơn <span className="font-mono font-semibold whitespace-nowrap">{charge.code}</span>, tiền trong thẻ có thể đã bị trừ. Hãy gửi mã hóa đơn này cho Lumi để được kiểm tra.</p>
      {children}
      <div className="flex flex-wrap gap-2">
        <Link href={`/learner/support?plan=${charge.planId}`} className={buttonVariants()}>Liên hệ hỗ trợ</Link>
        <Button variant="outline" disabled={from.loading} onClick={() => { void from.reload(); void onReload?.(); }}>{from.loading ? "Đang tải…" : "Tải lại trạng thái"}</Button>
      </div>
      <ErrorBox error={from.loading ? null : from.error} />
    </div>
  );
}
