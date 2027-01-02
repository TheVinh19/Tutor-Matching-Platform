"use client";
import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, Loading, PageTitle, StatusBadge } from "@/components/common";
import { EXAM_KIND, EXAM_STATE, STARTED_PLAN } from "@/config/labels";
import { api, ApiError, fmtDateTime, fmtScore } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { Gradebook } from "@/features/assessment/gradebook";
import type { Exam, ExamView, Plan } from "@/types/api";

/** State of one exam for lists; with the score once it is submitted, with the deadline while it is being done. */
export function ExamStateBadge({ view: { exam, attempt: a, state, official, used } }: { view: ExamView }) {
  const [label, tone] = EXAM_STATE[state];
  const score = official?.score ?? a?.score ?? null;
  const more = (used > 1 ? ` · lượt ${used}/${exam.maxAttempts}` : "") + (state === "SUBMITTED" ? (score === null ? " · chưa mở điểm" : ` · ${fmtScore(score)} điểm`) : state === "IN_PROGRESS" ? ` · hạn ${fmtDateTime(a?.deadlineAt)}` : "");
  return <StatusBadge value={[label + more, tone]} />;
}

/** "30 câu · 45 phút · giao … · mở … · hạn …" */
export const examFacts = (e: Exam) => [
  `${e.questionCount} câu`, `${e.durationMinutes} phút`, e.maxAttempts > 1 && `tối đa ${e.maxAttempts} lượt`, `giao ${fmtDateTime(e.createdAt)}`, e.openAt && `mở ${fmtDateTime(e.openAt)}`, e.dueAt && `hạn ${fmtDateTime(e.dueAt)}`,
].filter(Boolean).join(" · ");

type PlanExams = { plan: Plan; exams: ExamView[] };

/** /learner/exams: every exam of every started period, grouped by period, each with its gradebook (P16). */
export function LearnerExams() {
  const [groups, setGroups] = useState<PlanExams[] | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const { subject, level } = useCatalog();

  const load = useCallback(() => {
    setError(null);
    (async () => {
      const [plans, exams] = await Promise.all([api<Plan[]>("/v1/bookings/plans/me"), api<ExamView[]>("/v1/assessments/exams/me")]);
      setGroups(plans.filter((p) => STARTED_PLAN.includes(p.status)).map((plan) => ({ plan, exams: exams.filter((v) => v.exam.planId === plan.id) }))
        .sort((a, b) => b.exams.length - a.exams.length));
    })().catch((e) => setError(e instanceof ApiError ? e : new ApiError(0, "UNKNOWN", "Có lỗi xảy ra")));
  }, []);
  useEffect(load, [load]);

  const todo = groups?.flatMap((g) => g.exams).filter((v) => ["OPEN", "IN_PROGRESS"].includes(v.state)).length ?? 0;
  return (
    <>
      <PageTitle title="Bài kiểm tra" description={groups ? `${todo} bài cần làm. Bài có giới hạn thời gian; hết giờ bài tự nộp.` : undefined} />
      <ErrorBox error={error} onRetry={load} />
      {!groups && !error && <Loading className="h-64" />}
      {groups?.length === 0 && <Empty>Chưa có kỳ học nào đã chốt. Gia sư giao bài kiểm tra sau khi kỳ học bắt đầu.</Empty>}
      <div className="grid gap-4">
        {groups?.map(({ plan, exams }) => (
          <Card key={plan.id}>
            <CardHeader>
              <CardTitle className="flex flex-wrap items-center justify-between gap-2">
                <span>{subject(plan.subjectCode)} {level(plan.levelCode)}</span>
                <Link href={`/learner/plans/${plan.id}`} className="max-md:tap text-sm font-normal text-primary hover:underline">Xem kỳ học</Link>
              </CardTitle>
            </CardHeader>
            <CardContent className="grid gap-4">
              {exams.length === 0 ? <p className="text-sm text-muted-foreground">Gia sư chưa giao bài nào.</p> : (
                <ul className="grid gap-2">
                  {exams.map((v) => (
                    <li key={v.exam.id}>
                      <Link href={`/learner/exams/${v.exam.id}`}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm hover:border-primary/50 hover:bg-accent/30">
                        <span className="grid min-w-0 gap-0.5">
                          <span className="font-medium wrap-anywhere">{EXAM_KIND[v.exam.kind]} · {v.exam.title}</span>
                          <span className="text-muted-foreground">{examFacts(v.exam)}</span>
                        </span>
                        <ExamStateBadge view={v} />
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
