"use client";
import { useId, useState } from "react";
import { BookOpen, ChevronDown, GraduationCap, Laptop, MapPin, Plus, Search, SlidersHorizontal, X, type LucideIcon } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger } from "@/components/ui/select";
import { NativeSelect, Skeleton } from "@/components/common";
import { DAY_END, DAY_START, SESSION, STEP, toMin, toTime } from "@/components/time-grid";
import { DAY_LABEL } from "@/config/labels";
import { placeName, type Place } from "@/features/places/place";
import { StudyPlaceButton } from "@/features/places/study-place-button";
import type { Filters, Slot } from "@/features/tutors/filter-labels";
import { DEFAULT_SORT, NO_FILTERS, searchQuery, usesPlace } from "@/features/tutors/search-params";
import { cn } from "@/lib/utils";
import type { Catalog } from "@/types/api";

/** 08:00 ... 20:00 every 30 minutes: every start whose 2h session ends by 22:00. */
const START_TIMES = Array.from({ length: (DAY_END - SESSION - DAY_START) / STEP + 1 }, (_, i) => toTime(DAY_START + i * STEP));
/** Quick picks, in this order; names come from the catalog and a code it no longer has is left out. */
const QUICK_SUBJECTS = ["TOAN", "ANH", "VAN", "LY", "HOA"];
const MODES = [{ code: "ONLINE", name: "Online" }, { code: "OFFLINE", name: "Trực tiếp" }];

function toggle(list: string[], value: string) {
  return list.includes(value) ? list.filter((x) => x !== value) : [...list, value];
}

/** One borderless part of the search bar: the whole area opens the list. */
function BarField({ icon: Icon, label, text, muted, compact, className, children, ...select }: {
  icon: LucideIcon; label: string; text: string; muted?: boolean; compact?: boolean; className?: string; children: React.ReactNode;
} & ({ multiple: true; value: string[]; onValueChange: (v: string[]) => void } | { multiple?: false; value: string; onValueChange: (v: string | null) => void })) {
  const id = useId();
  const trigger = (
    <SelectTrigger aria-labelledby={id}
      className={cn("group relative flex min-w-0 items-center rounded-xl px-2.5 py-2.5 text-left transition-colors duration-150 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring data-popup-open:bg-muted sm:gap-3 sm:px-4", compact ? "gap-1" : "gap-3", className)}>
      <Icon className={cn("size-5 shrink-0 text-muted-foreground", compact && "hidden sm:block")} aria-hidden />
      <span className="grid min-w-0 flex-1 gap-0.5">
        <span id={id} className="text-xs text-muted-foreground">{label}</span>
        <span className={cn("truncate text-sm", muted ? "text-muted-foreground" : "font-semibold text-heading")}>{text}</span>
      </span>
      <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform duration-150 group-data-popup-open:rotate-180" aria-hidden />
    </SelectTrigger>
  );
  const list = <SelectContent>{children}</SelectContent>;
  return select.multiple
    ? <Select multiple modal={false} value={select.value} onValueChange={select.onValueChange}>{trigger}{list}</Select>
    : <Select modal={false} value={select.value} onValueChange={select.onValueChange}>{trigger}{list}</Select>;
}

function Chip({ on, ...props }: { on: boolean } & React.ComponentProps<"button">) {
  return (
    <button type="button" aria-pressed={on} {...props}
      className={cn("h-10 shrink-0 rounded-full px-4 text-sm font-medium whitespace-nowrap transition-colors duration-150 outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset sm:h-9",
        on ? "bg-accent text-primary" : "bg-muted text-heading hover:bg-border")} />
  );
}

