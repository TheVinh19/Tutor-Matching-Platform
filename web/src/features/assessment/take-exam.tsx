"use client";
import { memo, useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { Timer } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, Loading, StatusBadge, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { EXAM_KIND, EXAM_STATE } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtScore } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import { chosen, type Answer, type Sheet } from "@/features/assessment/answers";
import { ResultView } from "@/features/assessment/result-view";
import { isOver } from "@/features/assessment/attempt-sync";
import { useAttempt } from "@/features/assessment/use-attempt";
import type { Saving } from "@/features/assessment/composer/use-draft";
import type { AttemptItem, AttemptView, Choice, Exam, ExamResult, ExamState, ExamView } from "@/types/api";

const LETTERS: Choice[] = ["A", "B", "C", "D"];
export const HANDED_IN: ExamState[] = ["GRADING", "SUBMITTED"];
/** The server takes no longer essay. */
const MAX_TEXT = 20_000;
const answered = (sheet: Sheet, position: number) => !!chosen(sheet, position)?.trim();
const saveTime = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", hour: "2-digit", minute: "2-digit", second: "2-digit" });
const clock = (ms: number) => {
  const s = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
};

/** /learner/exams/[id]: intro, then the one timed attempt, then the result. An attempt under way opens again at once, on any device. */
export function TakeExam({ id, accountId }: { id: string; accountId: string }) {
  const { data: view, error, reload } = useLoad<ExamView>(`/v1/assessments/exams/${id}`);
  const loaded = useLoad<ExamResult>(view && HANDED_IN.includes(view.state) ? `/v1/assessments/exams/${id}/result` : null);
  const [result, setResult] = useState<ExamResult | null>(null);
  const [attempt, setAttempt] = useState<AttemptView | null>(null);
  const { run, pending, error: startError } = useAction();

  const begin = useCallback(() => run(async () => {
    try {
      setAttempt(await api<AttemptView>(`/v1/assessments/exams/${id}/start`, { method: "POST" }));
    } catch (e) {
      if (!isOver(e)) throw e;
      const { attempt } = await api<ExamView>(`/v1/assessments/exams/${id}`);
      if (!attempt) throw e;
      setResult(await api<ExamResult>(`/v1/assessments/exams/${id}/attempts/${attempt.id}/submit`, { method: "POST", body: { answers: [] } }));
    }
  }), [id, run]);
  const resuming = view?.state === "IN_PROGRESS";
  useEffect(() => { if (resuming) void begin(); }, [resuming, begin]);

  const back = <Link href="/learner/exams" className="max-md:tap mb-4 inline-block text-sm text-primary hover:underline">← Bài kiểm tra</Link>;
  const shown = result ?? loaded.data;
  if (shown) return <>{back}<ResultView result={shown} /></>;
  if (view && attempt) return <>{back}<AttemptForm accountId={accountId} exam={view.exam} attempt={attempt} onDone={setResult} /></>;
  const failed = error ?? loaded.error ?? (resuming ? startError : null);
  if (failed) return <>{back}<ErrorBox error={failed} onRetry={() => void (error ? reload() : loaded.error ? loaded.reload() : begin())} /></>;
  if (!view || HANDED_IN.includes(view.state) || resuming) return <>{back}<Loading className="h-64" /></>;

  const e = view.exam;
  return (
    <>
      {back}
      <Card className="max-w-xl">
        <CardHeader><CardTitle className="wrap-anywhere">{EXAM_KIND[e.kind]} · {e.title}</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <p>{e.questionCount} câu, {e.durationMinutes} phút{e.topics && <> · chủ đề: {e.topics.split("\n").join(", ")}</>}.</p>
          {e.instructions && <p className="rounded-lg bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{e.instructions}</p>}
          {view.state === "OPEN" ? (
            <>
              <ul className="list-disc pl-5 text-muted-foreground">
                <li>Chỉ làm một lượt. Đồng hồ chạy từ lúc bấm bắt đầu, kể cả khi bạn đóng trang.</li>
                <li>Câu trả lời và bài viết được tự lưu. Tải lại trang hoặc đổi máy thì làm tiếp được.</li>
                <li>Hết giờ, bài tự nộp với những gì đã lưu.</li>
                {e.dueAt && <li className="font-medium text-foreground">Hạn nộp {fmtDateTime(e.dueAt)}. Bắt đầu muộn thì thời gian làm bài ngắn lại.</li>}
                <li>Điểm chỉ để theo dõi tiến bộ, không ảnh hưởng nghiệm thu hay thanh toán.</li>
              </ul>
              <ErrorBox error={startError} />
              <Button className="w-fit" disabled={pending} onClick={() => void begin()}>Bắt đầu làm bài</Button>
            </>
          ) : (
            <>
              <StatusBadge value={EXAM_STATE[view.state]} />
              <p>
                {view.state === "SCHEDULED" ? `Bài mở lúc ${fmtDateTime(e.openAt)}${e.dueAt ? `, hạn nộp ${fmtDateTime(e.dueAt)}` : ""}.`
                  : view.state === "MISSED" ? `Bài đã quá hạn nộp lúc ${fmtDateTime(e.dueAt)}. Nếu vẫn cần làm, hãy nhờ gia sư dời hạn nộp.`
                    : "Gia sư đã thu hồi bài này. Bạn không cần làm nữa."}
              </p>
              {view.state !== "CANCELLED" && <Button variant="outline" className="w-fit" onClick={() => void reload()}>Tải lại</Button>}
            </>
          )}
        </CardContent>
      </Card>
    </>
  );
}

function AttemptForm({ accountId, exam, attempt, onDone }: { accountId: string; exam: Exam; attempt: AttemptView; onDone: (r: ExamResult) => void }) {
  const { sheet, saving, skew, over, overError, pick, submit, timeUp } = useAttempt(accountId, attempt, onDone);
  const [confirming, setConfirming] = useState(false);
  const { run, pending, error } = useAction();
  const unanswered = attempt.items.filter((i) => !answered(sheet, i.position)).length;
  const frozen = over || pending;

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{exam.title}</h1>
      {exam.instructions && (
        <details className="text-sm">
          <summary className="w-fit cursor-pointer text-muted-foreground hover:text-foreground">Hướng dẫn làm bài</summary>
          <p className="mt-1 rounded-lg bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{exam.instructions}</p>
        </details>
      )}
      <div className="sticky top-14 z-[5] grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-background/95 px-3 py-2 backdrop-blur">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
          <Clock deadline={Date.parse(attempt.deadlineAt)} skew={skew} onTimeUp={timeUp} />
          <span className="text-muted-foreground">Đã làm {attempt.items.length - unanswered}/{attempt.items.length}</span>
          <SaveState saving={saving} conflicts={Object.keys(sheet.conflicts)} over={over} overError={overError} />
        </div>
        <nav aria-label="Chuyển tới câu" className="-mx-1 flex gap-1 overflow-x-auto p-1 lg:flex-wrap">
          {attempt.items.map(({ position }) => {
            const theirs = position in sheet.conflicts;
            const done = answered(sheet, position);
            return (
              <a key={position} href={`#q${position}`} aria-label={`Câu ${position}${theirs ? ", chờ bạn chọn" : done ? ", đã làm" : ", chưa làm"}`}
                className={cn("flex size-9 shrink-0 items-center justify-center rounded-md border text-sm focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none",
                  theirs ? "border-warning bg-warning-soft text-warning" : done && "border-primary bg-primary text-primary-foreground")}>
                {position}
              </a>
            );
          })}
        </nav>
      </div>
      <ol className="grid grid-cols-[minmax(0,1fr)] gap-3">
        {attempt.items.map((item) => {
          const Shown = item.type === "ESSAY" ? Essay : Question;
          return <Shown key={item.position} item={item} mine={chosen(sheet, item.position)} theirs={sheet.conflicts[item.position]} frozen={frozen} onPick={pick} />;
        })}
      </ol>
      <ErrorBox error={error} />
      {confirming && !over ? (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border p-3 text-sm">
          <span className="w-full">{unanswered > 0 ? `Còn ${unanswered} câu chưa làm. ` : ""}Nộp bài? Sau khi nộp không làm lại được.</span>
          <Button autoFocus disabled={pending} onClick={() => void run(submit)}>{pending ? "Đang nộp…" : "Nộp bài"}</Button>
          <Button variant="ghost" disabled={pending} onClick={() => setConfirming(false)}>Làm tiếp</Button>
        </div>
      ) : (
        <Button className="w-fit" disabled={frozen} onClick={() => setConfirming(true)}>Nộp bài</Button>
      )}
    </div>
  );
}

