"use client";
import { CalendarDays, ChevronDown, Repeat } from "lucide-react";
import { useId, useState } from "react";
import { StatusBadge } from "@/components/common";
import { Button } from "@/components/ui/button";
import { DAY_LABEL, MODE_LABEL, SESSION_STATUS } from "@/config/labels";
import { fmtClock, fmtDate } from "@/lib/api";
import { dayOf, dayText, norm, shortDate } from "@/lib/week";
import { cn } from "@/lib/utils";
import type { PlanDetail, Session } from "@/types/api";
import { exceptionsOf, type Exception } from "./exceptions";
import { shapeOf, weeksOf, wishedGroups, type SlotGroup } from "./schedule";
import { slotLabel } from "./slot-change";

const span = (from: string, to: string) => `${fmtClock(from)} – ${fmtClock(to)}`;

/** Button with an arrow over content that is built only while it is open. */
export function Expand({ label, openLabel, children, className }: { label: string; openLabel?: string; children: React.ReactNode; className?: string }) {
  const [open, setOpen] = useState(false);
  const id = useId();
  return (
    <div className={cn("grid grid-cols-[minmax(0,1fr)] gap-3", className)}>
      <Button type="button" size="sm" variant="outline" className="w-fit" aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
        {open ? openLabel ?? "Thu gọn" : label} <ChevronDown aria-hidden className={cn("transition-transform", open && "rotate-180")} />
      </Button>
      <div id={id} hidden={!open}>{open && children}</div>
    </div>
  );
}

function SlotLine({ group: g, note }: { group: Pick<SlotGroup, "days" | "startTime" | "endTime">; note?: string }) {
  return (
    <li className="flex flex-wrap items-baseline gap-x-3 gap-y-0.5">
      <span className="text-base font-semibold text-heading">{g.days.map((d) => DAY_LABEL[d]).join(", ")} · <span className="whitespace-nowrap">{g.startTime} – {g.endTime}</span></span>
      {note && <span className="text-sm text-muted-foreground">{note}</span>}
    </li>
  );
}

/**
 * A period in a few lines: its weekly times, how many sessions, from when to when, and every session that goes another way. sessions: all of
 * them, so nothing is counted that is not there. list: adds the full list, folded.
 */
export function ScheduleSummary({ detail, list }: { detail: PlanDetail; list?: boolean }) {
  const { plan, sessions, moves, slotChanges } = detail;
  const preferred = detail.preferredSlots.map(norm);
  const shape = shapeOf(sessions, preferred, moves, slotChanges.length > 0);
  const odd = exceptionsOf(sessions, moves, plan.mode);
  const wished = sessions.length === 0;
  const facts = [
    !wished && `${sessions.length} buổi`,
    plan.sessionsPerWeek !== null && `${plan.sessionsPerWeek} buổi/tuần`,
    plan.weeks !== null && `${plan.weeks} tuần`,
    shape.minutes !== null && `${shape.minutes} phút/buổi`,
    MODE_LABEL[plan.mode],
  ].filter(Boolean);
  const first = shape.first && dayOf(shape.first);
  const last = shape.last && dayOf(shape.last);

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="flex gap-3">
        <span className="hidden size-10 shrink-0 items-center justify-center rounded-lg bg-pastel-1 text-heading sm:flex"><CalendarDays className="size-5" aria-hidden /></span>
        <div className="grid min-w-0 gap-1.5">
          {(wished ? preferred.length > 0 : shape.groups.length > 0) && (
            <ul className="grid gap-1" aria-label={wished ? "Giờ học mong muốn" : "Giờ học hằng tuần"}>
              {wished ? wishedGroups(preferred).map((g) => <SlotLine key={g.startTime + g.days} group={g} />)
                : shape.groups.map((g) => (
                  <SlotLine key={g.startTime + g.days} group={g}
                    note={slotChanges.length ? `${shortDate(g.from)} – ${shortDate(g.to)}, ${g.count} buổi` : shape.groups.length > 1 || shape.odd.length ? `${g.count} buổi` : undefined} />
                ))}
            </ul>
          )}
          {shape.odd.length > 0 && <p className="text-sm">Ngoài giờ cố định: {shape.odd.map((s) => `${dayText(s.startAt)} ${span(s.startAt, s.endAt)}`).join("; ")}</p>}
          {facts.length > 0 && <p className="text-sm text-muted-foreground">{wished ? "Mong muốn: " : ""}{facts.join(" · ")}</p>}
          {plan.startDate && <p className="text-sm text-muted-foreground">Kỳ học: {fmtDate(plan.startDate)} – {fmtDate(plan.endDate)}</p>}
          {first && last && (first !== plan.startDate || last !== plan.endDate) && (
            <p className="text-sm text-muted-foreground">Buổi đầu {fmtDate(shape.first)}, buổi cuối {fmtDate(shape.last)}</p>
          )}
        </div>
      </div>
      {slotChanges.map((c) => (
        <p key={c.id} className="flex items-start gap-2 text-sm"><Repeat className="mt-0.5 size-4 shrink-0 text-muted-foreground" aria-hidden />
          <span>Từ {fmtDate(c.effectiveFrom)}: <s className="text-muted-foreground">{slotLabel(c.fromDay, c.fromTime)}</s> → <b>{slotLabel(c.toDay, c.toTime)}</b>{c.toMode && `, học ${MODE_LABEL[c.toMode].toLowerCase()}`}</span></p>
      ))}
      <Exceptions items={odd} />
      {list && sessions.length > 0 && (
        <Expand label={`Xem chi tiết ${sessions.length} buổi học`} openLabel="Thu gọn danh sách buổi học"><SessionTable detail={detail} /></Expand>
      )}
    </div>
  );
}

