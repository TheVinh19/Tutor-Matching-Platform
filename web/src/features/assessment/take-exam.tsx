"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { Timer } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { EXAM_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError } from "@/lib/api";
import { cn } from "@/lib/utils";
import { ResultView } from "@/features/assessment/result-view";
import type { AttemptView, Choice, ExamResult, ExamView } from "@/types/api";
import { appNow } from "@/lib/app-time";

const LETTERS: Choice[] = ["A", "B", "C", "D"];
type Answers = Record<number, Choice>;

// Answers live only in the browser until submit; keep them across a reload of the page (sessionStorage may be blocked).
const storageKey = (attemptId: string) => `exam:${attemptId}`;
function loadAnswers(attemptId: string): Answers {
  try { return JSON.parse(sessionStorage.getItem(storageKey(attemptId)) ?? "{}"); } catch { return {}; }
}
function saveAnswers(attemptId: string, answers: Answers | null) {
  try {
    if (answers) sessionStorage.setItem(storageKey(attemptId), JSON.stringify(answers));
    else sessionStorage.removeItem(storageKey(attemptId));
  } catch { /* storage unavailable: answers stay in memory only */ }
}

const clock = (ms: number) => {
  const s = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
};

/** /learner/exams/[id]?plan=: intro, then one timed attempt (auto-submit at the deadline), then the result. */
export function TakeExam({ id, planId }: { id: string; planId: string | undefined }) {
  const { data, error } = useLoad<ExamView[]>(planId ? `/v1/assessments/exams?planId=${planId}` : null);
  const view = data?.find((v) => v.exam.id === id);
  const submitted = !!view?.attempt?.submittedAt;
  const loaded = useLoad<ExamResult>(submitted ? `/v1/assessments/exams/${id}/result` : null);
  const [result, setResult] = useState<ExamResult | null>(null);
  const [attempt, setAttempt] = useState<AttemptView | null>(null);
  const start = useAction();

  if (!planId) return <p className="text-sm">Thiếu thông tin kỳ học. <Link href="/learner/exams" className="text-primary hover:underline">Về danh sách bài kiểm tra</Link></p>;
  if (error) return <ErrorBox error={error} />;
  if (!data) return <p className="text-sm text-muted-foreground">Đang tải…</p>;
  if (!view) return <p className="text-sm">Không tìm thấy bài kiểm tra. <Link href="/learner/exams" className="text-primary hover:underline">Về danh sách</Link></p>;

  const shown = result ?? loaded.data;
  if (shown) return <><BackLink /><ResultView result={shown} /></>;
  if (submitted) return loaded.error ? <ErrorBox error={loaded.error} /> : <p className="text-sm text-muted-foreground">Đang tải kết quả…</p>;
  if (attempt) return <><BackLink /><AttemptForm examId={id} attempt={attempt} onDone={setResult} /></>;

  const e = view.exam;
  const resuming = !!view.attempt;
  return (
    <>
      <BackLink />
      <Card className="max-w-xl">
        <CardHeader><CardTitle>{EXAM_KIND[e.kind]} · {e.title}</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <p>{e.questionCount} câu trắc nghiệm, {e.durationMinutes} phút{e.topics && <> · chủ đề: {e.topics.split("\n").join(", ")}</>}.</p>
          {e.instructions && <p className="rounded-lg bg-muted px-3 py-2 whitespace-pre-line">{e.instructions}</p>}
          <ul className="list-disc pl-5 text-muted-foreground">
            <li>Chỉ làm một lượt. Đồng hồ chạy từ lúc bấm bắt đầu, kể cả khi bạn đóng trang.</li>
            <li>Hết giờ bài tự nộp. Bài nộp sau hạn vẫn được chấm nhưng ghi là nộp muộn.</li>
            <li>Điểm chỉ để theo dõi tiến bộ, không ảnh hưởng nghiệm thu hay thanh toán.</li>
          </ul>
          <ErrorBox error={start.error} />
          <Button className="w-fit" disabled={start.pending}
            onClick={() => start.run(async () => setAttempt(await api<AttemptView>(`/v1/assessments/exams/${id}/start`, { method: "POST" })))}>
            {resuming ? "Tiếp tục làm bài" : "Bắt đầu làm bài"}
          </Button>
        </CardContent>
      </Card>
    </>
  );
}

function BackLink() {
  return <Link href="/learner/exams" className="mb-4 inline-block text-sm text-primary hover:underline">← Bài kiểm tra</Link>;
}

