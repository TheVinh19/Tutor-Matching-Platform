"use client";
import Link from "next/link";
import { Fragment, useEffect, useState } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, StatusBadge, useAction } from "@/components/common";
import { CHARGE_STATUS, FUND_KIND, FUND_STATUS, MODE_LABEL, PROVIDER_LABEL, REFUND_REASON, REFUND_STATUS } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useCountdown } from "@/hooks/use-countdown";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime, fmtMoney } from "@/lib/api";
import type { Charge, PaymentQuote, PayProvider, PlanDetail, PublicTutor, Refund, SessionFund } from "@/types/api";

/** Opens (or reopens) the payment request of the proposal and goes to the partner's page, or to the QR on our own status page. */
async function payNow(planId: string, provider: PayProvider) {
  const charge = await api<Charge>(`/v1/payments/plans/${planId}/charges`, { method: "POST", body: { provider } });
  if (charge.payUrl) window.location.href = charge.payUrl;
  else window.location.href = `/learner/plans/${planId}/payment`;
}

/** On a proposed plan: the amount per session, how to pay, then "Xác nhận và thanh toán". The plan is confirmed once the money is held. */
export function PayCard({ planId }: { planId: string }) {
  const { data: quote, error } = useLoad<PaymentQuote>(`/v1/payments/plans/${planId}/quote`);
  const action = useAction();
  const [chosen, setChosen] = useState<PayProvider | null>(null);
  const provider = chosen ?? (quote?.sepay === "READY" ? "SEPAY_SANDBOX" : "PARTNER_MOCK");
  return (
    <Card className="border-primary/40">
      <CardContent className="grid gap-3 pt-6 text-sm">
        <ErrorBox error={error ?? action.error} />
        {quote && (
          <div className="grid gap-1">
            <p>{quote.items.length} buổi × {fmtMoney(quote.unitPrice)}/buổi 120 phút <span className="text-muted-foreground">(Hạng {quote.rank}, {MODE_LABEL[quote.mode]})</span></p>
            <p className="text-lg font-semibold">Tổng: {fmtMoney(quote.amount)}</p>
            <p className="text-muted-foreground">Lumi giữ tiền và trả cho gia sư theo từng buổi đã học. Lịch được chốt ngay sau khi nhận đủ tiền.</p>
          </div>
        )}
        {quote && <ProviderPicker sepay={quote.sepay} value={provider} onChange={setChosen} />}
        {!error && (
          <Button disabled={action.pending || !quote} onClick={() => action.run(() => payNow(planId, provider))}>
            {action.pending ? "Đang tạo hóa đơn…" : "Xác nhận và thanh toán"}
          </Button>
        )}
      </CardContent>
    </Card>
  );
}

/** How to pay: SePay only where it is set up and the demo clock runs on real time. */
export function ProviderPicker({ sepay, value, onChange }: { sepay: PaymentQuote["sepay"]; value: PayProvider; onChange: (p: PayProvider) => void }) {
  if (sepay === "OFF") return null;
  return (
    <fieldset className="grid gap-2">
      <legend className="mb-1 font-medium">Cách thanh toán</legend>
      {(["SEPAY_SANDBOX", "PARTNER_MOCK"] as const).map((p) => (
        <label key={p} className="flex items-center gap-2 has-disabled:text-muted-foreground">
          <input type="radio" name="provider" checked={value === p} disabled={p === "SEPAY_SANDBOX" && sepay !== "READY"} onChange={() => onChange(p)} />
          {PROVIDER_LABEL[p]}
        </label>
      ))}
      {sepay === "CLOCK_AHEAD" && <p className="text-xs text-muted-foreground">Đồng hồ demo đang đi trước. SePay dùng giờ thật nên tạm không chọn được.</p>}
    </fieldset>
  );
}

/**
 * Payment status page, reopenable from the plan at any time: what was received, and whether the schedule was confirmed or the
 * money is being refunded. "Kiểm tra trạng thái" asks the gateway instead of waiting for its webhook.
 */
