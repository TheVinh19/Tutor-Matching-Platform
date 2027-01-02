"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { LoaderCircle, Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Loading, ReasonAction, useAction } from "@/components/common";
import { RichText } from "@/components/rich-text";
import { DIFFICULTY_LABEL, MARK_RULE, OUTCOME, PRACTICE_MODE, QUESTION_TYPE } from "@/config/labels";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { blocked } from "@/features/ai/uses";
import { inTime } from "@/features/assessment/attempt-sync";
import { AiSaid } from "@/features/assessment/explain";
import { SimilarBanner } from "@/features/assessment/mistakes/similar";
import { QuestionView } from "@/features/assessment/questions/question-view";
import { Clock } from "@/features/assessment/take-exam";
import { useCatalog } from "@/features/tutors/catalog";
import { useHashTarget } from "@/hooks/use-hash-target";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtScore } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import type { PracticeQuestion, PracticeSession, PracticeTurn, PracticeView } from "@/types/api";

type OpenQuestion = Extract<PracticeQuestion, { closed: false }>;

const POLL_MS = 2000;
const WATCH_MS = 15_000;
const SAVE_MS = 500;
const RETRY_MS = 5000;

/** /learner/practice/[id]: one session, from the making of its questions to its result. */
export function PracticeRun({ id }: { id: string }) {
  const path = `/v1/assessments/practice/${id}`;
  const loaded = useLoad<PracticeView>(path);
  const [newer, setNewer] = useState<PracticeView | null>(null);
  const view = newer ?? loaded.data;
  const count = useRef(0);
  const show = useCallback((next: PracticeView) => { count.current++; setNewer(next); }, []);
  /** Looks again, unless something newer comes in the meantime. A lost look is made up by the next. */
  const refresh = useCallback(async () => {
    const before = count.current;
    const next = await api<PracticeView>(path).catch(() => null);
    if (next && count.current === before) show(next);
  }, [path, show]);
  const waiting = view?.session.status === "GENERATING";
  // The tutor may close or open the answers of the exam or homework a question came from while this page is open.
  const sourced = !waiting && !!view?.questions.some((q) => q.source === "EXAM" || q.source === "HOMEWORK");
  useEffect(() => {
    if (!waiting && !sourced) return;
    const look = () => { if (waiting || !document.hidden) void refresh(); };
    const timer = setInterval(look, waiting ? POLL_MS : WATCH_MS);
    if (sourced) document.addEventListener("visibilitychange", look);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", look);
    };
  }, [waiting, sourced, refresh]);

  const back = <Link href="/learner/practice" className="max-md:tap mb-4 inline-block text-sm text-primary hover:underline">← Tự luyện</Link>;
  if (!view) {
    if (!loaded.error) return <>{back}<Loading className="h-64" /></>;
    return (
      <>
        {back}
        <ErrorBox error={loaded.error} onRetry={() => void loaded.reload()} />
        {(loaded.error as ApiError).code === "EXAM_IN_PROGRESS" && <Link href="/learner/exams" className="mt-3 inline-block text-sm text-primary hover:underline">Về bài kiểm tra đang làm</Link>}
      </>
    );
  }
  const s = view.session;
  return (
    <>
      {back}
      <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
        <Title session={s} />
        {s.origin === "SIMILAR" && <SimilarBanner view={view} />}
        {s.note && s.status !== "FAILED" && <p className="rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">{s.note}</p>}
        {waiting && (
          <Card><CardContent role="status" className="flex items-center gap-2 text-sm">
            <LoaderCircle className="size-4 animate-spin motion-reduce:animate-none" aria-hidden /> AI đang soạn và giải lại từng câu để kiểm tra, có thể mất tới 3 phút. Bạn có thể quay lại sau.
          </CardContent></Card>
        )}
        {s.status === "FAILED" && <Card><CardContent className="text-sm">Không tạo được đề. {s.note ?? ""} {s.origin !== "SIMILAR" && <Link href="/learner/practice" className="text-primary hover:underline">Tạo đề khác</Link>}</CardContent></Card>}
        {s.status === "IN_PROGRESS" && (s.mode === "PRACTICE" ? <StepByStep key={s.id} view={view} path={path} onView={show} onRefresh={refresh} /> : <MockExam view={view} path={path} onView={show} />)}
        {s.status === "DONE" && <Done view={view} path={path} onRefresh={refresh} />}
      </div>
    </>
  );
}

function Title({ session: s }: { session: PracticeSession }) {
  const { subject, level } = useCatalog();
  return <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{PRACTICE_MODE[s.mode]} {subject(s.subjectCode)} {level(s.levelCode)}{s.grade && ` lớp ${s.grade}`}</h1>;
}

