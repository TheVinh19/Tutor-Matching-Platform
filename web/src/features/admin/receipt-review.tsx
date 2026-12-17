"use client";
import { Card, CardContent } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, ReasonAction, Skeleton, StatusBadge } from "@/components/common";
import { PROVIDER_LABEL, REFUND_REASON, REVIEW_REASON } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtMoney } from "@/lib/api";
import type { WaitingReceipt } from "@/types/api";

/** /admin/payments: money nobody could match to an invoice, and refunds the partner refused. Sending it back records who did it. */
export function ReceiptReview() {
  const { data, error, reload } = useLoad<WaitingReceipt[]>("/v1/payments/admin/receipts/waiting");
  return (
    <>
      <PageTitle title="Giao dịch chờ xử lý" description="Tiền đã vào tài khoản Lumi nhưng không rõ của hóa đơn nào, hoặc lệnh hoàn bị từ chối. Kiểm tra rồi hoàn lại cho người trả." />
      <ErrorBox error={error} onRetry={reload} />
      {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-32 rounded-xl" /></>}
      {data?.length === 0 && <Empty>Không có giao dịch nào chờ xử lý.</Empty>}
      <ul className="grid gap-4">
        {data?.map((r) => (
          <li key={`${r.id}-${r.sessionId}`}>
            <Card>
              <CardContent className="grid gap-3 pt-6 text-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-lg font-semibold tabular-nums">{fmtMoney(r.amount)}</span>
                  <StatusBadge value={REVIEW_REASON[r.reviewReason]} />
                </div>
                <dl className="grid grid-cols-[130px_1fr] gap-1 text-muted-foreground">
                  <dt>Kênh</dt><dd className="text-foreground">{PROVIDER_LABEL[r.provider] ?? r.provider}</dd>
                  <dt>Mã giao dịch</dt><dd className="font-mono break-all text-foreground">{r.providerTxn}</dd>
                  <dt>Lúc trả</dt><dd className="text-foreground">{fmtDateTime(r.paidAt)}</dd>
                  <dt>Hóa đơn</dt><dd className="font-mono text-foreground">{r.chargeCode ?? "—"}</dd>
                  <dt>Nội dung</dt><dd className="break-words text-foreground">{r.content || "—"}</dd>
                  {r.sessionId && <><dt>Buổi học</dt><dd className="font-mono break-all text-foreground">{r.sessionId}</dd></>}
                  {r.refundReason && <><dt>Lý do hoàn</dt><dd className="text-foreground">{REFUND_REASON[r.refundReason]}</dd></>}
                </dl>
                <div>
                  <ReasonAction label={`Hoàn ${fmtMoney(r.amount)}`} placeholder="Đã kiểm tra thế nào, vì sao hoàn"
                    onSubmit={async (note) => { await api(`/v1/payments/admin/receipts/${r.id}/refund`, { method: "POST", body: { note, sessionId: r.sessionId } }); await reload(); }} />
                </div>
              </CardContent>
            </Card>
          </li>
        ))}
      </ul>
    </>
  );
}
