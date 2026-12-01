"use client";
import { useState } from "react";
import { ChevronDown, Search, SlidersHorizontal } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Empty, ErrorBox, NativeSelect } from "@/components/common";
import { DAY_LABEL } from "@/config/labels";
import { DAY_END, DAY_START, SESSION, STEP, toMin, toTime } from "@/components/time-grid";
import { useLoad } from "@/hooks/use-load";
import { useCatalog } from "@/features/tutors/catalog";
import { filterLabels, type Filters, type Slot } from "@/features/tutors/filter-labels";
import type { InitialFilters } from "@/features/tutors/search-params";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
import type { SearchPage } from "@/types/api";

/** 08:00 ... 20:00 every 30 minutes: every start whose 2h session ends by 22:00. */
const START_TIMES = Array.from({ length: (DAY_END - SESSION - DAY_START) / STEP + 1 }, (_, i) => toTime(DAY_START + i * STEP));
const EMPTY: Filters = { subjects: [], level: "", ranks: [], mode: "", area: "", slots: [] };
/** The slot picker starts with one session filled in when the advanced panel opens; it filters only once applied. */
const FIRST_SLOT: Slot[] = [{ day: "1", from: "08:00" }];

function toQuery(f: Filters, page: number) {
  const q = new URLSearchParams({ page: String(page), size: "12" });
  if (f.subjects.length) q.set("subjects", f.subjects.join(","));
  if (f.ranks.length) q.set("ranks", f.ranks.join(","));
  for (const key of ["level", "mode", "area"] as const) if (f[key]) q.set(key, f[key]);
  // One day/from/to triple per session; the tutor must be free for all of them.
  for (const s of f.slots) { q.append("day", s.day); q.append("from", s.from); q.append("to", toTime(toMin(s.from) + SESSION)); }
  return q.toString();
}

function toggle(list: string[], value: string) {
  return list.includes(value) ? list.filter((x) => x !== value) : [...list, value];
}

