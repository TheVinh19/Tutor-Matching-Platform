"use client";
import { Check, ExternalLink, Link2, X } from "lucide-react";
import { MathText } from "@/components/math-text";
import { fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { HomeworkContent, HomeworkFiles, HomeworkNote, HomeworkQuestion, HomeworkRedo, HomeworkReference, LearnerContent, UsedFile } from "@/types/api";
import { hostOf } from "../files/files";
import { FileList } from "../files/files-field";
import { pointsText } from "../grading/marks";
import { LETTERS } from "./homework-form";

/** Homework to read, whoever reads it. solution null: not for this reader, or not yet. */
export type Shown = { instructions: string; questions: HomeworkQuestion[]; files: UsedFile[]; references: HomeworkReference[]; referenceFiles: UsedFile[]; solution: string | null; solutionFiles: UsedFile[] };
export const shownToLearner = (c: LearnerContent): Shown => c;
export const shownToTutor = (c: HomeworkContent, f: HomeworkFiles): Shown => ({ ...c, files: f.question, referenceFiles: f.reference, solutionFiles: f.solution });

const H3 = ({ children }: { children: React.ReactNode }) => <h3 className="text-sm font-semibold text-heading">{children}</h3>;

/** The options of a question. chosen: what was answered; right: whether that was right, when it may be told. onPick makes them radio buttons. */
export function Options({ q, chosen, right, onPick }: { q: HomeworkQuestion; chosen?: string; right?: boolean; onPick?: (letter: string) => void }) {
  return (
    <div role={onPick ? "radiogroup" : undefined} aria-label={onPick && "Chọn một đáp án"} className="grid gap-1.5">
      {q.options.map((o, i) => {
        const letter = LETTERS[i];
        const mine = chosen === letter;
        const correct = q.correct === letter;
        const look = cn("flex min-h-11 items-start gap-2 rounded-lg border px-3 py-2.5", onPick && "cursor-pointer hover:border-primary/40", mine && "border-primary bg-accent", !onPick && correct && "border-success bg-success-soft", mine && right === false && "border-destructive bg-destructive/5");
        const text = <><span className="font-medium">{letter}.</span><MathText text={o} className="min-w-0 flex-1" /></>;
        return onPick ? <label key={letter} className={look}><input type="radio" name={q.id} className="mt-1 size-4 shrink-0 accent-primary" checked={mine} onChange={() => onPick(letter)} />{text}</label>
          : <div key={letter} className={look}>{text}{mine && <span className="shrink-0 text-xs text-muted-foreground">Đã chọn</span>}{correct ? <Check className="mt-0.5 size-4 shrink-0 text-success" aria-label="Đáp án đúng" /> : mine && right === false && <X className="mt-0.5 size-4 shrink-0 text-destructive" aria-label="Sai" />}</div>;
      })}
    </div>
  );
}

/** One question. children: the answer, or a place for it. */
export function Question({ q, no, flag, children }: { q: HomeworkQuestion; no: number; flag?: string; children?: React.ReactNode }) {
  return (
    <section id={`q${no}`} aria-label={`Câu ${no}`} className={cn("grid scroll-mt-20 grid-cols-[minmax(0,1fr)] gap-2 rounded-xl border p-4 text-sm", flag && "border-warning")}>
      <p className="flex flex-wrap items-baseline gap-x-2"><span className="font-semibold text-heading">Câu {no}</span>{q.points !== null && <span className="text-muted-foreground">{pointsText(q.points)} điểm</span>}{flag && <span className="font-medium text-warning">{flag}</span>}</p>
      <MathText text={q.content} />
      {children}
      {q.explanation && <div className="rounded-lg bg-muted px-3 py-2"><p className="font-medium">Lời giải</p><MathText text={q.explanation} /></div>}
    </section>
  );
}

/** What to do and with what. Questions are drawn by the caller through question, or plainly. */
export function HomeworkBody({ c, question }: { c: Shown; question?: (q: HomeworkQuestion, no: number) => React.ReactNode }) {
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {c.instructions && <MathText text={c.instructions} />}
      <FileList files={c.files} />
      {c.references.length > 0 && (
        <section className="grid grid-cols-[minmax(0,1fr)] gap-2">
          <H3>Tài liệu tham khảo</H3>
          <ul className="grid gap-1.5 empty:hidden">{c.references.filter((r) => r.url).map((r) => <li key={r.url}><a href={r.url!} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-2 wrap-anywhere text-primary hover:underline"><Link2 className="size-4 shrink-0" aria-hidden />{r.title} ({hostOf(r.url!)})<ExternalLink className="size-3.5 shrink-0" aria-label="mở trang khác" /></a></li>)}</ul>
          <FileList files={c.referenceFiles} />
        </section>
      )}
      {c.questions.map((q, i) => question?.(q, i + 1) ?? <Question key={q.id} q={q} no={i + 1}>{q.options.length > 0 && <Options q={q} />}</Question>)}
      {(c.solution || c.solutionFiles.length > 0) && (
        <section className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-xl border border-success/40 bg-success-soft/40 p-4"><H3>Đáp án</H3>{c.solution && <MathText text={c.solution} />}<FileList files={c.solutionFiles} /></section>
      )}
    </div>
  );
}

/** What the tutor said about the homework after it was given. */
export function Corrections({ notes }: { notes: HomeworkNote[] }) {
  if (!notes.length) return null;
  return (
    <section className="grid gap-2 rounded-xl bg-warning-soft px-4 py-3 text-sm text-warning">
      <h3 className="font-semibold">Đính chính của gia sư</h3>
      {notes.map((n) => <div key={n.version}><p className="text-xs">{fmtDateTime(n.createdAt)}</p><MathText text={n.note} /></div>)}
    </section>
  );
}

/** What has to be corrected, and until when. */
export function RedoNote({ redo, questions }: { redo: HomeworkRedo; questions: readonly { id: string }[] }) {
  const no = (id: string) => questions.findIndex((q) => q.id === id) + 1;
  const ids = [...new Set([...redo.questionIds, ...Object.keys(redo.notes)])].filter((id) => no(id) > 0).sort((a, b) => no(a) - no(b));
  return (
    <section className="grid gap-2 rounded-xl bg-warning-soft px-4 py-3 text-sm">
      <h3 className="font-semibold text-warning">Yêu cầu sửa lần nộp {redo.no}{redo.dueAt && `, hạn ${fmtDateTime(redo.dueAt)}`}</h3>
      {redo.comment && <MathText text={redo.comment} />}
      {ids.length > 0 && <ul className="grid gap-1">{ids.map((id) => <li key={id}><span className="font-medium">Câu {no(id)}</span>{redo.notes[id] && <MathText text={redo.notes[id]} />}</li>)}</ul>}
    </section>
  );
}
