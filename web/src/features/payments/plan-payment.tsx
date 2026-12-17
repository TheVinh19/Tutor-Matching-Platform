"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, StatusBadge, useAction } from "@/components/common";
import { CHARGE_STATUS, MODE_LABEL, REFUND_REASON } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime, fmtMoney } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import type { Charge, ChargeStatus, PaymentQuote, RefundReason } from "@/types/api";

/** Statuses that still change on their own: the status page polls while one of them is shown. */
const MOVING: ChargeStatus[] = ["PENDING", "PAID_AWAITING_HOLD", "HOLD_UNKNOWN", "REFUNDING"];

/** Refunds caused by the payment itself: the plan may still hold its schedule, so the learner can pay again. */
const RETRY_AFTER_REFUND: RefundReason[] = ["LATE", "MISMATCH", "HOLD_FAILED"];

/** Opens (or reopens) the payment request of the proposal and goes to the partner's payment page. */
async function payNow(planId: string) {
  const charge = await api<Charge>(`/v1/payments/plans/${planId}/charges`, { method: "POST" });
  if (charge.payUrl) window.location.href = charge.payUrl;
  else window.location.href = `/learner/plans/${planId}/payment`;
}

/** On a proposed plan: the amount per session, then "Xác nhận và thanh toán". The plan is confirmed once the money is held. */
export function PayCard({ planId }: { planId: string }) {
  const { data: quote, error } = useLoad<PaymentQuote>(`/v1/payments/plans/${planId}/quote`);
  const action = useAction();
  return (
    <Card className="border-primary/40">
      <CardContent className="grid gap-3 pt-6 text-sm">
        <ErrorBox error={error ?? action.error} />
        {quote && (
          <div className="grid gap-1">
            <p>{quote.items.length} buổi × {fmtMoney(quote.unitPrice)}/buổi 120 phút <span className="text-muted-foreground">(Hạng {quote.rank}, {MODE_LABEL[quote.mode]})</span></p>
            <p className="text-lg font-semibold">Tổng: {fmtMoney(quote.amount)}</p>
            <p className="text-muted-foreground">Tiền do đối tác được cấp phép giữ, giải ngân cho gia sư theo từng buổi đã học. Lịch được chốt khi đối tác xác nhận đã giữ tiền.</p>
          </div>
        )}
        <Button disabled={action.pending || !quote} onClick={() => action.run(() => payNow(planId))}>
          {action.pending ? "Đang mở trang thanh toán…" : "Xác nhận và thanh toán"}
        </Button>
      </CardContent>
    </Card>
  );
}

