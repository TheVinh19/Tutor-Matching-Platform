"use client";
import Link from "next/link";
import { Fragment, useEffect, useEffectEvent } from "react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, Loading, StatusBadge, useAction } from "@/components/common";
import { FUND_KIND, FUND_STATUS, MODE_LABEL, PROVIDER_LABEL, REFUND_REASON, REFUND_STATUS, chargeLabel, failMessage, isUnverified } from "@/config/labels";
import { paymentOf } from "@/features/booking/last-payment";
import { Expand, ScheduleSummary } from "@/features/booking/plan/schedule-summary";
import { useCatalog } from "@/features/tutors/catalog";
import { useCountdown } from "@/hooks/use-countdown";
import { useOnReturn } from "@/hooks/use-on-return";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime, fmtMoney } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { fmtShift } from "@/lib/demo-time";
import { cn } from "@/lib/utils";
import type { Charge, ChargeItem, PaymentQuote, PlanDetail, PublicTutor, Refund, SessionFund } from "@/types/api";
import { fundTotals, priceLines, timeIsUp } from "./breakdown";
import { payOnce } from "./pay";
import { Unverified } from "./unverified";
import { VnpayReturn } from "./vnpay-return";

/** Phone: what to pay first. From 1024px it stands on the right. */
const COLUMNS = "grid grid-cols-[minmax(0,1fr)] items-start gap-6 lg:grid-cols-[minmax(0,1fr)_380px] lg:[&>*:first-child]:order-last";

function PlanCard({ detail }: { detail: PlanDetail }) {
  return (
    <Card>
      <CardHeader><CardTitle><h2>Kế hoạch học</h2></CardTitle></CardHeader>
      <CardContent><ScheduleSummary detail={detail} list /></CardContent>
    </Card>
  );
}

/** The last invoice of the plan; null when there is none. */
const lastCharge = (planId: string) => api<Charge>(`/v1/payments/plans/${planId}/charge`).catch((e) => {
  if (e instanceof ApiError && e.code === "NO_CHARGE") return null;
  throw e;
});

/** Opens (or reopens) the payment request of the proposal and goes to VNPAY. The other channels stay in the API, not here. */
async function payNow(planId: string) {
  const charge = await payOnce(() => lastCharge(planId), () => api<Charge>(`/v1/payments/plans/${planId}/charges`, { method: "POST", body: { provider: "VNPAY_SANDBOX" } }));
  if (charge?.payUrl) window.location.href = charge.payUrl;
  else window.location.href = `/learner/plans/${planId}/payment`;
}

/** Sessions of the same price as one line, then the official total. When lines would not add up to it, every session is listed. */
function Prices({ items, total }: { items: ChargeItem[]; total: number }) {
  const lines = priceLines(items, total);
  return (
    <dl className="grid gap-2 text-sm">
      {lines ? lines.map((l) => (
        <div key={`${l.each}-${l.rank}-${l.mode}`} className="flex items-baseline justify-between gap-x-4">
          <dt>{l.count} buổi × {fmtMoney(l.each)}<span className="block text-xs text-muted-foreground">{MODE_LABEL[l.mode]}, Hạng {l.rank}</span></dt>
          <dd className="tabular-nums">{fmtMoney(l.amount)}</dd>
        </div>
      )) : items.map((i) => (
        <div key={i.sessionId} className="flex justify-between gap-4"><dt>{fmtDateTime(i.startAt)}</dt><dd className="tabular-nums">{fmtMoney(i.amount)}</dd></div>
      ))}
      <div className="flex items-baseline justify-between gap-4 border-t pt-2">
        <dt className="font-semibold">Tổng học phí</dt><dd className="text-xl font-bold text-heading tabular-nums">{fmtMoney(total)}</dd>
      </div>
    </dl>
  );
}

const TIME_UP = "Đã hết giờ thanh toán, đang cập nhật kết quả.";

/**
 * On a proposed plan: the amount per session, then "Thanh toán" (or "Thử lại" after a failure). The plan is confirmed once the money is held.
 * onOver: asks for the plan again, once time is up or the money is in; called until this card is gone, as the backend waits a little for a payment made at the last moment.
 * The button waits until it is known how the last invoice ended: one being verified must not be paid a second time.
 */
