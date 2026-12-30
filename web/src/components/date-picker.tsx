"use client";
import { useRef, useState } from "react";
import { flushSync } from "react-dom";
import { Popover } from "@base-ui/react/popover";
import { CalendarDays, ChevronLeft, ChevronRight } from "lucide-react";
import { DAY_LABEL } from "@/config/labels";
import { fmtDate } from "@/lib/api";
import { addMonths, monthTitle, monthWeeks, moveDay, weekday } from "@/lib/calendar";
import { cn } from "@/lib/utils";
import { isoToday, shortDay } from "@/lib/week";

const DAYS = [1, 2, 3, 4, 5, 6, 7];
const MOVE = "grid size-10 place-items-center rounded-lg text-heading outline-none hover:bg-muted focus-visible:ring-3 focus-visible:ring-ring/50 disabled:text-muted-foreground/50 disabled:hover:bg-transparent";

/**
 * A date as dd/MM/yyyy with a Vietnamese month to choose from, whatever the language of the browser (a native date field follows the browser).
 * Values are "YYYY-MM-DD"; today is the business day, so the demo clock counts. Days before min cannot be chosen.
 * quiet: the label is only for screen readers.
 */
export function DatePicker({ id, label, value, min, invalid, quiet, onChange }: {
  id: string; label: string; value: string; min: string; invalid?: boolean; quiet?: boolean; onChange: (iso: string) => void;
}) {
  const [open, setOpen] = useState(false);
  /** The day that has the Tab stop; its month is the one shown. */
  const [day, setDay] = useState(value);
  const grid = useRef<HTMLTableElement>(null);
  const today = isoToday();
  const cell = () => grid.current?.querySelector<HTMLButtonElement>(`[data-day="${day}"]`) ?? null;
  const turn = (months: number) => { const to = addMonths(day, months); setDay(to < min ? min : to); };

  function onKeyDown(e: React.KeyboardEvent) {
    const to = moveDay(day, e.key, min);
    if (!to) return;
    e.preventDefault();
    flushSync(() => setDay(to));
    grid.current?.querySelector<HTMLButtonElement>(`[data-day="${to}"]`)?.focus();
  }

  return (
    <div>
      <label id={`${id}-label`} htmlFor={id} className={quiet ? "sr-only" : "mb-2 block text-sm font-semibold text-heading"}>{label}</label>
      <Popover.Root open={open} onOpenChange={(next) => { if (next) setDay(value < min ? min : value); setOpen(next); }}>
        <Popover.Trigger id={id} aria-labelledby={`${id}-label ${id}`} aria-invalid={invalid || undefined}
          className="flex h-11 w-full items-center justify-between gap-2 rounded-lg border border-input bg-white px-3 text-sm tabular-nums outline-none hover:bg-muted focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 aria-invalid:border-destructive">
          {value ? fmtDate(value) : "Chọn ngày"}
          <CalendarDays className="size-4 text-primary" aria-hidden />
        </Popover.Trigger>
        <Popover.Portal>
          <Popover.Positioner align="start" sideOffset={6} collisionPadding={8} className="z-60">
            <Popover.Popup aria-label={`Chọn ${label.toLowerCase()}`} initialFocus={cell}
              className="rounded-xl border bg-white p-3 shadow-[0_12px_40px_rgb(29_59_83/0.25)] outline-none transition-opacity duration-150 data-ending-style:opacity-0 data-starting-style:opacity-0 motion-reduce:transition-none">
              <div className="mb-1 flex items-center justify-between">
                <button type="button" aria-label="Tháng trước" disabled={day.slice(0, 7) <= min.slice(0, 7)} onClick={() => turn(-1)} className={MOVE}><ChevronLeft className="size-5" aria-hidden /></button>
                <p id={`${id}-month`} aria-live="polite" className="text-sm font-semibold text-heading">{monthTitle(day)}</p>
                <button type="button" aria-label="Tháng sau" onClick={() => turn(1)} className={MOVE}><ChevronRight className="size-5" aria-hidden /></button>
              </div>
              <table ref={grid} role="grid" aria-labelledby={`${id}-month`} onKeyDown={onKeyDown} className="border-collapse text-sm">
                <thead>
                  <tr>{DAYS.map((d) => <th key={d} scope="col" abbr={DAY_LABEL[d]} className="h-8 w-10 text-xs font-medium text-muted-foreground">{shortDay(d)}</th>)}</tr>
                </thead>
                <tbody>
                  {monthWeeks(day).map((week, i) => (
                    <tr key={i}>
                      {week.map((iso, j) => iso === null ? <td key={j} className="p-0" /> : (
                        <td key={j} role="gridcell" aria-selected={iso === value} className="p-0">
                          <button type="button" data-day={iso} tabIndex={iso === day ? 0 : -1} disabled={iso < min} aria-current={iso === today ? "date" : undefined}
                            aria-label={`${DAY_LABEL[weekday(iso)]}, ${fmtDate(iso)}${iso === today ? ", hôm nay" : ""}`}
                            onClick={() => { onChange(iso); setOpen(false); }}
                            className={cn("grid size-10 place-items-center rounded-lg tabular-nums outline-none focus-visible:ring-3 focus-visible:ring-ring/50",
                              iso === value ? "bg-primary font-semibold text-primary-foreground" : iso < min ? "text-muted-foreground/60 line-through" : "hover:bg-accent",
                              iso === today && "border border-primary")}>
                            {Number(iso.slice(8))}
                          </button>
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </Popover.Popup>
          </Popover.Positioner>
        </Popover.Portal>
      </Popover.Root>
    </div>
  );
}
