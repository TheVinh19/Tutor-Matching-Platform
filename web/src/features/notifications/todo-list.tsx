import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { fmtDateTime } from "@/lib/api";
import { fmtShift } from "@/lib/demo-time";
import type { LiveTodo } from "./todos";

/** What waits for this person: until when, what happens after that, and where to do it. */
export function TodoList({ todos, now }: { todos: LiveTodo[]; now: number }) {
  return (
    <ul className="divide-y overflow-hidden rounded-xl border bg-card">
      {todos.map((t) => (
        <li key={t.key} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
          <div className="grid min-w-0 flex-1 basis-64 gap-0.5 text-sm">
            <p className="font-medium">{t.text}</p>
            {t.deadline && <p className="text-muted-foreground">Hạn {fmtDateTime(t.deadline)}{Date.parse(t.deadline) > now && ` (còn ${fmtShift((Date.parse(t.deadline) - now) / 1000)})`}. {t.after}</p>}
            {!t.deadline && t.after && <p className="text-muted-foreground">{t.after}</p>}
          </div>
          <Link href={t.href} className={buttonVariants({ size: "sm" })}>{t.label}</Link>
        </li>
      ))}
    </ul>
  );
}