export function PayCard({ planId, label = "Thanh toán", onOver }: { planId: string; label?: string; onOver: () => Promise<unknown> }) {
  const { data: quote, error } = useLoad<PaymentQuote>(`/v1/payments/plans/${planId}/quote`);
  const last = useLoad<Charge>(`/v1/payments/plans/${planId}/charge`);
  useOnReturn(() => void last.reload());
  const lastError = last.error?.code === "NO_CHARGE" ? null : last.error;
  const known = last.data !== null || last.error?.code === "NO_CHARGE";
  const before = last.data && paymentOf(last.data);
  const settling = before === "unknown"; // paid, and the plan does not know yet
  const action = useAction();
  const left = useCountdown(quote?.holdExpiresAt);
  const over = quote ? left === 0 && timeIsUp(quote.holdExpiresAt, appNow()) : error?.code === "HOLD_EXPIRED";
  const ask = useEffectEvent(onOver);
  useEffect(() => {
    if (!over && !settling) return;
    void ask();
    const timer = setInterval(() => void ask(), 5000);
    return () => clearInterval(timer);
  }, [over, settling]);
  return (
    <Card className="ring-primary/40">
      <CardHeader><CardTitle><h2>Học phí</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <ErrorBox error={over ? null : error ?? action.error} />
        {quote && (
          <>
            <Prices items={quote.items} total={quote.amount} />
            {left > 0 && <p>Giữ lịch đến <b>{fmtDateTime(quote.holdExpiresAt)}</b>, còn <span className="tabular-nums">{fmtShift(left)}</span>.</p>}
            <p className="text-muted-foreground">Lumi giữ tiền và trả cho gia sư theo từng buổi đã học. Lịch được chốt ngay sau khi nhận đủ tiền.</p>
          </>
        )}
        {settling ? <p role="status">Đã nhận tiền. Đang xác nhận lịch học với gia sư.</p> : over && <p role="status" className="font-medium text-warning">{TIME_UP}</p>}
        {!known && !over && <ErrorBox error={lastError} onRetry={() => { void last.reload(); void onOver(); }} />}
        {before === "verifying" && <Unverified charge={last.data!} from={last} onReload={onOver} />}
        {(!error || over) && (!before || before === "none") && (
          <Button size="lg" disabled={action.pending || !quote || !known || over} onClick={() => action.run(() => payNow(planId))}>
            {action.pending ? "Đang tạo hóa đơn…" : label}
          </Button>
        )}
      </CardContent>
    </Card>
  );
}

/**
 * Payment status page, reopenable from the plan at any time: what was received, and whether the schedule was confirmed or the
 * money is being refunded. "Kiểm tra trạng thái" asks the gateway instead of waiting for its webhook. within: the plan whose page
 * shows this in a tab, so without a title and without what that page already says.
 */
