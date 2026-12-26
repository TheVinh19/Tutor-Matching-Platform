"use client";
import { StatusBadge } from "@/components/common";
import { CHARGE_KIND, FUND_KIND, FUND_STATUS, PROVIDER_LABEL, RECEIPT_STATUS, REFUND_ORDER, REFUND_REASON, invoiceStatus } from "@/config/labels";
import { fmtDate, fmtDateTime, fmtMoney } from "@/lib/api";
import type { SupportInvoice } from "@/types/api";

/** An invoice as customer care may see it: no tutor share, fee or payout. */
export function SupportInvoiceView({ invoice: c }: { invoice: SupportInvoice }) {
  return (
    <div className="grid gap-3 rounded-lg border p-3 text-sm">
      <p className="flex flex-wrap items-center justify-between gap-2 font-medium text-heading"><span>Hóa đơn {c.code} · {fmtMoney(c.amount)}</span><StatusBadge value={invoiceStatus(c)} /></p>
      <p className="text-muted-foreground">
        {CHARGE_KIND[c.kind]} · {PROVIDER_LABEL[c.provider] ?? c.provider} · tạo {fmtDateTime(c.createdAt)} · {c.planConfirmedAt ? `chốt lịch ${fmtDateTime(c.planConfirmedAt)}` : "chưa chốt lịch"}
      </p>
      <div className="grid gap-1.5">
        <p className="font-medium">Tiền đã nhận</p>
        {c.receipts.length === 0 && <p className="text-muted-foreground">Chưa nhận được tiền.</p>}
        {c.receipts.map((r) => (
          <div key={r.id}>{fmtMoney(r.amount)} lúc {fmtDateTime(r.paidAt)} · <span className="font-mono break-all">{r.providerTxn}</span> <StatusBadge value={RECEIPT_STATUS[r.status]} /></div>
        ))}
      </div>
      {c.refunds.length > 0 && (
        <div className="grid gap-1.5">
          <p className="font-medium">Tiền hoàn</p>
          {c.refunds.map((f, i) => (
            <div key={i}>{fmtMoney(f.amount)} <StatusBadge value={REFUND_ORDER[f.status]} /> <span className="text-muted-foreground">{fmtDateTime(f.updatedAt)} · {REFUND_REASON[f.reason]}</span></div>
          ))}
        </div>
      )}
      {c.sessions.length > 0 && (
        <div className="grid gap-1.5">
          <p className="font-medium">Từng buổi</p>
          <ul className="grid gap-1">
            {c.sessions.map((s, i) => (
              <li key={s.sessionId} className="flex flex-wrap items-center justify-between gap-2 border-t pt-1">
                <span>Buổi {i + 1} · {fmtDate(s.plannedAt)} · {FUND_KIND[s.kind]} {fmtMoney(s.amount)}</span><StatusBadge value={FUND_STATUS[s.status]} />
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