export function PaymentStatus({ planId }: { planId: string }) {
  const { data: charge, error, reload } = useLoad<Charge>(`/v1/payments/plans/${planId}/charge`);
  const { data: detail } = useLoad<PlanDetail>(`/v1/bookings/plans/${planId}`);
  const { data: funds, reload: reloadFunds } = useLoad<SessionFund[]>(`/v1/payments/plans/${planId}/funds`);
  const { data: tutor } = useLoad<PublicTutor>(detail ? `/v1/tutors/${detail.plan.tutorId}` : null);
  const { subject, level } = useCatalog();
  const action = useAction();
  const left = useCountdown(charge?.status === "PENDING" ? charge.expiresAt : null);
  const refunding = !!charge?.refunds.some((r) => r.status === "REFUNDING");
  // Still changes on its own: poll.
  const waiting = !!charge && (charge.status === "PENDING" || (charge.status === "PAID" && !charge.planConfirmedAt) || refunding);

  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => { void reload(); void reloadFunds(); }, 3000);
    return () => clearInterval(timer);
  }, [waiting, reload, reloadFunds]);

  const back = <Link href={`/learner/plans/${planId}`} className="text-sm text-muted-foreground hover:text-primary">← Kế hoạch học</Link>;
  if (error instanceof ApiError && error.code === "NO_CHARGE") {
    return <div className="grid gap-4">{back}<Empty>Kế hoạch chưa có giao dịch thanh toán.</Empty></div>;
  }
  if (error) return <ErrorBox error={error} />;
  if (!charge) return <p className="text-muted-foreground">Đang tải…</p>;

  const check = () => action.run(async () => { await api(`/v1/payments/charges/${charge.id}/check`, { method: "POST" }); await Promise.all([reload(), reloadFunds()]); });
  const confirmed = charge.status === "PAID" && charge.planConfirmedAt;
  const [label, tone] = confirmed ? ["Đã chốt lịch học", "success" as const] : CHARGE_STATUS[charge.status];
  const paid = charge.paidAmount !== null;
  const showFunds = !!funds?.length;
  // A session moved to another time keeps its invoice line; show when it really is.
  const starts = new Map(detail?.sessions.map((s) => [s.id, s.startAt]));

  return (
    <div className="grid gap-6">
      <div>
        {back}
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <h1 className="text-2xl font-semibold">Thanh toán kỳ học</h1>
          <StatusBadge value={[label, tone]} />
        </div>
        <p className="mt-1 text-sm text-muted-foreground">
          Hóa đơn <span className="font-mono">{charge.code}</span>
          {detail && ` · ${subject(detail.plan.subjectCode)} ${level(detail.plan.levelCode)}`}{tutor && ` · Gia sư ${tutor.fullName}`}
        </p>
      </div>

      <div className="grid gap-6 lg:grid-cols-[1fr_400px]">
        <Card>
          <CardHeader><CardTitle>Số tiền theo buổi</CardTitle></CardHeader>
          <CardContent>
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead className="text-left text-muted-foreground">
                  <tr>
                    <th className="py-1.5 font-medium">Buổi</th><th className="py-1.5 font-medium">Bắt đầu</th>
                    <th className="py-1.5 pr-4 text-right font-medium">Số tiền</th>{showFunds && <th className="py-1.5 font-medium">Tiền đang ở đâu</th>}
                  </tr>
                </thead>
                <tbody>
                  {charge.items.map((item, i) => {
                    const own = funds?.filter((f) => f.sessionId === item.sessionId) ?? [];
                    const fee = own.find((f) => f.kind === "SESSION");
                    const extra = own.filter((f) => f.kind !== "SESSION");
                    return (
                      <Fragment key={item.sessionId}>
                        <tr className="border-t">
                          <td className="py-1.5">{i + 1}</td>
                          <td className="py-1.5">{fmtDateTime(starts.get(item.sessionId) ?? item.startAt)}</td>
                          <td className="py-1.5 pr-4 text-right tabular-nums">{fmtMoney(item.amount)}</td>
                          {showFunds && <td className="py-1.5">{fee && <StatusBadge value={FUND_STATUS[fee.status]} />}</td>}
                        </tr>
                        {extra.map((f, k) => (
                          <tr key={k} className="text-muted-foreground">
                            <td />
                            <td className="pb-1.5">{FUND_KIND[f.kind]}</td>
                            <td className="pb-1.5 pr-4 text-right tabular-nums">{fmtMoney(f.amount)}</td>
                            <td className="pb-1.5"><StatusBadge value={FUND_STATUS[f.status]} /></td>
                          </tr>
                        ))}
                      </Fragment>
                    );
                  })}
                </tbody>
                <tfoot>
                  <tr className="border-t font-semibold"><td className="py-1.5" colSpan={2}>Tổng học phí</td><td className="py-1.5 pr-4 text-right tabular-nums">{fmtMoney(charge.amount)}</td>{showFunds && <td />}</tr>
                </tfoot>
              </table>
            </div>
            {showFunds && (
              <p className="mt-3 text-xs text-muted-foreground">
                Lumi giữ tiền của bạn cho tới khi buổi học được xác nhận. "Đã trả gia sư" nghĩa là gia sư đã nhận được tiền; trước đó bạn vẫn được hoàn nếu buổi không diễn ra vì lỗi gia sư.
              </p>
            )}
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
                  <p className="text-muted-foreground">Đã trả nhưng trang chưa cập nhật? Bấm "Kiểm tra trạng thái".</p>
                </>
              )}
              {charge.status === "PAID" && !confirmed && <p>Đã nhận tiền. Đang xác nhận lịch học với gia sư.</p>}
              {confirmed && <p>Đã chốt lịch học lúc {fmtDateTime(charge.planConfirmedAt)}. Lumi đang giữ {fmtMoney(charge.heldAmount)}, trả cho gia sư theo từng buổi đã học.</p>}
              {charge.status === "EXPIRED" && <p>Yêu cầu thanh toán đã hết hạn và không còn dùng được. Tạo yêu cầu mới nếu kế hoạch còn giữ lịch.</p>}
              {charge.status === "FAILED" && <p>Cổng báo thanh toán không thành công. Có thể thử lại nếu kế hoạch còn giữ lịch.</p>}
              {charge.status === "VOID" && <p>Đã nhận tiền nhưng không chốt được lịch học. Toàn bộ số tiền được hoàn lại, xem mục Hoàn tiền.</p>}
              {paid && (
                <dl className="mt-2 grid grid-cols-[120px_1fr] gap-1 text-muted-foreground">
                  <dt>Cách trả</dt><dd className="text-foreground">{PROVIDER_LABEL[charge.provider]}</dd>
                  <dt>Đã thu</dt><dd className="text-foreground">{fmtMoney(charge.paidAmount)}</dd>
                  <dt>Lúc trả</dt><dd className="text-foreground">{fmtDateTime(charge.paidAt)}</dd>
                  <dt>Mã giao dịch</dt><dd className="font-mono text-foreground">{charge.providerTxn}</dd>
                </dl>
              )}
            </CardContent>
          </Card>

          {charge.transfer && <TransferCard transfer={charge.transfer} amount={charge.amount} />}
          <Refunds items={charge.refunds} />
          <ErrorBox error={action.error} />
          {charge.payUrl && <a href={charge.payUrl} className={buttonVariants()}>Mở trang thanh toán</a>}
          {(charge.status === "EXPIRED" || charge.status === "FAILED") && (
            <PayCard planId={planId} />
          )}
          {/* SePay: the same QR can be paid twice, so a paid invoice can still be checked for a second transfer. */}
          {(charge.status === "PENDING" || charge.status === "EXPIRED" || refunding || (paid && charge.provider === "SEPAY_SANDBOX")) && (
            <Button variant="outline" disabled={action.pending} onClick={check}>{action.pending ? "Đang kiểm tra…" : "Kiểm tra trạng thái"}</Button>
          )}
          {confirmed && <Link href={`/learner/plans/${planId}`} className={buttonVariants()}>Xem lịch học</Link>}
        </div>
      </div>
    </div>
  );
}