export function TutorSearchPage({ initial }: { initial: InitialFilters }) {
  const { catalog, subject, level, subjectLevel, area } = useCatalog();
  // Filters from the URL (home page search box) apply right away.
  const [draft, setDraft] = useState<Filters>({ ...EMPTY, ...initial });
  const [applied, setApplied] = useState<Filters>({ ...EMPTY, ...initial });
  const [advanced, setAdvanced] = useState(false);
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useLoad<SearchPage>(`/v1/tutors/search?${toQuery(applied, page)}`);
  const set = (patch: Partial<Filters>) => setDraft({ ...draft, ...patch });
  const labels = filterLabels(applied, { subject, level, area: (c) => area(c) });
  const advancedCount = applied.ranks.length + (applied.area ? 1 : 0) + applied.slots.length;
  const clear = () => { setDraft({ ...EMPTY, slots: advanced ? FIRST_SLOT : [] }); setApplied(EMPTY); setPage(0); };
  const openAdvanced = () => {
    // Hidden filters must not apply silently, so the default slot row only appears once the panel is open.
    if (!advanced && draft.slots.length === 0) set({ slots: FIRST_SLOT });
    setAdvanced(!advanced);
  };

  return (
    <>
      <section className="relative mb-4 overflow-hidden rounded-2xl bg-navy px-6 py-5 text-white">
        <span aria-hidden className="absolute -top-16 -right-10 size-44 rounded-full bg-white/5" />
        <h1 className="relative text-2xl font-extrabold">Tìm gia sư</h1>
        <p className="relative mt-1 text-sm text-white/80">Chọn nhiều môn: gia sư dạy ít nhất một môn sẽ hiện ra, mỗi người một lần. Không lọc theo giá.</p>
      </section>

      <form className="grid gap-4 rounded-xl border bg-card p-4 shadow-sm" onSubmit={(e) => { e.preventDefault(); setPage(0); setApplied(draft); }}>
        <fieldset className="grid gap-1.5">
          <legend className="mb-1 text-sm font-medium">Môn học</legend>
          <div className="flex flex-wrap gap-1.5">
            {catalog?.subjects.map((s) => (
              <Button key={s.code} type="button" size="sm" aria-pressed={draft.subjects.includes(s.code)}
                variant={draft.subjects.includes(s.code) ? "default" : "outline"}
                onClick={() => set({ subjects: toggle(draft.subjects, s.code) })}>
                {s.name}
              </Button>
            ))}
          </div>
        </fieldset>
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[1fr_1fr_auto_auto] lg:items-end">
          <div className="grid gap-1.5">
            <Label htmlFor="level">Cấp học</Label>
            <NativeSelect id="level" value={draft.level} onChange={(e) => set({ level: e.target.value })}>
              <option value="">Tất cả</option>
              {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
            </NativeSelect>
          </div>
          <div className="grid gap-1.5">
            <Label htmlFor="mode">Hình thức</Label>
            <NativeSelect id="mode" value={draft.mode} onChange={(e) => set({ mode: e.target.value })}>
              <option value="">Tất cả</option>
              <option value="ONLINE">Online</option>
              <option value="OFFLINE">Trực tiếp</option>
            </NativeSelect>
          </div>
          <Button type="button" variant="outline" aria-expanded={advanced} aria-controls="advanced-filters" onClick={openAdvanced}>
            <SlidersHorizontal aria-hidden /> Lọc nâng cao{advancedCount > 0 && ` (${advancedCount})`}
            <ChevronDown className={advanced ? "rotate-180 transition" : "transition"} aria-hidden />
          </Button>
          <Button type="submit" size="lg"><Search aria-hidden /> Tìm gia sư</Button>
        </div>

        {advanced && (
          <div id="advanced-filters" className="grid gap-4 border-t pt-4 md:grid-cols-[auto_1fr_1.4fr]">
            <fieldset className="grid content-start gap-1.5">
              <legend className="mb-1 text-sm font-medium">Hạng</legend>
              <div className="flex gap-1.5">
                {["1", "2", "3"].map((r) => (
                  <Button key={r} type="button" size="sm" aria-pressed={draft.ranks.includes(r)}
                    variant={draft.ranks.includes(r) ? "default" : "outline"} onClick={() => set({ ranks: toggle(draft.ranks, r) })}>
                    Hạng {r}
                  </Button>
                ))}
              </div>
            </fieldset>
            <div className="grid content-start gap-1.5">
              <Label htmlFor="area">Địa bàn (học trực tiếp)</Label>
              <NativeSelect id="area" value={draft.area} onChange={(e) => set({ area: e.target.value })}>
                <option value="">Tất cả</option>
                {catalog?.areas.map((a) => <option key={a.code} value={a.code}>{a.name}, {a.province}</option>)}
              </NativeSelect>
            </div>
            <fieldset className="grid content-start gap-1.5">
              <legend className="mb-1 text-sm font-medium">Buổi muốn học (2 tiếng)</legend>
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
                    <Button type="button" size="sm" variant="ghost" aria-label={`Bỏ buổi ${i + 1}`}
                      onClick={() => set({ slots: draft.slots.filter((_, j) => j !== i) })}>✕</Button>
                  </div>
                );
              })}
              {draft.slots.length < 7 && (
                <Button type="button" size="sm" variant="outline" className="w-fit"
                  onClick={() => {
                    // Next unused day after the last pick, same start time, to make "T2, T3, T4 at 18:00" two clicks.
                    const last = draft.slots.at(-1);
                    const used = draft.slots.map((s) => s.day);
                    const day = [1, 2, 3, 4, 5, 6, 7].map((d) => ((Number(last?.day ?? 0) + d - 1) % 7) + 1).find((d) => !used.includes(String(d))) ?? 1;
                    set({ slots: [...draft.slots, { day: String(day), from: last?.from ?? "08:00" }] });
                  }}>
                  + Thêm buổi
                </Button>
              )}
              <p className="text-xs text-muted-foreground">Chỉ hiện gia sư có lịch rảnh trùm trọn tất cả các buổi đã chọn.</p>
            </fieldset>
          </div>
        )}
      </form>

      <section aria-live="polite" aria-busy={loading} className="mt-6 grid content-start gap-4">
        <div className="flex flex-wrap items-center gap-2">
          <p className="text-sm font-semibold text-heading">{data ? `${data.total} gia sư phù hợp` : loading ? "Đang tìm…" : ""}</p>
          {labels.map((l) => <span key={l} className="rounded-full bg-accent px-2.5 py-0.5 text-xs font-medium text-primary">{l}</span>)}
          {labels.length > 0 && <button type="button" onClick={clear} className="text-xs font-medium text-muted-foreground underline-offset-2 hover:text-primary hover:underline">Xóa lọc</button>}
        </div>
        <ErrorBox error={error} onRetry={() => void reload()} />
        {!data && loading && (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">{Array.from({ length: 6 }, (_, i) => <TutorCardSkeleton key={i} />)}</div>
        )}
        {!loading && !error && data?.items.length === 0 && (
          <Empty>
            Không có gia sư phù hợp.{" "}
            {labels.length > 0 && <button type="button" onClick={clear} className="font-medium text-primary hover:underline">Xóa bộ lọc</button>}
          </Empty>
        )}
        {data && data.items.length > 0 && (
          <div className={`grid gap-4 sm:grid-cols-2 lg:grid-cols-3 ${loading ? "opacity-60" : ""}`}>
            {data.items.map((t) => <TutorCard key={t.accountId} tutor={t} subjectLevel={subjectLevel} area={area} />)}
          </div>
        )}
        {data && data.total > data.size && (
          <div className="flex items-center justify-center gap-3">
            <Button variant="outline" size="sm" disabled={page === 0} onClick={() => setPage(page - 1)}>Trước</Button>
            <span className="text-sm">Trang {page + 1}/{Math.ceil(data.total / data.size)}</span>
            <Button variant="outline" size="sm" disabled={(page + 1) * data.size >= data.total} onClick={() => setPage(page + 1)}>Sau</Button>
          </div>
        )}
      </section>
    </>
  );
}
