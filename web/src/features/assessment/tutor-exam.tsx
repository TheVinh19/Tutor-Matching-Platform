"use client";
import { useCallback, useRef, useState } from "react";
import Link from "next/link";
import { ChartColumn, Download } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, Loading, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { Modal } from "@/components/modal";
import { EXAM_KIND, WATCH_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { examFacts, ExamStateBadge } from "@/features/assessment/learner-exams";
import { ResultView } from "@/features/assessment/result-view";
import { HANDED_IN } from "@/features/assessment/take-exam";
import { ExamStats } from "./exam-stats";
import { ExportDialog } from "./export/export-dialog";
import { AttemptHistory, attemptTerms, useAttemptChoice } from "./attempt-history";
import type { AttemptEvent, AttemptList, Exam, ExamResult, ExamView } from "@/types/api";

/** /tutor/exams/[id]: an exam I gave. Before the learner starts I can still move its due time or take it back; afterwards I see every attempt, mark it, hand it back, comment and open the answers. */
export function TutorExam({ id }: { id: string }) {
  const base = `/v1/assessments/exams/${id}`;
  const { data: view, error, reload } = useLoad<ExamView>(base);
  const several = !!view && view.exam.maxAttempts > 1 && view.used > 0;
  const list = useLoad<AttemptList>(several ? `${base}/attempts` : null);
  const at = useAttemptChoice(view, list.data);
  // While an attempt runs, the one before it is shown.
  const shownId = view?.state !== "IN_PROGRESS" || at.chosen !== null && at.id !== view.attempt?.id ? at.id : list.data?.attempts.findLast((a) => a.submittedAt)?.id ?? null;
  const result = useLoad<ExamResult>(view && shownId && (HANDED_IN.includes(view.state) || several) ? `${base}/attempts/${shownId}/result` : null);
  const shown = result.data;
  const [exporting, setExporting] = useState(false);
  const [counting, setCounting] = useState(false);
  const failed = error ?? list.error ?? result.error;
  const unsaved = useRef(false);
  const onUnsaved = useCallback((any: boolean) => { unsaved.current = any; }, []);
  const show = (no: number) => { if (no !== shown?.attempt.no && (!unsaved.current || window.confirm("Bạn có điểm hoặc nhận xét chưa lưu. Xem lượt khác thì mất phần đó. Vẫn xem?"))) at.choose(no); };
  const changed = async () => { await Promise.all([reload(), list.reload(), result.reload()]); };
  return (
    <>
      <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
        <Link href="/tutor/exams" className="max-md:tap inline-block text-sm text-primary hover:underline">← Khảo thí</Link>
        {view && (
          <div className="flex flex-wrap gap-2">
            {view.used > 0 && <Button variant="outline" onClick={() => setCounting(true)}><ChartColumn aria-hidden /> Thống kê</Button>}
            <Button variant="outline" onClick={() => setExporting(true)}><Download aria-hidden /> Xuất đề</Button>
          </div>
        )}
      </div>
      <ExportDialog of={`exams/${id}`} open={exporting} onClose={() => setExporting(false)} />
      <Modal title="Thống kê bài kiểm tra" wide full open={counting} onClose={() => setCounting(false)}><ExamStats path={base} /></Modal>
      {failed && <div className="mb-4"><ErrorBox error={failed} onRetry={() => void (error ? reload() : list.error ? list.reload() : result.reload())} /></div>}
      {!view || (HANDED_IN.includes(view.state) && !shown) || (several && !list.data) ? !failed && <Loading className="h-64" />
          : ( // also beside an error: what is typed in it stays
            <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
              {several && list.data ? <Attempts view={view} onChanged={changed}><AttemptHistory list={list.data} shown={shown?.attempt.no ?? null} onShow={show} /></Attempts>
                : !shown && <Unfinished view={view} onChanged={reload} />}
              {shown && <ResultView key={shown.attempt.id} result={shown} tutor onChanged={changed} onUnsaved={onUnsaved}><Feedback view={view} onChanged={changed} />{view.exam.watch && <Timeline path={`${base}/attempts/${shown.attempt.id}/events`} />}</ResultView>}
            </div>
          )}
    </>
  );
}

/** An exam that may be taken several times, once it was started. */
function Attempts({ view, onChanged, children }: { view: ExamView; onChanged: () => Promise<void>; children: React.ReactNode }) {
  const { exam: e, right, used } = view;
  const [asking, setAsking] = useState(false);
  const { run, pending, error } = useAction();
  const left = right.kind === "AGAIN" || right.kind === "WAIT" || right.kind === "WAIT_GRADING";
  return (
    <Card>
      <CardHeader><CardTitle className="flex flex-wrap items-center justify-between gap-2"><span className="wrap-anywhere">{EXAM_KIND[e.kind]} · {e.title}</span><ExamStateBadge view={view} /></CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <ul className="list-disc pl-5 text-muted-foreground">{attemptTerms(e).map((t) => <li key={t}>{t}</li>)}</ul>
        {children}
        <p>{right.kind === "CONTINUE" ? `Học sinh đang làm lượt ${used}.` : left ? `Học sinh còn ${right.left} lượt.` : "Không còn lượt thi nào."}</p>
        {left && e.dueAt && <DueForm exam={e} hint="Đã có lượt thi nên chỉ dời hạn muộn hơn được." onChanged={onChanged} />}
        {left && <Button variant="outline" className="w-fit" onClick={() => setAsking(true)}>Kết thúc lượt thi</Button>}
        <ConfirmModal title="Kết thúc lượt thi?" action="Kết thúc lượt thi" open={asking} pending={pending} error={error} onClose={() => setAsking(false)}
          onConfirm={async () => { if (await run(async () => { await api(`/v1/assessments/exams/${e.id}/end`, { method: "POST" }); await onChanged(); })) setAsking(false); }}>
          <p>Học sinh không thi lại được nữa, dù còn {right.left} lượt. Việc này không đảo lại được.{e.answerPolicy === "AFTER_SUBMIT" && " Đáp án mở cho học sinh ngay."}</p>
        </ConfirmModal>
      </CardContent>
    </Card>
  );
}

/** When the page was left during the attempt. Only tells, never judges. */
function Timeline({ path }: { path: string }) {
  const { data, error, reload } = useLoad<AttemptEvent[]>(path);
  return (
    <Card>
      <CardHeader><CardTitle>Trong lúc làm bài</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Chỉ để tham khảo, có thể do mất mạng hoặc thông báo trên máy.</p>
        {error ? <ErrorBox error={error} onRetry={() => void reload()} /> : !data ? <Loading className="h-16" /> : data.length === 0 ? <p>Không ghi nhận lần rời trang nào.</p> : (
          <ol className="grid max-h-80 gap-1 overflow-y-auto" tabIndex={0} aria-label="Các mốc trong lúc làm bài">
            {data.map((e, i) => (
              <li key={i} className="flex flex-wrap gap-x-3">
                <span className="tabular-nums">{atTime(e.receivedAt)}</span><span>{WATCH_KIND[e.kind]}</span>
                {e.deviceAt && Math.abs(Date.parse(e.deviceAt) - Date.parse(e.receivedAt)) > 5000 && <span className="text-muted-foreground">giờ trên máy học sinh {atTime(e.deviceAt)}</span>}
              </li>
            ))}
          </ol>
        )}
      </CardContent>
    </Card>
  );
}
const clock = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", hour: "2-digit", minute: "2-digit", second: "2-digit" });
const atTime = (iso: string) => clock.format(new Date(iso));

/** What the learner gets besides the score: my comment and, when I kept them closed, the score, the answers and the explanations. */
function Feedback({ view, onChanged }: { view: ExamView; onChanged: () => Promise<void> }) {
  const { exam, right } = view;
  const [comment, setComment] = useState(exam.tutorComment ?? "");
  const [saved, setSaved] = useState(false);
  const [asking, setAsking] = useState(false);
  const { run, pending, error } = useAction();
  const release = (body: object) => run(async () => { await api(`/v1/assessments/exams/${exam.id}/release`, { method: "POST", body }); await onChanged(); });
  const scored = (view.official ?? view.attempt)?.scoreOpen, open = exam.answersOpen, explained = open && exam.explanationsOpen;
  const ends = ["AGAIN", "WAIT", "WAIT_GRADING"].includes(right.kind);
  const later = (policy: Exam["answerPolicy"]) => (policy === "AFTER_DUE" ? `Tự mở sau hạn nộp ${fmtDateTime(exam.dueAt)}.` : policy === "AFTER_SUBMIT" ? "Tự mở khi học sinh hết lượt thi." : "Đang đóng, chờ bạn mở.");
  return (
    <Card>
      <CardHeader><CardTitle>Nhận xét và đáp án</CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <form className="grid gap-2" onSubmit={async (e) => { e.preventDefault(); setSaved(await run(async () => { await api(`/v1/assessments/exams/${exam.id}`, { method: "PATCH", body: { tutorComment: comment } }); await onChanged(); })); }}>
          <Field label="Nhận xét cho học sinh" optional>
            <Textarea maxLength={2000} value={comment} onChange={(e) => { setComment(e.target.value); setSaved(false); }} />
          </Field>
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" className="w-fit" disabled={pending || comment.trim() === (exam.tutorComment ?? "")}>Lưu nhận xét</Button>
            <span role="status" className="text-muted-foreground">{saved ? "Đã lưu. Học sinh thấy nhận xét trong kết quả bài này." : ""}</span>
          </div>
        </form>
        <ul className="grid gap-3 border-t pt-4">
          <li className="flex flex-wrap items-center justify-between gap-2">
            <span><span className="font-medium">Điểm.</span> {scored ? "Học sinh xem được." : view.grading && exam.scorePolicy === "AFTER_SUBMIT" ? "Mở khi bạn trả bài." : later(exam.scorePolicy)}</span>
            {!scored && exam.scorePolicy !== "AFTER_SUBMIT" && <Button variant="outline" disabled={pending} onClick={() => void release({ score: "OPEN" })}>Mở điểm</Button>}
          </li>
          <li className="flex flex-wrap items-center justify-between gap-2">
            <span><span className="font-medium">Đáp án.</span> {open ? `Học sinh xem được từ ${fmtDateTime(exam.answersVisibleAt)}.` : later(exam.answerPolicy)}</span>
            {open ? <Button variant="outline" disabled={pending} onClick={() => void release({ answers: "CLOSED" })}>Đóng đáp án</Button>
              : right.kind !== "CONTINUE" && <Button disabled={pending} onClick={() => (ends ? setAsking(true) : void release({ answers: "OPEN" }))}>Mở đáp án cho học sinh</Button>}
          </li>
          <li className="flex flex-wrap items-center justify-between gap-2">
            <span><span className="font-medium">Lời giải.</span> {explained ? "Học sinh xem được." : exam.explanationPolicy === "AFTER_SUBMIT" ? "Mở cùng đáp án." : later(exam.explanationPolicy)}</span>
            {exam.explanationPolicy === "AFTER_SUBMIT" || explained ? <Button variant="outline" disabled={pending} onClick={() => void release({ explanations: "CLOSED" })}>Đóng lời giải</Button>
              : <Button variant="outline" disabled={pending} onClick={() => void release({ explanations: "OPEN" })}>{open ? "Mở lời giải" : "Mở cùng đáp án"}</Button>}
          </li>
        </ul>
        {!asking && <ErrorBox error={error} />}
        <ConfirmModal title="Mở đáp án ngay?" action="Mở đáp án" open={asking} pending={pending} error={error} onClose={() => setAsking(false)} onConfirm={async () => { if (await release({ answers: "OPEN" })) setAsking(false); }}>
          <p>Học sinh còn {right.left} lượt. Xem đáp án rồi thì không thi lại được, nên mở đáp án sẽ kết thúc các lượt thi. Đóng lại đáp án cũng không lấy lại lượt.</p>
        </ConfirmModal>
      </CardContent>
    </Card>
  );
}

function DueForm({ exam: e, hint, onChanged }: { exam: Exam; hint: string; onChanged: () => Promise<void> }) {
  const [due, setDue] = useState(e.dueAt ? toInputTime(e.dueAt) : "");
  const { run, pending, error } = useAction();
  return (
    <form className="grid gap-1.5" onSubmit={(event) => { event.preventDefault(); void run(async () => {
      try {
        await api(`/v1/assessments/exams/${e.id}`, { method: "PATCH", body: { dueAt: fromInputTime(due) } });
      } finally {
        await onChanged(); // also after a refusal: the learner may have just started
      }
    }); }}>
      <div className="flex flex-wrap items-end gap-2">
        <Field label="Hạn nộp">
          <Input type="datetime-local" required className="w-auto" min={toInputTime(new Date(appNow()).toISOString())} value={due} onChange={(event) => setDue(event.target.value)} />
        </Field>
        <Button type="submit" variant="outline" disabled={pending || !due || (!!e.dueAt && due === toInputTime(e.dueAt))}>Đổi hạn nộp</Button>
      </div>
      <p className="text-xs text-muted-foreground">{hint}</p>
      <ErrorBox error={error} />
    </form>
  );
}

function Unfinished({ view, onChanged }: { view: ExamView; onChanged: () => Promise<void> }) {
  const { exam: e, state } = view;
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
          {attemptTerms(e).map((t) => <p key={t}>{t}</p>)}
        </div>
        {state === "IN_PROGRESS" && <p>Học sinh đang làm bài. Hết giờ, hệ thống tự nộp và chấm những câu đã lưu.</p>}
        {state === "CANCELLED" && <p>Bạn đã thu hồi bài lúc {fmtDateTime(e.cancelledAt)}. Học sinh không làm được bài này.</p>}
        {mayChange && (
          <>
            <DueForm exam={e} hint={state === "MISSED" ? "Dời hạn nộp để mở lại bài cho học sinh." : "Đổi được tới khi học sinh bắt đầu làm."} onChanged={onChanged} />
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