/** What to transfer. The image comes from SePay's QR service; the same values stand below it in case it does not load. */
export function TransferCard({ transfer, amount }: { transfer: NonNullable<Charge["transfer"]>; amount: number }) {
  return (
    <Card>
      <CardHeader><CardTitle>Quét QR để chuyển khoản</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <img src={transfer.qrUrl} alt={`QR chuyển ${fmtMoney(amount)}, nội dung ${transfer.content}`} width={260} height={260} className="mx-auto rounded-md" />
        <dl className="grid grid-cols-[120px_1fr] gap-1 text-muted-foreground">
          <dt>Ngân hàng</dt><dd className="text-foreground">{transfer.bank}</dd>
          <dt>Số tài khoản</dt><dd className="font-mono text-foreground">{transfer.accountNumber}</dd>
          {transfer.accountName && <><dt>Người nhận</dt><dd className="text-foreground">{transfer.accountName}</dd></>}
          <dt>Số tiền</dt><dd className="font-semibold text-foreground">{fmtMoney(amount)}</dd>
          <dt>Nội dung</dt><dd className="font-mono font-semibold text-foreground">{transfer.content}</dd>
        </dl>
        <p className="text-muted-foreground">Giữ nguyên số tiền và nội dung. Sai số tiền thì được hoàn lại; sai nội dung thì quản trị viên phải kiểm tra.</p>
        <p className="rounded-md bg-warning-soft p-3 text-warning">Đây là tài khoản thử nghiệm, không chuyển tiền thật. Mô phỏng giao dịch trong Test mode của SePay.</p>
      </CardContent>
    </Card>
  );
}

/** Money that goes back, whole payments and single sessions: why, and whether it has arrived. */
export function Refunds({ items }: { items: Refund[] }) {
  if (items.length === 0) return null;
  return (
    <Card>
      <CardHeader><CardTitle>Hoàn tiền</CardTitle></CardHeader>
      <CardContent>
        <ul className="grid gap-3 text-sm">
          {items.map((r) => (
            <li key={`${r.providerTxn}-${r.sessionId}-${r.kind}`} className="grid gap-1 border-t pt-3 first:border-t-0 first:pt-0">
              <span className="flex items-center justify-between gap-2 font-medium">{fmtMoney(r.amount)} <StatusBadge value={REFUND_STATUS[r.status]} /></span>
              <span className="text-muted-foreground">{REFUND_REASON[r.reason]}{r.status === "REVIEW" && " Quản trị viên đang xử lý, tiền không mất."}</span>
              <span className="text-xs text-muted-foreground">Trả lúc {fmtDateTime(r.paidAt)} · Mã giao dịch <span className="font-mono">{r.providerTxn}</span></span>
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}
