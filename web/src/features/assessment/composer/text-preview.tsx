import { MathText } from "@/components/math-text";
import { cn } from "@/lib/utils";

/** What is typed as learners see it. Shown only when the two differ. */
export function Preview({ text, className }: { text: string; className?: string }) {
  if (!/[$\\]/.test(text)) return null;
  return (
    <div className={cn("flex items-baseline gap-2 rounded-lg bg-muted px-3 py-2 text-sm", className)}>
      <span className="shrink-0 text-xs text-muted-foreground">Xem trước</span>
      <MathText text={text} className="min-w-0" />
    </div>
  );
}