/** Practice mode: one question at a time, right or wrong at once. */
function StepByStep({ view, path, onView, onRefresh }: { view: PracticeView; path: string; onView: (v: PracticeView) => void; onRefresh: () => Promise<void> }) {
  const { questions, session: s } = view;
  const [at, setAt] = useState(() => Math.max(0, questions.findIndex((q) => !q.closed && !q.chosen)));
  const [mine, setMine] = useState<string | null>(null);
  const act = useAction();
  const q = questions[at];
  const go = (i: number) => { setAt(i); setMine(null); };
  const answer = () => act.run(async () => {
    try {
      onView(await api<PracticeView>(`${path}/questions/${q.id}/answer`, { method: "POST", body: { choice: mine?.trim() } }));
    } catch (e) {
      if (!(e instanceof ApiError && ["ALREADY_ANSWERED", "SOURCE_CLOSED"].includes(e.code))) throw e;
      onView(await api<PracticeView>(path)); // answered in another tab, the reply was lost, or the tutor has closed the answers
    }
  });
  return (
    <>
      <nav aria-label="Chuyển tới câu" className="flex flex-wrap gap-1">
        {questions.map((x, i) => {
          const result = x.closed ? null : x.outcome;
          return <button key={x.id} type="button" onClick={() => go(i)} aria-current={i === at || undefined}
            aria-label={`Câu ${x.position}, ${x.closed ? "đang đóng" : result ? OUTCOME[result][0].toLowerCase() : "chưa làm"}`}
            className={cn("flex size-9 items-center justify-center rounded-md border bg-white text-sm focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none",
              x.closed && "text-muted-foreground opacity-60", result && (result === "RIGHT" ? "border-success bg-success-soft text-success" : result === "PARTIAL" ? "border-warning bg-warning-soft text-warning" : "border-destructive bg-destructive/5 text-destructive"), i === at && "ring-2 ring-primary")}>
            {x.position}
          </button>;
        })}
      </nav>
      {q.closed ? <Card><CardContent className="text-sm text-muted-foreground">Câu {q.position}. {CLOSED}</CardContent></Card> : q.chosen ? <Answered key={q.id} q={q} path={path} onRefresh={onRefresh} /> : (
        <Card><CardContent className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
          <Head q={q} />
          <QuestionView key={q.id} question={q} label={`câu ${q.position}`} answer={mine} disabled={act.pending} onPick={setMine} />
          <ErrorBox error={act.error} />
          <Button className="w-fit" disabled={!mine?.trim() || act.pending} onClick={() => void answer()}>{act.pending ? "Đang chấm…" : "Trả lời"}</Button>
        </CardContent></Card>
      )}
      <div className="flex flex-wrap items-center gap-2">
        {at < questions.length - 1 && <Button variant={q.closed || q.chosen ? "default" : "outline"} onClick={() => go(at + 1)}>Câu tiếp</Button>}
        <Button variant="ghost" disabled={act.pending} onClick={() => void act.run(async () => onView(await api<PracticeView>(`${path}/finish`, { method: "POST" })))}>Kết thúc phiên</Button>
        <span className="text-sm text-muted-foreground">Đã làm {s.answered}/{s.total}{s.closed > 0 && `, ${s.closed} câu đang đóng`}</span>
      </div>
    </>
  );
}

const CLOSED = "Bài nguồn đang đóng đáp án. Câu này sẽ hiện lại khi gia sư mở.";
function Head({ q }: { q: OpenQuestion }) {
  return (
    <div className="grid min-w-0 gap-1">
      <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
        <span className="text-sm font-medium text-foreground">Câu {q.position}{q.type !== "MULTIPLE_CHOICE" && ` · ${QUESTION_TYPE[q.type]}`}</span>
        <span>{q.topic} · {DIFFICULTY_LABEL[q.difficulty]}{q.rule && ` · ${MARK_RULE[q.rule]}`}</span>
        {q.source === "AI" && <Badge variant="info">Câu do AI soạn, có thể sai</Badge>}
      </div>
      {q.passage && <RichText text={q.passage} format={q.passageFormat} className="rounded-md border px-3 py-2 leading-relaxed" />}
    </div>
  );
}

