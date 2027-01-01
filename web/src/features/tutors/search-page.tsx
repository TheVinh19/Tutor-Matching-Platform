"use client";
import { useRef } from "react";
import { useSearchParams } from "next/navigation";
import { MapPin, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Empty, ErrorBox, Skeleton } from "@/components/common";
import { SESSION, toMin, toTime } from "@/components/time-grid";
import { useLoad } from "@/hooks/use-load";
import type { Point } from "@/features/places/place";
import { StudyPlaceButton } from "@/features/places/study-place-button";
import { useStudyPlace } from "@/features/places/study-place";
import { useCatalog } from "@/features/tutors/catalog";
import type { WantedMode } from "@/features/tutors/card-facts";
import { filterLabels, type Filters } from "@/features/tutors/filter-labels";
import { Recommendations } from "@/features/tutors/recommendations";
import { SearchForm } from "@/features/tutors/search-form";
import { listQuery, needsPlace, NO_FILTERS, parseSearch, recommendQuery, request, searchQuery, sortOf, usesPlace, type SearchState } from "@/features/tutors/search-params";
import { SortControl } from "@/features/tutors/sort-control";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
import { useListReturn } from "@/features/tutors/use-list-return";
import type { SearchPage } from "@/types/api";

function apiRequest(state: SearchState, place: Point | null) {
  const q = listQuery(state);
  // One day/from/to triple per session; the tutor must be free for all of them.
  for (const s of state.filters.slots) q.append("to", toTime(toMin(s.from) + SESSION));
  q.set("sort", sortOf(state, place)); // always sent: the API's own default is by name
  q.set("page", String(state.page));
  q.set("size", "12");
  return request("/v1/tutors/search", q.toString(), needsPlace(state.filters) ? place : null);
}

