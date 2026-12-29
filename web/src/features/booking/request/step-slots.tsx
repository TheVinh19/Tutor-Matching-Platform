"use client";
import { useState } from "react";
import { Check, X } from "lucide-react";
import { Empty, ErrorBox, Skeleton } from "@/components/common";
import { HATCH, hoursOf, TimeGrid } from "@/components/time-grid";
import { Button } from "@/components/ui/button";
import { DAY_LABEL } from "@/config/labels";
import { fmtDate } from "@/lib/api";
import { cn } from "@/lib/utils";
import { DAY_END, DAY_START, sameBlock, SESSION, shortDay, toMin, toTime, type Block } from "@/lib/week";
import { Lost } from "./lost";
import { byDay, check, endOf, maxPerWeek, placeIn, problem, sessionsOn, slotText, type RequestFlow, type RequestState } from "./request-flow";

const DAYS = [1, 2, 3, 4, 5, 6, 7];
const PARTS: [string, number, number][] = [["Buổi sáng", 0, 12 * 60], ["Buổi chiều", 12 * 60, 18 * 60], ["Buổi tối", 18 * 60, 24 * 60]];

/** The weekly sessions, on a week calendar from 768px and as a list of one day on smaller screens. */
export function StepSlots({ state, flow }: { state: RequestState; flow: RequestFlow }) {
  const { draft, free } = state;
  if (free.kind === "failed") {
    return <ErrorBox error={new Error("Chưa tải được lịch trống của gia sư.")} onRetry={() => void flow.reload()} />;
  }
  if (free.kind !== "ready") {
    return <div><span role="status" className="sr-only">Đang tải lịch trống của gia sư…</span><Skeleton className="h-96 w-full" /></div>;
  }
  const { zones } = free;
  const { valid } = check(draft.picked, free);
  const hours = hoursOf(zones);
  const tooFew = maxPerWeek(zones) < draft.perWeek;
  const change = <Button variant="outline" size="sm" onClick={() => flow.go(2)}>Đổi kế hoạch học</Button>;
  if (zones.length === 0) {
    return (
      <div className="grid justify-items-center gap-3">
        <Empty>Gia sư không còn giờ trống từ {fmtDate(draft.startDate)} đến {fmtDate(endOf(draft))}. Hãy đổi ngày bắt đầu, số tuần hoặc hình thức học.</Empty>
        {change}
      </div>
    );
  }
  return (
    <div className="grid gap-4">
      <Lost state={state} flow={flow} />
      {tooFew && <div className="flex flex-wrap items-center gap-3 rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning"><p className="min-w-0 flex-1">{problem(2, state, flow.earliest())}</p>{change}</div>}
      <p className="text-sm text-muted-foreground">
        <span className="max-md:hidden">Bấm vào giờ bắt đầu trong vùng còn trống. </span>
        Mỗi buổi {SESSION / 60} tiếng, mỗi ngày một buổi, lặp lại hằng tuần từ {fmtDate(draft.startDate)} đến {fmtDate(endOf(draft))}.
        {(hours.from > DAY_START || hours.to < DAY_END) && <span className="max-md:hidden"> Ngoài {toTime(hours.from)} – {toTime(hours.to)}, gia sư không còn giờ trống.</span>}
        <span className="sr-only"> Dùng bàn phím: Tab tới khoảng trống, mũi tên lên xuống để đổi giờ, Enter để chọn.</span>
      </p>
      <div className="grid gap-3 max-md:hidden">
        <ul className="flex flex-wrap gap-x-5 gap-y-1 text-sm" aria-label="Chú thích">
          <li className="flex items-center gap-2"><span className="size-4 rounded border border-primary/50 bg-accent" aria-hidden /> Có thể chọn</li>
          <li className="flex items-center gap-2"><span className="grid size-4 place-items-center rounded bg-primary text-primary-foreground" aria-hidden><Check className="size-3" /></span> Đã chọn</li>
          <li className="flex items-center gap-2"><span className="size-4 rounded border bg-muted" style={{ backgroundImage: HATCH }} aria-hidden /> Không còn trống</li>
        </ul>
        <TimeGrid roomy label="Lịch trống của gia sư trong tuần" zones={zones} blocks={valid} place={(day, minute) => placeIn(zones, day, minute)}
          onPlace={flow.toggle} onBlockClick={flow.toggle} onMiss={flow.miss} blockHint="đã chọn, bấm để bỏ" />
      </div>
      <DayList zones={zones} valid={valid} onToggle={flow.toggle} />
    </div>
  );
}

