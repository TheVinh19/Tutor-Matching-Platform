"use client";
import { Fragment, useState } from "react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { Ban, BarChart3, CheckCircle2, ChevronDown, FileX2, XCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, NativeSelect, PageTitle, Skeleton } from "@/components/common";
import { AI_FEATURE, AI_PROVIDER, AI_STATUS } from "@/config/labels";
import { AiWatch } from "@/features/ai/ai-watch";
import { callCost, totalCost } from "@/features/ai/cost";
import { useLoad } from "@/hooks/use-load";
import { cn } from "@/lib/utils";
import type { AiCallStatus, AiFeature, AiLog, AiLogPage, AiProvider, AiUsage, AiUsageSummary } from "@/types/api";

const PAGE_SIZE = 20;
const FEATURES = Object.keys(AI_FEATURE) as AiFeature[];
const STATUSES = Object.keys(AI_STATUS) as AiCallStatus[];
const PROVIDERS = Object.keys(AI_PROVIDER) as AiProvider[];
/** Status colours always come with an icon or a word. */
const STATUS_META = {
  OK: { bar: "bg-success", text: "text-success", icon: CheckCircle2, count: (u: AiUsage) => u.ok },
  ERROR: { bar: "bg-destructive", text: "text-destructive", icon: XCircle, count: (u: AiUsage) => u.error },
  INVALID: { text: "text-destructive", icon: FileX2 },
  BLOCKED: { bar: "bg-warning", text: "text-warning", icon: Ban, count: (u: AiUsage) => u.blocked },
} as const;
/** The usage figures count INVALID as an error. */
const COUNTED = ["OK", "ERROR", "BLOCKED"] as const;
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const dateTime = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short", timeStyle: "medium" });
const fmtDay = (date: string) => { const [, m, d] = date.split("-"); return `${d}/${m}`; };
const num = (n: number) => n.toLocaleString("vi-VN");
const search = (entries: Record<string, string | undefined>) =>
  new URLSearchParams(Object.entries(entries).filter((e): e is [string, string] => !!e[1])).toString();

