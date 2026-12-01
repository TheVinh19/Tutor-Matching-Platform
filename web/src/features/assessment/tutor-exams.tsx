"use client";
import { useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, NativeSelect, PageTitle, StatusBadge, useAction } from "@/components/common";
import { DIFFICULTY_LABEL, EXAM_KIND, PLAN_STATUS, STARTED_PLAN } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { Gradebook } from "@/features/assessment/gradebook";
import { ExamState } from "@/features/assessment/learner-exams";
import { QuestionForm } from "@/features/assessment/question-form";
import { ResultView } from "@/features/assessment/result-view";
import type { ExamKind, ExamResult, ExamView, Plan, Question } from "@/types/api";

/** /tutor/exams: assign exams to my started periods and follow results (P16); my own questions in a second tab. */
export function TutorExams() {
  const [tab, setTab] = useState<"exams" | "questions">("exams");
  return (
    <>
      <PageTitle title="Khảo thí" description="Giao bài đầu kỳ, định kỳ, cuối kỳ cho kỳ học đã chốt. Điểm chỉ để theo dõi tiến bộ, không ảnh hưởng EXP hay Hạng." />
      <div className="mb-4 flex gap-1.5" role="tablist">
        {([["exams", "Bài đã giao"], ["questions", "Câu hỏi của tôi"]] as const).map(([key, label]) => (
          <Button key={key} role="tab" aria-selected={tab === key} size="sm" variant={tab === key ? "default" : "outline"} onClick={() => setTab(key)}>{label}</Button>
        ))}
      </div>
      {tab === "exams" ? <AssignedExams /> : <MyQuestions />}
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
    <div className="grid gap-4">
      <div className="flex flex-wrap items-center gap-2">
        <Label htmlFor="ex-plan">Kỳ học</Label>
        <NativeSelect id="ex-plan" className="w-auto min-w-72" value={plan.id} onChange={(e) => setChosen(e.target.value)}>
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
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      <div className="grid content-start gap-4">
        <Card>
          <CardHeader><CardTitle>Giao bài mới</CardTitle></CardHeader>
          <CardContent><AssignForm plan={plan} onDone={reload} /></CardContent>
        </Card>
        <Card>
          <CardHeader><CardTitle>Bài của kỳ này</CardTitle></CardHeader>
          <CardContent className="grid gap-2">
            <ErrorBox error={error} />
            {data?.length === 0 && <p className="text-sm text-muted-foreground">Chưa giao bài nào.</p>}
            {data?.map((v) => (
              <div key={v.exam.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm">
                <span className="grid gap-0.5">
                  <span className="font-medium">{EXAM_KIND[v.exam.kind]} · {v.exam.title}</span>
                  <span className="text-muted-foreground">{v.exam.questionCount} câu · {v.exam.durationMinutes} phút · giao {fmtDateTime(v.exam.createdAt)}</span>
                </span>
                <span className="flex items-center gap-2">
                  <ExamState view={v} />
                  {v.attempt?.submittedAt && <Link href={`/tutor/exams/${v.exam.id}`} className="text-primary hover:underline">Xem bài</Link>}
                </span>
              </div>
            ))}
            <Button size="sm" variant="ghost" className="w-fit" onClick={() => { void reload(); setGradebookKey(gradebookKey + 1); }}>Tải lại</Button>
          </CardContent>
        </Card>
      </div>
      <Card className="self-start">
        <CardHeader><CardTitle>Bảng điểm</CardTitle></CardHeader>
        <CardContent><Gradebook key={gradebookKey} planId={plan.id} base="/tutor" /></CardContent>
      </Card>
    </div>
  );
}

function AssignForm({ plan, onDone }: { plan: Plan; onDone: () => void }) {
  const [kind, setKind] = useState<ExamKind>("PLACEMENT");
  const [title, setTitle] = useState("");
  const [count, setCount] = useState(10);
  const [minutes, setMinutes] = useState(15);
  const [topics, setTopics] = useState("");
  const act = useAction();
  // Backend: placement/periodic only while the period runs; the final exam also after it ends.
  const allowed = kind === "FINAL" || plan.status === "CONFIRMED";
  return (
    <form className="grid gap-3 text-sm" onSubmit={async (e) => {
      e.preventDefault();
      const ok = await act.run(() => api("/v1/assessments/exams", {
        method: "POST",
        body: { planId: plan.id, kind, title, questionCount: count, durationMinutes: minutes, topics: topics.split("\n").map((t) => t.trim()).filter(Boolean) },
      }));
      if (ok) { setTitle(""); setTopics(""); onDone(); }
    }}>
      <div className="flex flex-wrap gap-1.5" role="group" aria-label="Loại bài">
        {(Object.keys(EXAM_KIND) as ExamKind[]).map((k) => (
          <Button key={k} type="button" size="sm" variant={kind === k ? "default" : "outline"} aria-pressed={kind === k} onClick={() => setKind(k)}>{EXAM_KIND[k]}</Button>
        ))}
      </div>
      <p className="text-xs text-muted-foreground">Mỗi kỳ một bài đầu kỳ và một bài cuối kỳ; bài định kỳ giao bao nhiêu cũng được (gợi ý 2–4 tuần một lần).</p>
      <div className="grid gap-1">
        <Label htmlFor="ex-title">Tiêu đề</Label>
        <Input id="ex-title" required maxLength={200} placeholder="VD: Kiểm tra đầu kỳ Toán 9" value={title} onChange={(e) => setTitle(e.target.value)} />
      </div>
      <div className="grid grid-cols-2 gap-3">
        <div className="grid gap-1">
          <Label htmlFor="ex-count">Số câu (5–50)</Label>
          <Input id="ex-count" type="number" min={5} max={50} required value={count} onChange={(e) => setCount(Number(e.target.value))} />
        </div>
        <div className="grid gap-1">
          <Label htmlFor="ex-min">Thời gian, phút (5–180)</Label>
          <Input id="ex-min" type="number" min={5} max={180} required value={minutes} onChange={(e) => setMinutes(Number(e.target.value))} />
        </div>
      </div>
      <div className="grid gap-1">
        <Label htmlFor="ex-topics">Chủ đề (tùy chọn, mỗi dòng một chủ đề; để trống là mọi chủ đề)</Label>
        <Textarea id="ex-topics" value={topics} onChange={(e) => setTopics(e.target.value)} />
      </div>
      <p className="text-xs text-muted-foreground">Câu hỏi bốc ngẫu nhiên từ ngân hàng đã duyệt và câu riêng của bạn, tỷ lệ dễ/trung bình/khó 30/50/20, xáo đáp án.</p>
      {!allowed && <p className="text-xs text-destructive">Kỳ học đã kết thúc: chỉ giao được bài cuối kỳ.</p>}
      <ErrorBox error={act.error} />
      <Button type="submit" className="w-fit" disabled={act.pending || !allowed}>Giao bài</Button>
    </form>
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
              <span className="line-clamp-2">{q.content}</span>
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
