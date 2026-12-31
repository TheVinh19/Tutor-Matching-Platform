import { Check } from "lucide-react";
import { MODE_LABEL } from "@/config/labels";
import { COURSE_COLOR } from "@/features/booking/course-card";
import { fmtClock } from "@/lib/api";
import { cn } from "@/lib/utils";
import { dayText } from "@/lib/week";
import type { Session } from "@/types/api";
import { lookOf, type Look } from "./layout";

/** What the calendar knows of a session beside the session itself. color: of the course, null while it is none yet. was: where it was moved from. */
export type About = { subject: string; person: string; color: number | null; was: string | null; asked: boolean };

const STYLE: Record<Look["style"], string> = {
  plan: "", now: "ring-2 ring-info", held: "border border-dashed border-muted-foreground bg-white", ask: "ring-1 ring-warning/60", moving: "border border-warning bg-white",
  trouble: "border border-destructive bg-white", done: "", off: "border bg-white text-muted-foreground",
};
const LABEL: Record<Look["style"], string> = {
  plan: "", now: "text-info", held: "text-muted-foreground", ask: "text-warning", moving: "text-warning", trouble: "text-destructive", done: "text-success", off: "",
};

/** One session of the calendar. tight: only what fits a column of the week; the panel has the rest. */
export function SessionBlock({ session: s, about, tight, className, style, onOpen }: {
  session: Session; about: About; tight?: boolean; className?: string; style?: React.CSSProperties; onOpen: () => void;
}) {
  const look = lookOf(s);
  const gone = look.style === "off" || look.style === "moving"; // that time does not stand
  const filled = ["plan", "now", "ask", "done"].includes(look.style) && about.color !== null;
  const time = `${fmtClock(s.startAt)}–${fmtClock(s.endAt)}`;
  const line = tight ? "truncate" : "wrap-anywhere";
  return (
    <button type="button" onClick={onOpen} style={style} title={tight ? `${time} ${about.subject}, ${about.person}` : undefined}
      className={cn("relative grid grid-cols-[minmax(0,1fr)] auto-rows-max content-start gap-0.5 overflow-hidden rounded-lg text-left leading-tight text-heading outline-none hover:brightness-95 focus-visible:z-10 focus-visible:ring-2 focus-visible:ring-ring",
        tight ? "py-1.5 pr-1.5 pl-3 text-xs" : "py-3 pr-3 pl-5 text-sm", !filled && "bg-muted", filled && COURSE_COLOR[about.color!].soft, STYLE[look.style], className)}>
      {about.color !== null && <span aria-hidden className={cn("absolute inset-y-0 left-0", tight ? "w-1" : "w-1.5", COURSE_COLOR[about.color].bar, look.style === "off" && "opacity-40")} />}
      <span className={cn("tabular-nums", line, gone && "line-through")}>{gone && <span className="sr-only">Giờ cũ: </span>}{time}</span>
      <span className={cn("font-semibold", line)}>{about.subject}</span>
      <span className={line}>{about.person}</span>
      {look.label ? <span className={cn("flex items-center gap-1 font-medium", LABEL[look.style])}>{look.style === "done" && <Check aria-hidden className="size-3 shrink-0" />}<span className="min-w-0">{look.label}</span></span>
        : <span className={cn("text-muted-foreground", line)}>{MODE_LABEL[s.mode]}</span>}
      {about.was && !gone && <span className={cn("text-muted-foreground", line)}>Dời từ {fmtClock(about.was)} {dayText(about.was)}</span>}
      {about.asked && <span className={cn("text-warning", line)}>Đang có đề nghị đổi giờ</span>}
    </button>
  );
}
