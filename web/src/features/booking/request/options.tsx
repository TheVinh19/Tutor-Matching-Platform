import { Check } from "lucide-react";
import { cn } from "@/lib/utils";

export type Option<T> = { value: T; label: string; detail?: React.ReactNode; disabled?: boolean };

/** One choice out of a few, as cards (with a detail line) or chips. Native radios: arrow keys, one Tab stop, and a tick besides the colour. */
export function Options<T extends string | number>({ legend, name, options, value, onChange, className }: {
  legend: string; name: string; options: Option<T>[]; value: T | null; onChange: (value: T) => void; className?: string;
}) {
  return (
    <fieldset className="min-w-0">
      <legend className="mb-2 text-sm font-semibold text-heading">{legend}</legend>
      <div className={cn("grid gap-2", className)}>
        {options.map((o) => (
          <label key={o.value} className={cn(
            "relative flex min-h-11 cursor-pointer items-center gap-2 rounded-lg border border-input bg-white px-3 py-2 text-sm transition-colors hover:bg-muted",
            "has-checked:border-primary has-checked:bg-accent has-checked:text-primary has-focus-visible:ring-3 has-focus-visible:ring-ring/50",
            "has-disabled:cursor-not-allowed has-disabled:border-border has-disabled:bg-muted has-disabled:text-muted-foreground", !o.detail && "justify-center px-1 whitespace-nowrap")}>
            <input type="radio" className="peer sr-only" name={name} checked={o.value === value} disabled={o.disabled} onChange={() => onChange(o.value)} />
            <span className={cn("min-w-0", o.detail && "flex-1")}>
              <span className="block font-semibold">{o.label}</span>
              {o.detail && <span className="block text-muted-foreground">{o.detail}</span>}
            </span>
            <Check className={cn("hidden shrink-0 peer-checked:block", o.detail ? "size-5" : "absolute top-1 right-1 size-3.5")} aria-hidden />
          </label>
        ))}
      </div>
    </fieldset>
  );
}
