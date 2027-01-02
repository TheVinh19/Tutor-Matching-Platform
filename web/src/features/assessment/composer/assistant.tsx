"use client";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { LoaderCircle, Plus, Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, Skeleton, useAction } from "@/components/common";
import { DIFFICULTY_LABEL, TREND } from "@/config/labels";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { blocked, isHeld, usesLeft } from "@/features/ai/uses";
import { topicLabel } from "@/features/assessment/topics";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { plainBody } from "./body";
import { EditSection, Remarks, Waiting, type Ask } from "./edit-panel";
import { QuestionText } from "./question-text";
import { doing, inWords } from "./scope";
import { fromDraft, fromPlan, problem, toConfig, type Wish } from "./wishes";
import type { DraftStore } from "./use-draft";
import type { AiAction, AiIntent, AiPlan, AiProposal, AiStatus, AiTask, AiWork, Draft, DraftQuestion, Standing, Topic } from "@/types/api";

const POLL_MS = 2000;
/** How often to ask whether a use is still held, while a form counts on it. */
const HELD_MS = 60_000;

/** basis: the results the settings were made from, if they were. operationId: of the sentence AI read for this form; the questions that follow belong to the same use, as long as it is held. */
type Form = { sentence: string; changed: Partial<Wish>; operationId?: string; basis?: Standing[] };
/** operationId: of the sentence AI read before. missingOf, with GENERATE: only what that task could not get. The rest goes with the other actions. */
type Order = { action: AiAction; operationId?: string; missingOf?: string; questionIds?: string[]; instruction?: string };

/**
 * AI for one draft: what it may do today, the task on its way and what waits for the tutor. Kept in the workbench, so closing the panel
 * loses nothing.
 */
export function useAssistant(draft: Draft, store: DraftStore) {
  const base = `/v1/assessments/drafts/${draft.id}`;
  const { data: status, error: statusError, reload: reloadStatus } = useAiStatus();
  const { data: work, error, reload } = useLoad<AiWork>(draft.status === "ARCHIVED" ? null : `${base}/ai-tasks`);
  const [form, setForm] = useState<Form>({ sentence: "", changed: {} });
  const [adding, setAdding] = useState(false); // the form for new questions, in a draft that has some
  const [edit, setEdit] = useState<{ message: string; ask: Ask | null }>({ message: "", ask: null });
  const [decided, setDecided] = useState<string[]>([]); // proposals answered since they were loaded
  const [seen, setSeen] = useState<string | null>(null);
  const task = work?.task ?? null;
  const running = task?.status === "RUNNING" ? task : null;
  if (running && running.id !== seen) setSeen(running.id);
  /** How the last task ended, if this page was there: after a reload an old failure is no news. */
  const ended = task && !running && task.id === seen ? task : null;

  // The next look follows the answer to the last one, so a slow connection never piles requests up.
  useEffect(() => {
    if (!running) return;
    const timer = setTimeout(() => void reload(), POLL_MS);
    return () => clearTimeout(timer);
  }, [running, error, reload]);

  const { reload: reloadDraft, decide: send, request } = store;
  const endedId = ended?.id;
  useEffect(() => {
    if (!endedId) return;
    void reloadDraft();
    void reloadStatus();
  }, [endedId, reloadDraft, reloadStatus]);

  // Whatever changes a question can make a waiting proposal stale, or fresh again.
  const waiting = (work?.proposals.length ?? 0) > 0;
  const { revision } = draft;
  useEffect(() => { if (waiting) void reload(); }, [waiting, revision, reload]);

  // A use that waits for the next step is given back after a while, and another tab may take it.
  const operationId = form.operationId ?? edit.ask?.operationId;
  useEffect(() => {
    if (!operationId) return;
    const look = () => void reloadStatus();
    const timer = setInterval(look, HELD_MS);
    window.addEventListener("focus", look);
    return () => {
      clearInterval(timer);
      window.removeEventListener("focus", look);
    };
  }, [operationId, reloadStatus]);

  // Both wait for the status, which says that the use of this operation is held.
  const plan = useCallback((message: string, fromResults: boolean) =>
    api<AiPlan>(`${base}/ai-plan`, { method: "POST", body: { message, fromResults } }).finally(reloadStatus), [base, reloadStatus]);
  /** questionIds: those the tutor named already. */
  const intent = useCallback((message: string, questionIds: string[]) =>
    api<AiIntent>(`${base}/ai-intent`, { method: "POST", body: { message, questionIds } }).finally(reloadStatus), [base, reloadStatus]);
  /** The sentence turned out to ask for new questions. */
  const addInstead = useCallback((sentence: string) => {
    setForm({ sentence, changed: {} });
    setEdit((now) => (now.ask ? now : { message: "", ask: null }));
    setAdding(true);
  }, []);

  /** A change of questions starts only once everything typed is saved: AI works from what the server has. */
  const start = useCallback(async (order: Order) => {
    try {
      const { taskId } = await request(() => api<{ taskId: string }>(`${base}/ai-tasks`, { method: "POST", body: { clientRequestId: crypto.randomUUID(), ...order } }),
        order.action !== "GENERATE");
      setSeen(taskId);
    } finally {
      await reload(); // after an error too: the task may have started, here or in another tab
      await reloadStatus(); // last, so that the form is gone before the page can say that its use was the last one
    }
  }, [base, reload, reloadStatus, request]);
  /** The same wish once more, for the question as it is now. */
  const again = useCallback((p: AiProposal) => start({ action: p.action, questionIds: [p.questionId!], instruction: p.instruction ?? undefined }), [start]);

  const cancel = useCallback((id: string) => api(`/v1/assessments/ai-tasks/${id}/cancel`, { method: "POST" }).finally(reload), [reload]);
  /** Returns what became of each: a proposal that turned stale meanwhile, or whose question is locked, goes on waiting. */
  const decide = useCallback(async (task: string, accept: string[], reject: string[], overwrite?: Record<string, number>) => {
    try {
      const results = await send(task, accept, reject, overwrite);
      setDecided((ids) => [...ids, ...results.filter((r) => r.status === "ACCEPTED" || r.status === "REJECTED").map((r) => r.id)]);
      return results;
    } finally {
      void reload();
    }
  }, [reload, send]);

  const proposals = useMemo(() => (work?.proposals ?? []).filter((p) => !decided.includes(p.id)), [work, decided]);
  return {
    status, statusError, reloadStatus, error: work ? null : error, reload, running, ended, review: work?.review ?? null, proposals,
    form, setForm, adding, setAdding, edit, setEdit, plan, intent, addInstead, start, again, cancel, decide,
  };
}
export type Assistant = ReturnType<typeof useAssistant>;

