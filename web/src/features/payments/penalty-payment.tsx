"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ErrorBox, StatusBadge, useAction } from "@/components/common";
import { CHARGE_STATUS, type Tone } from "@/config/labels";
import { ProviderPicker, Refunds, TransferCard } from "@/features/payments/plan-payment";
import { useCountdown } from "@/hooks/use-countdown";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtMoney } from "@/lib/api";
import { fmtShift } from "@/lib/demo-time";
import type { Charge, PayProvider, PenaltyView, Session } from "@/types/api";

/** What the penalty is now, by the booking decision first and the money second. */
function penaltyState(v: PenaltyView): [string, Tone] {
  const { outcome, payable } = v.penalty;
  if (outcome === "KEEP") return ["Đã đóng phạt", "success"];
  if (outcome === "REFUND") return ["Không phải chịu phạt", "outline"];
  if (outcome === "LOCKED") return ["Đang có vụ việc, tạm dừng", "warning"];
  if (v.charge?.status === "PAID") return ["Đã nhận tiền, đang mở khóa buổi học", "info"];
  if (outcome === "CLOSED" || !payable) return ["Không còn đóng được", "outline"];
  return v.charge ? CHARGE_STATUS[v.charge.status] : ["Chờ đóng phạt", "warning"];
}

/** Pays the penalty of a locked session; the partner's page returns here. Once it counts, the learner goes on to pick the makeup. */
export function PenaltyPayment({ id }: { id: string }) {
  const { data, error, reload } = useLoad<PenaltyView>(`/v1/payments/penalties/${id}`);
  const { data: session } = useLoad<Session>(data ? `/v1/bookings/sessions/${data.penalty.sessionId}` : null);
  const action = useAction();
  const [chosen, setChosen] = useState<PayProvider | null>(null);
  const charge = data?.charge ?? null;
  const pending = charge?.status === "PENDING";
  const left = useCountdown(pending ? charge?.expiresAt : data?.penalty.deadline);
  const refunds = charge?.refunds.filter((r) => r.kind === "PENALTY") ?? [];
  const waiting = pending || (charge?.status === "PAID" && data?.penalty.outcome === "DUE") || refunds.some((r) => r.status === "REFUNDING");

  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => void reload(), 3000);
    return () => clearInterval(timer);
  }, [waiting, reload]);

  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <p className="text-muted-foreground">Đang tải…</p>;
  const { penalty, sepay } = data;
  const provider = chosen ?? (sepay === "READY" ? "SEPAY_SANDBOX" : "PARTNER_MOCK");
  const plan = `/learner/plans/${penalty.planId}`;
  const pay = () => action.run(async () => {
    const c = await api<Charge>(`/v1/payments/penalties/${id}/charges`, { method: "POST", body: { provider } });
    if (c.payUrl) window.location.href = c.payUrl;
    else await reload();
  });

  return (
    <div className="grid max-w-2xl gap-6">
      <div>
        <Link href={plan} className="text-sm text-muted-foreground hover:text-primary">← Kế hoạch học</Link>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <h1 className="text-2xl font-semibold">Đóng phạt để xếp lịch khác</h1>
          <StatusBadge value={penaltyState(data)} />
        </div>
        {session && <p className="mt-1 text-sm text-muted-foreground">Buổi học {fmtDateTime(session.startAt)}{charge && <> · Hóa đơn <span className="font-mono">{charge.code}</span></>}</p>}
      </div>
      <Card>
        <CardContent className="grid gap-3 pt-6 text-sm">
          <p className="text-lg font-semibold">{fmtMoney(penalty.amount)} <span className="text-sm font-normal text-muted-foreground">(50% giá buổi)</span></p>
          {penalty.amount === 0 && <p>Buổi này chưa được thanh toán qua cổng nên không có tiền phạt để đóng.</p>}
          {penalty.payable && !pending && (
            <>
              <p>Hạn đóng: <b>{fmtDateTime(penalty.deadline)}</b> (còn {fmtShift(left)}). Đóng xong, bạn chọn lịch học bù. Quá hạn sẽ mất buổi, không hoàn tiền.</p>
              <ProviderPicker sepay={sepay} value={provider} onChange={setChosen} />
              <Button disabled={action.pending} onClick={pay}>{action.pending ? "Đang tạo hóa đơn…" : `Đóng phạt ${fmtMoney(penalty.amount)}`}</Button>
            </>
          )}
          {pending && (
            <>
              <p>Còn <span className="font-semibold tabular-nums">{Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}</span> để thanh toán hóa đơn này (hạn {fmtDateTime(charge?.expiresAt)}).</p>
              {charge?.payUrl && <a href={charge.payUrl} className={buttonVariants()}>Mở trang thanh toán</a>}
            </>
          )}
          {penalty.outcome === "KEEP" && (
            <>
              <p>Buổi học đã mở khóa. Hãy chọn lịch học bù trước khi hết hạn.</p>
              <Link href={plan} className={buttonVariants()}>Chọn lịch học bù</Link>
            </>
          )}
          {penalty.outcome === "CLOSED" && <p>Buổi học đã bị bỏ hoặc quá hạn đóng phạt. Tiền trả sau thời điểm đó được hoàn lại.</p>}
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
