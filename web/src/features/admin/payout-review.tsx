"use client";
import { useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, PageTitle, Skeleton, StatusBadge, useAction } from "@/components/common";
import { FUND_KIND, PAYOUT_STATUS, payoutLine, RECOVERY_STATUS, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime, fmtMoney, fmtMonth, fmtUsd } from "@/lib/api";
import type { AtRisk, PayoutBatch, PayoutBatchDetail, RecoveryKind, RecoveryView } from "@/types/api";

/** /admin/payouts: the monthly lists (closed on the 8th, paid on the 10th) and what has to come back afterwards (TASK 6.8). */
export function PayoutReview({ batch }: { batch?: string }) {
  const { data, error, reload } = useLoad<PayoutBatch[]>("/v1/payments/admin/payout-batches");
  const [selected, setSelected] = useState<string | null>(batch ?? null);
  const current = selected ?? data?.[0]?.id ?? null;
  return (
    <>
      <PageTitle title="Chi trả gia sư" description="Danh sách chốt ngày 8, chi ngày 10 hằng tháng. Buổi có vụ việc không được chi. Lệnh lỗi thì chi lại ở đây." />
      <ErrorBox error={error} onRetry={reload} />
      {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-40 rounded-xl" /></>}
      <div className="grid gap-6">
        {data?.length === 0 && <Empty>Chưa có đợt chi nào. Đợt đầu tiên được chốt vào ngày 8 sau tháng có buổi học đã thanh toán.</Empty>}
        {!!data?.length && (
          <div className="grid gap-4 lg:grid-cols-[280px_minmax(0,1fr)]">
            <ul className="grid content-start gap-2">
              {data.map((b) => (
                <li key={b.id}>
                  <button type="button" aria-pressed={b.id === current} onClick={() => setSelected(b.id)}
                    className={`grid w-full gap-1 rounded-lg border bg-card p-3 text-left text-sm hover:bg-accent ${b.id === current ? "border-primary" : ""}`}>
                    <span className="flex items-center justify-between gap-2 font-medium">
                      Tháng {fmtMonth(b.month)}
                      <StatusBadge value={b.failed > 0 ? [`${b.failed} lệnh lỗi`, "destructive"] : b.paidAt ? ["Đã tạo lệnh chi", "success"] : ["Đã chốt, chờ chi", "warning"]} />
                    </span>
                    <span className="text-xs text-muted-foreground">{b.lines} khoản · gia sư {fmtMoney(b.tutorAmount)} · phí {fmtMoney(b.feeAmount)}</span>
                  </button>
                </li>
              ))}
            </ul>
            {current && <Batch key={current} id={current} onChange={reload} />}
          </div>
        )}
        <AtRiskList />
        <Recoveries />
      </div>
    </>
  );
}

function Batch({ id, onChange }: { id: string; onChange: () => Promise<void> }) {
  const { data, error, reload } = useLoad<PayoutBatchDetail>(`/v1/payments/admin/payout-batches/${id}`);
  const { pending, error: retryError, run } = useAction();
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <p className="text-muted-foreground">Đang tải…</p>;
  const { batch: b } = data;
  return (
    <Card>
      <CardHeader><CardTitle>Đợt tháng {fmtMonth(b.month)}</CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <p className="text-muted-foreground">Chốt {fmtDateTime(b.cutoff)} · chi từ {fmtDateTime(b.payAt)} · đối tác đã xác nhận {fmtMoney(b.paid)}</p>
        <ErrorBox error={retryError} />
        <div className="grid gap-2">
          <h3 className="font-medium">Lệnh chi ({data.payouts.length})</h3>
          {data.payouts.length === 0 ? <Empty>{b.paidAt ? "Không có khoản nào đủ điều kiện chi." : "Lệnh chi được tạo vào ngày 10."}</Empty> : (
            <ul className="grid gap-2">
              {data.payouts.map((p) => (
                <li key={p.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md border p-2">
                  <span>
                    <b>{fmtMoney(p.amount)}</b>{fmtUsd(p.usd)} · {p.holder} · {p.bankCode} <span className="font-mono">{p.accountNo}</span>
                    <span className="block text-xs text-muted-foreground">Gia sư {shortId(p.tutorId)}{p.reference && <> · mã giao dịch <span className="font-mono">{p.reference}</span></>} · {fmtDateTime(p.updatedAt)}</span>
                    {p.requestedBy && <span className="block text-xs text-muted-foreground">Chi lại bởi <span className="font-mono">{p.requestedBy}</span></span>}
                  </span>
                  <span className="flex items-center gap-2">
                    <StatusBadge value={PAYOUT_STATUS[p.status]} />
                    {p.retryable && (
                      <Button size="sm" disabled={pending} onClick={() => run(async () => { await api(`/v1/payments/admin/payouts/${p.id}/retry`, { method: "POST" }); await Promise.all([reload(), onChange()]); })}>Chi lại</Button>
                    )}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </div>
        <div className="grid gap-2">
          <h3 className="font-medium">Các khoản trong danh sách ({data.lines.length})</h3>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[640px]">
              <thead className="text-left text-muted-foreground">
                <tr>
                  <th className="py-1.5 font-medium">Ngày tính</th><th className="py-1.5 font-medium">Gia sư</th><th className="py-1.5 font-medium">Khoản</th>
                  <th className="py-1.5 text-right font-medium">Số tiền</th><th className="py-1.5 text-right font-medium">Phí</th>
                  <th className="py-1.5 pr-4 text-right font-medium">Gia sư nhận</th><th className="py-1.5 font-medium">Kết quả</th>
                </tr>
              </thead>
              <tbody className="tabular-nums">
                {data.lines.map((l, i) => (
                  <tr key={`${l.sessionId}-${l.kind}-${i}`} className="border-t">
                    <td className="py-1.5">{fmtDate(l.serviceDate)}</td><td className="py-1.5 font-mono">{shortId(l.tutorId)}</td><td className="py-1.5">{FUND_KIND[l.kind]}</td>
                    <td className="py-1.5 text-right">{fmtMoney(l.amount)}</td><td className="py-1.5 text-right">{fmtMoney(l.amount - l.tutorAmount)} ({l.feePercent}%)</td>
                    <td className="py-1.5 pr-4 text-right font-semibold">{fmtMoney(l.tutorAmount)}</td><td className="py-1.5"><StatusBadge value={payoutLine(l.result)} /></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      </CardContent>
    </Card>
  );
}

/** Paid already, and an admin is looking at the session again: nothing moves yet, but the money may have to come back (P11). */
function AtRiskList() {
  const { data, error, reload } = useLoad<AtRisk[]>("/v1/payments/admin/at-risk");
  if (!data?.length && !error) return null;
  return (
    <Card>
      <CardHeader><CardTitle>Đã chi, đang xem lại</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Gia sư đã nhận các khoản này nhưng buổi học đang bị khiếu nại hoặc cần xác minh. Chưa thu lại gì trước khi có kết luận.</p>
        <ErrorBox error={error} onRetry={reload} />
        <ul className="grid gap-2">
          {data?.map((r) => (
            <li key={`${r.receiptId}-${r.sessionId}-${r.kind}`} className="flex flex-wrap items-center justify-between gap-2">
              <span>Gia sư {shortId(r.tutorId)}: <span className="font-medium">{fmtMoney(r.amount)}</span> <span className="text-muted-foreground">· khóa lại lúc {fmtDateTime(r.at)}</span></span>
              <Link className="text-primary underline" href={r.caseId ? `/admin/cases?case=${r.caseId}` : "/admin/cases?tab=checks"}>{r.caseId ? "Xem vụ việc" : "Buổi cần xác minh"}</Link>
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}

/** Paid to the tutor and refunded to the learner afterwards, or the other way round: an admin settles it outside the monthly payout. */
function Recoveries() {
  const { data, error, reload } = useLoad<RecoveryView[]>("/v1/payments/admin/recoveries");
  return (
    <Card>
      <CardHeader><CardTitle>Thu hồi và bù trừ</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Buổi đã chi cho gia sư nhưng sau đó phải hoàn cho học viên, hoặc gia sư thắng kháng nghị sau khi đã hoàn tiền.</p>
        <ErrorBox error={error} onRetry={reload} />
        {data?.length === 0 && <Empty>Không có khoản nào.</Empty>}
        <ul className="grid gap-3">{data?.map((v) => <RecoveryItem key={`${v.recovery.id}-${v.recovery.recovered}`} view={v} onDone={reload} />)}</ul>
      </CardContent>
    </Card>
  );
}

const ENTRY: Record<RecoveryKind, string> = { RECOVERED: "Đã thu", HARD_TO_RECOVER: "Ghi khó thu hồi", SETTLED: "Đã trả gia sư" };

function RecoveryItem({ view: { recovery: r, entries }, onDone }: { view: RecoveryView; onDone: () => Promise<void> }) {
  // Paid by hand, then a new decision left the tutor less: the difference comes back.
  const overpaid = r.direction === "TO_TUTOR" && r.recovered > r.amount;
  const take = r.direction === "FROM_TUTOR" || overpaid;
  const rest = Math.abs(r.amount - r.recovered);
  const [amount, setAmount] = useState(String(rest));
  const [note, setNote] = useState("");
  const { pending, error, run } = useAction();
  const add = (kind: RecoveryKind) => run(async () => {
    await api(`/v1/payments/admin/recoveries/${r.id}/entries`, { method: "POST", body: { kind, note: note.trim(), amount: kind === "RECOVERED" ? Number(amount) : null } });
    setNote("");
    await onDone();
  });
  return (
    <li className="grid gap-2 rounded-md border p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-medium">{take ? "Thu lại từ gia sư" : "Trả bù cho gia sư"} {shortId(r.tutorId)}: {fmtMoney(overpaid ? rest : r.amount)}{!overpaid && r.recovered > 0 && rest > 0 && `, còn ${fmtMoney(rest)}`}</span>
        <StatusBadge value={RECOVERY_STATUS[r.status]} />
      </div>
      <p className="text-xs text-muted-foreground">Buổi <span className="font-mono">{shortId(r.sessionId)}</span> · {fmtDateTime(r.createdAt)}</p>
      {overpaid && <p className="text-muted-foreground">Lumi đã trả bù {fmtMoney(r.recovered)}, kết luận mới chỉ còn {fmtMoney(r.amount)}.</p>}
      {r.appealWon && r.direction === "FROM_TUTOR" && r.status === "DUE" && <p className="text-warning">Gia sư đã thắng kháng nghị sau đó: không cần thu nữa. Ghi chú rồi bấm "Khó thu hồi, Lumi chịu" để kết thúc.</p>}
      {entries.length > 0 && (
        <ul className="grid gap-0.5 text-xs text-muted-foreground">
          {entries.map((e, i) => <li key={i}>{fmtDateTime(e.at)} · {ENTRY[e.kind]} {fmtMoney(e.amount)} · {e.note} · <span className="font-mono">{shortId(e.adminId)}</span></li>)}
        </ul>
      )}
      {r.status === "DUE" && (
        <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); void add(take ? (r.appealWon ? "HARD_TO_RECOVER" : "RECOVERED") : "SETTLED"); }}>
          <Textarea aria-label="Ghi chú xử lý" required maxLength={1000} placeholder="Đã liên hệ và nhận hoặc chuyển tiền thế nào" value={note} onChange={(e) => setNote(e.target.value)} />
          <ErrorBox error={error} />
          <div className="flex flex-wrap items-center gap-2">
            {/* After the tutor won the appeal nothing more is recovered: only closing it is left. */}
            {take && !r.appealWon && (
              <Input aria-label="Số tiền đã thu" type="number" min={1} max={rest} step={1} required className="w-40" value={amount} onChange={(e) => setAmount(e.target.value)} />
            )}
            {!(r.direction === "FROM_TUTOR" && r.appealWon) && (
              <Button size="sm" type="submit" disabled={pending || !note.trim()}>{take ? "Ghi đã thu" : "Ghi đã trả"}</Button>
            )}
            {take && <Button size="sm" type="button" variant="outline" disabled={pending || !note.trim()} onClick={() => add("HARD_TO_RECOVER")}>Khó thu hồi, Lumi chịu</Button>}
          </div>
        </form>
      )}
    </li>
  );
}
