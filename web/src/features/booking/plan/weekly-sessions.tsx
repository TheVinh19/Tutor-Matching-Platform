"use client";
import { useEffect, useId, useState } from "react";
import { ChevronDown } from "lucide-react";
import { Empty, StatusBadge } from "@/components/common";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { MODE_LABEL, SESSION_STATUS } from "@/config/labels";
import { fmtClock } from "@/lib/api";
import { addDays, dayOf, dayText, mondayOf, SESSION, shortDate } from "@/lib/week";
import { cn } from "@/lib/utils";
import type { Session, SessionMove, SlotChange } from "@/types/api";
import { movedFrom, pendingChangeOf, weeksOf } from "./schedule";
import { SessionActions } from "./session-actions";
import { actionsOf, isDone, openAtFirst, todoOf, UNSETTLED, type Role } from "./session-state";
import { changeText } from "./slot-change";
import { SessionPlace } from "./session-place";

type Filter = "ALL" | "AHEAD" | "TAUGHT" | "TODO";
const FILTERS: [Filter, string][] = [["ALL", "Tất cả"], ["AHEAD", "Sắp tới"], ["TAUGHT", "Đã học"], ["TODO", "Cần xử lý"]];

/** A session to show: at makes asking for the same one again count. */
export type Focus = { id: string; at: number };

/**
 * Sessions by week, Monday to Sunday; any number of weeks open at once, and they stay so when the data is loaded again. focus: opens its week,
 * scrolls there and lights the row up. plain: no filters and no week numbers, for sessions of several periods. latest: the newest week first.
 */
