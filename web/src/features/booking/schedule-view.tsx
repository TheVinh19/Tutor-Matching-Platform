"use client";
import { useState } from "react";
import { Card, CardContent } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, Skeleton } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { addDays, isoToday } from "@/components/time-grid";
import { NextSessionCard, PendingActions } from "@/features/booking/plan/plan-overview";
import { todoOf, type Role } from "@/features/booking/plan/session-state";
import { WeeklySessions, type Focus } from "@/features/booking/plan/weekly-sessions";
import { useCatalog } from "@/features/tutors/catalog";
import type { Plan, Session, SessionMove, SlotChange } from "@/types/api";

/** Sessions of every period: the next one, what waits, the coming 60 days by week, and a folded history that loads when opened. */
export function ScheduleView({ role }: { role: Role }) {
  const { data, error, reload } = useLoad<Session[]>(`/v1/bookings/sessions/me?from=${addDays(isoToday(), -90)}`);
  const { data: plans } = useLoad<Plan[]>("/v1/bookings/plans/me");
  const { subject, level } = useCatalog();
  const [historyOpen, setHistoryOpen] = useState(false);
  const history = useLoad<Session[]>(historyOpen ? "/v1/bookings/sessions/me?from=2000-01-01" : null);
  // One request each for all sessions on the page: where they were before, and the changes still asked for.
  const moves = useLoad<SessionMove[]>("/v1/bookings/sessions/me/moves");
  const changes = useLoad<SlotChange[]>("/v1/bookings/slot-changes/me");
  const moved = { moves: moves.data ?? [], changes: changes.data ?? [] };
  const failed = error ?? history.error ?? moves.error ?? changes.error;
  const [focus, setFocus] = useState<Focus | null>(null);
  const now = useNow();
  const names = new Map(plans?.map((p) => [p.id, `${subject(p.subjectCode)} ${level(p.levelCode)}`]));
  const nameOf = (s: Session) => names.get(s.planId) ?? "";
  // Something still to be settled stays on top, also when its time has passed.
  const current = data?.filter((s) => new Date(s.endAt).getTime() >= now || todoOf(s, role, now)) ?? [];
  const past = history.data?.filter((s) => new Date(s.endAt).getTime() < now && !current.some((c) => c.id === s.id)) ?? [];
  const reloadAll = () => { void reload(); void history.reload(); void moves.reload(); void changes.reload(); };

  return (
    <>
      <PageTitle title={role === "TUTOR" ? "Lịch dạy" : "Lịch học"} description="Giờ Việt Nam. Mỗi ca 120 phút." />
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        {failed && <ErrorBox error={failed} onRetry={reloadAll} />}
        {!data && !error && <div role="status" className="grid gap-6"><span className="sr-only">Đang tải lịch…</span><Skeleton className="h-40" /><Skeleton className="h-64" /></div>}
        {data && (
          <>
            <div className="grid grid-cols-[minmax(0,1fr)] items-start gap-6 lg:grid-cols-[repeat(auto-fit,minmax(320px,1fr))]">
              <NextSessionCard {...moved} sessions={data} role={role} now={now} nameOf={nameOf} onChange={reloadAll} />
              <PendingActions sessions={current} role={role} now={now} nameOf={nameOf} onShow={(id) => setFocus({ id, at: Date.now() })} onChange={reloadAll} />
            </div>
            <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
              <h2 className="text-lg font-semibold text-heading">Theo tuần</h2>
              {current.length ? <WeeklySessions {...moved} plain sessions={current} role={role} now={now} nameOf={nameOf} focus={focus} onChange={reloadAll} />
                : <Empty>Không có buổi nào sắp tới.</Empty>}
            </section>
          </>
        )}
        <Card>
          <CardContent>
            <details onToggle={(e) => setHistoryOpen(e.currentTarget.open)}>
              <summary className="cursor-pointer font-medium">Lịch sử</summary>
              <div className="mt-4">
                {past.length ? <WeeklySessions {...moved} plain latest closed sessions={past} role={role} now={now} nameOf={nameOf} onChange={reloadAll} />
                  : <Empty>{history.loading ? "Đang tải…" : "Chưa có buổi nào."}</Empty>}
              </div>
            </details>
          </CardContent>
        </Card>
      </div>
    </>
  );
}