function AttemptForm({ examId, attempt, onDone }: { examId: string; attempt: AttemptView; onDone: (r: ExamResult) => void }) {
  const [answers, setAnswers] = useState<Answers>(() => loadAnswers(attempt.attemptId));
  const [now, setNow] = useState(() => appNow());
  const [confirming, setConfirming] = useState(false);
  const submit = useAction();
  const sent = useRef(false);
  const answersRef = useRef(answers);
  answersRef.current = answers;
  const deadline = new Date(attempt.deadlineAt).getTime();
  const left = deadline - now;
  const unanswered = attempt.items.filter((i) => !answers[i.position]).length;

  const send = useCallback(() => {
    if (sent.current) return; // the timer and the button must not both submit
    sent.current = true;
    void submit.run(async () => {
      const body = { answers: Object.entries(answersRef.current).map(([position, choice]) => ({ position: Number(position), choice })) };
      try {
        const r = await api<ExamResult>(`/v1/assessments/exams/${examId}/submit`, { method: "POST", body });
        saveAnswers(attempt.attemptId, null);
        onDone(r);
      } catch (e) {
        if (e instanceof ApiError && e.code === "ALREADY_SUBMITTED") { // submitted from another tab
          saveAnswers(attempt.attemptId, null);
          onDone(await api<ExamResult>(`/v1/assessments/exams/${examId}/result`));
          return;
        }
        sent.current = false;
        throw e;
      }
    });
  }, [attempt.attemptId, examId, onDone, submit]);

  useEffect(() => {
    const t = setInterval(() => setNow(appNow()), 1000);
    return () => clearInterval(t);
  }, []);
  useEffect(() => { if (left <= 0) send(); }, [left, send]);

  const choose = (position: number, choice: Choice) => {
    const next = { ...answers, [position]: choice };
    setAnswers(next);
    saveAnswers(attempt.attemptId, next);
  };

  return (
    <div className="grid gap-4">
      <div className="sticky top-14 z-[5] flex flex-wrap items-center justify-between gap-3 rounded-lg border bg-background/95 px-3 py-2 backdrop-blur">
        <span className={cn("flex items-center gap-1.5 font-medium tabular-nums", left < 60_000 && "text-destructive")} role="timer" aria-live="off">
          <Timer className="size-4" aria-hidden /> Còn {clock(left)}
        </span>
        <span className="text-sm text-muted-foreground">Đã làm {attempt.items.length - unanswered}/{attempt.items.length}</span>
        <nav aria-label="Chuyển tới câu" className="flex flex-wrap gap-1">
          {attempt.items.map((i) => (
            <a key={i.position} href={`#q${i.position}`}
              className={cn("flex size-7 items-center justify-center rounded-md border text-xs", answers[i.position] && "border-primary bg-primary text-primary-foreground")}>
              {i.position}
            </a>
          ))}
        </nav>
      </div>
      <ol className="grid gap-3">
        {attempt.items.map((item) => (
          <li key={item.position} id={`q${item.position}`} className="grid scroll-mt-32 gap-2 rounded-lg border bg-white p-3 text-sm">
            <div className="grid gap-1"><span className="font-medium">Câu {item.position}</span><MathText text={item.content} /></div>
            <div role="radiogroup" aria-label={`Câu ${item.position}`} className="grid gap-1.5">
              {item.options.map((o, i) => {
                const letter = LETTERS[i];
                const on = answers[item.position] === letter;
                return (
                  <button key={letter} type="button" role="radio" aria-checked={on} disabled={submit.pending}
                    onClick={() => choose(item.position, letter)}
                    className={cn("flex min-w-0 gap-1.5 rounded-md border px-3 py-2 text-left hover:bg-accent", on && "border-primary bg-primary/10")}>
                    <span className="font-medium">{letter}.</span> <MathText text={o} className="min-w-0" />
                  </button>
                );
              })}
            </div>
          </li>
        ))}
      </ol>
      <ErrorBox error={submit.error} />
      {confirming ? (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border p-3 text-sm">
          <span>{unanswered > 0 ? `Còn ${unanswered} câu chưa làm. ` : ""}Nộp bài? Sau khi nộp không làm lại được.</span>
          <Button size="sm" disabled={submit.pending} onClick={send}>Nộp bài</Button>
          <Button size="sm" variant="ghost" onClick={() => setConfirming(false)}>Làm tiếp</Button>
        </div>
      ) : (
        <Button className="w-fit" disabled={submit.pending} onClick={() => setConfirming(true)}>Nộp bài</Button>
      )}
    </div>
  );
}