/** Beside the questions on a wide screen, in a dialog on a narrow one. chosen: questions selected in the list. */
export function AssistantPanel({ ai, draft, questions, chosen, topics, onSave, onShow, onShowNew }: {
  ai: Assistant; draft: Draft; questions: DraftQuestion[]; chosen: string[]; topics: Topic[]; onSave: DraftStore["settings"];
  onShow: (question: string) => void; onShowNew: () => void;
}) {
  const [consent, setConsent] = useState(false);
  const { status, running, ended, review, proposals } = ai;
  if (!status) {
    return ai.statusError
      ? <ErrorBox error={ai.statusError} onRetry={() => void ai.reloadStatus()} />
      : <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-40" /></div>;
  }
  const added = proposals.filter((p) => p.op === "ADD");
  // With AI off, or no use left at all, one reason is enough for everything.
  const nothing = !status.enabled || status.remainingToday === 0;
  // A sentence AI has read holds the use for the step that follows, even when it was the last one.
  const wishHeld = isHeld(status, ai.form.operationId);
  const editHeld = status.enabled && isHeld(status, ai.edit.ask?.operationId);
  const create = (
    <>
      <AiClosed status={status} feature="GENERATE" held={wishHeld}>Bạn vẫn tự soạn và giao đề như thường.</AiClosed>
      {!blocked(status, "GENERATE", wishHeld) && (topics.length === 0
        ? <p className="rounded-lg bg-muted px-3 py-2">Môn và cấp này chưa có chủ đề nào nên chưa tạo được câu hỏi.</p>
        : <WishForm ai={ai} draft={draft} topics={topics} max={status.features.find((f) => f.feature === "GENERATE")?.maxItems ?? 50} onSave={onSave} />)}
    </>
  );
  return (
    <div className="grid gap-4 text-sm">
      {status.simulated && <p className="text-muted-foreground"><Badge variant="info" className="mr-1">Mô phỏng</Badge> Chưa nối AI thật. Kết quả là chữ mẫu, có [Mock] ở đầu.</p>}
      <ErrorBox error={ai.error} onRetry={() => void ai.reload()} />
      {running && <Running task={running} onCancel={ai.cancel} />}
      {ended && <Ended task={ended} questions={questions} waiting={proposals.some((p) => p.taskId === ended.id)} onMore={ai.start} />}
      {added.length > 0 && <Button variant="outline" onClick={onShowNew}>Xem {added.length} câu mới chờ duyệt</Button>}
      <Waiting proposals={proposals.filter((p) => p.op === "UPDATE")} questions={questions} onDecide={ai.decide} onShow={onShow} />
      {review && <Remarks review={review} questions={questions} onShow={onShow} />}
      {status.consentRequired ? (
        <div className="grid gap-2 rounded-lg border p-3">
          <p>Đọc và đồng ý điều khoản AI trước khi dùng lần đầu. Phần soạn đề còn lại vẫn dùng bình thường.</p>
          <Button className="w-fit" onClick={() => setConsent(true)}>Đọc điều khoản</Button>
        </div>
      ) : (nothing && !editHeld) || questions.length === 0 ? create : (
        <>
          <EditSection ai={ai} status={status} questions={questions} chosen={chosen} />
          <details open={ai.adding} onToggle={(e) => ai.setAdding(e.currentTarget.open)} className="border-t pt-2">
            <summary className="min-h-9 cursor-pointer py-2 font-medium text-heading">Thêm câu mới</summary>
            <div className="grid gap-4 pt-2">{create}</div>
          </details>
        </>
      )}
      {!nothing && !status.consentRequired && (
        <p className="text-xs text-muted-foreground">
          Hôm nay còn {questions.length > 0 && `${usesLeft(status, "EDIT")} lượt sửa, `}{usesLeft(status, "GENERATE")} lượt tạo câu. Không ghi tên học sinh vào yêu cầu.
        </p>
      )}
      <AiConsentDialog role="TUTOR" open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void ai.reloadStatus(); }} />
    </div>
  );
}

