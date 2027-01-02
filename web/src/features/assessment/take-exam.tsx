"use client";
import { memo, useCallback, useEffect, useState, useSyncExternalStore } from "react";
import Link from "next/link";
import { Maximize, Timer } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, Loading, StatusBadge, useAction } from "@/components/common";
import { EXAM_KIND, EXAM_STATE, MARK_RULE, QUESTION_TYPE } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtScore } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import { chosen, type Answer, type Sheet } from "@/features/assessment/answers";
import { sayAnswer } from "@/features/assessment/questions/answer-code";
import { divided, grouped, numberOf, sectionName } from "@/features/assessment/questions/groups";
import { QuestionView } from "@/features/assessment/questions/question-view";
import { PartsTable, Sections } from "@/features/assessment/questions/sections";
import { Working, type Work } from "@/features/assessment/questions/working";
import { PaperSplit, usePaper } from "@/features/assessment/paper-view";
import { ResultView } from "@/features/assessment/result-view";
import { isOver } from "@/features/assessment/attempt-sync";
import { useAttempt } from "@/features/assessment/use-attempt";
import { useTimes, useWatch } from "@/features/assessment/use-watch";
import type { Saving } from "@/features/assessment/composer/use-draft";
import { AttemptHistory, attemptTerms, Retakes, useAttemptChoice } from "./attempt-history";
import type { AttemptItem, AttemptList, AttemptView, Exam, ExamDetail, ExamResult, ExamState } from "@/types/api";

export const HANDED_IN: ExamState[] = ["GRADING", "SUBMITTED"];
const answered = (sheet: Sheet, position: number) => !!chosen(sheet, position)?.trim();
const saveTime = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", hour: "2-digit", minute: "2-digit", second: "2-digit" });
const clock = (ms: number) => {
  const s = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
};

