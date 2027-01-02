"use client";
import { useMemo, useState } from "react";
import { Check, Combine, ImagePlus, ScanSearch, Scissors } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { RichText } from "@/components/rich-text";
import { QuestionCard } from "@/features/assessment/composer/question-card";
import { Outline } from "@/features/assessment/composer/sections";
import type { DraftStore } from "@/features/assessment/composer/use-draft";
import { placed, stepped, tidy } from "@/features/assessment/questions/groups";
import { pointsOf } from "@/features/assessment/questions/points";
import { useTopics } from "@/features/assessment/topics";
import { fmtScore } from "@/lib/api";
import type { Draft, DraftIssue, DraftQuestion, ExamImport, ImportOrigin, SourceBlock } from "@/types/api";

const NONE: DraftIssue[] = [];
/** Sends a change of the import, and brings back both the import and the draft. */
export type Send = (path: string, body: object) => Promise<unknown>;

/** The questions as they were read, to be corrected and ticked off. onSelect: shows where the question stands in the file. */
export function ReviewList({ store, draft, questions, view, selected, onSelect, onShow, send, unreadable, onKeep }: {
  store: DraftStore; draft: Draft; questions: DraftQuestion[]; view: ExamImport; selected: string | null; onSelect: (id: string) => void; onShow: (id: string) => void; send: Send;
  /** The parts of the pages that are no text, for each question. */ unreadable?: Map<string, unknown[]>; /** Puts those parts into the question as pictures. */ onKeep: (q: DraftQuestion) => Promise<void>;
}) {
  const topics = useTopics(draft.subjectCode, draft.levelCode).data ?? [];
  const [open, setOpen] = useState<string | null>(null);
  const [splitting, setSplitting] = useState<DraftQuestion | null>(null);
  const { run, error, pending } = useAction();
  const points = useMemo(() => pointsOf(draft.layout, questions), [draft.layout, questions]);
  const origins = useMemo(() => new Map(view.questions.map((o) => [o.questionId, o])), [view.questions]);
  const blocks = useMemo(() => new Map(view.blocks.map((b) => [b.id, b])), [view.blocks]);
  const readOnly = draft.status === "ARCHIVED";
  const { move } = store;
  const next = (q: DraftQuestion) => questions.find((x) => x.position === q.position + 1 && x.sectionId === q.sectionId);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <ErrorBox error={error} />
      <Outline layout={draft.layout} questions={questions} points={points} readOnly={readOnly} over={null} onLayout={store.layout}
        onAdd={(at) => void run(async () => setOpen((await store.addBlank("MULTIPLE_CHOICE", at))[0]))}
        render={(q) => {
          const origin = origins.get(q.id), after = next(q);
          const notes = q.reviewed ? [] : (origin?.blocks ?? []).flatMap((id) => blocks.get(id)?.note ?? []);
          return (
            <div key={q.id} className={selected === q.id ? "rounded-xl ring-2 ring-info/40" : undefined} onFocusCapture={() => onSelect(q.id)}>
              <ul className="contents">
                <QuestionCard q={q} points={`${fmtScore(Math.round((points.get(q.id) ?? 0) * 100) / 100)}đ`} layout={draft.layout} topics={topics} issues={NONE} theirs={store.conflicts[q.id]} busy={false}
                  open={open === q.id && !readOnly} selected={false} readOnly={readOnly} onEdit={store.edit} onSuggest={store.suggest} onResolve={store.resolve} onOpen={setOpen} onSettle={store.settle}
                  onStep={(id, by) => void run(() => move((l, places) => stepped(l, places, id, by)))}
                  onPlace={(id, to) => void run(() => move((l, places) => ("text" in to ? tidy(l, places.map((p) => (p.id === id ? { ...p, stimulusId: to.text } : p))) : placed(l, places, id, to))))}
                  onCopy={(id) => void run(() => store.duplicate([id]))} onRemove={(id) => void run(() => store.remove([id]))}>
                  {view.kind === "PAGES" && notes.length > 0 && <p className="text-sm wrap-anywhere text-muted-foreground">{notes.join(". ")}</p>}
                  {!readOnly && (
                    <div className="flex flex-wrap items-center gap-2">
                      {!q.reviewed && q.problems.length === 0 && <Button disabled={pending} onClick={() => store.edit(q.id, { reviewed: true })}><Check aria-hidden /> Đã đọc, đúng</Button>}
                      {origin && <Button variant="outline" className="lg:hidden" onClick={() => onShow(q.id)}><ScanSearch aria-hidden /> Xem bản gốc</Button>}
                      {q.problems.includes("UNREADABLE") && (unreadable?.get(q.id)?.length ?? 0) > 0 && <Button variant="outline" disabled={pending} onClick={() => void run(() => onKeep(q))}><ImagePlus aria-hidden /> Giữ hình bằng ảnh</Button>}
                      {origin?.suggested && q.correct === null && q.problems.length === 1 && q.problems[0] === "ANSWER_UNCERTAIN" && (
                        <Button variant="outline" disabled={pending} onClick={() => void run(() => send(`/imports/${view.id}/confirm-emphasis`, { questionIds: [q.id] }))}>Nhận đáp án {origin.suggested}</Button>
                      )}
                      {origin && origin.blocks.length > 1 && <Button variant="ghost" disabled={pending} onClick={() => setSplitting(q)}><Scissors aria-hidden /> Tách câu</Button>}
                      {origin && after && origins.has(after.id) && <Button variant="ghost" disabled={pending} onClick={() => void run(() => send(`/drafts/${draft.id}/questions/${q.id}/merge`, {}))}><Combine aria-hidden /> Gộp với câu {after.position}</Button>}
                    </div>
                  )}
                </QuestionCard>
              </ul>
            </div>
          );
        }} />
      {view.leftovers.length > 0 && (
        <details className="rounded-xl border bg-white p-4 text-sm">
          <summary className="cursor-pointer font-medium text-heading">Phần không thuộc câu nào ({view.leftovers.length})</summary>
          <ul className="mt-2 grid gap-2">{view.leftovers.map((l, i) => <li key={i} className="rounded-lg bg-muted/50 px-3 py-2"><RichText text={l.text} format="RICH" /></li>)}</ul>
        </details>
      )}
      <Modal title={splitting ? `Tách câu ${splitting.position}` : ""} open={splitting !== null} onClose={() => setSplitting(null)}>
        {splitting && <Split q={splitting} origin={origins.get(splitting.id)!} blocks={blocks} onSplit={async (blockId) => { await send(`/drafts/${draft.id}/questions/${splitting.id}/split`, { blockId }); setSplitting(null); }} />}
      </Modal>
    </div>
  );
}

