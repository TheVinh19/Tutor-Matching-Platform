"use client";
import { useState } from "react";
import Link from "next/link";
import { Plus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Empty, ErrorBox, NativeSelect, PageTitle, StatusBadge, TabBar } from "@/components/common";
import { MathText } from "@/components/math-text";
import { DIFFICULTY_LABEL, EXAM_KIND, PLAN_STATUS, STARTED_PLAN } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { DraftList, useCreateDraft } from "@/features/assessment/composer/draft-list";
import { Gradebook } from "@/features/assessment/gradebook";
import { ExamState } from "@/features/assessment/learner-exams";
import { QuestionForm } from "@/features/assessment/question-form";
import { ResultView } from "@/features/assessment/result-view";
import type { ExamResult, ExamView, Plan, Question } from "@/types/api";

const TABS = [["exams", "Bài đã giao"], ["drafts", "Đề của tôi"], ["questions", "Câu hỏi của tôi"]] as const;
type Tab = (typeof TABS)[number][0];

/** /tutor/exams?tab=: exams given to my learners with their results (P16), the exams I am writing, my own questions. */
export function TutorExams({ tab: asked }: { tab: string | undefined }) {
  const [tab, setTab] = useState<Tab>(TABS.find(([t]) => t === asked)?.[0] ?? "exams");
  return (
    <>
      <PageTitle title="Khảo thí" description="Soạn đề rồi giao cho kỳ học đã chốt. Điểm chỉ để theo dõi tiến bộ, không ảnh hưởng EXP hay Hạng." />
      <TabBar tabs={TABS} value={tab} onChange={(t) => { setTab(t); window.history.replaceState(null, "", `?tab=${t}`); }} />
      {tab === "exams" ? <AssignedExams /> : tab === "drafts" ? <DraftList /> : <MyQuestions />}
    </>
  );
}

function AssignedExams() {
  const { data: plans, error } = useLoad<Plan[]>("/v1/bookings/plans/me");
  const { subject, level } = useCatalog();
  const started = plans?.filter((p) => STARTED_PLAN.includes(p.status)) ?? [];
  const [chosen, setChosen] = useState<string>("");
  const plan = started.find((p) => p.id === chosen) ?? started[0];
  if (error) return <ErrorBox error={error} />;
  if (!plans) return <p className="text-sm text-muted-foreground">Đang tải…</p>;
  if (!plan) return <Empty>Chưa có kỳ học nào đã chốt để giao bài.</Empty>;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <div className="flex flex-wrap items-center gap-2">
        <Label htmlFor="ex-plan">Kỳ học</Label>
        <NativeSelect id="ex-plan" className="w-auto max-w-full" value={plan.id} onChange={(e) => setChosen(e.target.value)}>
          {started.map((p) => (
            <option key={p.id} value={p.id}>{subject(p.subjectCode)} {level(p.levelCode)} · {fmtDate(p.startDate)} → {fmtDate(p.endDate)}</option>
          ))}
        </NativeSelect>
        <StatusBadge value={PLAN_STATUS[plan.status]} />
        <Link href={`/tutor/plans/${plan.id}`} className="text-sm text-primary hover:underline">Xem kỳ học</Link>
      </div>
      <PlanExams key={plan.id} plan={plan} />
    </div>
  );
}