export function TutorSearchPage() {
  const { catalog, error: catalogError, reload: reloadCatalog, subject, level, subjectLevel } = useCatalog();
  // The URL holds the applied filters, order and page, so reload, sharing and back/forward need nothing else.
  const state = parseSearch(useSearchParams());
  const place = useStudyPlace();
  // In person nobody can say who would come before the learner names a place, so nothing is listed yet.
  const invite = needsPlace(state.filters) && !place;
  const { path, form } = apiRequest(state, place);
  const { data, error, loading: asking, reload } = useLoad<SearchPage>(invite ? null : path, form);
  const loading = asking && !invite;
  const go = (patch: Partial<SearchState>) => {
    const query = searchQuery({ ...state, page: 0, ...patch }).toString();
    if (query !== searchQuery(state).toString()) window.history.pushState(null, "", query ? `?${query}` : window.location.pathname);
  };
  const wanted = recommendQuery(state, place);
  const heading = useRef<HTMLHeadingElement>(null);
  /** From a button that goes away with the filter: the focus moves to the result count, which says what came of it. */
  const loosen = (filters: Filters) => { go({ filters }); heading.current?.focus({ preventScroll: true }); };
  const clear = () => loosen(NO_FILTERS);
  const labels = catalog ? filterLabels(state.filters, { subject, level }, !!place) : [];
  // After a failed load the old list belongs to other filters, so it is not shown.
  const shown = error || invite ? null : data;
  useListReturn("list", !!shown && !loading);

  return (
    <>
      <div className="relative bg-cream">
        <Doodles />
        <div className="relative mx-auto max-w-6xl px-4 pt-8 pb-6 lg:pt-14 lg:pb-8">
          <h1 className="text-center font-serif text-3xl font-semibold text-balance text-heading sm:text-5xl">Bạn đang tìm <em className="inline-block text-primary">gia sư môn gì?</em></h1>
          <p className="mx-auto mt-3 mb-6 max-w-xl text-center text-sm text-muted-foreground lg:mb-8">Chọn một hoặc nhiều môn, gia sư dạy ít nhất một môn sẽ hiện ra. Không lọc theo giá.</p>
          <SearchForm applied={state.filters} catalog={catalog} place={place} onSearch={(filters) => go({ filters })} />
        </div>
      </div>
      <div className="mx-auto max-w-6xl px-4 pb-12">
      {catalogError && <div className="mt-4"><ErrorBox error={catalogError} onRetry={() => void reloadCatalog()} /></div>}

      {/* key: cards of the previous need would sit under the new budget while loading. */}
      {wanted && <Recommendations key={wanted} query={wanted} place={usesPlace(state.filters) ? place : null} filters={state.filters} subjectLevel={subjectLevel} />}

      <section aria-label="Kết quả" aria-busy={loading} className="mt-8 grid grid-cols-[minmax(0,1fr)] content-start gap-4">
        <div className="flex min-h-14 flex-wrap items-center justify-between gap-3 border-b pb-3">
          <h2 ref={heading} tabIndex={-1} aria-live="polite" className="shrink-0 text-lg font-bold text-heading tabular-nums outline-none">
            {shown ? `${shown.total} gia sư` : loading ? <><span className="sr-only">Đang tìm…</span><Skeleton className="h-6 w-24" /></> : "Gia sư"}
          </h2>
          <SortControl sort={sortOf(state, place)} byDistance={needsPlace(state.filters) && !!place} onChange={(sort) => go({ sort })} />
        </div>
        {labels.length > 0 && (
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-xs text-muted-foreground">Đang lọc</span>
            {labels.map(({ label, without }, i) => (
              <button key={`${i}-${label}`} type="button" aria-label={`Bỏ lọc ${label}`} onClick={() => loosen(without)}
                className="flex min-h-9 items-center gap-1.5 rounded-full bg-accent px-3 text-left text-xs font-medium text-primary outline-none hover:bg-pastel-1 focus-visible:ring-2 focus-visible:ring-ring">
                {label} <X className="size-3.5 shrink-0" aria-hidden />
              </button>
            ))}
            <button type="button" onClick={clear} className="h-9 px-1 text-xs font-medium text-muted-foreground underline underline-offset-2 hover:text-primary">Xóa lọc</button>
          </div>
        )}
        {invite && (
          <div className="grid justify-items-center gap-3 rounded-xl border border-dashed bg-white p-8 text-center">
            <MapPin className="size-6 text-primary" aria-hidden />
            <p className="max-w-md text-sm">Chọn địa điểm học để xem gia sư nào nhận dạy tới đó. Lumi chỉ dùng vị trí này để tính khoảng cách, gia sư chưa thấy.</p>
            <StudyPlaceButton primary place={place} onPicked={() => go({ page: 0 })} />
          </div>
        )}
        <ErrorBox error={loading || invite ? null : error} onRetry={() => void reload()} />
        {!shown && loading && (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">{Array.from({ length: 6 }, (_, i) => <TutorCardSkeleton key={i} />)}</div>
        )}
        {shown?.items.length === 0 && !loading && (shown.total > 0 ? (
          <Empty>Trang này không còn kết quả. <button type="button" onClick={() => go({ page: 0 })} className="font-medium text-primary hover:underline">Về trang đầu</button></Empty>
        ) : (
          <div className="grid justify-items-center gap-4 rounded-xl border border-dashed p-8 text-center">
            <p className="max-w-md text-sm">
              <span className="block text-base font-semibold text-heading">Chưa có gia sư nào khớp đủ các điều kiện</span>
              {labels.length > 0 ? "Bấm vào một điều kiện đang lọc ở trên để bỏ riêng điều kiện đó, hoặc thử một cách dưới đây." : "Hãy quay lại sau, Lumi vẫn đang duyệt thêm hồ sơ."}
            </p>
            {labels.length > 0 && (
              <div className="flex flex-wrap justify-center gap-2">
                {state.filters.mode === "OFFLINE" && <Button variant="outline" onClick={() => loosen({ ...state.filters, mode: "ONLINE", modeFlexible: false })}>Tìm gia sư dạy online</Button>}
                {state.filters.mode === "OFFLINE" && <StudyPlaceButton place={place} onPicked={() => go({ page: 0 })} />}
                <Button variant="outline" onClick={clear}>Xóa bộ lọc</Button>
              </div>
            )}
          </div>
        ))}
        {shown && shown.items.length > 0 && (
          <div className={`grid gap-4 transition-opacity duration-150 grid-cols-[minmax(0,1fr)] sm:grid-cols-2 lg:grid-cols-3 ${loading ? "opacity-60" : ""}`}>
            {shown.items.map((t) => <TutorCard key={t.accountId} tutor={t} mode={state.filters.mode as WantedMode} part="list" subjectLevel={subjectLevel} />)}
          </div>
        )}
        {shown && shown.items.length > 0 && shown.total > shown.size && (
          <div className="flex items-center justify-center gap-3">
            <Button variant="outline" disabled={state.page === 0} onClick={() => go({ page: state.page - 1 })}>Trước</Button>
            <span className="text-sm">Trang {state.page + 1}/{Math.ceil(shown.total / shown.size)}</span>
            <Button variant="outline" disabled={(state.page + 1) * shown.size >= shown.total} onClick={() => go({ page: state.page + 1 })}>Sau</Button>
          </div>
        )}
      </section>
      </div>
    </>
  );
}

/** Thin line drawings beside the title, only where there is room for them. */
function Doodles() {
  return (
    <svg aria-hidden viewBox="0 0 1200 200" preserveAspectRatio="xMidYMin meet" fill="none" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round"
      className="pointer-events-none absolute inset-x-0 top-6 mx-auto hidden w-full max-w-[1200px] stroke-primary/45 lg:block">
      {/* Set square, compass arc and a cube. */}
      <path d="M60 130 L60 50 L140 130 Z M76 114 L76 88 L102 114 Z" />
      <path d="M150 60 a42 42 0 0 1 62 34 M150 60 l6 48" strokeDasharray="3 6" />
      <path d="M176 118 l26 -12 l26 12 l0 30 l-26 12 l-26 -12 Z M176 118 l26 12 l26 -12 M202 130 l0 30" />
      {/* Paper plane and the way it came. */}
      <path d="M1130 36 L1040 70 L1068 82 L1076 112 L1092 90 L1112 98 Z M1068 82 L1130 36 L1092 90" />
      <path d="M1058 104 c-20 34 -56 30 -52 8 c4 -20 32 -8 18 18 c-10 18 -30 26 -54 26" strokeDasharray="3 6" />
    </svg>
  );
}
