"use client";
import Link from "next/link";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, Skeleton, StatusBadge } from "@/components/common";
import {
  CHARGE_KIND, FUND_KIND, FUND_STATUS, LEDGER_STATE, PROVIDER_LABEL, RECEIPT_STATUS, REFUND_ORDER, REFUND_REASON, REVIEW_REASON, invoiceStatus, shortId,
} from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime, fmtMoney, fmtUsd } from "@/lib/api";
import type { InvoiceDetail } from "@/types/api";

/** /admin/finance/charges/[id]: one invoice from the money coming in to what became of each session. */
export function InvoiceDetailView({ id }: { id: string }) {
  const { data, error, reload } = useLoad<InvoiceDetail>(`/v1/payments/admin/charges/${id}`);
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-60 rounded-xl" /></>;
  const { charge: c, sessions } = data;
  const name = (session: string | null) => (session === null ? "Cả giao dịch" : `Buổi ${sessions.findIndex((s) => s.sessionId === session) + 1}`);
  return (
    <>
      <PageTitle title={`Hóa đơn ${c.code}`} description={`${CHARGE_KIND[c.kind]} · tạo ${fmtDateTime(c.createdAt)}`}>
        <StatusBadge value={invoiceStatus(c)} />
      </PageTitle>
      <div className="grid gap-4 [&>*]:min-w-0">
        <div className="grid gap-4 lg:grid-cols-2 [&>*]:min-w-0">
          <Card>
            <CardHeader><CardTitle>Hóa đơn</CardTitle></CardHeader>
            <CardContent>
              <dl className="grid grid-cols-[90px_minmax(0,1fr)] gap-1.5 text-sm [&>dt]:text-muted-foreground">
                <dt>Số tiền</dt><dd className="font-semibold">{fmtMoney(c.amount)}</dd>
                <dt>Kênh</dt><dd>{PROVIDER_LABEL[c.provider] ?? c.provider}</dd>
                <dt>Phí Lumi</dt><dd>{c.feePercent}%, chốt lúc tạo hóa đơn</dd>
                <dt>Hạn trả</dt><dd>{fmtDateTime(c.expiresAt)}</dd>
                <dt>Chốt lịch</dt><dd>{fmtDateTime(c.planConfirmedAt)}</dd>
                <dt>Kế hoạch</dt><dd className="font-mono break-all">{c.planId}</dd>
                <dt>Học viên</dt><dd className="font-mono break-all">{c.learnerId}</dd>
                <dt>Gia sư</dt><dd className="font-mono break-all">{c.tutorId}</dd>
              </dl>
              <Link className="mt-3 inline-block text-sm text-primary underline" href={`/admin/finance?type=PAYMENT&from=2020-01-01&q=${c.planId}`}>
                Mọi giao dịch của kế hoạch này
              </Link>
            </CardContent>
          </Card>
          <Card>
            <CardHeader><CardTitle>Thu và hoàn</CardTitle></CardHeader>
            <CardContent className="grid gap-3 text-sm">
              {data.receipts.length === 0 && <Empty>Chưa nhận được tiền cho hóa đơn này.</Empty>}
              {data.receipts.map((r) => (
                <div key={r.id}>
                  <b>Thu {fmtMoney(r.amount)}</b> <StatusBadge value={r.reviewReason ? REVIEW_REASON[r.reviewReason] : RECEIPT_STATUS[r.status]} />
                  <p className="text-xs text-muted-foreground">{fmtDateTime(r.paidAt)} · {PROVIDER_LABEL[r.provider] ?? r.provider} · <span className="font-mono break-all">{r.providerTxn}</span></p>
                </div>
              ))}
              {data.refunds.map((f) => (
                <div key={f.id} className="border-t pt-3">
                  <b>Hoàn {fmtMoney(f.amount)}</b> · {name(f.sessionId)} <StatusBadge value={REFUND_ORDER[f.status]} />
                  <p className="text-xs text-muted-foreground">{fmtDateTime(f.updatedAt)} · theo giao dịch <span className="font-mono break-all">{f.providerTxn}</span> · {REFUND_REASON[f.reason]}</p>
                  {f.account && <p className="text-xs text-muted-foreground">Vào tài khoản <span className="font-mono break-all">{f.account}</span>{fmtUsd(f.usd)}</p>}
                  {f.requestedBy && <p className="text-xs break-words text-muted-foreground">Quản trị viên <span className="font-mono">{shortId(f.requestedBy)}</span>: {f.note}</p>}
                </div>
              ))}
            </CardContent>
          </Card>
        </div>
        <Card>
          <CardHeader><CardTitle>Từng buổi</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm [&>*]:min-w-0">
            {sessions.length === 0 ? <Empty>Tiền của hóa đơn này chưa được chia cho buổi nào.</Empty> : <Sessions data={data} />}
          </CardContent>
        </Card>
        <Card>
          <CardHeader><CardTitle>Dòng thời gian</CardTitle></CardHeader>
          <CardContent>
            {data.timeline.length === 0 ? <Empty>Chưa có dòng tiền nào.</Empty> : (
              <ol className="grid gap-2 text-sm">
                {data.timeline.map((m, i) => (
                  <li key={i} className="grid gap-0.5 border-t pt-2 first:border-t-0 first:pt-0 sm:grid-cols-[150px_100px_100px_minmax(0,1fr)] sm:gap-3">
                    <span className="text-muted-foreground">{fmtDateTime(m.at)}</span><span>{name(m.sessionId)}</span>
                    <span className="font-semibold tabular-nums sm:text-right">{fmtMoney(m.amount)}</span>
                    <span>
                      {LEDGER_STATE[m.fromState]} → {LEDGER_STATE[m.toState]}
                      {m.actorId && <span className="text-muted-foreground"> · quản trị viên <span className="font-mono">{shortId(m.actorId)}</span></span>}
                    </span>
                  </li>
                ))}
              </ol>
            )}
          </CardContent>
        </Card>
      </div>
    </>
  );
}

