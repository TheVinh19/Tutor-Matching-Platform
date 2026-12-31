"use client";
import Link from "next/link";
import Form from "next/form";
import {
  Atom, BookOpen, Calculator, CircleCheck, Clock, Dna, FlaskConical, Globe, Landmark, Languages, MapPin, PenLine, Search, UserRound, type LucideIcon,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { NativeSelect, Skeleton, StatCard } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { RADIUS } from "@/features/places/place";
import { useCatalog } from "@/features/tutors/catalog";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
import { HeroArt } from "@/features/home/hero-art";
import { SectionHeading } from "@/features/home/section-heading";
import type { SearchPage } from "@/types/api";

const CHECKS = ["Hồ sơ gia sư đã duyệt", "Ca học 120 phút", "Theo dõi điểm số"];
/** Icons for the catalog's subject codes; unknown codes fall back to a book. */
const SUBJECT_ICON: Record<string, LucideIcon> = {
  TOAN: Calculator, ANH: Languages, LY: Atom, HOA: FlaskConical, SINH: Dna, VAN: PenLine, SU: Landmark, DIA: Globe,
};
// Static class names: Tailwind cannot see classes built at runtime.
const TILE = ["bg-pastel-1", "bg-pastel-2", "bg-pastel-3", "bg-pastel-4"];

/** Hero, search box, live numbers, subjects and a few tutors. One catalog and one search request feed all of it. */
export function HomeTop() {
  const { catalog, subjectLevel, loading: catalogLoading, error: catalogError, reload: reloadCatalog } = useCatalog();
  const { data: search, error, loading, reload } = useLoad<SearchPage>("/v1/tutors/search?page=0&size=4");
  const tutors = !error && search?.items.length ? search.items : null;
  const failed = !!error || !!catalogError;
  // Loading shows a placeholder, a failed load shows "—" plus the retry notice below.
  const num = (value: number | undefined, busy: boolean) => value ?? (busy ? <Skeleton className="h-8 w-14" /> : "—");

  return (
    <>
      <section className="relative overflow-hidden bg-linear-to-b from-accent/70 via-white to-white">
        <span aria-hidden className="absolute inset-0 bg-[radial-gradient(var(--border)_1px,transparent_1px)] [background-size:22px_22px] [mask-image:linear-gradient(to_bottom,black,transparent_70%)]" />
        <span aria-hidden className="absolute top-16 -left-16 size-44 rounded-full bg-pastel-1" />
        <span aria-hidden className="absolute -top-10 right-1/3 size-24 rounded-full border-8 border-highlight/40" />
        <div className="relative mx-auto grid max-w-6xl items-center gap-10 px-4 py-12 lg:grid-cols-[1.1fr_1fr] lg:py-20">
          <div>
            <p className="inline-flex items-center gap-2 rounded-full bg-white px-3 py-1 text-xs font-semibold text-primary shadow-sm">
              <span className="size-1.5 rounded-full bg-primary" aria-hidden /> Nền tảng kết nối gia sư
            </p>
            <h1 className="mt-4 text-4xl leading-tight font-extrabold text-heading sm:text-5xl">
              Tìm gia sư phù hợp cho{" "}
              <span className="relative inline-block">
                <span aria-hidden className="absolute inset-x-[-4px] bottom-1 h-[40%] -skew-x-6 rounded-sm bg-highlight" />
                <span className="relative">mục tiêu của bạn</span>
              </span>
            </h1>
            <p className="mt-5 max-w-xl text-lg text-muted-foreground">
              Tìm gia sư theo môn và lịch học, nhận kế hoạch học cụ thể, theo dõi từng buổi và xác nhận khi hoàn thành.
            </p>
            <ul className="mt-5 flex flex-wrap gap-x-5 gap-y-2 text-sm font-medium text-heading">
              {CHECKS.map((c) => <li key={c} className="flex items-center gap-1.5"><CircleCheck className="size-4 text-success" aria-hidden /> {c}</li>)}
            </ul>
            <Form action="/tutors" className="mt-8 grid gap-3 rounded-2xl border bg-white p-3 shadow-[0_12px_32px_rgb(29_59_83/0.10)] sm:grid-cols-[1fr_1fr_auto] sm:items-end">
              <div className="grid gap-1.5">
                <Label htmlFor="hero-subject" className="text-xs text-muted-foreground">Môn học</Label>
                <NativeSelect id="hero-subject" name="subjects" defaultValue="">
                  <option value="">Tất cả môn</option>
                  {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
                </NativeSelect>
              </div>
              <div className="grid gap-1.5">
                <Label htmlFor="hero-mode" className="text-xs text-muted-foreground">Hình thức</Label>
                <NativeSelect id="hero-mode" name="mode" defaultValue="">
                  <option value="">Tất cả</option>
                  <option value="ONLINE">Online</option>
                  <option value="OFFLINE">Trực tiếp</option>
                </NativeSelect>
              </div>
              <Button type="submit" size="lg"><Search aria-hidden /> Tìm gia sư</Button>
            </Form>
          </div>
          <div className="hidden lg:block"><HeroArt /></div>
        </div>
      </section>

      <section aria-label="Số liệu" className="relative mx-auto grid max-w-6xl grid-cols-2 gap-3 px-4 lg:-mt-6 lg:grid-cols-4">
        <StatCard tone={1} icon={UserRound} value={num(search?.total, loading)} label="Gia sư đã duyệt" />
        <StatCard tone={2} icon={BookOpen} value={num(catalog?.subjects.length, catalogLoading)} label="Môn học" />
        <StatCard tone={3} icon={MapPin} value={`${RADIUS.min}–${RADIUS.max} km`} label="Bán kính gia sư tới dạy trực tiếp" />
        <StatCard tone={4} icon={Clock} value="120 phút" label="Mỗi ca học, giữ chỗ 24 giờ" />
      </section>

      {failed && (
        <div role="status" className="mx-auto mt-4 flex max-w-6xl flex-wrap items-center gap-3 px-4 text-sm text-muted-foreground">
          Chưa tải được dữ liệu gia sư, có thể máy chủ đang khởi động.
          <Button size="sm" variant="outline" onClick={() => { void reload(); void reloadCatalog(); }}>Thử lại</Button>
        </div>
      )}

      {!catalog && catalogLoading && (
        <div className="mx-auto mt-20 grid max-w-6xl grid-cols-2 gap-4 px-4 sm:grid-cols-4">
          <p role="status" className="sr-only">Đang tải môn học…</p>
          {Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-20 rounded-xl" />)}
        </div>
      )}

      {!!catalog?.subjects.length && (
        <section className="mx-auto max-w-6xl px-4 pt-20">
          <SectionHeading eyebrow="Môn học" title="Chọn môn bạn muốn học">Bấm vào một môn để xem gia sư đang dạy môn đó.</SectionHeading>
          <div className="mt-10 grid grid-cols-2 gap-4 sm:grid-cols-4">
            {catalog.subjects.map((s, i) => {
              const Icon = SUBJECT_ICON[s.code] ?? BookOpen;
              return (
                <Link key={s.code} href={`/tutors?subjects=${s.code}`}
                  className="group flex items-center gap-3 rounded-xl border bg-card p-4 transition hover:-translate-y-0.5 hover:border-primary/40 hover:shadow-md focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
                  <span className={`flex size-12 shrink-0 items-center justify-center rounded-xl text-primary ${TILE[i % TILE.length]}`}><Icon className="size-6" aria-hidden /></span>
                  <span className="grid">
                    <span className="font-semibold text-heading group-hover:text-primary">{s.name}</span>
                    <span className="text-xs text-muted-foreground">Xem gia sư →</span>
                  </span>
                </Link>
              );
            })}
          </div>
        </section>
      )}

      {!search && loading && (
        <div className="mx-auto mt-20 grid max-w-6xl gap-4 px-4 sm:grid-cols-2 lg:grid-cols-4">
          {Array.from({ length: 4 }, (_, i) => <TutorCardSkeleton key={i} />)}
        </div>
      )}

      {tutors && (
        <section className="mx-auto max-w-6xl px-4 pt-20">
          <SectionHeading eyebrow="Gia sư" title="Gia sư trên Lumi">Hồ sơ đã được duyệt, sẵn sàng nhận yêu cầu học.</SectionHeading>
          <div className="mt-10 flex flex-wrap justify-center gap-4">
            {tutors.map((t) => (
              <div key={t.accountId} className="w-full sm:w-[calc(50%-0.5rem)] lg:w-[calc(25%-0.75rem)]">
                <TutorCard tutor={t} subjectLevel={subjectLevel} />
              </div>
            ))}
          </div>
          <p className="mt-6 text-center"><Link href="/tutors" className="text-sm font-semibold text-primary hover:underline">Xem tất cả gia sư →</Link></p>
        </section>
      )}
    </>
  );
}
