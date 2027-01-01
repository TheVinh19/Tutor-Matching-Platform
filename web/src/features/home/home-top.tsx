"use client";
import { useState } from "react";
import Image from "next/image";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { useCatalog } from "@/features/tutors/catalog";
import { SearchBar } from "@/features/tutors/search-bar";
import { DEFAULT_SORT, NO_FILTERS, searchQuery } from "@/features/tutors/search-params";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
import { SectionHeading } from "@/features/home/section-heading";
import type { SearchPage } from "@/types/api";
import hero from "./hero.jpg"; // source and licence: docs/design/hero-photo.md

/** Hero, search bar, subjects and a few tutors. One catalog and one search request feed all of it. */
export function HomeTop() {
  const router = useRouter();
  const { catalog, subjectLevel, loading: catalogLoading, error: catalogError, reload: reloadCatalog } = useCatalog();
  const { data: search, error, loading, reload } = useLoad<SearchPage>("/v1/tutors/search?page=0&size=4");
  const [filters, setFilters] = useState(NO_FILTERS);
  const tutors = !error && search?.items.length ? search.items : null;

  return (
    <>
      <section className="bg-cream">
        {/* On a phone the search comes before the photo, so it is there without scrolling. */}
        <div className="mx-auto grid max-w-6xl items-center gap-x-12 gap-y-6 px-4 pt-8 pb-10 lg:grid-cols-[1.1fr_1fr] lg:gap-y-10 lg:pt-14 lg:pb-16">
          <div>
            <h1 className="font-serif text-4xl leading-[1.15] font-semibold text-balance text-heading sm:text-5xl lg:text-6xl lg:leading-[1.1]">
              Tìm gia sư phù hợp cho <em className="inline-block text-primary">mục tiêu của bạn</em>
            </h1>
            <p className="mt-4 max-w-lg text-base text-muted-foreground lg:text-lg">Chọn môn và lịch học, gửi yêu cầu, rồi theo dõi từng buổi tới khi hoàn thành.</p>
          </div>
          <div className="min-w-0 lg:col-span-2 lg:row-start-2">
            <form onSubmit={(e) => {
              e.preventDefault();
              const query = searchQuery({ filters, sort: DEFAULT_SORT, page: 0 }).toString();
              router.push(query ? `/tutors?${query}` : "/tutors");
            }}>
              <SearchBar value={filters} catalog={catalog} onChange={(patch) => setFilters({ ...filters, ...patch })} />
            </form>
            <nav aria-label="Xem gia sư theo môn" className="mt-4 flex min-h-10 flex-wrap items-center gap-2">
              {catalog?.subjects.map((s) => (
                <Link key={s.code} href={`/tutors?subjects=${s.code}`}
                  className="flex h-10 items-center rounded-full border bg-card px-4 text-sm font-medium text-heading transition-colors duration-150 outline-none hover:border-primary/40 hover:text-primary focus-visible:ring-2 focus-visible:ring-ring">{s.name}</Link>
              ))}
              {!catalog && catalogLoading && Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-10 w-20 rounded-full" />)}
            </nav>
            {(error || catalogError) && !loading && !catalogLoading && (
              <div role="status" className="mt-4 flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
                Chưa tải được dữ liệu gia sư, có thể máy chủ đang khởi động.
                <Button size="sm" variant="outline" onClick={() => { void reload(); void reloadCatalog(); }}>Thử lại</Button>
              </div>
            )}
          </div>
          <Image src={hero} alt="Một người lớn ngồi cạnh, hướng dẫn một bạn nhỏ vẽ ở bàn trong nhà" preload placeholder="blur" sizes="(min-width: 1152px) 510px, (min-width: 1024px) 45vw, 100vw"
            className="aspect-16/10 w-full rounded-2xl object-cover object-[50%_35%] lg:col-start-2 lg:row-start-1 lg:aspect-4/3" />
        </div>
      </section>

      {(tutors || loading) && (
        <section className="mx-auto max-w-6xl px-4 pt-16">
          <SectionHeading title="Gia sư đang nhận học viên">
            {search && catalog ? `${search.total} gia sư, ${catalog.subjects.length} môn học. Hồ sơ nào cũng được Lumi duyệt trước khi hiện ra.` : "Hồ sơ nào cũng được Lumi duyệt trước khi hiện ra."}
          </SectionHeading>
          {!tutors && <p role="status" className="sr-only">Đang tải gia sư…</p>}
          <div className="mt-8 grid grid-cols-[minmax(0,1fr)] gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {tutors ? tutors.map((t) => <TutorCard key={t.accountId} tutor={t} subjectLevel={subjectLevel} />)
              : Array.from({ length: 4 }, (_, i) => <TutorCardSkeleton key={i} />)}
          </div>
          <p className="mt-6"><Link href="/tutors" className="max-md:tap text-sm font-semibold text-primary hover:underline">Xem tất cả gia sư</Link></p>
        </section>
      )}
    </>
  );
}