export function PaymentStatus({ planId, within }: { planId: string; within?: PlanDetail }) {
  const invoice = useLoad<Charge>(`/v1/payments/plans/${planId}/charge`);
  const { data: charge, error, reload } = invoice;
  useOnReturn(() => void reload());
  const { data: loaded, error: detailError, reload: reloadDetail } = useLoad<PlanDetail>(within ? null : `/v1/bookings/plans/${planId}`);
  const detail = within ?? loaded;
  const { data: funds, reload: reloadFunds } = useLoad<SessionFund[]>(`/v1/payments/plans/${planId}/funds`);
  const { data: tutor } = useLoad<PublicTutor>(loaded ? `/v1/tutors/${loaded.plan.tutorId}` : null);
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

  const back = <Link href={`/learner/plans/${planId}`} className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Kế hoạch học</Link>;
  if (error instanceof ApiError && error.code === "NO_CHARGE") {
    if (within) return <Empty>Kỳ học này không có giao dịch thanh toán.</Empty>;
    if (!detail) return detailError ? <ErrorBox error={detailError} onRetry={reloadDetail} /> : <Loading className="h-64" />;
    return (
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        <div>
          {back}
          <h1 className="mt-2 text-2xl font-bold tracking-tight text-heading">Thanh toán kỳ học</h1>
          <p className="mt-1 text-sm text-muted-foreground wrap-anywhere">{subject(detail.plan.subjectCode)} {level(detail.plan.levelCode)}{tutor && ` · Gia sư ${tutor.fullName}`}</p>
        </div>
        {detail.plan.status !== "PROPOSED" ? <Empty>Kế hoạch chưa có giao dịch thanh toán.</Empty> : (
          <div className={COLUMNS}><PayCard planId={planId} onOver={reloadDetail} /><PlanCard detail={detail} /></div>
        )}
      </div>
    );
  }
  if (error && !charge) return <ErrorBox error={error} onRetry={reload} />;
  if (!charge) return <Loading className="h-64" />;

  const check = () => action.run(async () => { await api(`/v1/payments/charges/${charge.id}/check`, { method: "POST" }); await Promise.all([reload(), reloadFunds()]); });
  const confirmed = charge.status === "PAID" && charge.planConfirmedAt;
  const [label, tone] = confirmed ? ["Đã chốt lịch học", "success" as const] : chargeLabel(charge);
  const unverified = isUnverified(charge);
  const paid = charge.paidAmount !== null;
  const over = charge.status === "PENDING" && left === 0 && timeIsUp(charge.expiresAt, appNow());
  const showFunds = !!funds?.length;
  // A session moved to another time keeps its invoice line; show when it really is.
  const starts = new Map(detail?.sessions.map((s) => [s.id, s.startAt]));

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <VnpayReturn charge={charge} onDone={() => Promise.all([reload(), reloadFunds()])} />
      <div>
        {!within && back}
        <div className={cn("flex flex-wrap items-center gap-3", !within && "mt-2")}>
          {!within && <h1 className="text-2xl font-bold tracking-tight text-heading">Thanh toán kỳ học</h1>}
          <StatusBadge value={[label, tone]} />
        </div>
        <p className="mt-1 text-sm text-muted-foreground wrap-anywhere">
          Hóa đơn <span className="font-mono">{charge.code}</span>
          {!within && detail && ` · ${subject(detail.plan.subjectCode)} ${level(detail.plan.levelCode)}`}{tutor && ` · Gia sư ${tutor.fullName}`}
        </p>
      </div>

      <div className={COLUMNS}>
        <div className="grid content-start gap-4">
          <Card>
            <CardContent className="grid gap-2 text-sm">
              {charge.status === "PENDING" && (
                <>
                  <p className="flex items-baseline justify-between gap-4"><span className="font-medium">Cần thanh toán</span><span className="text-xl font-bold text-heading tabular-nums">{fmtMoney(charge.amount)}</span></p>
                  {over ? <p role="status" className="font-medium text-warning">{TIME_UP}</p> : <p>Còn <span className="font-semibold tabular-nums">{Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}</span> để thanh toán (hạn {fmtDateTime(charge.expiresAt)}).</p>}
                  <p className="text-muted-foreground">Đã trả nhưng trang chưa cập nhật? Bấm "Kiểm tra trạng thái".</p>
                </>
              )}
              {charge.status === "PAID" && !confirmed && <p>Đã nhận tiền. Đang xác nhận lịch học với gia sư.</p>}
              {confirmed && <p>Đã chốt lịch học lúc {fmtDateTime(charge.planConfirmedAt)}. Lumi đang giữ {fmtMoney(charge.heldAmount)}, trả cho gia sư theo từng buổi đã học.</p>}
              {charge.status === "EXPIRED" && <p>Yêu cầu thanh toán đã hết hạn và không còn dùng được. Tạo yêu cầu mới nếu kế hoạch còn giữ lịch.</p>}
              {charge.status === "FAILED" && !unverified && <p>{failMessage(charge.failReason)} Có thể thử lại nếu kế hoạch còn giữ lịch.</p>}
              {unverified && (
                <Unverified charge={charge} from={invoice} onReload={reloadDetail}>
                  {detail?.plan.status === "PROPOSED" && detail.plan.holdExpiresAt && <p>Lịch học được giữ đến <b>{fmtDateTime(detail.plan.holdExpiresAt)}</b>.</p>}
                </Unverified>
              )}
              {charge.status === "VOID" && <p>Đã nhận tiền nhưng không chốt được lịch học. Toàn bộ số tiền được hoàn lại, xem mục Hoàn tiền.</p>}
              {paid && (
                <dl className="mt-2 grid grid-cols-[110px_minmax(0,1fr)] gap-1 text-muted-foreground">
                  <dt>Cách trả</dt><dd className="text-foreground">{PROVIDER_LABEL[charge.provider]}</dd>
                  <dt>Đã thu</dt><dd className="text-foreground">{fmtMoney(charge.paidAmount)}</dd>
                  <dt>Lúc trả</dt><dd className="text-foreground">{fmtDateTime(charge.paidAt)}</dd>
                  <dt>Mã giao dịch</dt><dd className="font-mono text-foreground">{charge.providerTxn}</dd>
                </dl>
              )}
            </CardContent>
          </Card>

          {charge.transfer && !over && <TransferCard transfer={charge.transfer} amount={charge.amount} />}
          <Refunds items={charge.refunds} />
          <ErrorBox error={action.error} />
          {charge.payUrl && !over && <a href={charge.payUrl} className={buttonVariants()}>Mở trang thanh toán</a>}
          {(charge.status === "EXPIRED" || (charge.status === "FAILED" && !unverified)) && detail?.plan.status === "PROPOSED" && (
            <PayCard planId={planId} onOver={() => Promise.all([reload(), reloadDetail()])} label={charge.status === "FAILED" ? "Thử lại" : "Thanh toán"} />
          )}
          {/* SePay: the same QR can be paid twice, so a paid invoice can still be checked for a second transfer. */}
          {(charge.status === "PENDING" || charge.status === "EXPIRED" || refunding || (paid && charge.provider === "SEPAY_SANDBOX")) && (
            <Button variant="outline" disabled={action.pending} onClick={check}>{action.pending ? "Đang kiểm tra…" : "Kiểm tra trạng thái"}</Button>
          )}
          {confirmed && !within && <Link href={`/learner/plans/${planId}`} className={buttonVariants()}>Xem lịch học</Link>}
        </div>
        <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
          <Card>
            <CardHeader><CardTitle><h2>{charge.status === "EXPIRED" || (charge.status === "FAILED" && !unverified) ? "Hóa đơn cũ" : "Học phí"}</h2></CardTitle></CardHeader>
            <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-4">
              <Prices items={charge.items} total={charge.amount} />
              {showFunds && <FundSummary funds={funds} />}
              <Expand label={`Đối chiếu từng buổi (${charge.items.length})`} openLabel="Thu gọn đối chiếu">
                <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Đối chiếu từng buổi">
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
              </Expand>
            </CardContent>
          </Card>
          {!within && detail && <PlanCard detail={detail} />}
        </div>
      </div>
    </div>
  );
}

