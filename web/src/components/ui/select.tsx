"use client";
import { Select as SelectPrimitive } from "@base-ui/react/select";
import { Check } from "lucide-react";
import { cn } from "@/lib/utils";

/** Styled list for Base UI Select; each caller brings its own trigger. Use NativeSelect for plain form fields. */
export const Select = SelectPrimitive.Root;
export const SelectTrigger = SelectPrimitive.Trigger;

export function SelectContent({ align = "start", sideOffset = 10, className, children }: {
  align?: "start" | "end"; sideOffset?: number; className?: string; children: React.ReactNode;
}) {
  return (
    <SelectPrimitive.Portal>
      <SelectPrimitive.Positioner sideOffset={sideOffset} align={align} alignItemWithTrigger={false} className="z-50 outline-none">
        <SelectPrimitive.Popup className={cn(
          "max-w-[calc(100vw-2rem)] min-w-[max(var(--anchor-width),14rem)] origin-[var(--transform-origin)] rounded-2xl border bg-popover p-1.5 shadow-[0_12px_40px_rgb(29_59_83/0.12)] outline-none",
          "transition-[scale,opacity] duration-150 ease-out data-ending-style:scale-[0.98] data-ending-style:opacity-0 data-starting-style:scale-[0.98] data-starting-style:opacity-0 motion-reduce:transition-none",
          className,
        )}>
          <SelectPrimitive.List className="max-h-[min(22rem,var(--available-height))] overflow-y-auto outline-none">{children}</SelectPrimitive.List>
        </SelectPrimitive.Popup>
      </SelectPrimitive.Positioner>
    </SelectPrimitive.Portal>
  );
}

export function SelectSeparator() {
  return <SelectPrimitive.Separator className="mx-1.5 my-1.5 h-px bg-border" />;
}

/** trailing: a small icon on the right that explains the option; the check mark follows it when selected. */
export function SelectItem({ value, trailing, className, children }: { value: string; trailing?: React.ReactNode; className?: string; children: React.ReactNode }) {
  return (
    <SelectPrimitive.Item value={value}
      className={cn("flex min-h-10 cursor-pointer items-center gap-2 rounded-lg px-3 py-2 text-sm text-heading transition-colors duration-150 outline-none select-none data-highlighted:bg-muted aria-selected:font-medium aria-selected:text-primary", className)}>
      <SelectPrimitive.ItemText className="flex-1">{children}</SelectPrimitive.ItemText>
      {trailing}
      <SelectPrimitive.ItemIndicator><Check className="size-4" aria-hidden /></SelectPrimitive.ItemIndicator>
    </SelectPrimitive.Item>
  );
}