/** Search bar, quick subjects and advanced filters. Choices are a draft until submitted; the draft follows the applied filters (back, clear, a new link). */
export function SearchForm({ applied, catalog, place, onSearch }: { applied: Filters; catalog: Catalog | null; place: Place | null; onSearch: (f: Filters) => void }) {
  const [draft, setDraft] = useState(applied);
  const [advanced, setAdvanced] = useState(false);
  const key = searchQuery({ filters: applied, sort: DEFAULT_SORT, page: 0 }).toString();
  const [seen, setSeen] = useState(key);
  if (seen !== key) { setSeen(key); setDraft(applied); }

  const set = (patch: Partial<Filters>) => setDraft({ ...draft, ...patch });
  const advancedCount = applied.ranks.length + applied.slots.length + (applied.budget ? 1 : 0) + (applied.modeFlexible ? 1 : 0);
  const nameOf = (list: { code: string; name: string }[] | undefined, code: string) => (list ? list.find((x) => x.code === code)?.name ?? code : "Đang tải…");
  const subjectText = !draft.subjects.length ? "Chọn môn học" : !catalog ? "Đang tải…"
    : draft.subjects.slice(0, 2).map((c) => nameOf(catalog.subjects, c)).join(", ") + (draft.subjects.length > 2 ? ` +${draft.subjects.length - 2}` : "");
  const quick = QUICK_SUBJECTS.flatMap((code) => catalog?.subjects.find((s) => s.code === code) ?? []);
  // Thin line on the left edge of a field, shown only where fields sit side by side.
  const divider = "before:absolute before:inset-y-3 before:-left-0.5 before:w-px before:bg-border";

  const addSlot = () => {
    // Next unused day after the last pick, same start time, to make "T2, T3, T4 at 18:00" two clicks.
    const last = draft.slots.at(-1);
    const used = draft.slots.map((s) => s.day);
    const day = [1, 2, 3, 4, 5, 6, 7].map((d) => ((Number(last?.day ?? 0) + d - 1) % 7) + 1).find((d) => !used.includes(String(d))) ?? 1;
    set({ slots: [...draft.slots, { day: String(day), from: last?.from ?? "08:00" }] });
  };

  return (
    <form onSubmit={(e) => { e.preventDefault(); onSearch(draft); }}>
      <div className="grid grid-cols-[1.2fr_1fr] gap-1 rounded-2xl border bg-card p-2 shadow-[0_4px_20px_rgb(29_59_83/0.07)] sm:grid-cols-[1fr_1fr_auto] lg:grid-cols-[1.7fr_1fr_1fr_auto]">
        <BarField icon={BookOpen} label="Môn học" text={subjectText} muted={!draft.subjects.length} className="col-span-full lg:col-span-1"
          multiple value={draft.subjects} onValueChange={(v) => set({ subjects: v })}>
          {catalog?.subjects.map((s) => <SelectItem key={s.code} value={s.code}>{s.name}</SelectItem>)}
        </BarField>
        <BarField compact icon={GraduationCap} label="Cấp học" text={draft.level ? nameOf(catalog?.levels, draft.level) : "Tất cả"} className={cn("lg:before:block before:hidden", divider)}
          value={draft.level} onValueChange={(v) => set({ level: v ?? "" })}>
          <SelectItem value="">Tất cả</SelectItem>
          {catalog?.levels.map((l) => <SelectItem key={l.code} value={l.code}>{l.name}</SelectItem>)}
        </BarField>
        <BarField compact icon={Laptop} label="Hình thức" text={draft.mode ? nameOf(MODES, draft.mode) : "Tất cả"} className={divider}
          value={draft.mode} onValueChange={(v) => set({ mode: v ?? "" })}>
          <SelectItem value="">Tất cả</SelectItem>
          {MODES.map((m) => <SelectItem key={m.code} value={m.code}>{m.name}</SelectItem>)}
        </BarField>
        <Button type="submit" className="col-span-full h-12 gap-2 rounded-xl px-6 text-sm font-semibold sm:col-span-1 sm:h-auto"><Search aria-hidden /> Tìm gia sư</Button>
      </div>

      {usesPlace(draft) && (
        <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-2 rounded-xl border bg-card px-4 py-2.5 text-sm">
          <MapPin className="size-5 shrink-0 text-muted-foreground" aria-hidden />
          <span className="min-w-0 flex-1 basis-48"><span className="block text-xs text-muted-foreground">Địa điểm học</span>
            <span className={cn("wrap-anywhere", place ? "font-semibold text-heading" : "text-muted-foreground")}>{place ? placeName(place) : "Chưa chọn"}</span></span>
          {/* Applied at once with the rest of the form: the place is not part of the draft. */}
          <StudyPlaceButton place={place} onPicked={() => onSearch(draft)} />
        </div>
      )}

      <div className="mt-4 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div role="group" aria-label="Môn học phổ biến" className="-mx-4 flex items-center gap-2 overflow-x-auto px-4 [scrollbar-width:none] sm:mx-0 sm:px-0">
          <span className="shrink-0 text-sm text-muted-foreground">Phổ biến</span>
          {!catalog && QUICK_SUBJECTS.map((c) => <Skeleton key={c} className="h-10 w-20 shrink-0 rounded-full sm:h-9" />)}
          {quick.map((s) => (
            <Chip key={s.code} on={draft.subjects.includes(s.code)} onClick={() => set({ subjects: toggle(draft.subjects, s.code) })}>{s.name}</Chip>
          ))}
        </div>
        <Button type="button" variant="ghost" className="-ml-3 h-10 w-fit gap-2 sm:ml-0 sm:h-9" aria-expanded={advanced} aria-controls="advanced-filters" onClick={() => setAdvanced(!advanced)}>
          <SlidersHorizontal aria-hidden /> Lọc nâng cao
          {advancedCount > 0 && <span className="flex size-5 items-center justify-center rounded-full bg-primary text-xs font-semibold text-white" aria-label={`${advancedCount} điều kiện đang áp dụng`}>{advancedCount}</span>}
          <ChevronDown className={cn("transition-transform duration-150", advanced && "rotate-180")} aria-hidden />
        </Button>
      </div>

      {advanced && (
        <div id="advanced-filters" className="mt-3 animate-in rounded-2xl border bg-card p-4 duration-150 fade-in-0 slide-in-from-top-1 motion-reduce:animate-none sm:p-5">
          <div className="grid gap-6 md:grid-cols-2 lg:grid-cols-[auto_1fr_1.4fr] lg:gap-8">
            <fieldset>
              <legend className="mb-2 text-sm font-medium">Hạng</legend>
              <div className="flex gap-2">
                {["1", "2", "3"].map((r) => <Chip key={r} on={draft.ranks.includes(r)} onClick={() => set({ ranks: toggle(draft.ranks, r) })}>Hạng {r}</Chip>)}
              </div>
            </fieldset>
            <div>
              <Label htmlFor="budget" className="mb-2 leading-5">Ngân sách mỗi buổi (chỉ dùng để gợi ý, không lọc)</Label>
              <Input id="budget" inputMode="numeric" autoComplete="off" placeholder="Ví dụ 300.000" maxLength={11}
                value={draft.budget && Number(draft.budget).toLocaleString("vi-VN")}
                onChange={(e) => set({ budget: e.target.value.replace(/\D/g, "").replace(/^0+/, "").slice(0, 9) })} />
              {draft.mode && (
                <label className="mt-3 flex min-h-9 items-center gap-2 text-sm">
                  <input type="checkbox" className="size-4 shrink-0 accent-primary" checked={draft.modeFlexible} onChange={(e) => set({ modeFlexible: e.target.checked })} />
                  Gợi ý cả gia sư dạy {draft.mode === "ONLINE" ? "trực tiếp" : "online"}
                </label>
              )}
            </div>
            <fieldset className="md:col-span-2 lg:col-span-1">
              <legend className="mb-2 text-sm font-medium">Buổi muốn học (2 tiếng)</legend>
              <div className="grid gap-2">
                {draft.slots.map((s, i) => {
                  const patch = (p: Partial<Slot>) => set({ slots: draft.slots.map((x, j) => (j === i ? { ...x, ...p } : x)) });
                  return (
                    <div key={i} className="grid grid-cols-[1fr_1fr_auto] gap-2">
                      <NativeSelect aria-label={`Thứ buổi ${i + 1}`} value={s.day} onChange={(e) => patch({ day: e.target.value })}>
                        {DAY_LABEL.slice(1).map((d, k) => <option key={d} value={k + 1}>{d}</option>)}
                      </NativeSelect>
                      <NativeSelect aria-label={`Giờ bắt đầu buổi ${i + 1}`} value={s.from} onChange={(e) => patch({ from: e.target.value })}>
                        {START_TIMES.map((t) => <option key={t} value={t}>{t}–{toTime(toMin(t) + SESSION)}</option>)}
                      </NativeSelect>
                      <Button type="button" variant="ghost" size="icon-lg" aria-label={`Bỏ buổi ${i + 1}`}
                        onClick={() => set({ slots: draft.slots.filter((_, j) => j !== i) })}><X aria-hidden /></Button>
                    </div>
                  );
                })}
                {draft.slots.length < 7 && <Button type="button" variant="outline" className="w-fit" onClick={addSlot}><Plus aria-hidden /> Thêm buổi</Button>}
                <p className="text-xs text-muted-foreground">Danh sách chỉ hiện gia sư có lịch rảnh trùm trọn các buổi đã chọn. Phần gợi ý gồm cả người rảnh từ một nửa số buổi.</p>
              </div>
            </fieldset>
          </div>
          <div className="mt-5 flex justify-end gap-2 border-t pt-4">
            <Button type="button" variant="ghost" onClick={() => set({ ranks: NO_FILTERS.ranks, slots: NO_FILTERS.slots, budget: NO_FILTERS.budget, modeFlexible: NO_FILTERS.modeFlexible })}>Bỏ chọn</Button>
            <Button type="submit" variant="outline">Áp dụng</Button>
          </div>
        </div>
      )}
    </form>
  );
}
