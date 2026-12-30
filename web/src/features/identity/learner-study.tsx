"use client";
import Link from "next/link";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, Skeleton, StatusBadge } from "@/components/common";
import { MODE_LABEL, planLabel, STARTED_PLAN, CLOSED_PLAN } from "@/config/labels";
import { ExamStateBadge } from "@/features/assessment/learner-exams";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { fmtDate } from "@/lib/api";
import type { ExamView, Plan } from "@/types/api";

const row = "flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm hover:border-primary/50 hover:bg-accent/30";

/** What the learner is studying now and the latest results. */
export function LearnerStudy() {
  const plans = useLoad<Plan[]>("/v1/bookings/plans/me");
  const exams = useLoad<ExamView[]>("/v1/assessments/exams/me");
  const { subjectLevel } = useCatalog();
  const now = useNow();
  const running = plans.data?.filter((p) => STARTED_PLAN.includes(p.status) && !CLOSED_PLAN.includes(p.status));
  const done = exams.data?.filter((v) => v.state === "SUBMITTED")
    .sort((a, b) => (b.attempt?.submittedAt ?? "").localeCompare(a.attempt?.submittedAt ?? "")).slice(0, 5);
  return (
    <div className="grid gap-4">
      <Card>
        <CardHeader><CardTitle>Đang học</CardTitle></CardHeader>
        <CardContent className="grid gap-2">
          <ErrorBox error={plans.error} onRetry={() => void plans.reload()} />
          {!running && !plans.error && <Skeleton className="h-16" />}
          {running?.length === 0 && <Empty>Bạn chưa có kỳ học nào đang chạy. <Link href="/tutors" className="font-medium text-primary hover:underline">Tìm gia sư</Link></Empty>}
          {running?.map((p) => (
            <Link key={p.id} href={`/learner/plans/${p.id}`} className={row}>
              <span className="grid gap-0.5">
                <span className="font-medium">{subjectLevel(p)} · {MODE_LABEL[p.mode]}</span>
                <span className="text-muted-foreground">{fmtDate(p.startDate)} – {fmtDate(p.endDate)}</span>
              </span>
              <StatusBadge value={planLabel(p, "LEARNER", now)} />
            </Link>
          ))}
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Kết quả gần đây</CardTitle></CardHeader>
        <CardContent className="grid gap-2">
          <ErrorBox error={exams.error} onRetry={() => void exams.reload()} />
          {!done && !exams.error && <Skeleton className="h-16" />}
          {done?.length === 0 && <Empty>Chưa có bài kiểm tra nào đã nộp.</Empty>}
          {done?.map((v) => (
            <Link key={v.exam.id} href={`/learner/exams/${v.exam.id}`} className={row}>
              <span className="grid min-w-0 gap-0.5">
                <span className="font-medium wrap-anywhere">{v.exam.title}</span>
                <span className="text-muted-foreground">{subjectLevel(v.exam)} · nộp {fmtDate(v.attempt?.submittedAt)}</span>
              </span>
              <ExamStateBadge view={v} />
            </Link>
          ))}
        </CardContent>
      </Card>
    </div>
  );
}