const SHOWN = 3;
function Exceptions({ items }: { items: Exception[] }) {
  const [all, setAll] = useState(false);
  if (!items.length) return null;
  return (
    <div className="grid gap-1.5 rounded-lg bg-muted/60 p-3 text-sm">
      <p className="font-medium">{items.length} buổi khác lịch thường</p>
      <ul className="grid gap-1.5">
        {(all ? items : items.slice(0, SHOWN)).map((e) => (
          <li key={e.session.id} className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <When session={e.session} was={e.was} old={e.old} />
            {e.mode && <span className="text-muted-foreground">học {e.mode.toLowerCase()}</span>}
            {e.session.status !== "SCHEDULED" && e.session.status !== "HELD" && <StatusBadge value={SESSION_STATUS[e.session.status]} />}
          </li>
        ))}
      </ul>
      {items.length > SHOWN && <button type="button" aria-expanded={all} className="max-md:tap w-fit text-primary hover:underline" onClick={() => setAll(!all)}>{all ? "Thu gọn" : `Xem thêm ${items.length - SHOWN} buổi`}</button>}
    </div>
  );
}

/** The time of a session, with the one it was moved from. old: that time no longer stands and there is no new one yet. */
function When({ session: s, was, old }: { session: Session; was: string | null; old: boolean }) {
  const now = `${dayText(s.startAt)} ${span(s.startAt, s.endAt)}`;
  if (old) return <span><span className="sr-only">Giờ cũ: </span><s className="text-muted-foreground">{now}</s> → chưa có giờ mới</span>;
  return was ? <span>Dời lịch: <s className="text-muted-foreground">{dayText(was)} {fmtClock(was)}</s> → {now}</span> : <span>{now}</span>;
}

/** Every session of a period, one line each. */
export function SessionTable({ detail }: { detail: PlanDetail }) {
  const odd = new Map(exceptionsOf(detail.sessions, detail.moves, detail.plan.mode).map((e) => [e.session.id, e]));
  let no = 0;
  return (
    <table className="w-full text-sm">
      <thead className="text-left text-muted-foreground">
        <tr><th className="py-1.5 pr-2 font-medium">Buổi</th><th className="py-1.5 pr-2 font-medium">Thời gian</th><th className="hidden py-1.5 pr-2 font-medium sm:table-cell">Hình thức</th><th className="py-1.5 font-medium">Trạng thái</th></tr>
      </thead>
      <tbody>
        {weeksOf(detail.sessions).flatMap((w) => w.sessions).map((s) => (
          <tr key={s.id} className="border-t align-top">
            <td className="py-2 pr-2 tabular-nums">{++no}</td>
            <td className="py-2 pr-2"><When session={s} was={odd.get(s.id)?.was ?? null} old={odd.get(s.id)?.old ?? false} /></td>
            <td className="hidden py-2 pr-2 sm:table-cell">{MODE_LABEL[s.mode]}</td>
            <td className="py-2"><StatusBadge value={SESSION_STATUS[s.status]} /></td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