/** Where the money of the period is, in total. Money outside the tuition is named line by line. */
function FundSummary({ funds }: { funds: SessionFund[] }) {
  const extra = funds.filter((f) => f.kind !== "SESSION");
  return (
    <div className="grid gap-2 rounded-lg bg-muted/60 p-3 text-sm">
      <p className="font-medium">Tiền đang ở đâu</p>
      <ul className="grid gap-1.5">
        {fundTotals(funds).map((t) => (
          <li key={t.status} className="flex flex-wrap items-center gap-x-3 gap-y-1"><StatusBadge value={FUND_STATUS[t.status]} /><span>{t.count} buổi</span><span className="ml-auto tabular-nums">{fmtMoney(t.amount)}</span></li>
        ))}
        {extra.map((f, i) => (
          <li key={i} className="flex flex-wrap items-center gap-x-3 gap-y-1"><StatusBadge value={FUND_STATUS[f.status]} /><span>{FUND_KIND[f.kind]}</span><span className="ml-auto tabular-nums">{fmtMoney(f.amount)}</span></li>
        ))}
      </ul>
      <p className="text-xs text-muted-foreground">
        Lumi giữ tiền của bạn cho tới khi buổi học được xác nhận. "Đã trả gia sư" nghĩa là gia sư đã nhận được tiền; trước đó bạn vẫn được hoàn nếu buổi không diễn ra vì lỗi gia sư.
      </p>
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
              <span className="text-xs text-muted-foreground">Nơi nhận: {r.account ? <span className="font-mono break-all">{r.account}</span> : "giao dịch đã thanh toán"}</span>
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}
