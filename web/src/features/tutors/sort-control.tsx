"use client";
import { ArrowDown, ArrowUp, ArrowUpDown, ChevronDown, MapPin, type LucideIcon } from "lucide-react";
import { Select, SelectContent, SelectItem, SelectSeparator, SelectTrigger } from "@/components/ui/select";
import type { Sort } from "@/features/tutors/search-params";

/** The menu, group by group with a line in between. A new order is one more entry here and in SORTS. */
const GROUPS: { value: Sort; label: string; icon?: LucideIcon }[][] = [
  [
    { value: "POPULAR", label: "Phổ biến" },
    { value: "NEWEST", label: "Mới nhất" },
    { value: "EXPERIENCE", label: "Kinh nghiệm" },
  ],
  [
    { value: "RANK_DESC", label: "Hạng cao đến thấp", icon: ArrowDown },
    { value: "RANK_ASC", label: "Hạng thấp đến cao", icon: ArrowUp },
  ],
  [{ value: "NEAREST", label: "Gần nhất", icon: MapPin }],
];

/** Order of the tutor list: the button shows the current one, picking another applies at once. byDistance: there is a place to measure from. */
export function SortControl({ sort, byDistance, onChange }: { sort: Sort; byDistance: boolean; onChange: (sort: Sort) => void }) {
  return (
    <Select value={sort} onValueChange={(v) => v && onChange(v)} modal={false}>
      <SelectTrigger aria-label="Sắp xếp theo"
        className="group flex h-10 min-w-0 cursor-pointer items-center gap-2 rounded-xl border bg-card px-3 text-sm font-medium text-heading transition-colors duration-150 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring data-popup-open:bg-muted">
        <ArrowUpDown className="size-4 shrink-0 text-muted-foreground" aria-hidden />
        <span className="truncate">{GROUPS.flat().find((o) => o.value === sort)?.label}</span>
        <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform duration-150 group-data-popup-open:rotate-180" aria-hidden />
      </SelectTrigger>
      <SelectContent align="end" sideOffset={6} className="rounded-xl">
        {GROUPS.filter(([first]) => byDistance || first.value !== "NEAREST").map((group, i) => [
          i > 0 && <SelectSeparator key={i} />,
          ...group.map(({ value, label, icon: Icon }) => (
            <SelectItem key={value} value={value} className="aria-selected:bg-accent aria-selected:data-highlighted:bg-accent"
              trailing={Icon && <Icon className="size-4" aria-hidden />}>
              {label}
            </SelectItem>
          )),
        ])}
      </SelectContent>
    </Select>
  );
}