function PlanExams({ plan }: { plan: Plan }) {
  const { data, error, reload } = useLoad<ExamView[]>(`/v1/assessments/exams?planId=${plan.id}`);
  const [gradebookKey, setGradebookKey] = useState(0);
  const draft = useCreateDraft();
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      <Card className="self-start">
        <CardHeader><CardTitle>Bài của kỳ này</CardTitle></CardHeader>
        <CardContent className="grid gap-2">
          <Button className="mb-2 w-fit" disabled={draft.pending} onClick={() => void draft.create({ planId: plan.id, ...(plan.status !== "CONFIRMED" && { kind: "FINAL" }) })}>
            <Plus aria-hidden /> Soạn đề cho kỳ này
          </Button>
          <ErrorBox error={draft.error ?? error} />
          {data?.length === 0 && <p className="text-sm text-muted-foreground">Chưa giao bài nào.</p>}
          {data?.map((v) => (
            <div key={v.exam.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm">
              <span className="grid min-w-0 gap-0.5">
                <span className="font-medium wrap-anywhere">{EXAM_KIND[v.exam.kind]} · {v.exam.title}</span>
                <span className="text-muted-foreground">{v.exam.questionCount} câu · {v.exam.durationMinutes} phút · giao {fmtDateTime(v.exam.createdAt)}</span>
              </span>
              <span className="flex flex-wrap items-center gap-2">
                <ExamState view={v} />
                {v.attempt?.submittedAt && <Link href={`/tutor/exams/${v.exam.id}`} className="text-primary hover:underline">Xem bài</Link>}
                <Button size="sm" variant="outline" disabled={draft.pending} aria-label={`Soạn đề từ bài ${v.exam.title}`} onClick={() => void draft.create({ fromExamId: v.exam.id })}>
                  Soạn đề từ bài này
                </Button>
              </span>
            </div>
          ))}
          <Button size="sm" variant="ghost" className="w-fit" onClick={() => { void reload(); setGradebookKey(gradebookKey + 1); }}>Tải lại</Button>
        </CardContent>
      </Card>
      <Card className="self-start">
        <CardHeader><CardTitle>Bảng điểm</CardTitle></CardHeader>
        <CardContent><Gradebook key={gradebookKey} planId={plan.id} base="/tutor" /></CardContent>
      </Card>
    </div>
  );
}

function MyQuestions() {
  const { data, error, reload } = useLoad<Question[]>("/v1/assessments/questions/mine");
  const { subject, level } = useCatalog();
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1.2fr)_minmax(0,1fr)]">
      <Card className="self-start">
        <CardHeader><CardTitle>Thêm câu hỏi riêng</CardTitle></CardHeader>
        <CardContent>
          <p className="mb-3 text-sm text-muted-foreground">Câu riêng dùng được ngay trong bài bạn giao, không vào ngân hàng chung.</p>
          <QuestionForm endpoint="/v1/assessments/questions" onSaved={() => void reload()} />
        </CardContent>
      </Card>
      <Card className="self-start">
        <CardHeader><CardTitle>Câu hỏi của tôi ({data?.length ?? 0})</CardTitle></CardHeader>
        <CardContent className="grid gap-2">
          <ErrorBox error={error} />
          {data?.length === 0 && <p className="text-sm text-muted-foreground">Chưa có câu nào.</p>}
          {data?.map((q) => (
            <div key={q.id} className="grid gap-1 rounded-md border p-2 text-sm">
              <span className="text-xs text-muted-foreground">{subject(q.subjectCode)} {level(q.levelCode)} · {q.topic} · {DIFFICULTY_LABEL[q.difficulty]} · đúng: {q.correct}</span>
              <MathText text={q.content} className="line-clamp-2" />
            </div>
          ))}
        </CardContent>
      </Card>
    </div>
  );
}

/** /tutor/exams/[id]: the learner's graded attempt; the tutor only sees exams of their own periods. */
export function TutorResult({ id }: { id: string }) {
  const { data, error } = useLoad<ExamResult>(`/v1/assessments/exams/${id}/result`);
  return (
    <>
      <Link href="/tutor/exams" className="mb-4 inline-block text-sm text-primary hover:underline">← Khảo thí</Link>
      {error && (error.code === "NOT_SUBMITTED" ? <Empty>Học sinh chưa nộp bài này.</Empty> : <ErrorBox error={error} />)}
      {!data && !error && <p className="text-sm text-muted-foreground">Đang tải…</p>}
      {data && <ResultView result={data} tutor />}
    </>
  );
}
