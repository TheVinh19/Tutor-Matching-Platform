"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { ArrowDownToLine, Banknote, Percent, Undo2 } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, NativeSelect, PageTitle, Skeleton, StatCard, StatusBadge } from "@/components/common";
import { PAYOUT_STATUS, PROVIDER_LABEL, RECEIPT_STATUS, REFUND_ORDER, REFUND_REASON, shortId, type Tone } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtClock, fmtDate, fmtMoney } from "@/lib/api";
import { cn } from "@/lib/utils";
import { ReconciliationView } from "@/features/admin/reconciliation-view";
import type { FinanceSummary, RefundReason, TransactionPage, TransactionRow, TransactionType } from "@/types/api";

type Query = Record<string, string>;

const TABS = { PAYMENT: "Thanh toán", REFUND: "Hoàn tiền", PAYOUT: "Chi trả", RECONCILE: "Đối soát" } as const;
const STATUS: Record<TransactionType, Record<string, [string, Tone]>> = { PAYMENT: RECEIPT_STATUS, REFUND: REFUND_ORDER, PAYOUT: PAYOUT_STATUS };
const RANGE = ["from", "to"];
/** Conditions shown next to the result; the date range is always shown. */
const FILTERS: Record<string, string> = { q: "Mã", learner: "Học viên", tutor: "Gia sư", provider: "Kênh", status: "Trạng thái" };

const href = (query: Query) => `/admin/finance?${new URLSearchParams(query)}`;
const keep = (query: Query, names: string[]) => Object.fromEntries(Object.entries(query).filter(([k]) => names.includes(k)));

