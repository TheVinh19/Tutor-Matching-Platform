"use client";
import Link from "next/link";
import Form from "next/form";
import { BookOpen, CircleCheck, Clock, MapPin, Search, UserRound } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { NativeSelect, StatCard } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { useCatalog } from "@/features/tutors/catalog";
import { TutorCard } from "@/features/tutors/tutor-card";
import { HeroArt } from "@/features/home/hero-art";
import type { SearchPage } from "@/types/api";

const CHECKS = ["Hồ sơ gia sư đã duyệt", "Ca học 120 phút", "Theo dõi điểm số"];

/** Hero, search box, live numbers and a few tutors. One catalog and one search request feed all of it. */
export function HomeTop() {
  const { catalog, subjectLevel, area } = useCatalog();
  const { data: search, error } = useLoad<SearchPage>("/v1/tutors/search?page=0&size=4");
  const tutors = !error && search?.items.length ? search.items : null;

  return (
    <>
      <section className="relative overflow-hidden">
        <span aria-hidden className="absolute top-10 left-[-60px] size-40 rounded-full bg-pastel-1" />
        <div className="relative mx-auto grid max-w-6xl items-center gap-10 px-4 py-12 lg:grid-cols-[1.1fr_1fr] lg:py-16">
          <div>
            <h1 className="text-4xl leading-tight font-extrabold text-heading sm:text-5xl">
              Tìm gia sư phù hợp cho{" "}
              <span className="relative inline-block">
                <span aria-hidden className="absolute inset-x-[-4px] bottom-1 h-[40%] -skew-x-6 rounded-sm bg-highlight" />
                <span className="relative">mục tiêu của bạn</span>
              </span>
            </h1>
            <p className="mt-5 max-w-xl text-muted-foreground">
              Tìm gia sư theo môn và lịch học, nhận kế hoạch học cụ thể, theo dõi từng buổi và xác nhận khi hoàn thành.
            </p>
            <ul className="mt-5 flex flex-wrap gap-x-5 gap-y-2 text-sm font-medium text-heading">
              {CHECKS.map((c) => <li key={c} className="flex items-center gap-1.5"><CircleCheck className="size-4 text-success" aria-hidden /> {c}</li>)}
            </ul>
            <Form action="/tutors" className="mt-8 grid gap-3 rounded-2xl border bg-white p-3 shadow-[0_8px_24px_rgb(29_59_83/0.08)] sm:grid-cols-[1fr_1fr_auto] sm:items-end">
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

      <section aria-label="Số liệu" className="mx-auto grid max-w-6xl grid-cols-2 gap-3 px-4 lg:grid-cols-4">
        <StatCard tone={1} icon={UserRound} value={search?.total ?? "—"} label="Gia sư đã duyệt" />
        <StatCard tone={2} icon={BookOpen} value={catalog?.subjects.length ?? "—"} label="Môn học" />
        <StatCard tone={3} icon={MapPin} value={catalog?.areas.length ?? "—"} label="Khu vực học trực tiếp" />
        <StatCard tone={4} icon={Clock} value="120 phút" label="Mỗi ca học, giữ chỗ 24 giờ" />
      </section>

      {tutors && (
        <section className="mx-auto max-w-6xl px-4 pt-16">
          <div className="flex flex-wrap items-end justify-between gap-3">
            <div>
              <h2 className="text-2xl font-bold text-heading">Gia sư trên Lumi</h2>
              <p className="mt-1 text-sm text-muted-foreground">Hồ sơ đã được duyệt, sẵn sàng nhận yêu cầu học.</p>
            </div>
            <Link href="/tutors" className="text-sm font-medium text-primary hover:underline">Xem tất cả gia sư →</Link>
          </div>
          <div className="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {tutors.map((t) => <TutorCard key={t.accountId} tutor={t} subjectLevel={subjectLevel} area={area} />)}
          </div>
        </section>
      )}
    </>
  );
}