/** Seconds left until iso on the business clock, ticking every second. */
function useCountdown(iso: string | null) {
  const [left, setLeft] = useState(0);
  useEffect(() => {
    if (!iso) return;
    const tick = () => setLeft(Math.max(0, Math.floor((new Date(iso).getTime() - appNow()) / 1000)));
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [iso]);
  return left;
}

/**
 * Payment status page, reopenable from the plan at any time: what was received, and whether the schedule was confirmed or the
 * money is being refunded. "Kiểm tra trạng thái" asks the gateway instead of waiting for its webhook.
 */
export function PaymentStatus({ planId }: { planId: string }) {
  const { data: charge, error, reload } = useLoad<Charge>(`/v1/payments/plans/${planId}/charge`);
  const action = useAction();
  const left = useCountdown(charge?.status === "PENDING" ? charge.expiresAt : null);
  const waiting = !!charge && (MOVING.includes(charge.status) || (charge.status === "HELD" && !charge.planConfirmedAt));

  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => void reload(), 3000);
    return () => clearInterval(timer);
  }, [waiting, reload]);

  const back = <Link href={`/learner/plans/${planId}`} className="text-sm text-muted-foreground hover:text-primary">← Kế hoạch học</Link>;
  if (error instanceof ApiError && error.code === "NO_CHARGE") {
    return <div className="grid gap-4">{back}<Empty>Kế hoạch chưa có giao dịch thanh toán.</Empty></div>;
  }
  if (error) return <ErrorBox error={error} />;
  if (!charge) return <p className="text-muted-foreground">Đang tải…</p>;

  const check = () => action.run(async () => { await api(`/v1/payments/charges/${charge.id}/check`, { method: "POST" }); await reload(); });
  const confirmed = charge.status === "HELD" && charge.planConfirmedAt;
  const [label, tone] = confirmed ? ["Đã chốt lịch học", "success" as const] : CHARGE_STATUS[charge.status];
  const paid = charge.paidAmount !== null;

  return (
    <div className="grid gap-6">
      <div>
        {back}
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <h1 className="text-2xl font-semibold">Thanh toán kỳ học</h1>
          <StatusBadge value={[label, tone]} />
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-[1fr_400px]">
        <Card>
          <CardHeader><CardTitle>Số tiền theo buổi</CardTitle></CardHeader>
          <CardContent>
            <table className="w-full text-sm">
              <thead className="text-left text-muted-foreground">
                <tr><th className="py-1.5 font-medium">Buổi</th><th className="py-1.5 font-medium">Bắt đầu</th><th className="py-1.5 text-right font-medium">Số tiền</th></tr>
              </thead>
              <tbody>
                {charge.items.map((item, i) => (
                  <tr key={item.sessionId} className="border-t">
                    <td className="py-1.5">{i + 1}</td>
                    <td className="py-1.5">{fmtDateTime(item.startAt)}</td>
                    <td className="py-1.5 text-right">{fmtMoney(item.amount)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="border-t font-semibold"><td className="py-1.5" colSpan={2}>Tổng</td><td className="py-1.5 text-right">{fmtMoney(charge.amount)}</td></tr>
              </tfoot>
            </table>
            {charge.items[0] && (
              <p className="mt-3 text-xs text-muted-foreground">
                Đơn giá {fmtMoney(charge.items[0].unitPrice)}/buổi 120 phút: Hạng {charge.items[0].rank}, {MODE_LABEL[charge.items[0].mode]} (bảng giá P15).
              </p>
            )}
          </CardContent>
        </Card>

        <div className="grid content-start gap-4">
          <Card>
            <CardContent className="grid gap-2 pt-6 text-sm">
              {charge.status === "PENDING" && (
                <>
                  <p>Còn <span className="font-semibold tabular-nums">{Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}</span> để thanh toán (hạn {fmtDateTime(charge.expiresAt)}).</p>
                  <p className="text-muted-foreground">Đã trả trên cổng nhưng trang chưa cập nhật? Bấm "Kiểm tra trạng thái".</p>
                </>
              )}
              {(charge.status === "PAID_AWAITING_HOLD" || (charge.status === "HELD" && !confirmed)) && <p>Đã nhận tiền. Đang xác nhận lịch học với gia sư.</p>}
              {charge.status === "HOLD_UNKNOWN" && <p>Đã nhận tiền. Đối tác chưa xác nhận giữ tiền, hệ thống đang tra soát; tiền không mất.</p>}
              {confirmed && <p>Đã chốt lịch học lúc {fmtDateTime(charge.planConfirmedAt)}. Tiền do đối tác giữ, giải ngân theo từng buổi.</p>}
              {charge.status === "EXPIRED" && <p>Yêu cầu thanh toán đã hết hạn và không còn dùng được. Tạo yêu cầu mới nếu kế hoạch còn giữ lịch.</p>}
              {charge.status === "FAILED" && <p>Cổng báo thanh toán không thành công. Có thể thử lại nếu kế hoạch còn giữ lịch.</p>}
              {charge.status === "REFUND_FAILED" && (
                <p className="font-medium">Đối tác chưa hoàn được {fmtMoney(charge.paidAmount)}. Bộ phận vận hành đang đối soát và sẽ liên hệ.</p>
              )}
              {(charge.status === "REFUNDING" || charge.status === "REFUNDED") && (
                <>
                  <p className="font-medium">{charge.status === "REFUNDING" ? "Đang hoàn" : "Đã hoàn"} {fmtMoney(charge.paidAmount)} theo giao dịch gốc.</p>
                  {charge.refundReason && <p className="text-muted-foreground">{REFUND_REASON[charge.refundReason]}</p>}
                </>
              )}
              {paid && (
                <dl className="mt-2 grid grid-cols-[120px_1fr] gap-1 text-muted-foreground">
                  <dt>Đã thu</dt><dd className="text-foreground">{fmtMoney(charge.paidAmount)}</dd>
                  <dt>Lúc trả</dt><dd className="text-foreground">{fmtDateTime(charge.paidAt)}</dd>
                  <dt>Mã giao dịch</dt><dd className="font-mono text-foreground">{charge.providerRef}</dd>
                </dl>
              )}
            </CardContent>
          </Card>

          <ErrorBox error={action.error} />
          {charge.payUrl && <a href={charge.payUrl} className={buttonVariants()}>Mở trang thanh toán</a>}
          {(charge.status === "EXPIRED" || charge.status === "FAILED" || RETRY_AFTER_REFUND.includes(charge.refundReason!)) && (
            <Button disabled={action.pending} onClick={() => action.run(() => payNow(planId))}>Tạo yêu cầu thanh toán mới</Button>
          )}
          {["PENDING", "EXPIRED", "PAID_AWAITING_HOLD", "HOLD_UNKNOWN", "REFUNDING"].includes(charge.status) && (
            <Button variant="outline" disabled={action.pending} onClick={check}>{action.pending ? "Đang kiểm tra…" : "Kiểm tra trạng thái"}</Button>
          )}
          {confirmed && <Link href={`/learner/plans/${planId}`} className={buttonVariants()}>Xem lịch học</Link>}
        </div>
      </div>
    </div>
  );
}
