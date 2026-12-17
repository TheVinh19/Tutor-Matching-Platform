"use client";
import { useState } from "react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { SessionCard } from "@/features/booking/session-card";
import type { Session } from "@/types/api";
import { appNow } from "@/lib/app-time";
import { addDays, isoToday } from "@/components/time-grid";

/** Waiting for someone to pick a time, pay or answer: shown first, also when the old time has passed. */
export const WAITING: Session["status"][] = ["MAKEUP_PENDING", "LOCKED", "CANCEL_REPORTED", "LEARNER_ABSENT_PENDING"];

/** Upcoming sessions (next 60 days), plus a collapsed history of every past session that loads when opened. */
export function ScheduleView({ role }: { role: "LEARNER" | "TUTOR" }) {
  const { data, error, reload } = useLoad<Session[]>(`/v1/bookings/sessions/me?from=${addDays(isoToday(), -90)}`);
  const [historyOpen, setHistoryOpen] = useState(false);
  const history = useLoad<Session[]>(historyOpen ? "/v1/bookings/sessions/me?from=2000-01-01" : null);
  const now = appNow();
  const waiting = data?.filter((s) => WAITING.includes(s.status)) ?? [];
  const upcoming = data?.filter((s) => !WAITING.includes(s.status) && new Date(s.endAt).getTime() >= now) ?? [];
  const past = history.data?.filter((s) => !WAITING.includes(s.status) && new Date(s.endAt).getTime() < now).reverse() ?? [];
  const reloadAll = () => { void reload(); void history.reload(); };
  return (
    <>
      <PageTitle title={role === "TUTOR" ? "Lịch dạy" : "Lịch học"} description="Giờ Việt Nam. Mỗi ca 120 phút." />
      <ErrorBox error={error ?? history.error} />
      <div className="grid gap-6">
        {waiting.length > 0 && (
          <Card className="border-warning/50">
            <CardHeader><CardTitle>Cần xử lý ({waiting.length})</CardTitle></CardHeader>
            <CardContent>
              <ul className="grid grid-cols-[minmax(0,1fr)] gap-2">{waiting.map((s) => <SessionCard key={s.id} session={s} role={role} onChange={reloadAll} />)}</ul>
            </CardContent>
          </Card>
        )}
        <Card>
          <CardHeader><CardTitle>Sắp tới</CardTitle></CardHeader>
          <CardContent>
            {upcoming.length ? <ul className="grid gap-2">{upcoming.map((s) => <SessionCard key={s.id} session={s} role={role} onChange={reloadAll} />)}</ul>
              : <Empty>Không có buổi nào sắp tới.</Empty>}
          </CardContent>
        </Card>
        <Card>
          <CardContent>
            <details onToggle={(e) => setHistoryOpen(e.currentTarget.open)}>
              <summary className="cursor-pointer font-medium">Lịch sử</summary>
              <div className="mt-4">
                {history.loading ? <Empty>Đang tải…</Empty>
                  : past.length ? <ul className="grid gap-2">{past.map((s) => <SessionCard key={s.id} session={s} role={role} onChange={reloadAll} />)}</ul>
                    : <Empty>Chưa có buổi nào.</Empty>}
              </div>
            </details>
          </CardContent>
        </Card>
      </div>
    </>
  );
}
