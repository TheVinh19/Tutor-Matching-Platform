"use client";
import { useEffect, useState } from "react";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle } from "@/components/common";
import { EXAM_KIND, STARTED_PLAN } from "@/config/labels";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { Gradebook } from "@/features/assessment/gradebook";
import type { ExamView, Plan } from "@/types/api";

/** Short state of one exam for lists: not started / in progress until … / submitted with score. */
export function ExamState({ view }: { view: ExamView }) {
  const a = view.attempt;
  if (!a) return <Badge variant="secondary">Chưa làm</Badge>;
  if (!a.submittedAt) return <Badge>Đang làm · hạn {fmtDateTime(a.deadlineAt)}</Badge>;
  const pct = a.total ? Math.round(((a.correctCount ?? 0) * 1000) / a.total) / 10 : 0;
  return (
    <span className="flex items-center gap-1.5">
      {a.late && <Badge variant="destructive">Muộn</Badge>}
      <Badge variant="outline">Đã nộp · {a.correctCount}/{a.total} · {pct}%</Badge>
    </span>
  );
}

type PlanExams = { plan: Plan; exams: ExamView[] };

/** /learner/exams: every exam of every started period, grouped by period, each with its gradebook (P16). */
export function LearnerExams() {
  const [groups, setGroups] = useState<PlanExams[] | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const { subject, level } = useCatalog();

  useEffect(() => {
    (async () => {
      const plans = (await api<Plan[]>("/v1/bookings/plans/me")).filter((p) => STARTED_PLAN.includes(p.status));
      // shortcut: one request per period; add GET /assessments/exams/me if learners ever have many periods.
      const exams = await Promise.all(plans.map((p) => api<ExamView[]>(`/v1/assessments/exams?planId=${p.id}`)));
      setGroups(plans.map((plan, i) => ({ plan, exams: exams[i] })).sort((a, b) => b.exams.length - a.exams.length));
    })().catch((e) => setError(e instanceof ApiError ? e : new ApiError(0, "UNKNOWN", "Có lỗi xảy ra")));
  }, []);

  const todo = groups?.flatMap((g) => g.exams).filter((v) => !v.attempt?.submittedAt).length ?? 0;
  return (
    <>
      <PageTitle title="Bài kiểm tra" description={groups ? `${todo} bài chưa nộp. Mỗi bài làm một lượt, có giới hạn thời gian; hết giờ bài tự nộp.` : undefined} />
      <ErrorBox error={error} />
      {!groups && !error && <p className="text-sm text-muted-foreground">Đang tải…</p>}
      {groups?.length === 0 && <Empty>Chưa có kỳ học nào đã chốt. Gia sư giao bài kiểm tra sau khi kỳ học bắt đầu.</Empty>}
      <div className="grid gap-4">
        {groups?.map(({ plan, exams }) => (
          <Card key={plan.id}>
            <CardHeader>
              <CardTitle className="flex flex-wrap items-center justify-between gap-2">
                <span>{subject(plan.subjectCode)} {level(plan.levelCode)}</span>
                <Link href={`/learner/plans/${plan.id}`} className="text-sm font-normal text-primary hover:underline">Xem kỳ học</Link>
              </CardTitle>
            </CardHeader>
            <CardContent className="grid gap-4">
              {exams.length === 0 ? <p className="text-sm text-muted-foreground">Gia sư chưa giao bài nào.</p> : (
                <ul className="grid gap-2">
                  {exams.map((v) => (
                    <li key={v.exam.id}>
                      <Link href={`/learner/exams/${v.exam.id}?plan=${plan.id}`}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm hover:border-primary/50 hover:bg-accent/30">
                        <span className="grid gap-0.5">
                          <span className="font-medium">{EXAM_KIND[v.exam.kind]} · {v.exam.title}</span>
                          <span className="text-muted-foreground">{v.exam.questionCount} câu · {v.exam.durationMinutes} phút · giao {fmtDateTime(v.exam.createdAt)}</span>
                        </span>
                        <ExamState view={v} />
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
              <div className="grid gap-2 border-t pt-3">
                <span className="font-medium">Bảng điểm</span>
                <Gradebook planId={plan.id} base="/learner" />
              </div>
            </CardContent>
          </Card>
        ))}
      </div>
    </>
  );
}
