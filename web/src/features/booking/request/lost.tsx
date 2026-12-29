import { CircleCheck, TriangleAlert } from "lucide-react";
import { cn } from "@/lib/utils";
import { sameBlock } from "@/lib/week";
import { byDay, check, oldSlots, slotText, type RequestFlow, type RequestState } from "./request-flow";

const Line = ({ warn, children }: { warn?: boolean; children: React.ReactNode }) => {
  const Icon = warn ? TriangleAlert : CircleCheck;
  return (
    <p className={cn("flex gap-2 rounded-lg px-3 py-2 text-sm", warn ? "bg-warning-soft text-warning" : "bg-muted")}>
      <Icon className={cn("mt-0.5 size-4 shrink-0", !warn && "text-success")} aria-hidden /><span>{children}</span>
    </p>
  );
};

/** Picks that are no longer free; for a renewal, first what is left of the old weekly sessions. */
export function Lost({ state, flow }: { state: RequestState; flow: RequestFlow }) {
  const old = flow.renew?.slots ?? [];
  const kept = oldSlots(state, old);
  const lost = check(state.draft.picked, state.free).lost.filter((p) => !old.some((o) => sameBlock(o, p)));
  return (
    <div role="status" className="grid gap-2 empty:hidden">
      {kept && <Line warn={kept.lost}>{kept.text}</Line>}
      {lost.length > 0 && <Line warn>Đã bỏ {byDay(lost).map(slotText).join("; ")} vì giờ này không còn trống trong kỳ học bạn chọn.</Line>}
    </div>
  );
}
