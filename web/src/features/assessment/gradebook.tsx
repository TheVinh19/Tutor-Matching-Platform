"use client";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { ErrorBox } from "@/components/common";
import { EXAM_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate } from "@/lib/api";
import { PercentBar } from "@/features/assessment/result-view";
import type { Gradebook as GradebookData } from "@/types/api";

/**
 * Gradebook of a period and the periods it renews (P16 level 2): submitted exams and, per topic, placement vs latest score.
 * base decides where an exam links to: the learner's result page or the tutor's.
 */
export function Gradebook({ planId, base }: { planId: string; base: "/learner" | "/tutor" }) {
  const { data, error } = useLoad<GradebookData>(`/v1/assessments/plans/${planId}/gradebook`);
  if (error) return <ErrorBox error={error} />;
  if (!data) return <p className="text-sm text-muted-foreground">Đang tải bảng điểm…</p>;
  const done = data.exams.filter((e) => e.percent !== null);
  if (done.length === 0) return <p className="text-sm text-muted-foreground">Chưa có bài nào được nộp.</p>;
  return (
    <div className="grid gap-3 text-sm">
      {data.planChain.length > 1 && <p className="text-xs text-muted-foreground">Gồm điểm của {data.planChain.length} kỳ nối tiếp (gia hạn).</p>}
      <ul className="grid gap-1">
        {done.map((e) => (
          <li key={e.exam.id} className="flex flex-wrap items-center justify-between gap-2">
            <Link href={`${base}/exams/${e.exam.id}?plan=${e.exam.planId}`} className="text-primary hover:underline">
              {EXAM_KIND[e.exam.kind]} · {e.exam.title}
            </Link>
            <span className="flex items-center gap-2 tabular-nums">
              {e.attempt?.late && <Badge variant="destructive">Muộn</Badge>}
              <span className="text-muted-foreground">{fmtDate(e.attempt?.submittedAt)}</span>
              <span className="font-medium">{e.percent}%</span>
            </span>
          </li>
        ))}
      </ul>
      <div className="grid gap-2">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="font-medium">Tiến bộ theo chủ đề</span>
          <span className="flex gap-3 text-xs text-muted-foreground">
            <span className="flex items-center gap-1"><span className="size-2 rounded-full bg-muted-foreground/40" /> Đầu kỳ</span>
            <span className="flex items-center gap-1"><span className="size-2 rounded-full bg-primary" /> Mới nhất</span>
          </span>
        </div>
        {data.progress.map((p) => (
          <div key={p.topic} className="grid grid-cols-[minmax(0,10rem)_1fr_auto] items-center gap-3">
            <span className="truncate" title={p.topic}>{p.topic}</span>
            <div className="grid gap-1">
              <PercentBar value={p.placementPercent} muted />
              <PercentBar value={p.latestPercent} />
            </div>
            <span className={`w-20 text-right tabular-nums ${p.change != null && p.change < 0 ? "text-destructive" : "text-muted-foreground"}`}>
              {p.change == null ? "—" : `${p.change > 0 ? "+" : ""}${Math.round(p.change * 10) / 10}%`}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}
