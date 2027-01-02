"use client";
import Link from "next/link";
import { TrendingUp } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { ErrorBox, Loading } from "@/components/common";
import { EXAM_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtScore } from "@/lib/api";
import type { Gradebook as GradebookData } from "@/types/api";

/** The first submitted exam first. */
export const submittedExams = (book: GradebookData | null) => (book?.exams.filter((e) => e.percent !== null) ?? [])
  .sort((a, b) => a.attempt!.submittedAt!.localeCompare(b.attempt!.submittedAt!));

/**
 * Submitted exams of a period and of the periods it renews or that renew it (P16 level 2). What they say about progress is on the
 * progress page. base decides where the links go: the learner's pages or the tutor's.
 */
export function Gradebook({ planId, base }: { planId: string; base: "/learner" | "/tutor" }) {
  const { data, error, reload } = useLoad<GradebookData>(`/v1/assessments/plans/${planId}/gradebook`);
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <Loading className="h-32" />;
  const done = submittedExams(data);
  if (done.length === 0) return <p className="text-sm text-muted-foreground">Chưa có bài nào có điểm.</p>;
  const chained = data.planChain.length > 1;
  return (
    <div className="grid gap-3 text-sm">
      {chained && <p className="text-xs text-muted-foreground">Gồm điểm của {data.planChain.length} kỳ nối tiếp (gia hạn).</p>}
      <ul className="grid gap-1">
        {done.map((e) => (
          <li key={e.exam.id} className="flex flex-wrap items-center justify-between gap-2">
            <Link href={`${base}/exams/${e.exam.id}`} className="text-primary hover:underline">
              {chained && `Kỳ ${data.planChain.indexOf(e.exam.planId) + 1} · `}{EXAM_KIND[e.exam.kind]} · {e.exam.title}
            </Link>
            <span className="flex items-center gap-2 tabular-nums">
              {e.grading && <Badge variant="warning">Còn lượt chờ chấm</Badge>}
              {e.attempt?.late && <Badge variant="destructive">Muộn</Badge>}
              <span className="text-muted-foreground">{fmtDate(e.attempt?.submittedAt)}</span>
              <span className="font-medium">{fmtScore(e.attempt?.score)} điểm</span>
            </span>
          </li>
        ))}
      </ul>
      {done.length > 1 && (
        <Link href={`${base}/plans/${planId}/progress`} className="flex min-h-9 w-fit items-center gap-1.5 font-medium text-primary hover:underline">
          <TrendingUp aria-hidden className="size-4" /> So sánh các bài và xem tiến bộ
        </Link>
      )}
    </div>
  );
}
