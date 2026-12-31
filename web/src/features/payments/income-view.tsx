"use client";
import Link from "next/link";
import { Banknote, CalendarClock, Lock, Wallet } from "lucide-react";
import { buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, Skeleton, StatCard, StatusBadge } from "@/components/common";
import { FUND_KIND, INCOME_STATUS, PAYOUT_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime, fmtMoney, fmtMonth, fmtUsd } from "@/lib/api";
import { cn } from "@/lib/utils";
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
            <Card className={data.account ? "" : "border-warning/50"}>
              <CardHeader><CardTitle>Tài khoản nhận tiền</CardTitle></CardHeader>
              <CardContent className="grid gap-3 text-sm">
                {data.account
                  ? <p>{data.account.bankCode} · <span className="font-mono break-all">{data.account.accountNo}</span> · {data.account.holder}</p>
                  : <p className="text-warning">Chưa có tài khoản nhận. Tiền vẫn được giữ và chuyển sang kỳ chi sau khi bạn bổ sung.</p>}
                <Link href="/tutor/profile?tab=nhan-tien" className={cn(buttonVariants({ size: "sm", variant: data.account ? "outline" : "default" }), "w-fit")}>
                  {data.account ? "Đổi trong Hồ sơ" : "Thêm tài khoản"}
                </Link>
              </CardContent>
            </Card>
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
          <Funds funds={data.funds} cut={data.funds.length === INCOME_LIMIT} />
        </div>
      )}
    </>
  );
}

/** The lines of one period, in a tab of its page. */
export function PeriodIncome({ planId }: { planId: string }) {
  const { data, error, reload } = useLoad<Income>("/v1/payments/tutor/income");
  if (!data) return error ? <ErrorBox error={error} onRetry={reload} /> : <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-28 rounded-xl" /></>;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <Funds funds={data.funds.filter((f) => f.planId === planId)} cut={data.funds.length === INCOME_LIMIT} />
      <Link href="/tutor/income" className="w-fit text-sm text-primary hover:underline">Tất cả thu nhập và kỳ chi</Link>
    </div>
  );
}

const INCOME_LIMIT = 500; // of the API

function Funds({ funds, cut }: { funds: Income["funds"]; cut: boolean }) {
  return (
    <Card>
      <CardHeader><CardTitle>Từng buổi</CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <details className="text-sm">
          <summary className="max-md:tap cursor-pointer font-medium">Xem cách tính</summary>
          <p className="mt-2 text-muted-foreground">
            Bạn nhận = giá buổi × (100 − % phí) / 100, làm tròn đến đồng. Phần còn lại là phí Lumi. Tỷ lệ phí được chốt khi học viên trả tiền cả kỳ, đổi phí sau đó không ảnh hưởng.
            Buổi dạy đã xác nhận, buổi học viên vắng và buổi học viên bỏ đều được trả. Tiền phạt học viên đóng thuộc về bạn toàn bộ, Lumi không thu phí. Buổi hủy do bạn thì hoàn cho học viên.
          </p>
        </details>
        {funds.length === 0 ? <Empty>Chưa có buổi nào được thanh toán qua Lumi.</Empty> : (
          <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Từng buổi">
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
          </div>
        )}
        {cut && <p className="text-xs text-muted-foreground">Chỉ xét {INCOME_LIMIT} khoản mới nhất. Tổng ở trang Thu nhập tính đủ.</p>}
      </CardContent>
    </Card>
  );
}
