"use client";
import Link from "next/link";
import { useEffect } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ErrorBox, Loading, StatusBadge, useAction } from "@/components/common";
import { MODE_LABEL, chargeLabel, failMessage, isUnverified, type Tone } from "@/config/labels";
import { Refunds, TransferCard } from "@/features/payments/plan-payment";
import { payOnce } from "@/features/payments/pay";
import { Unverified } from "@/features/payments/unverified";
import { VnpayReturn } from "@/features/payments/vnpay-return";
import { useCountdown } from "@/hooks/use-countdown";
import { useOnReturn } from "@/hooks/use-on-return";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtMoney } from "@/lib/api";
import { fmtShift } from "@/lib/demo-time";
import type { Charge, TopUpView } from "@/types/api";

/** Where the change is now, by booking first and the money second. */
function topUpState(v: TopUpView): [string, Tone] {
  if (v.change.status === "ACCEPTED") return ["Đã đổi lịch", "success"];
  if (v.charge?.status === "PAID") return ["Đã nhận tiền, đang đổi lịch", "info"];
  if (v.change.status !== "AWAITING_PAYMENT" || !v.change.payable) return ["Không còn đóng được", "outline"];
  return v.charge ? chargeLabel(v.charge) : ["Chờ đóng thêm", "warning"];
}

/** Pays what an agreed slot change costs more (TASK 6.5); the partner's page returns here. Until then the old schedule stays. */
export function TopUpPayment({ id }: { id: string }) {
  const view = useLoad<TopUpView>(`/v1/payments/slot-changes/${id}`);
  const { data, error, reload } = view;
  const action = useAction();
  useOnReturn(() => void reload());
  const charge = data?.charge ?? null;
  const pending = charge?.status === "PENDING";
  const unverified = charge !== null && isUnverified(charge);
  const left = useCountdown(pending ? charge?.expiresAt : data?.change.deadline);
  const refunds = charge?.refunds.filter((r) => r.kind === "TOP_UP") ?? [];
  const waiting = pending || (charge?.status === "PAID" && data?.change.status === "AWAITING_PAYMENT") || refunds.some((r) => r.status === "REFUNDING");

  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => void reload(), 3000);
    return () => clearInterval(timer);
  }, [waiting, reload]);

  if (error && !data) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <Loading className="h-64" />;
  const { change } = data;
  const plan = `/learner/plans/${change.planId}`;
  const pay = () => action.run(async () => {
    const c = await payOnce(async () => (await api<TopUpView>(`/v1/payments/slot-changes/${id}`)).charge, () => api<Charge>(`/v1/payments/slot-changes/${id}/charges`, { method: "POST", body: { provider: "VNPAY_SANDBOX" } }));
    if (c?.payUrl) window.location.href = c.payUrl;
    else await reload();
  });

  return (
    <div className="grid max-w-2xl grid-cols-[minmax(0,1fr)] gap-6">
      {charge && <VnpayReturn charge={charge} onDone={reload} />}
      <div>
        <Link href={plan} className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Kế hoạch học</Link>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <h1 className="text-2xl font-bold tracking-tight text-heading">Đóng thêm để đổi lịch học</h1>
          <StatusBadge value={topUpState(data)} />
        </div>
        <p className="mt-1 text-sm text-muted-foreground">
          {change.sessions} buổi chuyển sang học {MODE_LABEL[change.mode].toLowerCase()}{charge && <> · Hóa đơn <span className="font-mono">{charge.code}</span></>}
        </p>
      </div>
      <Card>
        <CardContent className="grid gap-3 pt-6 text-sm">
          <p className="text-lg font-semibold">{fmtMoney(change.amount)} <span className="text-sm font-normal text-muted-foreground">(phần chênh học phí)</span></p>
          {charge?.status === "FAILED" && !unverified && <p className="text-destructive">{failMessage(charge.failReason)} Có thể thử lại nếu còn hạn.</p>}
          {change.payable && !pending && !unverified && (
            <>
              <p>Hạn đóng: <b>{fmtDateTime(change.deadline)}</b> (còn {fmtShift(left)}). Quá hạn thì giữ lịch cũ, không mất tiền.</p>
              <Button disabled={action.pending} onClick={pay}>{action.pending ? "Đang tạo hóa đơn…" : `Đóng thêm ${fmtMoney(change.amount)}`}</Button>
            </>
          )}
          {unverified && (
            <Unverified charge={charge} from={view}>
              {change.payable && <p>Hạn đóng: <b>{fmtDateTime(change.deadline)}</b> (còn {fmtShift(left)}). Quá hạn thì giữ lịch cũ.</p>}
            </Unverified>
          )}
          {!unverified && <ErrorBox error={error} onRetry={reload} />}
          {pending && (
            <>
              <p>Còn <span className="font-semibold tabular-nums">{Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}</span> để thanh toán hóa đơn này (hạn {fmtDateTime(charge?.expiresAt)}).</p>
              {charge?.payUrl && <a href={charge.payUrl} className={buttonVariants()}>Mở trang thanh toán</a>}
            </>
          )}
          {change.status === "ACCEPTED" && <Link href={plan} className={buttonVariants()}>Xem lịch học mới</Link>}
          {charge && (pending || charge.status === "EXPIRED") && (
            <Button variant="outline" disabled={action.pending} onClick={() => action.run(async () => { await api(`/v1/payments/charges/${charge.id}/check`, { method: "POST" }); await reload(); })}>
              {action.pending ? "Đang kiểm tra…" : "Kiểm tra trạng thái"}
            </Button>
          )}
          <ErrorBox error={action.error} />
        </CardContent>
      </Card>
      {charge?.transfer && <TransferCard transfer={charge.transfer} amount={charge.amount} />}
      <Refunds items={refunds} />
    </div>
  );
}