/** A question the learner may see the answer of, with follow-up questions to AI and a way to say it is wrong. */
function Answered({ q, path, onRefresh }: { q: OpenQuestion; path: string; onRefresh: () => Promise<void> }) {
  const [reported, setReported] = useState(q.reported);
  const act = useAction();
  return (
    <Card><CardContent className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
      <div className="flex items-start justify-between gap-2">
        <Head q={q} />
        {q.outcome && <Badge variant={OUTCOME[q.outcome][1]}>{OUTCOME[q.outcome][0]}</Badge>}
      </div>
      <QuestionView question={q} label={`câu ${q.position}`} answer={q.chosen} solution={{ correct: q.correctOption, accepted: q.accepted }} by="Bạn trả lời" />
      {!q.chosen && <p className="text-xs text-muted-foreground">Không trả lời.</p>}
      {q.explanation && <div className="rounded-md bg-muted px-2 py-1.5 text-muted-foreground">Vì sao: <RichText text={q.explanation} format={q.format} /></div>}
      {q.explanationClosed && <p className="text-muted-foreground">Lời giải: chưa mở.</p>}
      {q.askable ? <Ask q={q} path={path} onRefresh={onRefresh} /> : <p className="text-xs text-muted-foreground">AI hiện chỉ giải thích câu một đáp án với bốn phương án bằng chữ.</p>}
      <ErrorBox error={act.error} />
      {reported ? <p role="status" className="text-muted-foreground">Bạn đã báo câu này sai. Cảm ơn bạn, quản trị viên sẽ xem lại.</p>
        : <ReasonAction label="Báo câu sai" placeholder="Sai ở đâu? VD: không có đáp án đúng" onSubmit={(reason) => act.run(async () => {
          await api(`${path}/questions/${q.id}/report`, { method: "POST", body: { reason } });
          setReported(true);
          await onRefresh();
        })} />}
    </CardContent></Card>
  );
}

function Ask({ q, path, onRefresh }: { q: OpenQuestion; path: string; onRefresh: () => Promise<void> }) {
  const [open, setOpen] = useState(q.turns.length > 0);
  const [message, setMessage] = useState("");
  const [consent, setConsent] = useState(false);
  const act = useAction();
  const { data: status, reload } = useAiStatus();
  const ask = () => act.run(async () => {
    try {
      await api<PracticeTurn>(`${path}/questions/${q.id}/ask`, { method: "POST", body: { message } });
      setMessage("");
    } finally {
      await onRefresh(); // has the new turn, or no longer what the tutor has closed
    }
    void reload();
  });
  if (!open) return <Button size="sm" variant="outline" className="w-fit" onClick={() => setOpen(true)}><Sparkles aria-hidden /> Hỏi thêm về câu này</Button>;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2">
      {q.turns.map((t, i) => <div key={i} className="grid gap-1"><p className="font-medium wrap-anywhere">{t.question}</p><AiSaid text={t.answer} simulated={t.simulated} /></div>)}
      {status && <AiClosed status={status} feature="EXPLAIN">Bạn vẫn làm tiếp các câu khác được.</AiClosed>}
      <form className="flex flex-wrap gap-2" onSubmit={(e) => { e.preventDefault(); if (status?.consentRequired) setConsent(true); else void ask(); }}>
        <Input aria-label="Câu hỏi thêm về câu này" required maxLength={500} className="min-w-0 flex-1 basis-48" placeholder="VD: Vì sao phải đổi dấu ở bước này?" value={message} onChange={(e) => setMessage(e.target.value)} />
        <Button type="submit" variant="outline" disabled={act.pending || !message.trim() || !status || blocked(status, "EXPLAIN") !== null}>{act.pending ? "AI đang trả lời…" : "Hỏi"}</Button>
      </form>
      <ErrorBox error={act.error} />
      <AiConsentDialog role="LEARNER" open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void reload(); void ask(); }} />
    </div>
  );
}

/**
 * Mock exam: every choice is saved a moment later, one request at a time so that an older choice never arrives after a newer one. What could not be
 * saved goes along when the learner hands in, and only that: another device may have changed the rest.
 */
