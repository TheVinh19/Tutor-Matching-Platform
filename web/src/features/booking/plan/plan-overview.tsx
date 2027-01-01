"use client";
import Link from "next/link";
import { useState } from "react";
import { CalendarCheck, TriangleAlert } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { MODE_LABEL } from "@/config/labels";
import { useCountdown } from "@/hooks/use-countdown";
import { useLoad } from "@/hooks/use-load";
import { fmtClock, fmtDateTime } from "@/lib/api";
import { fmtShift } from "@/lib/demo-time";
import { cn } from "@/lib/utils";
import { dayOf, longDayText } from "@/lib/week";
import type { Obligation, PlanDetail, Session, SessionMove, SlotChange } from "@/types/api";
import { OpenPlaceChange } from "./place-change";
import { movedFrom } from "./schedule";
import { SessionActions, sessionPath } from "./session-actions";
import { PlaceIcon, SessionPlace } from "./session-place";
import { nextSession, opensText, progressOf, todoOf, whenText, type Progress, type Role, type Todo } from "./session-state";
import { askedByMe, OpenSlotChange } from "./slot-change";

/** Learned sessions against all of them. Bar and legend say the same, so the colours are not needed to read it. */
export function PlanProgress({ progress: p }: { progress: Progress }) {
  if (!p.total) return null;
  const parts = [
    { count: p.taught, label: "đã học", color: "bg-success" }, { count: p.waiting, label: "chờ xác nhận", color: "bg-warning" },
    { count: p.open, label: "đang chờ xử lý", color: "bg-destructive" }, { count: p.missed, label: "vắng hoặc mất buổi", color: "bg-muted-foreground" },
    { count: p.calledOff, label: "đã hủy", color: "bg-input" }, { count: p.left, label: "chưa học", color: "bg-border" },
  ].filter((x) => x.count > 0);
  return (
    <div className="grid gap-2">
      <p className="text-sm"><span className="text-xl font-bold text-heading tabular-nums">{p.taught}/{p.total}</span> buổi đã học <span className="text-muted-foreground">({p.percent}%)</span></p>
      <div className="flex h-2 gap-0.5 overflow-hidden rounded-full" aria-hidden>
        {parts.map((x) => <span key={x.label} className={x.color} style={{ flexGrow: x.count }} />)}
      </div>
      <ul className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted-foreground">
        {parts.map((x) => <li key={x.label} className="flex items-center gap-1.5"><span aria-hidden className={`size-2 rounded-full ${x.color}`} />{x.count} {x.label}</li>)}
      </ul>
    </div>
  );
}

export function NextSessionCard({ sessions, role, now, moves = [], changes, nameOf, onChange }: {
  sessions: Session[]; role: Role; now: number; moves?: SessionMove[]; changes?: SlotChange[]; nameOf?: (s: Session) => string; onChange: () => void;
}) {
  const s = nextSession(sessions, now);
  const left = useCountdown(s?.startAt);
  const waiting = progressOf(sessions).open;
  const opens = s && opensText(s, role, now);
  return (
    <Card>
      <CardHeader><CardTitle><h2>{s?.status === "IN_PROGRESS" ? "Buổi đang diễn ra" : "Buổi tiếp theo"}</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        {!s ? (
          <p className="flex items-start gap-2 text-sm text-muted-foreground"><CalendarCheck className="mt-0.5 size-4 shrink-0" aria-hidden />
            {waiting ? `Không có buổi nào sắp tới. Còn ${waiting} buổi đang chờ xử lý.` : "Không có buổi nào sắp tới."}</p>
        ) : (
          <>
            <div className="grid gap-1">
              {nameOf && <p className="text-sm font-medium">{nameOf(s)}</p>}
              <p className="text-lg font-semibold text-heading">{longDayText(s.startAt)}</p>
              <p className="flex flex-wrap items-center gap-x-3 gap-y-1.5 text-sm">
                <span className="text-base font-medium tabular-nums">{fmtClock(s.startAt)} – {fmtClock(s.endAt)}</span>
                <span className="text-muted-foreground">{MODE_LABEL[s.mode]}</span>
                <Badge variant="info">{whenText(s.startAt, now)}</Badge>
                {movedFrom([s], moves).size > 0 && <Badge variant="outline">Đã đổi lịch</Badge>}
              </p>
              {left > 0 && dayOf(s.startAt) === dayOf(new Date(now).toISOString()) && <p className="text-sm text-muted-foreground">Bắt đầu sau {fmtShift(left)}</p>}
              {s.mode === "ONLINE" && !s.meetLink && <p className="text-sm text-warning">{role === "TUTOR" ? "Chưa có link học. Mở buổi học để thêm link." : "Gia sư chưa thêm link học."}</p>}
              {s.mode === "OFFLINE" && <div className="flex gap-2 text-sm"><PlaceIcon /><SessionPlace session={s} /></div>}
              {opens && <p className="text-sm text-muted-foreground">{opens}</p>}
            </div>
            <SessionActions session={s} role={role} now={now} moves={moves} changes={changes} onChange={onChange} />
            <Link href={sessionPath(s.id, role)} className="max-md:tap w-fit text-sm font-medium text-primary hover:underline">Mở buổi học</Link>
          </>
        )}
      </CardContent>
    </Card>
  );
}

