"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, PageTitle, StatusBadge } from "@/components/common";
import { CHARGE_KIND, FUND_KIND, FUND_STATUS, PROVIDER_LABEL, RECEIPT_STATUS, REFUND_ORDER, REFUND_REASON, invoiceStatus } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime, fmtMoney } from "@/lib/api";
import type { SupportInvoice } from "@/types/api";

/** /support/payments: one learner's invoice by the exact code they give. No list to browse, no tutor share (TASK 6.9.1). */
export function PaymentLookup() {
  const [q, setQ] = useState("");
  const { data, error, loading, reload } = useLoad<SupportInvoice[]>(q ? `/v1/payments/support/charges?q=${encodeURIComponent(q)}` : null);
  return (
    <>
      <PageTitle title="Tra cứu thanh toán" description="Nhập đúng mã học viên cung cấp để xem tiền đã nhận, đang giữ và đang hoàn. Mỗi lần tra cứu đều được ghi lại." />
      <form className="mb-4 flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); setQ(String(new FormData(e.currentTarget).get("q")).trim()); }}>
        <div className="min-w-0 flex-1 sm:max-w-md">
          <Field label="Mã hóa đơn, mã giao dịch hoặc mã kế hoạch"><Input name="q" required maxLength={64} autoComplete="off" /></Field>
        </div>
        <Button type="submit" disabled={loading}>{loading ? "Đang tìm…" : "Tra cứu"}</Button>
      </form>
      <ErrorBox error={error} onRetry={reload} />
      {data?.length === 0 && !loading && !error && <Empty>Không có hóa đơn nào có đúng mã này. Kiểm tra lại từng ký tự với học viên.</Empty>}
      {!error && !loading && <ul className="grid gap-4 [&>*]:min-w-0">{data?.map((c) => <li key={c.id}><Invoice invoice={c} /></li>)}</ul>}
    </>
  );
}

function Invoice({ invoice: c }: { invoice: SupportInvoice }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center justify-between gap-2"><span>Hóa đơn {c.code} · {fmtMoney(c.amount)}</span><StatusBadge value={invoiceStatus(c)} /></CardTitle>
      </CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">
          {CHARGE_KIND[c.kind]} · {PROVIDER_LABEL[c.provider] ?? c.provider} · tạo {fmtDateTime(c.createdAt)} · {c.planConfirmedAt ? `chốt lịch ${fmtDateTime(c.planConfirmedAt)}` : "chưa chốt lịch"}
        </p>
        <div className="grid gap-1.5">
          <h3 className="font-medium">Tiền đã nhận</h3>
          {c.receipts.length === 0 && <p className="text-muted-foreground">Chưa nhận được tiền.</p>}
          {c.receipts.map((r) => (
            <div key={r.id}>{fmtMoney(r.amount)} lúc {fmtDateTime(r.paidAt)} · <span className="font-mono break-all">{r.providerTxn}</span> <StatusBadge value={RECEIPT_STATUS[r.status]} /></div>
          ))}
        </div>
        {c.refunds.length > 0 && (
          <div className="grid gap-1.5">
            <h3 className="font-medium">Tiền hoàn</h3>
            {c.refunds.map((f, i) => (
              <div key={i}>{fmtMoney(f.amount)} <StatusBadge value={REFUND_ORDER[f.status]} /> <span className="text-muted-foreground">{fmtDateTime(f.updatedAt)} · {REFUND_REASON[f.reason]}</span></div>
            ))}
          </div>
        )}
        {c.sessions.length > 0 && (
          <div className="grid gap-1.5">
            <h3 className="font-medium">Từng buổi</h3>
            <ul className="grid gap-1">
              {c.sessions.map((s, i) => (
                <li key={s.sessionId} className="flex flex-wrap items-center justify-between gap-2 border-t pt-1">
                  <span>Buổi {i + 1} · {fmtDate(s.plannedAt)} · {FUND_KIND[s.kind]} {fmtMoney(s.amount)}</span><StatusBadge value={FUND_STATUS[s.status]} />
                </li>
              ))}
            </ul>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
