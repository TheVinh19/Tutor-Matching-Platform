"use client";
import { useState } from "react";
import { Card, CardContent } from "@/components/ui/card";
import { Empty, ErrorBox, Skeleton } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { addDays, isoToday } from "@/components/time-grid";
import { NextSessionCard, PendingActions } from "@/features/booking/plan/plan-overview";
import { todoOf, type Role } from "@/features/booking/plan/session-state";
import { WeeklySessions, type Focus } from "@/features/booking/plan/weekly-sessions";
import type { Session, SessionMove, SlotChange } from "@/types/api";

/** Sessions of every period: the next one, what waits, the coming 60 days by week, and a folded history that loads when opened.
 * fits: which sessions to list. What waits and the next one are shown whatever the filter. */
export function SessionList({ role, fits, nameOf }: { role: Role; fits: (s: Session) => boolean; nameOf: (s: Session) => string }) {
  const { data, error, reload } = useLoad<Session[]>(`/v1/bookings/sessions/me?from=${addDays(isoToday(), -90)}&includeHeld=true`);
  const [historyOpen, setHistoryOpen] = useState(false);
  const history = useLoad<Session[]>(historyOpen ? "/v1/bookings/sessions/me?from=2000-01-01" : null);
  // One request each for all sessions on the page: where they were before, and the changes still asked for.
  const moves = useLoad<SessionMove[]>("/v1/bookings/sessions/me/moves");
  const changes = useLoad<SlotChange[]>("/v1/bookings/slot-changes/me");
  const moved = { moves: moves.data ?? [], changes: changes.data ?? [] };
  const failed = error ?? history.error ?? moves.error ?? changes.error;
  const [focus, setFocus] = useState<Focus | null>(null);
  const now = useNow();
  // Something still to be settled stays on top, also when its time has passed.
  const current = data?.filter((s) => new Date(s.endAt).getTime() >= now || todoOf(s, role, now)) ?? [];
  const old = history.data?.filter((s) => new Date(s.endAt).getTime() < now && !current.some((c) => c.id === s.id) && fits(s)) ?? [];
  const listed = current.filter(fits);
  const reloadAll = () => { void reload(); void history.reload(); void moves.reload(); void changes.reload(); };
  useOnReturn(reloadAll);

  return (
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
              {listed.length ? <WeeklySessions {...moved} plain sessions={listed} role={role} now={now} nameOf={nameOf} focus={focus} onChange={reloadAll} />
                : <Empty>{current.length ? "Không có buổi nào khớp bộ lọc." : "Không có buổi nào sắp tới."}</Empty>}
            </section>
          </>
        )}
        <Card>
          <CardContent>
            <details onToggle={(e) => setHistoryOpen(e.currentTarget.open)}>
              <summary className="max-md:tap cursor-pointer font-medium">Lịch sử</summary>
              <div className="mt-4">
                {old.length ? <WeeklySessions {...moved} plain latest closed sessions={old} role={role} now={now} nameOf={nameOf} onChange={reloadAll} />
                  : <Empty>{history.loading ? "Đang tải…" : "Chưa có buổi nào."}</Empty>}
              </div>
            </details>
          </CardContent>
        </Card>
      </div>
  );
}