/** /admin/ai-logs: every AI call, blocked ones included, and the usage per day (P17). Filters live in the URL. */
export function AiLogsPage() {
  const params = useSearchParams();
  const router = useRouter();
  const pathname = usePathname();
  const valid = (key: string, ok: (v: string) => boolean) => { const v = params.get(key) ?? ""; return ok(v) ? v : undefined; };
  const feature = valid("feature", (v) => FEATURES.includes(v as AiFeature));
  const status = valid("status", (v) => STATUSES.includes(v as AiCallStatus));
  const provider = valid("provider", (v) => PROVIDERS.includes(v as AiProvider));
  const userId = valid("userId", (v) => UUID.test(v));
  const from = valid("from", (v) => DATE.test(v));
  const to = valid("to", (v) => DATE.test(v));
  const page = Math.max(1, Math.trunc(Number(params.get("page"))) || 1);
  const [userInput, setUserInput] = useState(userId ?? "");
  const [openId, setOpenId] = useState<number | null>(null);
  const userInvalid = userInput.trim() !== "" && !UUID.test(userInput.trim());

  function go(next: Record<string, string | undefined>) {
    const query = search({ feature, status, provider, userId, from, to, ...next });
    setOpenId(null);
    router.replace(query ? `${pathname}?${query}` : pathname, { scroll: false });
  }

  const range = `?${search({ from, to })}`;
  const summary = useLoad<AiUsageSummary>(`/v1/ai/admin/usage/summary${range}`);
  const list = useLoad<AiLogPage>(`/v1/ai/admin/logs?${search({ feature, status, provider, userId, from, to, page: String(page - 1), size: String(PAGE_SIZE) })}`);
  const lastPage = Math.max(1, Math.ceil((list.data?.total ?? 0) / PAGE_SIZE));
  const toggle = (id: number) => setOpenId((open) => (open === id ? null : id));

  return (
    <>
      <PageTitle title="Nhật ký AI" description="Mọi lần gọi AI, kể cả bị chặn. Prompt và phản hồi đã che email, số điện thoại, CCCD trước khi lưu." />

      <div className="mb-4 flex flex-wrap items-center gap-2 text-sm" role="search" aria-label="Lọc nhật ký">
        <NativeSelect aria-label="Lọc theo tính năng" className="w-44" value={feature ?? ""} onChange={(e) => go({ feature: e.target.value })}>
          <option value="">Mọi tính năng</option>
          {FEATURES.map((f) => <option key={f} value={f}>{AI_FEATURE[f]}</option>)}
        </NativeSelect>
        <NativeSelect aria-label="Lọc theo trạng thái" className="w-40" value={status ?? ""} onChange={(e) => go({ status: e.target.value })}>
          <option value="">Mọi trạng thái</option>
          {STATUSES.map((s) => <option key={s} value={s}>{AI_STATUS[s]}</option>)}
        </NativeSelect>
        <NativeSelect aria-label="Lọc theo provider" className="w-44" value={provider ?? ""} onChange={(e) => go({ provider: e.target.value })}>
          <option value="">Mọi provider</option>
          {PROVIDERS.map((p) => <option key={p} value={p}>{AI_PROVIDER[p]}</option>)}
        </NativeSelect>
        <label className="flex items-center gap-1.5">Từ<Input type="date" className="w-40" max={to} value={from ?? ""} onChange={(e) => go({ from: e.target.value })} /></label>
        <label className="flex items-center gap-1.5">Đến<Input type="date" className="w-40" min={from} value={to ?? ""} onChange={(e) => go({ to: e.target.value })} /></label>
        <form className="w-80 max-w-full" onSubmit={(e) => { e.preventDefault(); if (!userInvalid) go({ userId: userInput.trim() }); }}>
          <Input aria-label="Mã tài khoản" placeholder="Mã tài khoản (UUID), Enter để lọc" value={userInput} aria-invalid={userInvalid} onChange={(e) => setUserInput(e.target.value)} />
        </form>
        {(feature || status || provider || userId || from || to) && (
          <Button variant="link" onClick={() => { setUserInput(""); go({ feature: "", status: "", provider: "", userId: "", from: "", to: "" }); }}>Xóa bộ lọc</Button>
        )}
        {userInvalid && <p className="w-full text-destructive">Mã tài khoản phải là UUID.</p>}
      </div>

      <Card className="mb-4">
        <CardHeader className="border-b">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <CardTitle className="flex items-center gap-2"><BarChart3 className="size-4 text-primary" aria-hidden />Lượt dùng theo ngày</CardTitle>
            {summary.data && <span className="text-xs text-muted-foreground">{fmtDay(summary.data.from)} – {fmtDay(summary.data.to)}{!from && !to && " (14 ngày gần nhất)"}</span>}
          </div>
        </CardHeader>
        <CardContent>
          <ErrorBox error={summary.error} />
          {!summary.data && !summary.error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-56 w-full" /></div>}
          {summary.data && !summary.error && <UsageOverview data={summary.data} />}
        </CardContent>
      </Card>

      <AiWatch range={range} />

      <ErrorBox error={list.error} onRetry={() => void list.reload()} />
      {!list.data && !list.error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-40 w-full" /></div>}
      {list.data?.items.length === 0 && !list.error && <Empty>Không có lần gọi nào khớp bộ lọc.</Empty>}
      {!!list.data?.items.length && !list.error && (
        <div className="relative overflow-x-auto rounded-xl border bg-card" aria-busy={list.loading}>
          <table className="w-full min-w-[900px] text-left text-sm">
            <caption className="sr-only">Nhật ký gọi AI, bấm một dòng để xem prompt và phản hồi</caption>
            <thead className="bg-muted text-xs text-muted-foreground">
              <tr>{["Thời gian", "Tính năng", "Tài khoản", "Provider / model", "Token vào / ra", "Chi phí", "Thời gian xử lý", "Trạng thái"].map((h) => <th key={h} scope="col" className="px-3 py-2.5 font-semibold whitespace-nowrap">{h}</th>)}
                <th scope="col"><span className="sr-only">Chi tiết</span></th></tr>
            </thead>
            <tbody>
              {list.data.items.map((l) => (
                <Fragment key={l.id}>
                  <tr className="cursor-pointer border-t hover:bg-muted/60" onClick={() => toggle(l.id)}>
                    <td className="px-3 py-2.5 whitespace-nowrap">{dateTime.format(new Date(l.createdAt))}</td>
                    <td className="px-3 py-2.5 whitespace-nowrap">{AI_FEATURE[l.feature]}</td>
                    <td className="px-3 py-2.5"><button type="button" title="Lọc theo tài khoản này" className="rounded bg-muted px-1.5 py-0.5 font-mono text-xs hover:underline"
                      onClick={(e) => { e.stopPropagation(); setUserInput(l.userId); go({ userId: l.userId }); }}>…{l.userId.slice(-8)}</button></td>
                    <td className="px-3 py-2.5"><span className="text-muted-foreground">{l.provider}</span> {l.model}</td>
                    <td className="px-3 py-2.5 whitespace-nowrap tabular-nums">{l.tokensIn ?? "–"} / {l.tokensOut ?? "–"}</td>
                    <td className="px-3 py-2.5 whitespace-nowrap tabular-nums">{callCost(l)}</td>
                    <td className="px-3 py-2.5 whitespace-nowrap tabular-nums">{l.latencyMs == null ? "–" : `${num(l.latencyMs)} ms`}</td>
                    <td className="px-3 py-2.5"><Status status={l.status} /></td>
                    <td className="px-3 py-2.5"><Button size="sm" variant="outline" aria-expanded={openId === l.id} aria-label="Xem prompt và phản hồi"
                      onClick={(e) => { e.stopPropagation(); toggle(l.id); }}><ChevronDown aria-hidden className={cn(openId === l.id && "rotate-180")} /></Button></td>
                  </tr>
                  {openId === l.id && <tr className="bg-accent/40"><td colSpan={9} className="px-3 pb-3"><LogDetail log={l} /></td></tr>}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {list.data && !list.error && (
        <nav className="mt-3 flex flex-wrap items-center justify-between gap-2 text-sm" aria-label="Phân trang">
          <span className="text-muted-foreground">{num(list.data.total)} lần gọi · Trang {page} / {lastPage}</span>
          {(lastPage > 1 || page > 1) && (
            <div className="flex gap-2">
              <Button size="sm" variant="outline" disabled={list.loading || page <= 1} onClick={() => go({ page: String(Math.min(page - 1, lastPage)) })}>Trước</Button>
              <Button size="sm" variant="outline" disabled={list.loading || page >= lastPage} onClick={() => go({ page: String(page + 1) })}>Sau</Button>
            </div>
          )}
        </nav>
      )}
    </>
  );
}

function Status({ status }: { status: AiCallStatus }) {
  const { icon: Icon, text } = STATUS_META[status];
  return <span className="inline-flex items-center gap-1.5 font-medium whitespace-nowrap text-heading"><Icon className={cn("size-4", text)} aria-hidden />{AI_STATUS[status]}</span>;
}

function LogDetail({ log }: { log: AiLog }) {
  const rows: [string, string][] = [["Prompt (đã che dữ liệu cá nhân)", log.promptMasked || "Không lưu, hoặc đã xóa sau 90 ngày"], ["Phản hồi", log.response ?? "Không có phản hồi"]];
  if (log.errorMessage) rows.push(["Lý do", log.errorMessage]);
  rows.push(["Mã tài khoản", log.userId]);
  if (log.operationId) rows.push(["Mã thao tác (các lần gọi của cùng một thao tác dùng chung mã)", log.operationId]);
  if (log.promptVersion != null) rows.push(["Phiên bản hướng dẫn cho AI", String(log.promptVersion)]);
  if (log.tokensThinking != null) rows.push(["Token suy nghĩ (đã nằm trong token ra)", num(log.tokensThinking)]);
  return (
    <dl className="grid gap-1">
      {rows.map(([term, value]) => (
        <Fragment key={term}>
          <dt className="mt-2 text-xs font-semibold text-muted-foreground">{term}</dt>
          <dd className="rounded-lg bg-muted p-2.5 break-words whitespace-pre-wrap">{value}</dd>
        </Fragment>
      ))}
    </dl>
  );
}

/** Totals, stacked columns per day, and the same figures per feature as a table. */
function UsageOverview({ data }: { data: AiUsageSummary }) {
  const [hover, setHover] = useState<number | null>(null);
  const max = Math.max(1, ...data.byDay.map((d) => d.total));
  const day = hover == null ? undefined : data.byDay[hover];
  // Too many days leave no room for every date.
  const step = Math.ceil(data.byDay.length / 14);
  const t = data.total;
  const tiles: [string, string, string][] = [
    ["Tổng lượt gọi", num(t.total), `${num(t.ok)} thành công`], ["Lỗi", num(t.error), "Gồm cả trả lời sai định dạng"],
    ["Bị chặn", num(t.blocked), "AI tắt, hết lượt, bị khóa hoặc chưa đồng ý"], ["Token vào / ra", num(t.tokensIn + t.tokensOut), `${num(t.tokensIn)} / ${num(t.tokensOut)}`],
    ["Chi phí ước tính", totalCost(t), t.unpriced > 0 ? `Chưa tính ${num(t.unpriced)} lượt chưa có giá` : "Theo bảng giá, bản mô phỏng là 0"],
  ];
  return (
    <div className="grid gap-5">
      <div className="grid grid-cols-[repeat(auto-fit,minmax(9.5rem,1fr))] gap-3">
        {tiles.map(([label, value, sub]) => (
          <div key={label} className="grid gap-0.5 rounded-xl border p-4">
            <span className="text-sm font-medium text-heading">{label}</span>
            <strong className="text-2xl break-words text-heading tabular-nums">{value}</strong>
            <span className="text-xs text-muted-foreground">{sub}</span>
          </div>
        ))}
      </div>

      <div>
        <div className="mb-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted-foreground">
          {COUNTED.map((s) => <span key={s} className="flex items-center gap-1.5"><i className={cn("size-2.5 rounded-sm", STATUS_META[s].bar)} />{AI_STATUS[s]}</span>)}
        </div>
        <div className="grid h-56 grid-cols-[auto_minmax(0,1fr)] gap-2" role="img" onMouseLeave={() => setHover(null)}
          aria-label={`Biểu đồ lượt gọi AI theo ngày, cao nhất ${max} lượt một ngày. Số liệu ở bảng theo tính năng và nhật ký bên dưới.`}>
          <div className="flex flex-col justify-between pb-6 text-right text-xs text-muted-foreground tabular-nums"><span>{max}</span><span>0</span></div>
          <div className="relative flex gap-0.5 border-t">
            {data.byDay.map((d, i) => (
              <div key={d.key} className={cn("flex min-w-0 flex-1 flex-col", hover === i && "bg-muted")} onMouseEnter={() => setHover(i)}>
                <div className="flex min-h-0 flex-1 flex-col justify-end border-b border-input">
                  <div className="mx-auto flex w-[70%] max-w-7 flex-col-reverse gap-0.5 overflow-hidden rounded-t" style={{ height: `${(d.total / max) * 100}%` }}>
                    {COUNTED.map((s) => { const n = STATUS_META[s].count(d); return n > 0 && <span key={s} className={cn("min-h-0.5", STATUS_META[s].bar)} style={{ flexGrow: n }} />; })}
                  </div>
                </div>
                <span className="h-6 pt-1 text-center text-[10px] whitespace-nowrap text-muted-foreground">{i % step === 0 && fmtDay(d.key)}</span>
              </div>
            ))}
            {day && (
              <div className="pointer-events-none absolute top-1 z-10 grid min-w-40 -translate-x-1/2 gap-0.5 rounded-lg border bg-popover p-2 text-xs shadow-lg"
                style={{ left: `clamp(5rem, ${((hover! + 0.5) / data.byDay.length) * 100}%, calc(100% - 5rem))` }}>
                <strong>{fmtDay(day.key)}: {num(day.total)} lượt</strong>
                {COUNTED.map((s) => <span key={s} className="flex items-center gap-1.5"><i className={cn("size-2.5 rounded-sm", STATUS_META[s].bar)} />{AI_STATUS[s]}: {num(STATUS_META[s].count(day))}</span>)}
                <span>Token: {num(day.tokensIn)} / {num(day.tokensOut)}</span>
                <span>Chi phí: {totalCost(day)}</span>
              </div>
            )}
          </div>
        </div>
      </div>

      {data.byFeature.length > 0 && (
        <div className="relative overflow-x-auto rounded-xl border">
          <table className="w-full min-w-[640px] text-left text-sm">
            <caption className="sr-only">Lượt dùng theo tính năng</caption>
            <thead className="bg-muted text-xs text-muted-foreground">
              <tr>{["Tính năng", "Tổng lượt", "Thành công", "Lỗi", "Bị chặn", "Token vào", "Token ra", "Chi phí"].map((h) => <th key={h} scope="col" className="px-3 py-2 font-semibold">{h}</th>)}</tr>
            </thead>
            <tbody>
              {data.byFeature.map((f) => (
                <tr key={f.key} className="border-t tabular-nums">
                  <td className="px-3 py-2">{AI_FEATURE[f.key as AiFeature]}</td>
                  {[f.total, f.ok, f.error, f.blocked, f.tokensIn, f.tokensOut].map((n, i) => <td key={i} className="px-3 py-2">{num(n)}</td>)}
                  <td className="px-3 py-2 whitespace-nowrap">{totalCost(f)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