function Running({ task, onCancel }: { task: AiTask; onCancel: Assistant["cancel"] }) {
  const { run, pending, error } = useAction();
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => { box.current?.scrollIntoView({ block: "nearest" }); }, []); // the button that starts it is at the end of a long form
  return (
    <div ref={box} className="grid gap-2 rounded-lg border border-primary/30 bg-accent p-3">
      <p role="status" className="flex items-center gap-2 font-medium text-heading">
        <LoaderCircle className="size-4 shrink-0 animate-spin motion-reduce:animate-none" aria-hidden /> AI đang {doing(task.kind, `${task.requested} câu`)}…
      </p>
      <p>Có thể mất tới 3 phút. Bạn cứ soạn tiếp hoặc rời trang, kết quả vẫn được giữ.</p>
      <ErrorBox error={error} />
      <Button variant="outline" className="w-fit" disabled={pending} onClick={() => void run(() => onCancel(task.id))}>Hủy</Button>
    </div>
  );
}

function Ended({ task, questions, waiting, onMore }: { task: AiTask; questions: DraftQuestion[]; waiting: boolean; onMore: Assistant["start"] }) {
  const { run, pending, error } = useAction();
  const missing = task.requested - task.produced;
  if (task.status === "CANCELLED") return <p role="status" className="rounded-lg bg-muted px-3 py-2">Đã hủy. Đề không thay đổi.</p>;
  if (task.status === "FAILED") {
    return (
      <div role="alert" className="rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2 text-destructive">
        <p>{task.message}</p>
        <p>{task.result.resetAt && `Có lượt mới lúc ${fmtDateTime(task.result.resetAt)}. `}Đề không thay đổi.</p>
      </div>
    );
  }
  if (task.kind !== "GENERATE") {
    const review = task.kind === "REVIEW";
    const left = questions.filter((q) => task.result.untouched?.includes(q.id));
    if (left.length === 0 && !review && !waiting) return null; // all answered
    return (
      <p role="status" className={cn("rounded-lg px-3 py-2", left.length > 0 ? "bg-warning-soft" : "bg-success-soft")}>
        {review ? `Đã đọc ${task.produced} câu.` : waiting ? "AI đã làm xong. Xem trước và sau ở từng câu rồi mới chấp nhận." : ""}
        {left.length > 0 && (review ? ` Chưa đọc được ${inWords(left)}.` : ` AI để nguyên ${inWords(left)}. Thử viết yêu cầu cụ thể hơn.`)}
      </p>
    );
  }
  return (
    <div className={cn("grid gap-2 rounded-lg p-3", missing > 0 ? "bg-warning-soft" : "bg-success-soft")}>
      <p role="status"><span className="font-medium">Đã tạo {missing > 0 ? `${task.produced}/${task.requested}` : task.produced} câu.</span>{" "}
        {waiting ? "Các câu mới nằm cuối đề, chờ bạn chọn." : "Đọc từng câu và đánh dấu đã xem trước khi giao."}</p>
      <ErrorBox error={error} />
      {missing > 0 && <Button variant="outline" className="w-fit" disabled={pending} onClick={() => void run(() => onMore({ action: "GENERATE", missingOf: task.id }))}>Tạo thêm {missing} câu</Button>}
    </div>
  );
}

