"use client";
import { useState } from "react";
import Link from "next/link";
import { Banknote, CalendarClock, Lock, Wallet } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, NativeSelect, PageTitle, Skeleton, StatCard, StatusBadge, useAction } from "@/components/common";
import { FUND_KIND, INCOME_STATUS, PAYOUT_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime, fmtMoney, fmtMonth, fmtUsd } from "@/lib/api";
import type { Income } from "@/types/api";

/** /tutor/income: the tutor's part of every session, from "dự kiến" to "đã nhận" (TASK 6.9). All amounts are after Lumi's fee. */
export function IncomeView() {
  const { data, error, reload } = useLoad<Income>("/v1/payments/tutor/income");
  return (
    <>
      <PageTitle title="Thu nhập" description="Số tiền bạn nhận sau phí Lumi. Học viên đã trả chưa có nghĩa là bạn đã nhận: Lumi giữ tiền và chi vào ngày 10 hằng tháng." />
      <ErrorBox error={error} onRetry={reload} />
      {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-28 rounded-xl" /></>}
      {data && (
        <div className="grid gap-6">
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard tone={1} icon={CalendarClock} value={fmtMoney(data.totals.held)} label="Dự kiến" hint="Buổi chưa dạy hoặc chờ xác nhận" />
            <StatCard tone={3} icon={Banknote} value={fmtMoney(data.totals.eligible + data.totals.paying)} label="Chờ kỳ chi" hint="Buổi đã được nghiệm thu" />
            <StatCard tone={2} icon={Lock} value={fmtMoney(data.totals.locked)} label="Tạm khóa" hint="Buổi đang có vụ việc hoặc chờ xếp bù" />
            <StatCard tone={4} icon={Wallet} value={fmtMoney(data.totals.paid)} label="Đã nhận" />
          </div>
          {data.totals.owed > 0 && (
            <p className="rounded-md border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive">
              Bạn cần trả lại {fmtMoney(data.totals.owed)}: buổi học đã chi cho bạn nhưng sau đó kết luận phải hoàn cho học viên. Quản trị viên sẽ liên hệ.
            </p>
          )}
          <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
            <Account account={data.account} paypal={data.paypal} onSaved={reload} />
            <Card>
              <CardHeader><CardTitle>Kỳ chi tiếp theo</CardTitle></CardHeader>
              <CardContent className="grid gap-2 text-sm">
                <p>Chốt danh sách lúc <b>{fmtDateTime(data.nextCutoff)}</b>, chi ngày <b>{fmtDate(data.nextPayday)}</b>.</p>
                <p className="text-muted-foreground">Danh sách gồm các buổi học của những tháng trước đã nghiệm thu đủ 72 giờ khi chốt. Buổi đang khóa hoặc chưa có tài khoản nhận được chuyển sang kỳ sau.</p>
                {data.payouts.length === 0 ? <Empty>Chưa có lần chi nào.</Empty> : (
                  <ul className="grid gap-2">
                    {data.payouts.map((p) => (
                      <li key={p.id} className="flex flex-wrap items-center justify-between gap-2 border-t pt-2">
                        <span><b>{fmtMoney(p.amount)}</b>{fmtUsd(p.usd)} · tháng {fmtMonth(p.month)}{p.reference && <span className="text-muted-foreground"> · <span className="font-mono">{p.reference}</span></span>}</span>
                        <StatusBadge value={PAYOUT_STATUS[p.status]} />
                      </li>
                    ))}
                  </ul>
                )}
              </CardContent>
            </Card>
          </div>
          <Funds funds={data.funds} />
        </div>
      )}
    </>
  );
}

function Funds({ funds }: { funds: Income["funds"] }) {
  return (
    <Card>
      <CardHeader><CardTitle>Từng buổi</CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <details className="text-sm">
          <summary className="cursor-pointer font-medium">Xem cách tính</summary>
          <p className="mt-2 text-muted-foreground">
            Bạn nhận = giá buổi × (100 − % phí) / 100, làm tròn đến đồng. Phần còn lại là phí Lumi. Tỷ lệ phí được chốt khi học viên trả tiền cả kỳ, đổi phí sau đó không ảnh hưởng.
            Buổi dạy đã xác nhận, buổi học viên vắng và buổi học viên bỏ đều được trả. Tiền phạt học viên đóng thuộc về bạn toàn bộ, Lumi không thu phí. Buổi hủy do bạn thì hoàn cho học viên.
          </p>
        </details>
        {funds.length === 0 ? <Empty>Chưa có buổi nào được thanh toán qua Lumi.</Empty> : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[640px] text-sm">
              <thead className="text-left text-muted-foreground">
                <tr>
                  <th className="py-1.5 font-medium">Buổi học</th><th className="py-1.5 font-medium">Khoản</th><th className="py-1.5 text-right font-medium">Học viên trả</th>
                  <th className="py-1.5 text-right font-medium">Phí Lumi</th><th className="py-1.5 pr-4 text-right font-medium">Bạn nhận</th><th className="py-1.5 font-medium">Trạng thái</th>
                </tr>
              </thead>
              <tbody className="tabular-nums">
                {funds.map((f, i) => (
                  <tr key={`${f.sessionId}-${f.kind}-${i}`} className="border-t">
                    <td className="py-1.5">{fmtDate(f.serviceDate ?? f.plannedAt)}{!f.serviceDate && <span className="text-muted-foreground"> (dự kiến)</span>}</td>
                    <td className="py-1.5"><Link href={`/tutor/plans/${f.planId}`} className="text-primary hover:underline">{FUND_KIND[f.kind]}</Link></td>
                    <td className="py-1.5 text-right">{fmtMoney(f.amount)}</td>
                    <td className="py-1.5 text-right">{fmtMoney(f.amount - f.tutorAmount)} ({f.feePercent}%)</td>
                    <td className="py-1.5 pr-4 text-right font-semibold">{fmtMoney(f.tutorAmount)}</td>
                    <td className="py-1.5"><StatusBadge value={INCOME_STATUS[f.status]} />{f.caseId && <span className="ml-1 text-xs text-muted-foreground">có vụ việc</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {funds.length === 500 && <p className="mt-2 text-xs text-muted-foreground">Chỉ hiện 500 khoản mới nhất. Tổng phía trên tính đủ.</p>}
          </div>
        )}
      </CardContent>
    </Card>
  );
}

/** A bank account is kept only once the bank confirmed it, a PayPal email as typed. Afterwards only a masked one comes back. */
function Account({ account, paypal, onSaved }: { account: Income["account"]; paypal: boolean; onSaved: () => Promise<void> }) {
  const [editing, setEditing] = useState(false);
  const empty = { bankCode: paypal ? "PAYPAL" : "", accountNo: "", holder: "" };
  const [form, setForm] = useState(empty);
  const { pending, error, run } = useAction();
  const open = editing || !account;
  const byPaypal = form.bankCode === "PAYPAL";
  return (
    <Card className={account ? "" : "border-warning/50"}>
      <CardHeader><CardTitle>Tài khoản nhận tiền</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {account && (
          <p>{account.bankCode} · <span className="font-mono">{account.accountNo}</span> · {account.holder}<span className="block text-xs text-muted-foreground">Cập nhật {fmtDateTime(account.updatedAt)}</span></p>
        )}
        {!account && <p className="text-warning">Chưa có tài khoản nhận. Tiền vẫn được giữ và chuyển sang kỳ chi sau khi bạn bổ sung.</p>}
        {!open && <Button size="sm" variant="outline" className="w-fit" onClick={() => setEditing(true)}>Đổi tài khoản</Button>}
        {open && (
          <form className="grid gap-3" onSubmit={async (e) => {
            e.preventDefault();
            const ok = await run(async () => { await api("/v1/payments/tutor/payout-account", { method: "PUT", body: form }); await onSaved(); });
            if (ok) { setEditing(false); setForm(empty); }
          }}>
            {paypal && (
              <Field label="Nhận tiền qua">
                <NativeSelect value={byPaypal ? "PAYPAL" : ""} onChange={(e) => setForm({ ...form, bankCode: e.target.value, accountNo: "" })}>
                  <option value="PAYPAL">PayPal Sandbox</option>
                  <option value="">Ngân hàng (mô phỏng)</option>
                </NativeSelect>
              </Field>
            )}
            {byPaypal ? (
              <Field label="Email PayPal" hint="Tài khoản Personal trong PayPal Sandbox. Tiền được đổi sang USD khi chi.">
                <Input required type="email" maxLength={127} autoComplete="off" value={form.accountNo} onChange={(e) => setForm({ ...form, accountNo: e.target.value })} />
              </Field>
            ) : (<>
            <Field label="Mã ngân hàng" hint="Chữ in hoa, ví dụ VCB, TCB, MBBANK">
              <Input required pattern="[A-Z]{2,16}" title="2 đến 16 chữ cái in hoa" autoComplete="off" value={form.bankCode} onChange={(e) => setForm({ ...form, bankCode: e.target.value.toUpperCase() })} />
            </Field>
            <Field label="Số tài khoản">
              <Input required inputMode="numeric" pattern="[0-9]{6,19}" title="6 đến 19 chữ số" autoComplete="off" value={form.accountNo} onChange={(e) => setForm({ ...form, accountNo: e.target.value })} />
            </Field>
            </>)}
            <Field label="Tên chủ tài khoản">
              <Input required maxLength={100} autoComplete="off" value={form.holder} onChange={(e) => setForm({ ...form, holder: e.target.value })} />
            </Field>
            <p className="text-xs text-muted-foreground">{byPaypal ? "Chỉ dùng tài khoản thử của PayPal Sandbox. Email sai thì lệnh chi thất bại, quản trị viên chi lại được sau khi bạn sửa." : "Đây là bản mô phỏng. Đừng nhập số tài khoản thật."}</p>
            <ErrorBox error={error} />
            <div className="flex gap-2">
              <Button type="submit" disabled={pending}>{byPaypal ? (pending ? "Đang lưu…" : "Lưu") : pending ? "Đang xác minh…" : "Xác minh và lưu"}</Button>
              {account && <Button type="button" variant="ghost" onClick={() => setEditing(false)}>Hủy</Button>}
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  );
}
