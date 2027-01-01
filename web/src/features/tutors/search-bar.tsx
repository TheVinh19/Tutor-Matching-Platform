"use client";
import { useId } from "react";
import { BookOpen, ChevronDown, GraduationCap, Laptop, Search, type LucideIcon } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger } from "@/components/ui/select";
import type { Filters } from "@/features/tutors/filter-labels";
import { cn } from "@/lib/utils";
import type { Catalog } from "@/types/api";

const MODES = [{ code: "ONLINE", name: "Online" }, { code: "OFFLINE", name: "Trực tiếp" }];

/** One borderless part of the search bar: the whole area opens the list. */
function BarField({ icon: Icon, label, text, muted, compact, className, children, ...select }: {
  icon: LucideIcon; label: string; text: string; muted?: boolean; compact?: boolean; className?: string; children: React.ReactNode;
} & ({ multiple: true; value: string[]; onValueChange: (v: string[]) => void } | { multiple?: false; value: string; onValueChange: (v: string | null) => void })) {
  const id = useId();
  const trigger = (
    <SelectTrigger aria-labelledby={`${id} ${id}-value`}
      className={cn("group relative flex min-w-0 items-center rounded-xl px-2.5 py-2.5 text-left transition-colors duration-150 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring data-popup-open:bg-muted sm:gap-3 sm:px-5 lg:rounded-full", compact ? "gap-1" : "gap-3", className)}>
      <Icon className={cn("size-5 shrink-0 text-muted-foreground", compact && "hidden sm:block")} aria-hidden />
      <span className="grid min-w-0 flex-1 gap-0.5">
        <span id={id} className="text-xs text-muted-foreground">{label}</span>
        <span id={`${id}-value`} className={cn("truncate text-sm", muted ? "text-muted-foreground" : "font-semibold text-heading")}>{text}</span>
      </span>
      <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform duration-150 group-data-popup-open:rotate-180" aria-hidden />
    </SelectTrigger>
  );
  const list = <SelectContent>{children}</SelectContent>;
  return select.multiple
    ? <Select multiple modal={false} value={select.value} onValueChange={select.onValueChange}>{trigger}{list}</Select>
    : <Select modal={false} value={select.value} onValueChange={select.onValueChange}>{trigger}{list}</Select>;
}

/** Subject, level and mode in one white pill with the submit button, for the home page and /tutors. Put it in a form; the caller keeps the choices. */
export function SearchBar({ value, catalog, onChange }: { value: Pick<Filters, "subjects" | "level" | "mode">; catalog: Catalog | null; onChange: (patch: Partial<Filters>) => void }) {
  const nameOf = (list: { code: string; name: string }[] | undefined, code: string) => (list ? list.find((x) => x.code === code)?.name ?? code : "Đang tải…");
  const subjects = !value.subjects.length ? "Chọn môn học" : !catalog ? "Đang tải…"
    : value.subjects.slice(0, 2).map((c) => nameOf(catalog.subjects, c)).join(", ") + (value.subjects.length > 2 ? ` +${value.subjects.length - 2}` : "");
  // Thin line on the left edge of a field, shown only where fields sit side by side.
  const divider = "before:absolute before:inset-y-3 before:-left-0.5 before:w-px before:bg-border";
  return (
    <div className="grid grid-cols-[1.2fr_1fr] gap-1 rounded-2xl border bg-card p-2 text-left shadow-[0_8px_28px_rgb(29_59_83/0.10)] sm:grid-cols-[1fr_1fr_auto] lg:grid-cols-[1.5fr_1fr_1fr_auto] lg:rounded-full">
      <BarField icon={BookOpen} label="Môn học" text={subjects} muted={!value.subjects.length} className="col-span-full lg:col-span-1"
        multiple value={value.subjects} onValueChange={(v) => onChange({ subjects: v })}>
        {catalog?.subjects.map((s) => <SelectItem key={s.code} value={s.code}>{s.name}</SelectItem>)}
      </BarField>
      <BarField compact icon={GraduationCap} label="Cấp học" text={value.level ? nameOf(catalog?.levels, value.level) : "Tất cả"} className={cn("before:hidden lg:before:block", divider)}
        value={value.level} onValueChange={(v) => onChange({ level: v ?? "" })}>
        <SelectItem value="">Tất cả</SelectItem>
        {catalog?.levels.map((l) => <SelectItem key={l.code} value={l.code}>{l.name}</SelectItem>)}
      </BarField>
      <BarField compact icon={Laptop} label="Hình thức" text={value.mode ? nameOf(MODES, value.mode) : "Tất cả"} className={divider}
        value={value.mode} onValueChange={(v) => onChange({ mode: v ?? "" })}>
        <SelectItem value="">Tất cả</SelectItem>
        {MODES.map((m) => <SelectItem key={m.code} value={m.code}>{m.name}</SelectItem>)}
      </BarField>
      <Button type="submit" className="col-span-full h-12 gap-2 rounded-xl px-6 text-sm font-semibold sm:col-span-1 sm:h-auto lg:rounded-full"><Search aria-hidden /> Tìm gia sư</Button>
    </div>
  );
}