function WishForm({ ai: { form, setForm, running, plan, start }, draft, topics, max, onSave }: {
  ai: Assistant; draft: Draft; topics: Topic[]; max: number; onSave: DraftStore["settings"];
}) {
  const reading = useAction();
  const sending = useAction();
  const wish = { ...fromDraft(draft, topics), ...form.changed };
  const set = (changed: Partial<Wish>) => setForm((f) => ({ ...f, changed: { ...f.changed, ...changed } }));
  const shown = topics.filter((t) => !draft.grade || !t.grade || t.grade === draft.grade || t.id in wish.weights);
  const number = (field: "count" | "minutes" | "easy" | "medium" | "hard", from: number, to: number) =>
    <Input type="number" required min={from} max={to} value={wish[field]} onChange={(e) => set({ [field]: e.target.value })} />;
  const read = (fromResults: boolean) => reading.run(async () => {
    const p = await plan(form.sentence, fromResults);
    setForm((f) => ({ ...f, operationId: p.operationId, basis: p.basis, changed: { ...f.changed, ...fromPlan(p) } }));
  });
  return (
    <>
      <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); void read(false); }}>
        <Field label="Mô tả đề bạn cần" optional hint="AI điền vào cấu hình bên dưới để bạn xem lại.">
          <Textarea required maxLength={1000} placeholder="VD: 20 câu phương trình bậc hai, 45 phút, 30% dễ, 50% trung bình, 20% khó" value={form.sentence}
            onChange={(e) => setForm((f) => ({ ...f, sentence: e.target.value }))} />
        </Field>
        <ErrorBox error={reading.error} />
        <div className="flex flex-wrap gap-2">
          <Button type="submit" variant="outline" disabled={reading.pending}>{reading.pending ? "Đang đọc…" : "Điền cấu hình"}</Button>
          {draft.planId && <Button type="button" variant="outline" disabled={reading.pending} onClick={() => void read(true)}>Dựa vào kết quả các bài trước</Button>}
        </div>
        {form.basis && form.basis.length > 0 && !reading.pending && (
          <ul aria-label="Kết quả đã dùng" className="grid gap-1 rounded-lg bg-muted px-3 py-2">
            {form.basis.map((s) => (
              <li key={s.topicId} className="wrap-anywhere">
                {s.topic}: đúng {fmtScore(s.percent)}%{s.weak && <span className="font-medium text-destructive"> · Còn yếu</span>}
                {s.trend !== "NOT_COMPARABLE" && <span className="text-muted-foreground"> · {TREND[s.trend]}</span>}
              </li>
            ))}
          </ul>
        )}
        {form.operationId && !reading.pending && <p role="status" className="text-success">Đã điền. Xem lại cấu hình rồi bấm tạo câu hỏi.</p>}
      </form>

      <form className="grid gap-4 border-t pt-4" onSubmit={(e) => {
        e.preventDefault();
        void sending.run(async () => {
          const wrong = problem(wish);
          if (wrong) throw new Error(wrong);
          await onSave({ config: toConfig(wish), durationMinutes: Number(wish.minutes) });
          await start({ action: "GENERATE", operationId: form.operationId });
          setForm({ sentence: "", changed: {} });
        });
      }}>
        <div className="grid grid-cols-2 gap-3">
          <Field label="Số câu">{number("count", 1, max)}</Field>
          <Field label="Phút làm bài">{number("minutes", 5, 180)}</Field>
        </div>
        <fieldset>
          <legend className="mb-1.5 font-medium">Tỷ lệ độ khó (%)</legend>
          <div className="grid grid-cols-3 gap-2">
            {(["easy", "medium", "hard"] as const).map((level, i) => (
              <label key={level} className="grid gap-1 text-xs"><span className="text-muted-foreground">{DIFFICULTY_LABEL[i + 1]}</span>{number(level, 0, 100)}</label>
            ))}
          </div>
        </fieldset>
        <fieldset>
          <legend className="mb-1 font-medium">Chủ đề</legend>
          {shown.map((t) => (
            <div key={t.id} className="flex min-h-10 items-center gap-2">
              <label className="flex min-h-9 min-w-0 flex-1 items-center gap-2">
                <input type="checkbox" className="size-4 shrink-0" checked={t.id in wish.weights} onChange={(e) => {
                  const { [t.id]: _, ...others } = wish.weights;
                  set({ weights: e.target.checked ? { ...wish.weights, [t.id]: "1" } : others });
                }} />
                <span className="min-w-0 wrap-anywhere">{topicLabel(t)}</span>
              </label>
              {t.id in wish.weights && Object.keys(wish.weights).length > 1 && (
                <Input type="number" required min={1} max={100} className="w-16" aria-label={`Tỷ trọng của chủ đề ${t.name}`} value={wish.weights[t.id]}
                  onChange={(e) => set({ weights: { ...wish.weights, [t.id]: e.target.value } })} />
              )}
            </div>
          ))}
          {Object.keys(wish.weights).length > 1 && <p className="mt-1 text-xs text-muted-foreground">Số bên phải là tỷ trọng: chủ đề có số lớn hơn được nhiều câu hơn.</p>}
        </fieldset>
        <Field label="Yêu cầu thêm" optional>
          <Textarea maxLength={1000} placeholder="VD: Ưu tiên bài toán thực tế" value={wish.note} onChange={(e) => set({ note: e.target.value })} />
        </Field>
        <ErrorBox error={sending.error} />
        <Button type="submit" className="w-fit" disabled={sending.pending || running !== null}><Sparkles aria-hidden /> Tạo {wish.count} câu</Button>
      </form>
    </>
  );
}

