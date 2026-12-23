"use client";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, ReasonAction, Skeleton, StatusBadge, useAction } from "@/components/common";
import { LEDGER_STATE, RECONCILE_KIND, RECONCILE_SOURCE, RECONCILE_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime, fmtMoney } from "@/lib/api";
import type { LedgerState, ReconcileIssue, ReconcileSource, ReconcileView } from "@/types/api";

const SOURCES = Object.keys(RECONCILE_SOURCE) as ReconcileSource[];

/** The daily comparison with the partner, SePay, VNPAY and Lumi's own records. onChange: the number of open issues may have changed. */
export function ReconciliationView({ onChange }: { onChange: () => Promise<void> }) {
  const { data, error, reload } = useLoad<ReconcileView>("/v1/payments/admin/reconciliation");
  const { pending, error: runError, run } = useAction();
  const refresh = () => Promise.all([reload(), onChange()]);
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-40 rounded-xl" /></>;
  const days = [...new Set(data.days.map((d) => d.day))];
  const open = data.issues.filter((i) => !i.resolvedAt);
  const closed = data.issues.filter((i) => i.resolvedAt);
  return (
    <div className="grid gap-4 lg:grid-cols-2 [&>*]:min-w-0">
      <Card className="self-start">
        <CardHeader><CardTitle>Sai lệch đang mở ({open.length})</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          {open.length === 0 ? <Empty>Không có sai lệch nào đang mở.</Empty> : (
            <ul className="grid gap-3">
              {open.map((i) => (
                <li key={i.id} className="grid gap-2 rounded-md border p-3">
                  <Issue issue={i} />
                  <div>
                    <ReasonAction label="Đánh dấu đã xử lý" placeholder="Đã kiểm tra thế nào, xử lý ra sao" onSubmit={async (note) => {
                      await api(`/v1/payments/admin/reconciliation/issues/${i.id}/resolve`, { method: "POST", body: { note } });
                      await refresh();
                    }} />
                  </div>
                </li>
              ))}
            </ul>
          )}
          {closed.length > 0 && (
            <details>
              <summary className="cursor-pointer font-medium">Đã đóng ({closed.length})</summary>
              <ul className="mt-2 grid gap-3">
                {closed.map((i) => (
                  <li key={i.id} className="grid gap-1 border-t pt-2">
                    <Issue issue={i} />
                    <p className="text-xs break-words text-muted-foreground">
                      {fmtDateTime(i.resolvedAt)} · {i.resolvedBy ? <>quản trị viên <span className="font-mono break-all">{i.resolvedBy}</span>: {i.note}</> : "lần đối soát sau đã khớp"}
                    </p>
                  </li>
                ))}
              </ul>
            </details>
          )}
        </CardContent>
      </Card>
      <Card className="self-start">
        <CardHeader><CardTitle>Các ngày đã đối soát</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <p className="text-muted-foreground">Tự chạy sau 01:00 mỗi ngày cho ngày hôm trước. Webhook bị mất được ghi bù ngay trong lúc đối soát.</p>
          <ErrorBox error={runError} />
          {days.length === 0 && <Empty>Chưa có ngày nào. Lần đầu chạy sau 01:00 của ngày kế tiếp ngày có giao dịch đầu tiên.</Empty>}
          <ul className="grid gap-3">
            {days.map((day) => (
              <li key={day} className="grid gap-1.5 border-t pt-3 first:border-t-0 first:pt-0">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-medium">{fmtDate(day)}</span>
                  <Button size="sm" variant="outline" disabled={pending} aria-label={`Đối soát lại ngày ${fmtDate(day)}`} onClick={() => run(async () => {
                    await api("/v1/payments/admin/reconciliation/run", { method: "POST", body: { day } });
                    await refresh();
                  })}>Đối soát lại</Button>
                </div>
                {SOURCES.map((s) => data.days.find((d) => d.day === day && d.source === s)).map((d) => d && (
                  <span key={d.source} className="flex flex-wrap items-center justify-between gap-2">
                    <span>{RECONCILE_SOURCE[d.source]}{d.source !== "LEDGER" && d.status !== "SKIPPED" && <span className="text-muted-foreground"> · {d.checked} giao dịch</span>}</span>
                    <StatusBadge value={RECONCILE_STATUS[d.status]} />
                  </span>
                ))}
              </li>
            ))}
          </ul>
        </CardContent>
      </Card>
    </div>
  );
}

function Issue({ issue: i }: { issue: ReconcileIssue }) {
  const book = i.kind === "BALANCE";
  return (
    <div className="grid gap-1">
      <p className="font-medium">{RECONCILE_KIND[i.kind]} <span className="font-normal text-muted-foreground">· {RECONCILE_SOURCE[i.source]} · {fmtDate(i.day)}</span></p>
      <p className="break-all">
        {book ? LEDGER_STATE[i.ref as LedgerState] : <span className="font-mono">{i.ref}</span>}
        {i.detail && <span className="text-muted-foreground"> · {i.detail}</span>}
      </p>
      <p className="tabular-nums">{book ? "Sổ" : "Lumi"}: <b>{fmtMoney(i.ours)}</b> · {book ? "Chi tiết" : "Bên kia"}: <b>{fmtMoney(i.theirs)}</b></p>
    </div>
  );
}
