import { RichText } from "@/components/rich-text";
import { isFormatted } from "@/lib/rich";
import { cn } from "@/lib/utils";
import type { TextFormat } from "@/types/api";

/** What is typed as learners see it. Shown only when the two differ. */
export function Preview({ text, format, className }: { text: string; format: TextFormat; className?: string }) {
  if (!/[$\\]/.test(text) && !(format === "RICH" && isFormatted(text))) return null;
  return (
    <div className={cn("flex items-baseline gap-2 rounded-lg bg-muted px-3 py-2 text-sm", className)}>
      <span className="shrink-0 text-xs text-muted-foreground">Xem trước</span>
      <RichText text={text} format={format} className="min-w-0" />
    </div>
  );
}
