"use client";
import { Empty } from "@/components/common";
import { cn } from "@/lib/utils";
import { dayOf, longDate, shortDay } from "@/lib/week";
import type { Session } from "@/types/api";
import { lookOf } from "./layout";
import { byStart } from "../plan/schedule";
import { SessionBlock, type About } from "./session-block";

/** The seven days of the week to choose from, a dot under those with sessions, and the sessions of the chosen one. */
export function DayList({ days, day, sessions, now, about, onDay, onOpen }: {
  days: string[]; day: string; sessions: Session[]; now: number; about: (s: Session) => About; onDay: (date: string) => void; onOpen: (s: Session) => void;
}) {
  const today = dayOf(new Date(now).toISOString());
  const on = (date: string) => byStart(sessions.filter((s) => dayOf(s.startAt) === date));
  const own = on(day);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <div role="group" aria-label="Chọn ngày" className="grid grid-cols-7 gap-1 rounded-xl border bg-card p-1.5">
        {days.map((d, i) => {
          const count = on(d).filter((s) => lookOf(s).style !== "off").length;
          return (
            <button key={d} type="button" aria-pressed={d === day} aria-current={d === today ? "date" : undefined} aria-label={`${longDate(d)}, ${count ? `${count} buổi` : "không có buổi"}`} onClick={() => onDay(d)}
              className={cn("grid justify-items-center gap-0.5 rounded-lg py-1.5 text-sm outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring", d === today && "font-semibold text-primary", d === day && "bg-primary text-primary-foreground hover:bg-primary")}>
              <span className="text-xs">{shortDay(i + 1)}</span><span className="tabular-nums">{Number(d.slice(8))}</span>
              <span aria-hidden className={cn("size-1.5 rounded-full", count > 0 && (d === day ? "bg-primary-foreground" : "bg-primary"))} />
            </button>
          );
        })}
      </div>
      <h2 className="text-base font-semibold text-heading">{longDate(day)}{day === today && " (hôm nay)"}</h2>
      {own.length ? <ul className="grid gap-2">{own.map((s) => <li key={s.id}><SessionBlock session={s} about={about(s)} className="w-full" onOpen={() => onOpen(s)} /></li>)}</ul>
        : <Empty>Ngày này không có buổi nào.</Empty>}
    </div>
  );
}