/** Ticks alone, so the questions are not drawn again every second. */
export function Clock({ deadline, skew, onTimeUp }: { deadline: number; skew: number; onTimeUp: () => void }) {
  const [now, setNow] = useState(() => appNow() + skew);
  useEffect(() => {
    const timer = setInterval(() => setNow(appNow() + skew), 1000);
    return () => clearInterval(timer);
  }, [skew]);
  const left = deadline - now;
  const up = left <= 0;
  useEffect(() => { if (up) onTimeUp(); }, [up, onTimeUp]);
  return (
    <span className={cn("flex items-center gap-1.5 text-base font-semibold tabular-nums", left < 60_000 && "text-destructive")}>
      <Timer className="size-4" aria-hidden />
      <span role="timer" aria-live="off">Còn {clock(left)}</span>
      <span role="status" className="sr-only">{up ? "" : left < 60_000 ? "Còn dưới một phút" : left < 300_000 ? "Còn dưới năm phút" : ""}</span>
    </span>
  );
}

function SaveState({ saving, conflicts, over, overError }: { saving: Saving; conflicts: string[]; over: boolean; overError: Error | null }) {
  const bad = over ? overError !== null : saving.kind === "offline" || saving.kind === "refused";
  const text = over ? (overError ? "Hết giờ nhưng chưa nộp được, đang thử lại. Những câu đã lưu vẫn được chấm." : "Hết giờ. Đang nộp bài…")
    : saving.kind === "offline" ? "Chưa lưu được, sẽ gửi lại khi có mạng"
      : saving.kind === "refused" ? `Chưa lưu được: ${saving.message}`
        : conflicts.length > 0 ? `Câu ${conflicts.join(", ")} chờ bạn chọn câu trả lời`
          : saving.kind === "saving" ? "Đang lưu…"
            : saving.at ? `Đã lưu lúc ${saveTime.format(saving.at)}` : "";
  return <span role="status" className={cn(bad ? "font-medium text-destructive" : "text-muted-foreground")}>{text}</span>;
}

