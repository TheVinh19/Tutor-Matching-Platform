"use client";
import { ChevronRight, CircleAlert, TriangleAlert } from "lucide-react";
import { cn } from "@/lib/utils";
import { numberOf } from "@/features/assessment/questions/groups";
import { whereOf, type Where } from "./where";
import type { DraftIssue, DraftQuestion } from "@/types/api";

/** The control to put the focus on: that of the option named, or the empty one if that is the problem; of a shared text the button that opens it. */
export function controlIn(place: HTMLElement, { field, option }: Omit<Where, "place">): HTMLElement {
  if (place.id.startsWith("text-")) return place.querySelector<HTMLElement>("button") ?? place;
  const box = place.querySelector<HTMLElement>(`[data-field=${field ?? "content"}]`);
  if (field === "problems") return box?.querySelector<HTMLElement>("button") ?? place;
  const controls = [...(box?.querySelectorAll<HTMLInputElement>("textarea, input, select") ?? [])];
  const text = controls.filter((c) => c.type === "text" || c.type === "textarea");
  return text.find((c) => c.closest(`[data-option="${option}"]`)) ?? controls.find((c) => field === "answer" && c.type === "text" && !c.value.trim()) ?? controls[0] ?? place;
}

/** What keeps the draft from being given out, and apart from it what the tutor may leave as it is. */
export function Problems({ issues, questions, onShow }: { issues: DraftIssue[]; questions: DraftQuestion[]; onShow: (where: Where) => void }) {
  const list = (level: DraftIssue["level"], title: string, Icon: typeof CircleAlert, tone: string) => {
    const some = issues.filter((i) => i.level === level);
    return some.length > 0 && (
      <section aria-label={title} className="grid gap-1">
        <h3 className={cn("flex items-center gap-1.5 font-medium", tone)}><Icon aria-hidden className="size-4" /> {title} ({some.length})</h3>
        <ul className="grid">
          {some.map((i, n) => {
            const where = whereOf(i, questions), text = `${i.position ? `Câu ${numberOf(i.position, questions.find((q) => q.id === i.questionId)?.body.paper)}: ` : ""}${i.message}`;
            return (
              <li key={n}>{where
                ? <button type="button" className="flex min-h-9 w-full items-center gap-1 rounded-md px-2 py-1 text-left hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none" onClick={() => onShow(where)}><span className="min-w-0 flex-1 wrap-anywhere">{text}</span><ChevronRight aria-hidden className="size-4 shrink-0 text-muted-foreground" /></button>
                : <p className="px-2 py-1.5">{text}</p>}</li>
            );
          })}
        </ul>
      </section>
    );
  };
  return (
    <div className="grid max-h-[40dvh] gap-3 overflow-y-auto border-t pt-2 text-sm">
      {list("ERROR", "Phải sửa trước khi giao", CircleAlert, "text-destructive")}
      {list("WARNING", "Nên xem lại", TriangleAlert, "text-warning")}
      {issues.length === 0 && <p className="text-success">Không còn vấn đề nào. Đề giao được.</p>}
    </div>
  );
}