/** /learner/exams/[id]: intro, then a timed attempt, then the results, maybe with another attempt. One under way opens again at once, on any device. */
export function TakeExam({ id, accountId }: { id: string; accountId: string }) {
  const { data: view, error, reload } = useLoad<ExamDetail>(`/v1/assessments/exams/${id}`);
  const list = useLoad<AttemptList>(view && view.exam.maxAttempts > 1 && HANDED_IN.includes(view.state) ? `/v1/assessments/exams/${id}/attempts` : null);
  const at = useAttemptChoice(view, list.data);
  const loaded = useLoad<ExamResult>(view && at.id && HANDED_IN.includes(view.state) ? `/v1/assessments/exams/${id}/attempts/${at.id}/result` : null);
  const [result, setResult] = useState<ExamResult | null>(null);
  const [attempt, setAttempt] = useState<AttemptView | null>(null);
  const { run, pending, error: startError } = useAction();

  const { reload: reloadList } = list;
  /** no: the attempt to start; none to go on with the one that runs. meant: its number as this tab knows it. */
  const begin = useCallback((no?: number, meant = no) => run(async () => {
    try {
      setAttempt(await api<AttemptView>(`/v1/assessments/exams/${id}/start`, { method: "POST", body: no && { no } }));
      setResult(null);
    } catch (e) {
      if (!isOver(e)) throw e;
      const { attempt } = await api<ExamDetail>(`/v1/assessments/exams/${id}`);
      if (!attempt) throw e;
      if (attempt.no !== meant) { // another tab or device has gone on: that attempt is not for this tab to hand in
        await Promise.all([reload(), reloadList()]);
        return;
      }
      setResult(await api<ExamResult>(`/v1/assessments/exams/${id}/attempts/${attempt.id}/submit`, { method: "POST", body: { answers: [] } }));
    }
  }), [id, run, reload, reloadList]);
  const resuming = view?.state === "IN_PROGRESS" ? view.attempt!.no : null;
  useEffect(() => { if (resuming) void begin(undefined, resuming); }, [resuming, begin]);

  const back = <Link href="/learner/exams" className="max-md:tap mb-4 inline-block text-sm text-primary hover:underline">← Bài kiểm tra</Link>;
  if (view && attempt) {
    return <>{back}<AttemptForm key={attempt.attemptId} accountId={accountId} exam={view.exam} attempt={attempt} onDone={(r) => { setResult(r); setAttempt(null); at.choose(null); if (view.exam.maxAttempts > 1) { void reload(); void list.reload(); } }} /></>;
  }
  const own = result && (!at.chosen || at.chosen === result.attempt.no) ? result : null; // what handing in said, until the same is loaded
  const shown = own && own.attempt.id !== loaded.data?.attempt.id ? own : loaded.data;
  if (shown) {
    return (
      <>{back}
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
          {view && view.exam.maxAttempts > 1 && view.used > 0 && (
            <Retakes view={view} pending={pending} error={startError} onStart={() => void begin(view.used + 1)} onEnded={async () => { setResult(null); await Promise.all([reload(), list.reload(), loaded.reload()]); }}
              onReload={() => void reload()}>{list.data && <AttemptHistory list={list.data} shown={shown.attempt.no} onShow={at.choose} />}</Retakes>
          )}
          <ResultView key={shown.attempt.id} result={shown} onChanged={async () => { await Promise.all([reload(), loaded.reload()]); setResult(null); }} />
        </div>
      </>
    );
  }
  const failed = error ?? list.error ?? loaded.error ?? (resuming ? startError : null);
  if (failed) return <>{back}<ErrorBox error={failed} onRetry={() => void (error ? reload() : list.error ? list.reload() : loaded.error ? loaded.reload() : begin(undefined, resuming ?? undefined))} /></>;
  if (!view || HANDED_IN.includes(view.state) || resuming) return <>{back}<Loading className="h-64" /></>;

  const e = view.exam;
  return (
    <>
      {back}
      <Card className="max-w-xl">
        <CardHeader><CardTitle className="wrap-anywhere">{EXAM_KIND[e.kind]} · {e.title}</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <p>{e.questionCount} câu, {e.durationMinutes} phút{e.topics && <> · chủ đề: {e.topics.split("\n").join(", ")}</>}.</p>
          <PartsTable parts={view.parts} />
          {e.instructions && <p className="rounded-lg bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{e.instructions}</p>}
          {view.state === "OPEN" ? (
            <>
              <ul className="list-disc pl-5 text-muted-foreground">
                {attemptTerms(e).map((t) => <li key={t}>{t}</li>)}
                <li>Đồng hồ chạy từ lúc bấm bắt đầu, kể cả khi bạn đóng trang.</li>
                <li>Câu trả lời, bài viết và ảnh bài giải được tự lưu. Tải lại trang hoặc đổi máy thì làm tiếp được.</li>
                <li>Hết giờ, bài tự nộp với những gì đã lưu.</li>
                {e.dueAt && <li className="font-medium text-foreground">Hạn nộp {fmtDateTime(e.dueAt)}. Bắt đầu muộn thì thời gian làm bài ngắn lại.</li>}
                <li>Điểm chỉ để theo dõi tiến bộ, không ảnh hưởng nghiệm thu hay thanh toán.</li>
              </ul>
              <ErrorBox error={startError} />
              <Button className="w-fit" disabled={pending} onClick={() => void begin(1)}>Bắt đầu làm bài</Button>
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
  const [active, setActive] = useState<number | null>(null); // the question being answered: its page opens, and it stays so on another page
  const times = useTimes(accountId, attempt, active);
  useWatch(attempt, exam.watch);
  const { sheet, saving, skew, over, overError, pick, submit, timeUp } = useAttempt(accountId, attempt, onDone, times);
  const [confirming, setConfirming] = useState(false);
  const { run, pending, error } = useAction();
  const [works, setWorks] = useState<Record<number, Work>>(() => Object.fromEntries(attempt.items.map((i) => [i.position, { count: i.files.length, busy: false }])));
  const onWork = useCallback((position: number, work: Work) => setWorks((now) => ({ ...now, [position]: work })), []);
  const isDone = (position: number) => answered(sheet, position) || works[position].count > 0;
  const unanswered = attempt.items.filter((i) => !isDone(i.position)).length;
  const sendingPages = attempt.items.filter((i) => works[i.position].busy).map((i) => numberOf(i.position, i.paper));
  const frozen = over || pending;
  const numbers = new Map(attempt.items.map((i) => [i.position, numberOf(i.position, i.paper)]));
  const paper = usePaper(), { show, open } = paper;
  const onSelect = useCallback((item: AttemptItem) => { setActive(item.position); show({ ...item.paper! }); }, [show]);
  const onPage = useCallback((item: AttemptItem) => { setActive(item.position); open(item.paper!); }, [open]);
  const clock = <Clock deadline={Date.parse(attempt.deadlineAt)} skew={skew} onTimeUp={timeUp} />;
  const handIn = (
    <div className="grid gap-4">
      <ErrorBox error={error} />
      {confirming && !over ? (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border p-3 text-sm">
          <span className="w-full">{unanswered > 0 ? `Còn ${unanswered} câu chưa làm. ` : ""}Nộp bài? Sau khi nộp không sửa được lượt này.</span>
          <Button autoFocus disabled={pending} onClick={() => void run(async () => {
            if (sendingPages.length > 0) throw new Error(`Ảnh bài giải câu ${sendingPages.join(", ")} chưa gửi xong. Chờ gửi xong, hoặc bỏ ảnh đó rồi nộp lại`);
            await submit();
          })}>{pending ? "Đang nộp…" : "Nộp bài"}</Button>
          <Button variant="ghost" disabled={pending} onClick={() => setConfirming(false)}>Làm tiếp</Button>
        </div>
      ) : (
        <Button className="w-fit" disabled={frozen} onClick={() => setConfirming(true)}>Nộp bài</Button>
      )}
    </div>
  );
  const questions = (
    <Sections layout={attempt} items={attempt.items} render={(item) => (
      <Question key={item.position} item={item} mine={chosen(sheet, item.position)} theirs={sheet.conflicts[item.position]} frozen={frozen} active={active === item.position} onSelect={onSelect} onPage={onPage}
        path={`/v1/assessments/exams/${attempt.examId}/attempts/${attempt.attemptId}`} store={`exam:${accountId}:${attempt.attemptId}`} onPick={pick} onWork={onWork} />
    )} />
  );

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{exam.title}</h1>
      {(exam.maxAttempts > 1 || attempt.variantCode) && <p className="text-sm text-muted-foreground">{[exam.maxAttempts > 1 && `Lượt ${attempt.no}/${exam.maxAttempts}`, attempt.variantCode && `Mã đề ${attempt.variantCode}`].filter(Boolean).join(" · ")}</p>}
      {exam.instructions && (
        <details className="text-sm">
          <summary className="w-fit cursor-pointer text-muted-foreground hover:text-foreground">Hướng dẫn làm bài</summary>
          <p className="mt-1 rounded-lg bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{exam.instructions}</p>
        </details>
      )}
      <div className="sticky top-14 z-[5] grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-background/95 px-3 py-2 backdrop-blur">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
          {clock}
          <span className="text-muted-foreground">Đã làm {attempt.items.length - unanswered}/{attempt.items.length}</span>
          {exam.watch && <FullScreen />}
          <SaveState saving={saving} conflicts={Object.keys(sheet.conflicts).map((p) => numbers.get(Number(p))!)} over={over} overError={overError} />
        </div>
        <nav aria-label="Chuyển tới câu" className="-mx-1 flex gap-1 overflow-x-auto p-1 lg:flex-wrap">
          {grouped(attempt, attempt.items).map(({ section, items }, i) => items.length > 0 && <span key={section.id ?? i} className="flex shrink-0 items-center gap-1 lg:shrink lg:flex-wrap">
          {divided(attempt) && <span className="px-1 text-xs whitespace-nowrap text-muted-foreground" title={sectionName(section, i)}>Phần {i + 1}</span>}
          {items.map((item) => {
            const { position } = item, theirs = position in sheet.conflicts;
            const done = isDone(position);
            return (
              <a key={position} href={`#q${position}`} onClick={item.paper ? () => onSelect(item) : undefined} aria-label={`Câu ${numbers.get(position)}${theirs ? ", chờ bạn chọn" : done ? ", đã làm" : ", chưa làm"}`}
                className={cn("flex size-9 shrink-0 items-center justify-center rounded-md border text-sm focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none",
                  theirs ? "border-warning bg-warning-soft text-warning" : done && "border-primary bg-primary text-primary-foreground")}>
                {numbers.get(position)}
              </a>
            );
          })}
          </span>)}
        </nav>
      </div>
      {attempt.pages.length > 0
        ? <PaperSplit pages={attempt.pages} paper={paper} bar={<span className="ml-auto lg:hidden">{clock}</span>}><div className="grid grid-cols-[minmax(0,1fr)] gap-4">{questions}{handIn}</div></PaperSplit>
        : <>{questions}{handIn}</>}
    </div>
  );
}

/** Only offered: leaving it is told to the tutor of an exam that says so, staying out of it is not. */
function FullScreen() {
  const able = useSyncExternalStore(noChange, () => document.fullscreenEnabled, () => false);
  return able && <Button size="sm" variant="ghost" onClick={() => void (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()).catch(() => {})}><Maximize aria-hidden /> Toàn màn hình</Button>;
}
const noChange = () => () => {};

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

function SaveState({ saving, conflicts, over, overError }: { saving: Saving; conflicts: number[]; over: boolean; overError: Error | null }) {
  const bad = over ? overError !== null : saving.kind === "offline" || saving.kind === "refused";
  const text = over ? (overError ? "Hết giờ nhưng chưa nộp được, đang thử lại. Những câu đã lưu vẫn được chấm." : "Hết giờ. Đang nộp bài…")
    : saving.kind === "offline" ? "Chưa lưu được, sẽ gửi lại khi có mạng"
      : saving.kind === "refused" ? `Chưa lưu được: ${saving.message}`
        : conflicts.length > 0 ? `Câu ${conflicts.join(", ")} chờ bạn chọn câu trả lời`
          : saving.kind === "saving" ? "Đang lưu…"
            : saving.at ? `Đã lưu lúc ${saveTime.format(saving.at)}` : "";
  return <span role="status" className={cn(bad ? "font-medium text-destructive" : "text-muted-foreground")}>{text}</span>;
}

/** One question: its text, unless it stands on a page of the exam, where to answer and, for an essay, photos of the working. */
const Question = memo(function Question({ item, mine, theirs, frozen, active, path, store, onPick, onWork, onSelect, onPage }: {
  item: AttemptItem; mine: string | null;
  /** Answered on another device while I was answering here. */
  theirs: Answer | undefined;
  frozen: boolean; /** Of the attempt. */ path: string; /** Of the attempt in this browser. */ store: string; onPick: (position: number, choice: string | null, writing?: boolean) => void; onWork: (position: number, work: Work) => void;
  active: boolean; /** The learner turns to this question; with onPage to look at its page. */ onSelect: (item: AttemptItem) => void; onPage: (item: AttemptItem) => void;
}) {
  const { position, type, paper } = item, no = numberOf(position, paper);
  const essay = type === "ESSAY";
  return (
    <li id={`q${position}`} aria-current={active || undefined} className={cn("grid grid-cols-[minmax(0,1fr)] scroll-mt-44 gap-2 rounded-lg border bg-white p-3 text-sm", active && "border-primary/50 ring-2 ring-primary/20", theirs && "border-warning")}
      onFocusCapture={paper && !active ? () => onSelect(item) : undefined}>
      <span className="flex items-center justify-between gap-2"><span className="font-medium">
        Câu {no}{type !== "MULTIPLE_CHOICE" && ` · ${QUESTION_TYPE[type]}`} <span className="font-normal text-muted-foreground">({fmtScore(item.maxPoints)} điểm{essay ? ", gia sư chấm" : item.rule ? `, ${MARK_RULE[item.rule]}` : ""})</span></span>
        {paper && <Button size="sm" variant="ghost" className="-my-1 text-primary" aria-label={`Xem câu ${no} ở trang ${paper.page}`} onClick={() => onPage(item)}>Trang {paper.page}</Button>}
      </span>
      {theirs && !frozen && (essay ? (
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
      ) : (
        <div role="alert" className="flex flex-wrap items-center gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <span className="w-full wrap-anywhere">
            Câu này vừa được trả lời khác trên thiết bị khác: {theirs.choice ? sayAnswer(type, theirs.choice) : "bỏ trống"}. Ở đây: {mine ? sayAnswer(type, mine) : "bỏ trống"}. Bạn giữ câu trả lời nào?
          </span>
          <Button onClick={() => onPick(position, mine)}>Giữ câu trả lời ở đây</Button>
          <Button variant="outline" onClick={() => onPick(position, theirs.choice)}>Lấy của thiết bị khác</Button>
        </div>
      ))}
      <QuestionView question={paper ? { ...item, content: "" } : item} label={`câu ${no}`} answer={mine} disabled={frozen} readOnly={theirs !== undefined} onPick={(choice, writing) => onPick(position, choice, writing)} />
      {essay && <Working path={path} store={store} item={item} frozen={frozen} onWork={onWork} />}
    </li>
  );
});