function MockExam({ view, path, onView }: { view: PracticeView; path: string; onView: (v: PracticeView) => void }) {
  const [skew] = useState(() => Date.parse(view.now) - appNow());
  const questions = view.questions.filter((q): q is OpenQuestion => !q.closed);
  const [choices, setChoices] = useState<Record<string, string | null>>(() => Object.fromEntries(questions.map((q) => [q.id, q.chosen])));
  const [unsaved, setUnsaved] = useState<string[]>([]);
  const [lost, setLost] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const finishing = useRef(false);
  const saving = useRef(false);
  const latest = useRef(choices);
  useEffect(() => { latest.current = choices; }, [choices]);
  const act = useAction();
  const left = questions.filter((q) => !choices[q.id]?.trim()).length;

  useEffect(() => {
    if (unsaved.length === 0) return;
    const timer = setTimeout(async () => {
      if (finishing.current || saving.current) return; // the end of the request on its way starts the next one
      saving.current = true;
      try {
        await inTime((signal) => api(`${path}/answers`, { method: "PUT", signal, body: { answers: unsaved.map((questionId) => ({ questionId, choice: choices[questionId] })) } }));
        setLost(false);
        setUnsaved((now) => now.filter((id) => !unsaved.includes(id) || latest.current[id] !== choices[id])); // changed meanwhile: still to be sent
      } catch {
        setLost(true);
        setUnsaved((now) => [...now]); // tries again
      } finally {
        saving.current = false;
      }
    }, lost ? RETRY_MS : SAVE_MS);
    return () => clearTimeout(timer);
  }, [unsaved, choices, lost, path]);

  const { run } = act;
  const finish = useCallback(() => run(async () => {
    finishing.current = true;
    try {
      onView(await api<PracticeView>(`${path}/finish`, { method: "POST", body: { answers: unsaved.map((questionId) => ({ questionId, choice: choices[questionId] })) } }));
    } finally {
      finishing.current = false;
    }
  }), [run, onView, path, choices, unsaved]);
  const timeUp = useCallback(() => { if (!finishing.current) void finish(); }, [finish]);

  return (
    <>
      <div className="sticky top-14 z-[5] flex flex-wrap items-center gap-x-4 gap-y-1 rounded-lg border bg-background/95 px-3 py-2 text-sm backdrop-blur">
        <Clock deadline={Date.parse(view.session.deadlineAt ?? view.now)} skew={skew} onTimeUp={timeUp} />
        <span className="text-muted-foreground">Đã làm {questions.length - left}/{questions.length}</span>
        <span role="status" className={cn(lost ? "font-medium text-destructive" : "text-muted-foreground")}>{lost ? "Chưa lưu được, đang thử lại" : unsaved.length > 0 ? "Đang lưu…" : ""}</span>
      </div>
      <ol className="grid grid-cols-[minmax(0,1fr)] gap-3">
        {view.questions.map((q) => q.closed ? <li key={q.id} className="rounded-lg border bg-white p-3 text-sm text-muted-foreground">Câu {q.position}. {CLOSED}</li> : (
          <li key={q.id} className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-white p-3 text-sm">
            <Head q={q} />
            <QuestionView question={q} label={`câu ${q.position}`} answer={choices[q.id] ?? null} disabled={act.pending}
              onPick={(c) => { setChoices((x) => ({ ...x, [q.id]: c })); setUnsaved((x) => [...x.filter((id) => id !== q.id), q.id]); }} />
          </li>
        ))}
      </ol>
      <ErrorBox error={act.error} />
      {confirming ? (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border p-3 text-sm">
          <span className="w-full">{left > 0 ? `Còn ${left} câu chưa làm. ` : ""}Nộp bài thi thử?</span>
          <Button autoFocus disabled={act.pending} onClick={() => void finish()}>{act.pending ? "Đang nộp…" : "Nộp bài"}</Button>
          <Button variant="ghost" disabled={act.pending} onClick={() => setConfirming(false)}>Làm tiếp</Button>
        </div>
      ) : <Button className="w-fit" onClick={() => setConfirming(true)}>Nộp bài</Button>}
    </>
  );
}

function Done({ view: { session: s, questions }, path, onRefresh }: { view: PracticeView; path: string; onRefresh: () => Promise<void> }) {
  const router = useRouter();
  const act = useAction();
  const again = (type: "WRONG_ONLY" | "SAME" | "WEAK_TOPICS") => act.run(async () => {
    const { session } = await api<PracticeView>(`${path}/again`, { method: "POST", body: { type } });
    router.push(`/learner/practice/${session.id}`);
  });
  const shown = questions.filter((q): q is OpenQuestion => !q.closed && q.outcome !== null);
  useHashTarget(true);
  const wrong = shown.some((q) => !q.correct);
  return (
    <>
      <Card><CardContent className="grid gap-3 text-sm">
        {s.total === 0 ? <p>{CLOSED.replace("Câu này", "Kết quả và các câu")}</p> : <p className="flex flex-wrap items-baseline gap-x-4 gap-y-1">
          <span className="text-3xl font-semibold text-primary">{s.correctCount}<span className="text-base font-normal text-muted-foreground">/{s.total} câu đúng</span></span>
          <span>{fmtScore(s.score)}/10 điểm</span>
          {s.answered < s.total && <span className="text-muted-foreground">Bỏ {s.total - s.answered} câu</span>}
          {s.closed > 0 && <span className="text-muted-foreground">Không tính {s.closed} câu có bài nguồn đang đóng đáp án</span>}
        </p>}
        <ErrorBox error={act.error} />
        <div className="flex flex-wrap gap-2">
          {wrong && <Button disabled={act.pending} onClick={() => void again("WRONG_ONLY")}>Luyện lại câu sai</Button>}
          <Button variant="outline" disabled={act.pending} onClick={() => void again("WEAK_TOPICS")}>Đề mới theo điểm yếu</Button>
          {s.total > 0 && <Button variant="outline" disabled={act.pending} onClick={() => void again("SAME")}>Làm lại đề này</Button>}
        </div>
      </CardContent></Card>
      {shown.map((q) => <div key={q.id} id={`q${q.position}`} className="scroll-mt-20"><Answered q={q} path={path} onRefresh={onRefresh} /></div>)}
    </>
  );
}