export function WeeklySessions({ sessions, role, now, moves = [], changes = [], startDate, focus, plain, latest, closed, nameOf, onChange, onChangeSlot }: {
  sessions: Session[]; role: Role; now: number; moves?: SessionMove[]; changes?: SlotChange[]; startDate?: string | null; focus?: Focus | null; plain?: boolean; latest?: boolean; closed?: boolean;
  nameOf?: (s: Session) => string; onChange: () => void; onChangeSlot?: (s: Session) => void;
}) {
  const weeks = weeksOf(sessions, startDate);
  const [open, setOpen] = useState(() => new Set(closed ? [] : openAtFirst(weeks, role, now, focus?.id)));
  const [filter, setFilter] = useState<Filter>("ALL");
  const [lit, setLit] = useState<string | null>(null);
  const ids = useId();
  const from = movedFrom(sessions, moves);
  const fits = (s: Session, f: Filter) => f === "ALL" || (f === "TAUGHT" ? s.status === "CONFIRMED"
    : f === "TODO" ? !!todoOf(s, role, now)?.mine : !isDone(s) && !UNSETTLED.includes(s.status) && now < new Date(s.endAt).getTime());
  const shown = weeks.map((w) => ({ ...w, sessions: w.sessions.filter((s) => fits(s, filter)) })).filter((w) => w.sessions.length);
  if (latest) shown.reverse();
  const allOpen = shown.every((w) => open.has(w.monday));

  const target = focus ? sessions.find((s) => s.id === focus.id) : undefined;
  const targetWeek = target && mondayOf(dayOf(target.startAt));
  useEffect(() => {
    if (!focus || !targetWeek) return;
    setFilter("ALL");
    setOpen((was) => new Set(was).add(targetWeek));
    setLit(focus.id);
    const scroll = setTimeout(() => {
      const row = document.getElementById(`buoi-${focus.id}`);
      row?.scrollIntoView({ block: "center" });
      row?.focus({ preventScroll: true });
    }, 50); // once the week is open
    const dim = setTimeout(() => setLit(null), 3000);
    return () => { clearTimeout(scroll); clearTimeout(dim); };
    // Only when a session is asked for: not again when it moves or the data is reloaded.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [focus?.id, focus?.at]);

  const choose = (f: Filter) => {
    setFilter(f);
    if (f !== "ALL") setOpen(new Set(weeks.filter((w) => w.sessions.some((s) => fits(s, f))).map((w) => w.monday)));
  };
  const toggle = (monday: string) => setOpen((was) => { const next = new Set(was); if (!next.delete(monday)) next.add(monday); return next; });

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        {!plain && (
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Lọc buổi học">
            {FILTERS.map(([f, label]) => (
              <Button key={f} size="sm" variant={filter === f ? "default" : "outline"} aria-pressed={filter === f} onClick={() => choose(f)}>
                {label} ({sessions.filter((s) => fits(s, f)).length})
              </Button>
            ))}
          </div>
        )}
        {shown.length > 1 && (
          <Button size="sm" variant="ghost" className="ml-auto" onClick={() => setOpen(allOpen ? new Set() : new Set(shown.map((w) => w.monday)))}>{allOpen ? "Thu gọn tất cả" : "Mở tất cả"}</Button>
        )}
      </div>
      {!shown.length && <Empty>{filter === "TODO" ? "Không có buổi nào cần bạn xử lý." : filter === "TAUGHT" ? "Chưa có buổi nào hoàn thành." : "Không có buổi nào."}</Empty>}
      <div className="divide-y overflow-hidden rounded-xl border bg-card">
        {shown.map((w) => {
          const isOpen = open.has(w.monday);
          const all = weeks.find((x) => x.monday === w.monday)!.sessions;
          const taught = all.filter((s) => s.status === "CONFIRMED").length;
          const todo = all.filter((s) => todoOf(s, role, now)?.mine).length;
          const dates = `${shortDate(w.monday)} – ${shortDate(addDays(w.monday, 6))}`;
          return (
            <section key={w.monday}>
              <h3>
                <button type="button" aria-expanded={isOpen} aria-controls={ids + w.monday} onClick={() => toggle(w.monday)}
                  className="flex min-h-12 w-full flex-wrap items-center gap-x-3 gap-y-1 px-4 py-2.5 text-left text-sm outline-none hover:bg-muted/60 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset">
                  <span className="font-semibold text-heading">{plain ? `Tuần ${dates}` : `Tuần ${w.no}`}</span>
                  {!plain && <span className="text-muted-foreground">{dates}</span>}
                  {w.monday === mondayOf(dayOf(new Date(now).toISOString())) && <Badge variant="info">Tuần này</Badge>}
                  {todo > 0 && <Badge variant="warning">{todo} cần xử lý</Badge>}
                  <span className="ml-auto flex items-center gap-2 text-muted-foreground">
                    {taught > 0 ? `Đã học ${taught}/${all.length} buổi` : `${all.length} buổi`}
                    <ChevronDown aria-hidden className={cn("size-4 transition-transform", isOpen && "rotate-180")} />
                  </span>
                </button>
              </h3>
              <ul id={ids + w.monday} hidden={!isOpen} className="divide-y border-t">
                {isOpen && w.sessions.map((s) => (
                  <SessionRow key={s.id} session={s} role={role} now={now} was={from.get(s.id)} moves={moves} changes={changes} lit={lit === s.id} linked={focus?.id === s.id} name={nameOf?.(s)} onChange={onChange} onChangeSlot={onChangeSlot} />
                ))}
              </ul>
            </section>
          );
        })}
      </div>
    </div>
  );
}

function SessionRow({ session: s, role, now, was, moves, changes, lit, linked, name, onChange, onChangeSlot }: {
  session: Session; role: Role; now: number; was?: string; moves: SessionMove[]; changes: SlotChange[]; lit: boolean; /** Opened from a notice, which sends people here for the address. */ linked: boolean; name?: string; onChange: () => void; onChangeSlot?: (s: Session) => void;
}) {
  const waiting = UNSETTLED.includes(s.status);
  const todo = todoOf(s, role, now, "buổi này");
  const change = pendingChangeOf(s, changes, now);
  const quiet = !actionsOf(s, role, now).main.length; // only the menu: beside the text on a phone, not under it
  return (
    <li id={`buoi-${s.id}`} tabIndex={-1}
      className={cn("grid grid-cols-[minmax(0,1fr)_auto] gap-x-4 gap-y-2 px-4 py-3 transition-colors duration-700 outline-none sm:grid-cols-[132px_minmax(0,1fr)_auto] sm:items-center", lit && "bg-accent")}>
      <div className={cn("flex flex-wrap items-baseline gap-x-2 text-sm sm:col-span-1 sm:grid", !quiet && "col-span-2")}>
        <span className={cn("font-semibold text-heading", waiting && "font-normal text-muted-foreground line-through")}>{dayText(s.startAt)}</span>
        <span className={cn("tabular-nums", waiting && "text-muted-foreground line-through")}>{fmtClock(s.startAt)} – {fmtClock(s.endAt)}</span>
        {waiting && <span className="text-xs text-muted-foreground">Giờ cũ, chưa có giờ mới</span>}
      </div>
      <div className={cn("grid min-w-0 gap-1 text-sm max-sm:row-start-2 sm:col-span-1", !quiet && "col-span-2")}>
        {name && <span className="font-medium">{name}</span>}
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge value={SESSION_STATUS[s.status]} />
          <span className="text-muted-foreground">{MODE_LABEL[s.mode]}</span>
          {was && !waiting && <Badge variant="outline">Đã đổi lịch</Badge>}
          {s.reportedMinutes !== null && s.reportedMinutes !== SESSION && <span className="text-muted-foreground">thực học {s.reportedMinutes} phút</span>}
          {s.lateMinutes && <span className="text-muted-foreground">muộn {s.lateMinutes} phút</span>}
        </div>
        {linked && s.mode === "OFFLINE" && (s.status === "SCHEDULED" || s.status === "IN_PROGRESS") && <SessionPlace session={s} />}
        {was && !waiting && <p className="text-muted-foreground">Dời từ {dayText(was)}, {fmtClock(was)}</p>}
        {change && <p className="text-muted-foreground">Đề nghị {changeText(change)} chưa có hiệu lực</p>}
        {todo && <p className={todo.mine || todo.warn ? "text-warning" : "text-muted-foreground"}>{todo.text}{!todo.deadline && todo.after && `. ${todo.after}`}</p>}
      </div>
      <div className={quiet ? "max-sm:col-start-2 max-sm:row-span-2 max-sm:row-start-1" : "col-span-2 sm:col-span-1"}>
        <SessionActions session={s} role={role} now={now} moves={moves} changes={changes} onChange={onChange} onChangeSlot={onChangeSlot} />
      </div>
    </li>
  );
}