/** Questions AI wrote for a draft that already had some. The tutor takes or leaves each; one block for each time AI was asked. */
export function NewQuestions({ proposals, onDecide }: { proposals: AiProposal[]; onDecide: Assistant["decide"] }) {
  const { run, pending, error } = useAction();
  const ids = proposals.map((p) => p.id);
  const task = proposals[0].taskId;
  return (
    <section aria-label={`${proposals.length} câu mới do AI đề xuất`} className="grid gap-3 rounded-xl border border-primary/40 bg-accent p-4 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="flex items-center gap-2 text-base font-semibold text-heading"><Sparkles className="size-4.5" aria-hidden /> AI đề xuất {proposals.length} câu mới</h2>
        {proposals.length > 1 && (
          <span className="flex flex-wrap gap-2">
            <Button disabled={pending} onClick={() => void run(() => onDecide(task, ids, []))}>Thêm cả {ids.length} câu</Button>
            <Button variant="outline" disabled={pending} onClick={() => void run(() => onDecide(task, [], ids))}>Bỏ cả {ids.length} câu</Button>
          </span>
        )}
      </div>
      <p>Các câu này chưa nằm trong đề. Thêm từng câu thì câu đó tính là đã xem. Thêm cả loạt thì bạn vẫn phải đánh dấu đã xem từng câu.</p>
      <ErrorBox error={error} />
      <ol className="grid gap-3">
        {proposals.map((p) => (
          <li key={p.id} className="grid gap-3 rounded-lg border bg-white p-4">
            <p><span className="font-semibold text-heading">Câu mới {p.no}</span> <span className="text-muted-foreground">{DIFFICULTY_LABEL[p.after.difficulty]} · {p.after.topic}</span></p>
            <QuestionText q={{ ...p.after, type: "MULTIPLE_CHOICE", body: plainBody(p.after.options, p.after.correct) }} answers />
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" disabled={pending} onClick={() => void run(() => onDecide(task, [p.id], []))}><Plus aria-hidden /> Thêm vào đề</Button>
              <Button variant="ghost" disabled={pending} onClick={() => void run(() => onDecide(task, [], [p.id]))}>Bỏ</Button>
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}
