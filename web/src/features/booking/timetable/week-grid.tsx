"use client";
import { cn } from "@/lib/utils";
import { dayOf, DAY_END, DAY_START, shortDate, shortDay } from "@/lib/week";
import type { Session } from "@/types/api";
import { nowLine, placeDay } from "./layout";
import { SessionBlock, type About } from "./session-block";

const HOUR = 52; // px
const y = (minutes: number) => (minutes / 60) * HOUR;
const HOURS = Array.from({ length: (DAY_END - DAY_START) / 60 + 1 }, (_, i) => i);
const HEIGHT = y(DAY_END - DAY_START);

/** Monday to Sunday, 08:00 to 22:00. A narrow screen scrolls it sideways in its own frame. open: hours to show behind the sessions. */
export function WeekGrid({ days, sessions, now, about, open, onOpen }: {
  days: string[]; sessions: Session[]; now: number; about: (s: Session) => About; open?: (date: string) => { from: number; to: number }[]; onOpen: (s: Session) => void;
}) {
  const today = dayOf(new Date(now).toISOString());
  const line = nowLine(now);
  return (
    <div className="relative overflow-x-auto rounded-xl border bg-card" tabIndex={0} role="group" aria-label="Lịch tuần">
      <div className="grid min-w-[700px] grid-cols-[48px_repeat(7,minmax(0,1fr))]">
        <div className="border-b" />
        {days.map((d, i) => (
          <div key={d} className={cn("border-b border-l py-2 text-center text-sm", d === today && "bg-accent font-semibold text-primary")}>
            {shortDay(i + 1)} <span className="tabular-nums">{shortDate(d)}</span>{d === today && <span className="sr-only"> (hôm nay)</span>}
          </div>
        ))}
        <div aria-hidden className="relative my-3 text-right text-xs text-muted-foreground tabular-nums" style={{ height: HEIGHT }}>
          {HOURS.map((h) => <span key={h} className="absolute right-1.5 -translate-y-1/2" style={{ top: y(h * 60) }}>{String(DAY_START / 60 + h).padStart(2, "0")}:00</span>)}
        </div>
        {days.map((d, i) => (
          <ol key={d} aria-label={`${shortDay(i + 1)} ${shortDate(d)}`} className={cn("relative border-l py-3", d === today && "bg-accent/30")} style={{ height: HEIGHT + 24 }}>
            <li aria-hidden className="pointer-events-none absolute inset-x-0 top-3 border-b"
              style={{ height: HEIGHT, backgroundImage: "linear-gradient(to bottom, var(--color-border) 1px, transparent 1px)", backgroundSize: `100% ${HOUR}px` }} />
            {open?.(d).map((o) => (
              <li key={o.from} className="pointer-events-none absolute inset-x-0.5 mt-3 rounded-md border border-dashed border-success/60 bg-success-soft" style={{ top: y(o.from), height: y(o.to - o.from) }}>
                <span className="sr-only">Lịch rảnh</span>
              </li>
            ))}
            {placeDay(sessions, d).map((p) => (
              <li key={p.session.id} className="absolute mt-3 p-px" style={{ top: y(p.from), height: y(p.to - p.from), left: `${(p.lane / p.lanes) * 100}%`, width: `${100 / p.lanes}%` }}>
                <SessionBlock tight session={p.session} about={about(p.session)} className="size-full" onOpen={() => onOpen(p.session)} />
              </li>
            ))}
            {d === today && line !== null && <li aria-hidden className="pointer-events-none absolute inset-x-0 z-10 mt-3 h-0.5 bg-destructive before:absolute before:-top-[3px] before:-left-1 before:size-2 before:rounded-full before:bg-destructive" style={{ top: y(line) }} />}
          </ol>
        ))}
      </div>
    </div>
  );
}
