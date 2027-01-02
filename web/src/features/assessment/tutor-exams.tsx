"use client";
import { useState } from "react";
import Link from "next/link";
import { Plus } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle, StatusBadge, TabBar } from "@/components/common";
import { RichText } from "@/components/rich-text";
import { DIFFICULTY_LABEL, EXAM_KIND, PLAN_STATUS, STARTED_PLAN, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { isUuid } from "@/lib/url-state";
import { fmtDate, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { DraftList } from "@/features/assessment/composer/draft-list";
import { useCreateDraft } from "@/features/assessment/composer/use-create-draft";
import { Gradebook } from "@/features/assessment/gradebook";
import { examFacts, ExamStateBadge } from "@/features/assessment/learner-exams";
import { QuestionForm } from "@/features/assessment/question-form";
import { learnerTag } from "@/features/booking/courses";
import type { ExamView, Page, Plan, PlanCard, Question } from "@/types/api";

const TABS = [["exams", "Bài đã giao"], ["drafts", "Đề của tôi"], ["questions", "Câu hỏi của tôi"]] as const;
type Tab = (typeof TABS)[number][0];

/** /tutor/exams?tab=&ky=: exams given to my learners with their results (P16), the exams I am writing, my own questions. */
export function TutorExams() {
  const [tab, setTab] = useUrlState<Tab>("tab", "exams", (v) => TABS.some(([t]) => t === v));
  return (
    <>
      <PageTitle title="Khảo thí" description="Soạn đề rồi giao cho kỳ học đã chốt. Điểm chỉ để theo dõi tiến bộ, không ảnh hưởng EXP hay Hạng." />
      <TabBar tabs={TABS} value={tab} onChange={setTab} />
      {tab === "exams" ? <AssignedExams /> : tab === "drafts" ? <DraftList /> : <MyQuestions />}
    </>
  );
}

function AssignedExams() {
  const { data: plans, error, reload } = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  const { subject, level } = useCatalog();
  const started = plans?.filter((p) => STARTED_PLAN.includes(p.status)) ?? [];
  const [chosen, setChosen] = useUrlState<string>("ky", "", isUuid);
  const plan = started.find((p) => p.id === chosen) ?? started[0];
  const toGrade = useLoad<ExamView[]>("/v1/assessments/exams/to-grade");
  if (error && !plans) return <ErrorBox error={error} onRetry={reload} />;
  if (!plans) return <Loading className="h-64" />;
  const learnerOf = (e: ExamView["exam"]) => { const own = plans.find((p) => p.id === e.planId); return own ? learnerTag(own) : `Học sinh #${shortId(e.learnerId)}`; };
  if (!plan) return <Empty>Chưa có kỳ học nào đã chốt để giao bài.</Empty>;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <ErrorBox error={toGrade.error} onRetry={toGrade.reload} />
      {!!toGrade.data?.length && (
        <Card>
          <CardHeader><CardTitle>Chờ chấm ({toGrade.data.length})</CardTitle></CardHeader>
          <CardContent>
            <ul className="grid gap-2">
              {toGrade.data.map(({ exam: e, attempt }) => (
                <li key={e.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm">
                  <span className="grid min-w-0 gap-0.5">
                    <span className="font-medium wrap-anywhere">{EXAM_KIND[e.kind]} · {e.title}</span>
                    <span className="text-muted-foreground">{learnerOf(e)} · nộp {fmtDateTime(attempt?.submittedAt)}</span>
                  </span>
                  <Link href={`/tutor/exams/${e.id}`} aria-label={`Chấm bài ${e.title}`} className={buttonVariants()}>Chấm bài</Link>
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}
      <div className="flex flex-wrap items-center gap-2">
        <Label htmlFor="ex-plan">Kỳ học</Label>
        <NativeSelect id="ex-plan" className="w-auto max-w-full" value={plan.id} onChange={(e) => setChosen(e.target.value)}>
          {started.map((p) => (
            <option key={p.id} value={p.id}>{subject(p.subjectCode)} {level(p.levelCode)} · {fmtDate(p.startDate)} → {fmtDate(p.endDate)} · {learnerTag(p)}</option>
          ))}
        </NativeSelect>
        <StatusBadge value={PLAN_STATUS[plan.status]} />
        <Link href={`/tutor/plans/${plan.id}`} className="max-md:tap text-sm text-primary hover:underline">Xem kỳ học</Link>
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
          <ErrorBox error={draft.error} />
          <ErrorBox error={error} onRetry={reload} />
          {!data && !error && <Loading />}
          {data?.length === 0 && <p className="text-sm text-muted-foreground">Chưa giao bài nào.</p>}
          {data?.map((v) => (
            <div key={v.exam.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm">
              <span className="grid min-w-0 gap-0.5">
                <span className="font-medium wrap-anywhere">{EXAM_KIND[v.exam.kind]} · {v.exam.title}</span>
                <span className="text-muted-foreground">{examFacts(v.exam)}</span>
              </span>
              <span className="flex flex-wrap items-center gap-2">
                <ExamStateBadge view={v} />
                <Link href={`/tutor/exams/${v.exam.id}`} aria-label={`Xem bài ${v.exam.title}`} className="text-primary hover:underline">Xem bài</Link>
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
  const { data, error, reload } = useLoad<Page<Question>>("/v1/assessments/questions/mine?size=50");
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
        <CardHeader><CardTitle>Câu hỏi của tôi{data && ` (${data.total})`}</CardTitle></CardHeader>
        <CardContent className="grid gap-2">
          <ErrorBox error={error} onRetry={reload} />
          {!data && !error && <Loading />}
          {data?.total === 0 && <p className="text-sm text-muted-foreground">Chưa có câu nào.</p>}
          {data?.items.map((q) => (
            <div key={q.id} className="grid gap-1 rounded-md border p-2 text-sm">
              <span className="text-xs text-muted-foreground">{subject(q.subjectCode)} {level(q.levelCode)} · {q.topic} · {DIFFICULTY_LABEL[q.difficulty]} · đúng: {q.body.correct}</span>
              <RichText text={q.content} format={q.body.format} className="line-clamp-2" />
            </div>
          ))}
        </CardContent>
      </Card>
    </div>
  );
}