function DayList({ zones, valid, onToggle }: { zones: Block[]; valid: Block[]; onToggle: (b: Block) => void }) {
  const [chosen, setChosen] = useState<number | null>(null);
  const day = chosen ?? DAYS.find((d) => zones.some((z) => z.dayOfWeek === d))!;
  const sessions = sessionsOn(zones, day);
  return (
    <div className="grid gap-4 md:hidden">
      <div role="group" aria-label="Chọn ngày trong tuần" className="grid grid-cols-7 gap-1">
        {DAYS.map((d) => {
          const picked = valid.some((p) => p.dayOfWeek === d);
          const open = zones.some((z) => z.dayOfWeek === d);
          return (
            <button key={d} type="button" aria-pressed={d === day} onClick={() => setChosen(d)}
              aria-label={`${DAY_LABEL[d]}, ${picked ? "đã chọn một buổi" : open ? "còn trống" : "không còn trống"}`}
              className={cn("grid min-h-13 content-center justify-items-center gap-0.5 rounded-lg border text-sm font-semibold outline-none focus-visible:ring-3 focus-visible:ring-ring/50",
                d === day ? "border-primary bg-accent text-primary" : open ? "border-input" : "border-border bg-muted font-normal text-muted-foreground")}>
              {shortDay(d)}
              <span className="flex h-4 items-center text-xs font-normal">{picked ? <Check className="size-4 text-primary" aria-hidden /> : open ? "Trống" : "Kín"}</span>
            </button>
          );
        })}
      </div>
      {sessions.length === 0 ? <Empty>Gia sư không còn trống vào {DAY_LABEL[day]}. Hãy chọn ngày khác.</Empty> : PARTS.map(([part, from, to]) => {
        const here = sessions.filter((b) => toMin(b.startTime) >= from && toMin(b.startTime) < to);
        return here.length > 0 && (
          <section key={part} aria-label={`${DAY_LABEL[day]}, ${part.toLowerCase()}`}>
            <h3 className="mb-2 text-sm font-semibold text-heading">{part}</h3>
            <div className="grid grid-cols-2 gap-2">
              {here.map((b) => {
                const on = valid.some((p) => sameBlock(p, b));
                return (
                  <button key={b.startTime} type="button" aria-pressed={on} onClick={() => onToggle(b)}
                    className={cn("flex min-h-11 items-center justify-center gap-1.5 rounded-lg border text-sm font-medium tabular-nums outline-none focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:ring-offset-2",
                      on ? "border-primary bg-primary text-primary-foreground" : "border-input bg-white")}>
                    {on && <Check className="size-4" aria-hidden />} {b.startTime} – {b.endTime}
                  </button>
                );
              })}
            </div>
          </section>
        );
      })}
    </div>
  );
}

/** Stays above the calendar while it scrolls: how many are picked, which ones, and what the last click did. */
export function SlotProgress({ state, flow }: { state: RequestState; flow: RequestFlow }) {
  const { draft, free, note } = state;
  if (free.kind !== "ready" || free.zones.length === 0) return null;
  const { valid } = check(draft.picked, free);
  const missing = draft.perWeek - valid.length;
  return (
    <div className="grid gap-2 border-b px-4 py-3 md:px-6">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-0.5 text-sm">
        <p className="font-semibold text-heading">Đã chọn {valid.length}/{draft.perWeek} buổi</p>
        <p role="status" className={missing === 0 ? "font-medium text-success" : "text-muted-foreground"}>
          {missing === 0 ? `Bạn đã chọn đủ ${draft.perWeek} buổi học.`
            : missing < 0 ? `Bạn đang chọn thừa ${-missing} buổi. Hãy bỏ bớt.`
            : valid.length === 0 ? `Hãy chọn ${draft.perWeek} buổi học trong tuần.` : `Bạn cần chọn thêm ${missing} buổi.`}
        </p>
      </div>
      <div role="progressbar" aria-label="Số buổi đã chọn" aria-valuemin={0} aria-valuemax={draft.perWeek} aria-valuenow={Math.min(valid.length, draft.perWeek)}
        aria-valuetext={`${valid.length} trên ${draft.perWeek} buổi`} className="h-1.5 overflow-hidden rounded-full bg-border">
        <div className={cn("h-full rounded-full transition-[width] duration-200 motion-reduce:transition-none", missing === 0 ? "bg-success" : "bg-primary")}
          style={{ width: `${Math.min(100, (valid.length / draft.perWeek) * 100)}%` }} />
      </div>
      {valid.length > 0 && (
        <ul aria-label="Các buổi đã chọn" className="flex flex-wrap gap-2">
          {byDay(valid).map((b) => (
            <li key={b.dayOfWeek} className="flex items-center rounded-lg bg-accent pl-2.5 text-sm font-medium text-primary tabular-nums">
              {slotText(b)}
              <button type="button" aria-label={`Bỏ ${slotText(b)}`} onClick={() => flow.toggle(b)}
                className="ml-0.5 grid size-9 place-items-center rounded-lg outline-none hover:bg-primary/10 focus-visible:ring-3 focus-visible:ring-ring/50">
                <X className="size-4" aria-hidden />
              </button>
            </li>
          ))}
        </ul>
      )}
      <p role="status" className={cn("text-sm empty:hidden", note?.refused ? "font-medium text-warning" : "text-muted-foreground")}>{note?.text}</p>
    </div>
  );
}
