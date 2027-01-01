"use client";
import { Empty, ErrorBox } from "@/components/common";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
import { useListReturn } from "@/features/tutors/use-list-return";
import { useLoad } from "@/hooks/use-load";
import { fmtMoney } from "@/lib/api";
import type { Point } from "@/features/places/place";
import type { Filters } from "@/features/tutors/filter-labels";
import { request } from "@/features/tutors/search-params";
import type { Recommendations as Result, SubjectLevel } from "@/types/api";

/** Up to five best matches above the result list. Loads on its own, so a failure here leaves the list working. */
export function Recommendations({ query, place, filters, subjectLevel }: {
  query: string; place: Point | null; filters: Filters; subjectLevel: (s: SubjectLevel) => string;
}) {
  const { path, form } = request("/v1/tutors/recommendations", query, place);
  const { data, error, loading, reload } = useLoad<Result>(path, form);
  const shown = error ? null : data; // after a failed load the old cards belong to another need
  useListReturn("match", !!shown && !loading);
  return (
    <section aria-labelledby="recommendations" aria-busy={loading} className="mt-8 grid gap-4">
      <div>
        <h2 id="recommendations" className="text-lg font-bold text-heading">Phù hợp nhất với bạn</h2>
        <p className="mt-1 text-sm text-muted-foreground">
          Xếp theo nhu cầu bạn nhập
          {filters.budget && `, ngân sách ${fmtMoney(Number(filters.budget))}/buổi`}
          {filters.modeFlexible && ", học online hoặc trực tiếp đều được"}.
        </p>
      </div>
      <ErrorBox error={loading ? null : error} onRetry={() => void reload()} />
      {!shown && loading && (
        <>
          <span role="status" className="sr-only">Đang tìm gia sư phù hợp…</span>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">{Array.from({ length: 3 }, (_, i) => <TutorCardSkeleton key={i} />)}</div>
        </>
      )}
      {shown?.items.length === 0 && <Empty>Chưa có gia sư nào đáp ứng nhu cầu này. Hãy thử bớt buổi học, đổi hình thức hoặc địa điểm học.</Empty>}
      {shown && shown.items.length > 0 && (
        <div className={`grid gap-4 transition-opacity duration-150 sm:grid-cols-2 lg:grid-cols-3 ${loading ? "opacity-60" : ""}`}>
          {shown.items.map((m) => <TutorCard key={m.tutor.accountId} tutor={m.tutor} match={m} part="match" subjectLevel={subjectLevel} />)}
        </div>
      )}
    </section>
  );
}
