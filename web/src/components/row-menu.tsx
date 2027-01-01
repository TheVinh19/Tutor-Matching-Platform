"use client";
import { Menu } from "@base-ui/react/menu";
import { Ellipsis, type LucideIcon } from "lucide-react";
import { cn } from "@/lib/utils";

/** false entries are left out, so a condition can stand in the list. */
export type RowAction = { label: string; icon: LucideIcon; run: () => void; danger?: boolean } | false | null | undefined;

/** "•••": what else can be done with one row of a list. label: says which row, for a screen reader. */
export function RowMenu({ label, actions }: { label: string; actions: RowAction[] }) {
  const shown = actions.filter((a) => !!a);
  if (!shown.length) return null;
  return (
    <Menu.Root>
      <Menu.Trigger aria-label={`Thao tác với ${label}`} className="flex size-9 shrink-0 items-center justify-center rounded-lg text-heading outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring data-popup-open:bg-muted">
        <Ellipsis className="size-5" aria-hidden />
      </Menu.Trigger>
      <Menu.Portal>
        <Menu.Positioner sideOffset={4} align="end" className="z-50">
          <Menu.Popup className="min-w-52 rounded-xl border bg-popover p-1 shadow-[0_12px_40px_rgb(29_59_83/0.12)] outline-none">
            {shown.map(({ label: text, icon: Icon, run, danger }) => (
              <Menu.Item key={text} onClick={run} className={cn("flex min-h-9 cursor-default items-center gap-2 rounded-lg px-3 py-2 text-sm text-heading outline-none data-highlighted:bg-muted", danger && "text-destructive")}>
                <Icon className="size-4 shrink-0" aria-hidden /> {text}
              </Menu.Item>
            ))}
          </Menu.Popup>
        </Menu.Positioner>
      </Menu.Portal>
    </Menu.Root>
  );
}