function Split({ q, origin, blocks, onSplit }: { q: DraftQuestion; origin: ImportOrigin; blocks: Map<string, SourceBlock>; onSplit: (block: string) => Promise<void> }) {
  const [at, setAt] = useState("");
  const { run, error, pending } = useAction();
  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm" onSubmit={(e) => { e.preventDefault(); void run(() => onSplit(at)); }}>
      <p>Chọn dòng mở đầu câu mới. Cả hai câu được đọc lại từ tệp, nên phần bạn đã sửa trong câu {q.position} sẽ mất; bản cũ nằm trong Phiên bản.</p>
      <ul className="grid gap-1">
        {origin.blocks.map((id, i) => (
          <li key={id}>
            <label className="flex min-h-9 items-start gap-2 rounded-lg px-2 py-1.5 has-checked:bg-accent">
              <input type="radio" name="at" required className="mt-0.5 size-4 accent-primary" disabled={i === 0} checked={at === id} onChange={() => setAt(id)} />
              <span className="min-w-0 wrap-anywhere">{blocks.get(id)?.text.slice(0, 200)}</span>
            </label>
          </li>
        ))}
      </ul>
      <ErrorBox error={error} />
      <Button type="submit" className="w-fit" disabled={!at || pending}>{pending ? "Đang tách…" : "Tách từ dòng này"}</Button>
    </form>
  );
}