const SHOWN = 3;
/** The first few rows; the rest behind a button that says how many. */
function Rows({ first, rows }: { first: React.ReactNode; rows: React.ReactNode[] }) {
  const [all, setAll] = useState(false);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2">
      <ul className="divide-y">{first}{all ? rows : rows.slice(0, SHOWN)}</ul>
      {rows.length > SHOWN && <button type="button" aria-expanded={all} className="max-md:tap w-fit text-sm text-primary hover:underline" onClick={() => setAll(!all)}>{all ? "Thu gọn" : `Xem thêm ${rows.length - SHOWN} việc`}</button>}
    </div>
  );
}

type Item = { session: Session; todo: Todo };

/** What waits for this person, then what waits for others. detail: also the open change of the weekly time or the place of that plan. */
export function PendingActions({ sessions, role, now, detail, nameOf, onShow, onChange }: {
  sessions: Session[]; role: Role; now: number; detail?: PlanDetail; nameOf?: (s: Session) => string; onShow: (id: string) => void; onChange: () => void;
}) {
  const items: Item[] = sessions.flatMap((session) => { const todo = todoOf(session, role, now); return todo ? [{ session, todo }] : []; });
  // The nearest deadline first; without one, by the time of the session.
  const at = ({ todo, session }: Item) => new Date(todo.deadline ?? session.startAt).getTime();
  const mine = items.filter((i) => i.todo.mine).sort((a, b) => Number(!a.todo.deadline) - Number(!b.todo.deadline) || at(a) - at(b));
  const others = items.filter((i) => !i.todo.mine);
  // Of the weekly time or of the place, one at a time.
  const change = detail?.pendingSlotChange;
  const move = detail?.pendingPlaceChange;
  const asked = !!change || !!move;
  const myChange = !!detail && (change ? (change.status === "AWAITING_PAYMENT" ? role === "LEARNER" : !askedByMe(change, detail.plan, role)) : !!move && role === "TUTOR");
  const count = mine.length + Number(myChange);
  if (!count && !others.length && !asked) return null;
  const slot = detail && asked && (
    <li className="py-3 first:pt-0 last:pb-0">
      {change ? <OpenSlotChange change={change} plan={detail.plan} role={role} onDone={onChange} />
        : <OpenPlaceChange change={move!} place={detail.places.find((p) => p.id === move!.toPlaceId)} role={role} onDone={onChange} />}
    </li>
  );
  const row = ({ session, todo }: Item) => (
    <li key={session.id} className="grid gap-2 py-3 text-sm first:pt-0 last:pb-0">
      <div className="grid gap-0.5">
        {nameOf && <p className="text-xs text-muted-foreground">{nameOf(session)}</p>}
        <p className={cn("font-medium", todo.warn && "flex items-start gap-1.5 text-warning")}>{todo.warn && <TriangleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />}{todo.text}</p>
        <TodoDeadline session={session} todo={todo} />
      </div>
      <div className="flex flex-wrap items-start gap-2">
        {(todo.mine || todo.warn) && <SessionActions bare session={session} role={role} now={now} onChange={onChange} />}
        <button type="button" className="min-h-8 max-md:min-h-9 text-primary hover:underline" onClick={() => onShow(session.id)}>Xem buổi</button>
      </div>
    </li>
  );
  return (
    <Card className={count ? "ring-warning/50" : undefined}>
      <CardHeader><CardTitle><h2>{count ? `Cần xử lý (${count})` : "Đang theo dõi"}</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-4">
        {count > 0 && <Rows first={myChange && slot} rows={mine.map(row)} />}
        {(others.length > 0 || (asked && !myChange)) && (
          <div className="grid gap-2">
            {count > 0 && <h3 className="text-sm font-medium text-muted-foreground">Đang theo dõi</h3>}
            <Rows first={!myChange && slot} rows={others.map(row)} />
          </div>
        )}
      </CardContent>
    </Card>
  );
}

/** By when, and what happens otherwise. */
export function TodoDeadline({ session, todo }: { session: Session; todo: Todo }) {
  if (todo.deadline) return <p className="text-muted-foreground">Hạn {fmtDateTime(todo.deadline)}. {todo.after}</p>;
  if (session.status === "LOCKED" || session.status === "MAKEUP_PENDING") return <ObligationDeadline id={session.id} />;
  return todo.after ? <p className="text-muted-foreground">{todo.after}</p> : null;
}

/** The session itself does not carry the deadline of a penalty or a makeup. Asked only for the few sessions waiting for one. */
function ObligationDeadline({ id }: { id: string }) {
  const { data } = useLoad<Obligation>(`/v1/bookings/sessions/${id}/obligation`);
  const i = data?.incident;
  if (!i) return null;
  if (i.pausedAt) return <p className="text-muted-foreground">Hạn đang tạm dừng vì có vụ việc.</p>;
  const deadline = i.penalty === "DUE" ? i.penaltyDeadline : i.pickDeadline;
  return deadline ? <p className="text-muted-foreground">Hạn {fmtDateTime(deadline)}. Quá hạn sẽ mất buổi.</p> : null;
}
