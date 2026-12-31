"use client";
import { useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, useAction } from "@/components/common";
import { ANSWER_POLICY, EXAM_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { examFacts, ExamStateBadge } from "@/features/assessment/learner-exams";
import { ResultView } from "@/features/assessment/result-view";
import { HANDED_IN } from "@/features/assessment/take-exam";
import type { Exam, ExamResult, ExamView } from "@/types/api";

/** /tutor/exams/[id]: an exam I gave. Before the learner starts I can still move its due time or take it back; afterwards I grade its essays and comment on it. */
export function TutorExam({ id }: { id: string }) {
  const { data: view, error, reload } = useLoad<ExamView>(`/v1/assessments/exams/${id}`);
  const result = useLoad<ExamResult>(view && HANDED_IN.includes(view.state) ? `/v1/assessments/exams/${id}/result` : null);
  const [graded, setGraded] = useState<ExamResult | null>(null); // the answer to the last points given
  const shown = graded ?? result.data;
  const failed = error ?? result.error;
  return (
    <>
      <Link href="/tutor/exams" className="max-md:tap mb-4 inline-block text-sm text-primary hover:underline">← Khảo thí</Link>
      {failed ? <ErrorBox error={failed} onRetry={() => void (error ? reload() : result.reload())} />
        : !view || (HANDED_IN.includes(view.state) && !shown) ? <p role="status" className="text-sm text-muted-foreground">Đang tải…</p>
          : shown ? <ResultView result={shown} tutor onGraded={setGraded}><Feedback exam={shown.exam} onChanged={async () => { setGraded(null); await result.reload(); }} /></ResultView>
            : <Unfinished view={view} onChanged={reload} />}
    </>
  );
}

/** What the learner gets besides the score: my comment and, when I kept them closed, the answers. */
function Feedback({ exam, onChanged }: { exam: Exam; onChanged: () => Promise<void> }) {
  const [comment, setComment] = useState(exam.tutorComment ?? "");
  const [saved, setSaved] = useState(false);
  const { run, pending, error } = useAction();
  const change = (body: object) => run(async () => {
    await api(`/v1/assessments/exams/${exam.id}`, { method: "PATCH", body });
    await onChanged();
  });
  const open = exam.answersReleasedAt !== null;
  return (
    <Card>
      <CardHeader><CardTitle>Nhận xét và đáp án</CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <form className="grid gap-2" onSubmit={async (e) => { e.preventDefault(); setSaved(await change({ tutorComment: comment })); }}>
          <Field label="Nhận xét cho học sinh" optional>
            <Textarea maxLength={2000} value={comment} onChange={(e) => { setComment(e.target.value); setSaved(false); }} />
          </Field>
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" className="w-fit" disabled={pending || comment.trim() === (exam.tutorComment ?? "")}>Lưu nhận xét</Button>
            <span role="status" className="text-muted-foreground">{saved ? "Đã lưu. Học sinh thấy nhận xét trong kết quả bài này." : ""}</span>
          </div>
        </form>
        {exam.answerPolicy === "WHEN_RELEASED" && (
          <div className="flex flex-wrap items-center justify-between gap-2 border-t pt-4">
            <span>{open ? `Học sinh xem được đáp án và lời giải từ ${fmtDateTime(exam.answersReleasedAt)}.` : "Học sinh chỉ thấy điểm, chưa xem được đáp án và lời giải."}</span>
            <Button variant={open ? "outline" : "default"} disabled={pending} onClick={() => void change({ answersReleased: !open })}>
              {open ? "Đóng đáp án" : "Mở đáp án cho học sinh"}
            </Button>
          </div>
        )}
        <ErrorBox error={error} />
      </CardContent>
    </Card>
  );
}

function Unfinished({ view, onChanged }: { view: ExamView; onChanged: () => Promise<void> }) {
  const { exam: e, state } = view;
  const [due, setDue] = useState(e.dueAt ? toInputTime(e.dueAt) : "");
  const [asking, setAsking] = useState(false);
  const { run, pending, error } = useAction();
  const change = (path: string, method: string, body?: object) => run(async () => {
    try {
      await api(`/v1/assessments/exams/${e.id}${path}`, { method, body });
    } finally {
      await onChanged(); // also after a refusal: the learner may have just started
    }
  });
  const mayChange = !["IN_PROGRESS", "CANCELLED"].includes(state);
  return (
    <Card className="max-w-2xl">
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center justify-between gap-2">
          <span className="wrap-anywhere">{EXAM_KIND[e.kind]} · {e.title}</span><ExamStateBadge view={view} />
        </CardTitle>
      </CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <div className="grid gap-1 text-muted-foreground">
          <p>{examFacts(e)}</p>
          <p>Học sinh xem đáp án: {ANSWER_POLICY[e.answerPolicy].toLowerCase()}.</p>
        </div>
        {state === "IN_PROGRESS" && <p>Học sinh đang làm bài. Hết giờ, hệ thống tự nộp và chấm những câu đã lưu.</p>}
        {state === "CANCELLED" && <p>Bạn đã thu hồi bài lúc {fmtDateTime(e.cancelledAt)}. Học sinh không làm được bài này.</p>}
        {mayChange && (
          <>
            <form className="grid gap-1.5" onSubmit={(event) => { event.preventDefault(); void change("", "PATCH", { dueAt: fromInputTime(due) }); }}>
              <div className="flex flex-wrap items-end gap-2">
                <Field label="Hạn nộp">
                  <Input type="datetime-local" required className="w-auto" min={toInputTime(new Date(appNow()).toISOString())} value={due} onChange={(event) => setDue(event.target.value)} />
                </Field>
                <Button type="submit" variant="outline" disabled={pending || !due || (!!e.dueAt && due === toInputTime(e.dueAt))}>Đổi hạn nộp</Button>
              </div>
              <p className="text-xs text-muted-foreground">{state === "MISSED" ? "Dời hạn nộp để mở lại bài cho học sinh." : "Đổi được tới khi học sinh bắt đầu làm."}</p>
            </form>
            <div className="border-t pt-4">
              {asking ? (
                <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted p-3">
                  <span className="w-full">Học sinh nhận thông báo và không làm được bài này nữa. Đề soạn vẫn còn trong mục Đề của tôi.</span>
                  <Button autoFocus variant="destructive" disabled={pending} onClick={() => void change("/cancel", "POST")}>Thu hồi bài</Button>
                  <Button variant="ghost" onClick={() => setAsking(false)}>Giữ lại</Button>
                </div>
              ) : <Button variant="outline" onClick={() => setAsking(true)}>Thu hồi bài</Button>}
            </div>
          </>
        )}
        <ErrorBox error={error} />
      </CardContent>
    </Card>
  );
}