type QuestionProps = {
  item: AttemptItem; mine: string | null;
  /** Answered on another device while I was answering here. */
  theirs: Answer | undefined;
  frozen: boolean; onPick: (position: number, choice: string | null, writing?: boolean) => void;
};

const Essay = memo(function Essay({ item, mine, theirs, frozen, onPick }: QuestionProps) {
  const { position } = item;
  const words = mine?.trim() ? mine.trim().split(/\s+/).length : 0;
  return (
    <li id={`q${position}`} className={cn("grid scroll-mt-44 gap-2 rounded-lg border bg-white p-3 text-sm", theirs && "border-warning")}>
      <div className="grid gap-1">
        <span className="font-medium">Câu {position} · Bài viết <span className="font-normal text-muted-foreground">({fmtScore(item.maxPoints)} điểm, gia sư chấm)</span></span>
        <MathText text={item.content} />
      </div>
      {theirs && !frozen && (
        <div role="alert" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <span>Bài viết này vừa được sửa trên thiết bị khác. Bạn giữ bản nào? Bản kia sẽ mất.</span>
          <p className="max-h-60 overflow-y-auto rounded-md bg-white px-3 py-2 whitespace-pre-line wrap-anywhere">
            <span className="block text-xs text-muted-foreground">Bản trên thiết bị khác</span>{theirs.choice ?? "(bỏ trống)"}
          </p>
          <div className="flex flex-wrap gap-2">
            <Button onClick={() => onPick(position, mine)}>Giữ bản ở đây</Button>
            <Button variant="outline" onClick={() => onPick(position, theirs.choice)}>Lấy bản trên thiết bị khác</Button>
          </div>
        </div>
      )}
      <Textarea aria-label={`Bài viết câu ${position}`} aria-describedby={`q${position}-count`} className="min-h-64" maxLength={MAX_TEXT} disabled={frozen}
        readOnly={theirs !== undefined} value={mine ?? ""} onChange={(e) => onPick(position, e.target.value || null, true)} />
      <p id={`q${position}-count`} className={cn("text-xs", (mine?.length ?? 0) >= MAX_TEXT ? "text-destructive" : "text-muted-foreground")}>
        {(mine?.length ?? 0) >= MAX_TEXT ? "Đã tới độ dài tối đa của bài viết." : `${words} từ`}
      </p>
    </li>
  );
});

const Question = memo(function Question({ item, mine, theirs, frozen, onPick }: QuestionProps) {
  const { position } = item;
  return (
    <li id={`q${position}`} className={cn("grid scroll-mt-44 gap-2 rounded-lg border bg-white p-3 text-sm", theirs && "border-warning")}>
      <div className="grid gap-1"><span className="font-medium">Câu {position}</span><MathText text={item.content} /></div>
      {theirs && !frozen && (
        <div role="alert" className="flex flex-wrap items-center gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <span className="w-full">Trên thiết bị khác, câu này {theirs.choice ? `vừa được chọn ${theirs.choice}` : "vừa được bỏ trống"}. Ở đây bạn chọn {mine}. Bạn giữ câu trả lời nào?</span>
          <Button onClick={() => onPick(position, mine)}>Giữ {mine}</Button>
          <Button variant="outline" onClick={() => onPick(position, theirs.choice)}>{theirs.choice ? `Lấy ${theirs.choice}` : "Bỏ trống"}</Button>
        </div>
      )}
      <div role="radiogroup" aria-label={`Câu ${position}`} className="grid gap-1.5">
        {item.options.map((option, i) => {
          const letter = LETTERS[i];
          const on = mine === letter;
          return (
            <button key={letter} type="button" role="radio" aria-checked={on} disabled={frozen} onClick={() => onPick(position, letter)}
              className={cn("flex min-w-0 gap-1.5 rounded-md border px-3 py-2 text-left hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none", on && "border-primary bg-primary/10")}>
              <span className="font-medium">{letter}.</span> <MathText text={option} className="min-w-0" />
            </button>
          );
        })}
      </div>
    </li>
  );
});
