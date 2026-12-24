"use client";
import { Empty, ErrorBox } from "@/components/common";
import { TutorCard, TutorCardSkeleton } from "@/features/tutors/tutor-card";
import { useLoad } from "@/hooks/use-load";
import { fmtMoney } from "@/lib/api";
import type { Filters } from "@/features/tutors/filter-labels";
import type { Recommendations as Result, SubjectLevel } from "@/types/api";

/** Up to five best matches above the result list. Loads on its own, so a failure here leaves the list working. */
export function Recommendations({ query, filters, subjectLevel, area }: {
  query: string; filters: Filters; subjectLevel: (s: SubjectLevel) => string; area: (code: string) => string;
}) {
  const { data, error, loading, reload } = useLoad<Result>(`/v1/tutors/recommendations?${query}`);
  const shown = error ? null : data; // after a failed load the old cards belong to another need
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
      {shown?.items.length === 0 && <Empty>Chưa có gia sư nào đáp ứng nhu cầu này. Hãy thử bớt buổi học, đổi hình thức hoặc địa bàn.</Empty>}
      {shown && shown.items.length > 0 && (
        <div className={`grid gap-4 transition-opacity duration-150 sm:grid-cols-2 lg:grid-cols-3 ${loading ? "opacity-60" : ""}`}>
          {shown.items.map((m) => <TutorCard key={m.tutor.accountId} tutor={m.tutor} match={m} subjectLevel={subjectLevel} area={area} />)}
        </div>
      )}
    </section>
  );
}