function Sessions({ data: { charge: c, sessions } }: { data: InvoiceDetail }) {
  const tutor = sessions.reduce((sum, s) => sum + s.tutorAmount, 0);
  const fee = sessions.reduce((sum, s) => sum + s.fee, 0);
  return (
    <>
      <p className="text-muted-foreground">
        Gia sư nhận = giá buổi × (100 − {c.feePercent}) / 100, làm tròn đến đồng. Phần còn lại là phí Lumi. Nếu mọi khoản đều được chi: gia sư {fmtMoney(tutor)}, Lumi {fmtMoney(fee)}.
      </p>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[760px]">
          <thead className="text-left text-muted-foreground">
            <tr>
              <th className="py-1.5 font-medium">Buổi</th><th className="py-1.5 font-medium">Khoản</th><th className="py-1.5 text-right font-medium">Giá</th>
              <th className="py-1.5 text-right font-medium">Gia sư</th><th className="py-1.5 pr-4 text-right font-medium">Lumi</th>
              <th className="py-1.5 font-medium">Tiền đang ở</th><th className="py-1.5 font-medium">Liên quan</th>
            </tr>
          </thead>
          <tbody className="tabular-nums">
            {sessions.map((s, i) => (
              <tr key={s.sessionId} className="border-t align-top">
                <td className="py-1.5">{i + 1} · {fmtDate(s.serviceDate ?? s.plannedAt)}</td><td className="py-1.5">{FUND_KIND[s.kind]}</td>
                <td className="py-1.5 text-right">{fmtMoney(s.amount)}</td><td className="py-1.5 text-right">{fmtMoney(s.tutorAmount)}</td>
                <td className="py-1.5 pr-4 text-right">{fmtMoney(s.fee)}</td>
                <td className="py-1.5">
                  <StatusBadge value={FUND_STATUS[s.status]} />
                  {s.returnedAt && <span className="block text-xs text-muted-foreground">Phải hoàn sau khi đã chi, {fmtDate(s.returnedAt)}</span>}
                </td>
                <td className="py-1.5">
                  <span className="flex flex-wrap gap-x-3">
                    {s.caseId && <Link className="text-primary underline" href={`/admin/cases?case=${s.caseId}`}>Vụ việc</Link>}
                    {s.batchId && <Link className="text-primary underline" href={`/admin/payouts?batch=${s.batchId}`}>Đợt chi</Link>}
                    {s.payoutReference && <span className="font-mono">{s.payoutReference}</span>}
                    {!s.caseId && !s.batchId && "—"}
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
