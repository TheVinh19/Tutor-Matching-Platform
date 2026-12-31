"use client";
import { useSearchParams } from "next/navigation";
import { MapPin } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Empty, ErrorBox, Skeleton } from "@/components/common";
import { SESSION, toMin, toTime } from "@/components/time-grid";
import { useLoad } from "@/hooks/use-load";
import type { Point } from "@/features/places/place";
import { StudyPlaceButton } from "@/features/places/study-place-button";
import { useStudyPlace } from "@/features/places/study-place";
import { useCatalog } from "@/features/tutors/catalog";
import { filterLabels } from "@/features/tutors/filter-labels";
import { Recommendations } from "@/features/tutors/recommendations";
import { SearchForm } from "@/features/tutors/search-form";
import { listQuery, needsPlace, NO_FILTERS, parseSearch, recommendQuery, request, searchQuery, sortOf, usesPlace, type SearchState } from "@/features/tutors/search-params";
import { SortControl } from "@/features/tutors/sort-control";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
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
  const clear = () => go({ filters: NO_FILTERS });
  const labels = catalog ? filterLabels(state.filters, { subject, level }, !!place) : [];
  // After a failed load the old list belongs to other filters, so it is not shown.
  const shown = error || invite ? null : data;

  return (
    <>
      <h1 className="text-2xl font-bold tracking-tight text-heading">Tìm gia sư</h1>
      <p className="mt-1 mb-5 text-sm text-muted-foreground">Chọn một hoặc nhiều môn, gia sư dạy ít nhất một môn sẽ hiện ra. Không lọc theo giá.</p>
      <SearchForm applied={state.filters} catalog={catalog} place={place} onSearch={(filters) => go({ filters })} />
      {catalogError && <div className="mt-4"><ErrorBox error={catalogError} onRetry={() => void reloadCatalog()} /></div>}

      {/* key: cards of the previous need would sit under the new budget while loading. */}
      {wanted && <Recommendations key={wanted} query={wanted} place={usesPlace(state.filters) ? place : null} filters={state.filters} subjectLevel={subjectLevel} />}

      <section aria-label="Kết quả" aria-busy={loading} className="mt-8 grid content-start gap-4">
        <div className="flex min-h-14 items-center justify-between gap-3 border-b pb-3">
          <h2 aria-live="polite" className="shrink-0 text-lg font-bold text-heading tabular-nums">
            {shown ? `${shown.total} gia sư` : loading ? <><span className="sr-only">Đang tìm…</span><Skeleton className="h-6 w-24" /></> : "Gia sư"}
          </h2>
          <SortControl sort={sortOf(state, place)} byDistance={needsPlace(state.filters) && !!place} onChange={(sort) => go({ sort })} />
        </div>
        {labels.length > 0 && (
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-xs text-muted-foreground">Đang lọc</span>
            {labels.map((l) => <span key={l} className="rounded-full bg-muted px-2.5 py-1 text-xs font-medium text-heading">{l}</span>)}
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
        {shown?.items.length === 0 && !loading && (
          <Empty>
            {shown.total > 0 ? "Trang này không còn kết quả. " : "Không có gia sư phù hợp. "}
            {shown.total > 0
              ? <button type="button" onClick={() => go({ page: 0 })} className="font-medium text-primary hover:underline">Về trang đầu</button>
              : labels.length > 0 && <button type="button" onClick={clear} className="font-medium text-primary hover:underline">Xóa bộ lọc</button>}
          </Empty>
        )}
        {shown && shown.items.length > 0 && (
          <div className={`grid gap-4 transition-opacity duration-150 sm:grid-cols-2 lg:grid-cols-3 ${loading ? "opacity-60" : ""}`}>
            {shown.items.map((t) => <TutorCard key={t.accountId} tutor={t} subjectLevel={subjectLevel} />)}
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
    </>
  );
}
