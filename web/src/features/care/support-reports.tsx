"use client";
import { useState } from "react";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, PageTitle } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { appShiftMs } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import type { ChatbotStats, StaffStats } from "@/types/api";

/** "" for a day left out: the service then takes the last 30 days. */
export type Days = { from: string; to: string };
export const ANY_DAYS: Days = { from: "", to: "" };
export const daysQuery = (days: Days) => new URLSearchParams(Object.entries(days).filter(([, v]) => v)).toString();

const oneDigit = (n: number) => n.toLocaleString("vi-VN", { maximumFractionDigits: 1 });
export const hours = (n: number | null) => (n === null ? "—" : `${oneDigit(n)} giờ`);
export const percent = (n: number | null) => (n === null ? "—" : `${Math.round(n * 100)}%`);
export const stars = (n: number | null, count: number) => (n === null ? "—" : `${oneDigit(n)}/5 (${count} lượt)`);

export function DayRange({ days, onDays }: { days: Days; onDays: (days: Days) => void }) {
  return (
    <>
      <Field label="Từ ngày" optional><Input type="date" className="w-44" value={days.from} onChange={(e) => onDays({ ...days, from: e.target.value })} /></Field>
      <Field label="Đến ngày" optional><Input type="date" className="w-44" value={days.to} onChange={(e) => onDays({ ...days, to: e.target.value })} /></Field>
    </>
  );
}

/** busy: figures of other days are on their way. */
export function Figures({ items, busy }: { items: [string, React.ReactNode][]; busy?: boolean }) {
  return (
    <dl aria-busy={busy} className={cn("grid gap-3 sm:grid-cols-2 lg:grid-cols-4", busy && "opacity-60")}>
      {items.map(([label, value]) => <div key={label} className="rounded-xl border bg-white p-3"><dt className="text-sm text-muted-foreground">{label}</dt><dd className="text-xl font-bold text-heading tabular-nums">{value}</dd></div>)}
    </dl>
  );
}

/** /support/reports: only the figures of whoever is signed in; care-service gives no others. */
export function StaffReport() {
  const [days, setDays] = useState(ANY_DAYS);
  const { data, error, loading, reload } = useLoad<StaffStats[]>(`/v1/care/support/stats/staff?${daysQuery(days)}`);
  const me = data?.[0];
  return (
    <>
      <PageTitle title="Báo cáo" description="Số liệu của riêng bạn, tính theo ngày tạo yêu cầu. Không chọn ngày thì lấy 30 ngày gần nhất." />
      <div className="grid gap-4">
        <div className="flex flex-wrap items-end gap-3"><DayRange days={days} onDays={setDays} /></div>
        <ErrorBox error={error} onRetry={() => void reload()} />
        {data && !error && <Figures busy={loading} items={[["Đã giải quyết", me?.resolved ?? 0], ["Phản hồi đầu (giờ hỗ trợ)", hours(me?.avgFirstResponseHours ?? null)], ["Điểm hài lòng", stars(me?.avgStars ?? null, me?.ratings ?? 0)]]} />}
      </div>
    </>
  );
}

/** For the admin: everybody who has worked on requests. */
export function StaffTable({ days }: { days: Days }) {
  const { data, error, loading, reload } = useLoad<StaffStats[]>(`/v1/care/support/stats/staff?${daysQuery(days)}`);
  return (
    <section aria-labelledby="by-staff" className="grid gap-2">
      <h2 id="by-staff" className="font-semibold text-heading">Theo nhân viên</h2>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data && !error && (
        <div aria-busy={loading} className={cn("overflow-x-auto rounded-xl border bg-white", loading && "opacity-60")}>
          <table className="w-full text-left text-sm">
            <thead className="text-xs text-muted-foreground"><tr>{["Nhân viên", "Đã giải quyết", "Phản hồi đầu", "Điểm hài lòng"].map((h) => <th key={h} scope="col" className="px-3 py-2 font-medium">{h}</th>)}</tr></thead>
            <tbody>{data.map((s) => (
              <tr key={s.accountId} className="border-t">
                <th scope="row" className="px-3 py-2 font-normal wrap-anywhere">{s.name}</th>
                <td className="px-3 py-2 tabular-nums">{s.resolved}</td><td className="px-3 py-2 tabular-nums">{hours(s.avgFirstResponseHours)}</td><td className="px-3 py-2 tabular-nums">{stars(s.avgStars, s.ratings)}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      <p className="text-xs text-muted-foreground">Phản hồi đầu tính cho người trả lời đầu tiên. Số đã giải quyết và điểm tính cho người kết thúc yêu cầu lần cuối.</p>
    </section>
  );
}

/** From ai-service, so it loads and fails on its own. */
export function Chatbot({ days }: { days: Days }) {
  const { data: s, error, loading, reload } = useLoad<ChatbotStats>(`/v1/ai/admin/stats?${daysQuery(days)}`);
  const share = (n: number | null) => percent(n === null ? null : n / 100);
  return (
    <section aria-labelledby="chatbot" className="grid gap-2">
      <h2 id="chatbot" className="font-semibold text-heading">Trợ lý AI</h2>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {s && !error && <Figures busy={loading} items={[["Lượt hỏi", s.turns], ["Tự giải quyết (ước lượng)", share(s.selfResolvedPercent)], ["Chuyển nhân viên", share(s.escalatedPercent)], ["Chưa có dữ liệu", s.noData]]} />}
      <p className="text-xs text-muted-foreground">Tỷ lệ tính trên các câu về nền tảng. Tự giải quyết là câu có trả lời, không bị báo chưa hữu ích và không gửi cho nhân viên; người dùng bỏ đi mà không nói gì cũng được tính.{appShiftMs() > 0 && " Lượt hỏi được ghi theo giờ thật, không theo giờ demo."}</p>
    </section>
  );
}