/** /admin/finance: totals of a period, what Lumi holds now, every transaction behind it, and the daily comparison (TASK 6.9.1). */
export function FinanceView({ query }: { query: Query }) {
  const tab = query.type && query.type in TABS ? (query.type as keyof typeof TABS) : "PAYMENT";
  const range = keep(query, RANGE);
  const { data, error, reload } = useLoad<FinanceSummary>(`/v1/payments/admin/summary?${new URLSearchParams(range)}`);
  return (
    <>
      <PageTitle title="Giao dịch" description="Tiền vào, tiền hoàn, tiền chi cho gia sư và phần của Lumi. Số liệu lấy từ sổ của hệ thống, toàn bộ là mô phỏng." />
      <div className="grid gap-6 [&>*]:min-w-0">
        <ErrorBox error={error} onRetry={reload} />
        {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-32 rounded-xl" /></>}
        {data && <Summary data={data} />}
        <section className="grid gap-4 [&>*]:min-w-0">
          <nav aria-label="Loại giao dịch" className="flex flex-wrap gap-2">
            {Object.entries(TABS).map(([k, label]) => (
              <Link key={k} href={href({ ...range, type: k })} scroll={false} aria-current={k === tab ? "page" : undefined}
                className={buttonVariants({ variant: k === tab ? "default" : "outline" })}>{label}</Link>
            ))}
          </nav>
          {tab === "RECONCILE" ? <ReconciliationView onChange={reload} /> : data && <Transactions key={tab} type={tab} query={query} summary={data} />}
        </section>
      </div>
    </>
  );
}

function Summary({ data: { from, to, period, now } }: { data: FinanceSummary }) {
  const alerts: [number, string, string][] = [
    [now.waitingReceipts, "giao dịch chờ xử lý", "/admin/payments"],
    [now.failedPayouts, "lệnh chi lỗi", "/admin/payouts"],
    [now.openIssues, "sai lệch đối soát", href({ type: "RECONCILE" })],
  ];
  const balances: [string, number][] = [
    ["Đang giữ cho các buổi", now.held], ["Đang khóa", now.locked], ["Chờ kỳ chi", now.eligible], ["Đang chi", now.paying],
    ["Đang hoàn", now.refunding], ["Chờ quản trị viên xử lý", now.review], ["Cần thu lại từ gia sư", now.receivable], ["Lumi chịu, khó thu hồi", now.loss],
  ];
  return (
    <>
      {alerts.some(([n]) => n > 0) && (
        <p role="status" className="flex flex-wrap gap-x-4 gap-y-1 rounded-lg border border-warning/40 bg-warning/5 px-3 py-2 text-sm">
          <span className="font-medium text-warning">Cần xử lý:</span>
          {alerts.filter(([n]) => n > 0).map(([n, label, to]) => <Link key={label} href={to} className="text-primary underline">{n} {label}</Link>)}
        </p>
      )}
      <section className="grid gap-3">
        <h2 className="text-xl font-semibold text-heading">Từ {fmtDate(from)} đến {fmtDate(to)}</h2>
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <StatCard tone={1} icon={ArrowDownToLine} label="Tổng thu" value={fmtMoney(period.received)}
            hint={period.recovered > 0 ? `Chưa gồm ${fmtMoney(period.recovered)} thu lại từ gia sư` : undefined} />
          <StatCard tone={2} icon={Undo2} label="Đã hoàn học viên" value={fmtMoney(period.refunded)} />
          <StatCard tone={3} icon={Banknote} label="Đã chi gia sư" value={fmtMoney(period.paidOut)} />
          <StatCard tone={4} icon={Percent} label="Doanh thu Lumi" value={fmtMoney(period.fee)} hint="Phí của các buổi đã chi, trừ phần đã hoàn lại" />
        </div>
      </section>
      <Card>
        <CardHeader><CardTitle>Số dư lúc này</CardTitle></CardHeader>
        <CardContent>
          <dl className="grid gap-x-8 gap-y-2 text-sm sm:grid-cols-2">
            {balances.filter(([, amount], i) => i < 2 || amount !== 0).map(([label, amount]) => (
              <div key={label} className="flex items-baseline justify-between gap-3 border-b pb-1.5">
                <dt className="text-muted-foreground">{label}</dt><dd className="font-semibold tabular-nums">{fmtMoney(amount)}</dd>
              </div>
            ))}
          </dl>
        </CardContent>
      </Card>
    </>
  );
}

function Transactions({ type, query, summary }: { type: TransactionType; query: Query; summary: FinanceSummary }) {
  const router = useRouter();
  const filter = { ...keep(query, [...RANGE, ...Object.keys(FILTERS)]), type };
  const params = new URLSearchParams({ ...filter, page: query.page ?? "0" });
  const { data, error, loading, reload } = useLoad<TransactionPage>(`/v1/payments/admin/transactions?${params}`);
  const applied = Object.keys(FILTERS).filter((k) => query[k]);
  const pages = data ? Math.max(1, Math.ceil(data.count / data.size)) : 1;
  const shown = (k: string) => (k === "provider" ? PROVIDER_LABEL[query[k]] : k === "status" ? STATUS[type][query[k]]?.[0] : null) ?? query[k];
  return (
    <>
      {/* Uncontrolled: the URL is the state, so a new query starts a new form. */}
      <form key={String(params)} className="grid gap-3 rounded-xl border bg-card p-4 sm:grid-cols-2 lg:grid-cols-4" onSubmit={(e) => {
        e.preventDefault();
        const typed = [...new FormData(e.currentTarget)].map(([k, v]) => [k, String(v).trim()]).filter(([, v]) => v);
        router.push(href({ type, ...Object.fromEntries(typed) }), { scroll: false });
      }}>
        <Field label="Từ ngày"><Input type="date" name="from" required defaultValue={query.from ?? summary.from} /></Field>
        <Field label="Đến ngày"><Input type="date" name="to" required defaultValue={query.to ?? summary.to} /></Field>
        <Field label="Mã" optional>
          <Input name="q" maxLength={64} placeholder={type === "PAYOUT" ? "Mã giao dịch chi" : "Hóa đơn, giao dịch, kế hoạch"} autoComplete="off" defaultValue={query.q} />
        </Field>
        <Field label="Trạng thái" optional>
          <NativeSelect name="status" defaultValue={query.status ?? ""}>
            <option value="">Tất cả</option>
            {Object.entries(STATUS[type]).map(([k, [label]]) => <option key={k} value={k}>{label}</option>)}
          </NativeSelect>
        </Field>
        {type !== "PAYOUT" && (
          <Field label="Học viên" optional><Input name="learner" maxLength={36} autoComplete="off" placeholder="Mã hoặc các ký tự cuối" defaultValue={query.learner} /></Field>
        )}
        <Field label="Gia sư" optional><Input name="tutor" maxLength={36} autoComplete="off" placeholder="Mã hoặc các ký tự cuối" defaultValue={query.tutor} /></Field>
        {type !== "PAYOUT" && (
          <Field label="Kênh" optional>
            <NativeSelect name="provider" defaultValue={query.provider ?? ""}>
              <option value="">Tất cả</option>
              {Object.entries(PROVIDER_LABEL).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
            </NativeSelect>
          </Field>
        )}
        <Button type="submit" className="self-end">Lọc</Button>
      </form>
      <ErrorBox error={error} onRetry={reload} />
      {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-40 rounded-xl" /></>}
      {data && !error && (
        <div className={cn("grid gap-3 [&>*]:min-w-0", loading && "opacity-60")}>
          <p role="status" className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
            <span><b>{data.count}</b> giao dịch · tổng <b>{fmtMoney(data.amount)}</b></span>
            {applied.map((k) => <span key={k} className="rounded-md bg-accent px-2 py-0.5 text-xs break-all">{FILTERS[k]}: {shown(k)}</span>)}
            {applied.length > 0 && <Link href={href({ ...keep(query, RANGE), type })} scroll={false} className="text-primary underline">Xóa bộ lọc</Link>}
            {/* A plain link: the browser saves the file itself. shortcut: an error (over 50.000 rows) downloads as JSON, show it inline if admins hit it. */}
            {data.count > 0 && (
              <a href={`/bff/v1/payments/admin/transactions/export?${new URLSearchParams(filter)}`} download
                 className={cn(buttonVariants({ variant: "outline", size: "sm" }), "ms-auto")}>
                <ArrowDownToLine aria-hidden /> Xuất Excel
              </a>
            )}
          </p>
          {data.items.length === 0 ? <Empty>Không có giao dịch nào khớp. Thử nới khoảng ngày hoặc xóa bộ lọc.</Empty> : <Rows type={type} rows={data.items} />}
          {pages > 1 && (
            <nav aria-label="Phân trang" className="flex items-center justify-center gap-3 text-sm">
              <PageLink query={filter} page={data.page - 1} disabled={data.page === 0}>Trang trước</PageLink>
              <span className="tabular-nums">Trang {data.page + 1}/{pages}</span>
              <PageLink query={filter} page={data.page + 1} disabled={data.page + 1 >= pages}>Trang sau</PageLink>
            </nav>
          )}
        </div>
      )}
    </>
  );
}

function PageLink({ query, page, disabled, children }: { query: Query; page: number; disabled: boolean; children: string }) {
  if (disabled) return <Button size="sm" variant="outline" disabled>{children}</Button>;
  return <Link href={href({ ...query, page: String(page) })} scroll={false} className={buttonVariants({ size: "sm", variant: "outline" })}>{children}</Link>;
}

function Rows({ type, rows }: { type: TransactionType; rows: TransactionRow[] }) {
  const payout = type === "PAYOUT";
  return (
    <div className="overflow-x-auto rounded-xl border bg-card px-4 py-2">
      <table className="w-full min-w-[820px] text-sm">
        <thead className="text-left text-muted-foreground">
          <tr>
            <th className="py-1.5 font-medium">Thời gian</th><th className="py-1.5 font-medium">{payout ? "Đợt chi" : "Hóa đơn"}</th>
            <th className="py-1.5 font-medium">{type === "REFUND" ? "Giao dịch gốc" : "Mã giao dịch"}</th><th className="py-1.5 pr-4 text-right font-medium">Số tiền</th>
            {!payout && <><th className="py-1.5 font-medium">Kênh</th><th className="py-1.5 font-medium">Học viên</th></>}
            <th className="py-1.5 font-medium">Gia sư</th><th className="py-1.5 font-medium">Trạng thái</th>
          </tr>
        </thead>
        <tbody className="tabular-nums">
          {rows.map((r) => (
            <tr key={r.id} className="border-t align-top">
              <td className="py-2 pr-3 whitespace-nowrap">{fmtDate(r.at)}<span className="block text-xs text-muted-foreground">{fmtClock(r.at)}</span></td>
              <td className="py-2 pr-3 font-mono">
                {r.chargeId ? <Link href={`/admin/finance/charges/${r.chargeId}`} className="text-primary underline">{r.code}</Link>
                  : r.batchId ? <Link href={`/admin/payouts?batch=${r.batchId}`} className="text-primary underline">{r.code}</Link> : "—"}
              </td>
              <td className="max-w-48 py-2 pr-3 font-mono break-all">{r.txn ?? "—"}</td>
              <td className="py-2 pr-4 text-right font-semibold">{fmtMoney(r.amount)}</td>
              {!payout && <><td className="py-2 pr-3">{PROVIDER_LABEL[r.provider] ?? r.provider}</td><td className="py-2 pr-3 font-mono">{r.learnerId ? shortId(r.learnerId) : "—"}</td></>}
              <td className="py-2 pr-3 font-mono">{r.tutorId ? shortId(r.tutorId) : "—"}</td>
              <td className="py-2">
                <StatusBadge value={STATUS[type][r.status]} />
                {type === "REFUND" && <span className="block max-w-56 text-xs text-muted-foreground">{REFUND_REASON[r.reason as RefundReason]}</span>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
