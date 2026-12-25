"use client";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { ErrorBox } from "@/components/common";
import { EXAM_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtScore } from "@/lib/api";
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
  const chained = data.planChain.length > 1;
  const period = (planId: string) => data.planChain.indexOf(planId) + 1;
  return (
    <div className="grid gap-3 text-sm">
      {chained && <p className="text-xs text-muted-foreground">Gồm điểm của {data.planChain.length} kỳ nối tiếp (gia hạn).</p>}
      <ul className="grid gap-1">
        {done.map((e) => (
          <li key={e.exam.id} className="flex flex-wrap items-center justify-between gap-2">
            <Link href={`${base}/exams/${e.exam.id}?plan=${e.exam.planId}`} className="text-primary hover:underline">
              {chained && `Kỳ ${period(e.exam.planId)} · `}{EXAM_KIND[e.exam.kind]} · {e.exam.title}
            </Link>
            <span className="flex items-center gap-2 tabular-nums">
              {e.attempt?.late && <Badge variant="destructive">Muộn</Badge>}
              <span className="text-muted-foreground">{fmtDate(e.attempt?.submittedAt)}</span>
              <span className="font-medium">{fmtScore(e.attempt?.score)} điểm</span>
            </span>
          </li>
        ))}
      </ul>
      {done.length > 1 && <ScoreChart points={[...done].sort((a, b) => (a.attempt!.submittedAt! < b.attempt!.submittedAt! ? -1 : 1))
        .map((e) => ({ label: `${chained ? `K${period(e.exam.planId)} ` : ""}${EXAM_KIND[e.exam.kind]}`, title: e.exam.title, value: e.percent! }))} />}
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

/** Overall score of each submitted exam in submission order: the progress chart of P16 level 2. */
// shortcut: x labels crowd past ~8 exams; thin them out if a renewal chain gets that long.
function ScoreChart({ points }: { points: { label: string; title: string; value: number }[] }) {
  const w = 320, h = 140, padX = 24, top = 16, bottom = 28;
  const x = (i: number) => padX + (i * (w - 2 * padX)) / (points.length - 1);
  const y = (v: number) => top + ((100 - v) * (h - top - bottom)) / 100;
  return (
    <figure className="grid gap-1">
      <figcaption className="font-medium">Điểm qua các bài</figcaption>
      <svg viewBox={`0 0 ${w} ${h}`} className="w-full max-w-md text-primary" role="img"
        aria-label={points.map((p) => `${p.label} ${p.value}%`).join(", ")}>
        {[0, 50, 100].map((v) => (
          <g key={v} className="text-muted-foreground">
            <line x1={padX} x2={w - padX} y1={y(v)} y2={y(v)} stroke="currentColor" strokeOpacity={0.2} />
            <text x={2} y={y(v) + 3} fontSize={9} fill="currentColor">{v}</text>
          </g>
        ))}
        <polyline fill="none" stroke="currentColor" strokeWidth={2} points={points.map((p, i) => `${x(i)},${y(p.value)}`).join(" ")} />
        {points.map((p, i) => (
          <g key={i}>
            <circle cx={x(i)} cy={y(p.value)} r={3.5} fill="currentColor"><title>{`${p.title}: ${p.value}%`}</title></circle>
            <text x={x(i)} y={y(p.value) - 7} fontSize={9} textAnchor="middle" className="fill-foreground">{p.value}</text>
            <text x={x(i)} y={h - 10} fontSize={8} textAnchor="middle" className="fill-muted-foreground">{p.label}</text>
          </g>
        ))}
      </svg>
    </figure>
  );
}
