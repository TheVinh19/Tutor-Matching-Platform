"use client";
import { useId, useState } from "react";
import { ChevronDown, ChevronUp, Link2, Plus, Trash2, X } from "lucide-react";
import { Field, NativeSelect } from "@/components/common";
import { MathText } from "@/components/math-text";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ANSWER_MODE, HOMEWORK_GRADING } from "@/config/labels";
import { BankPicker } from "@/features/assessment/composer/pickers";
import { useTopics } from "@/features/assessment/topics";
import { cn } from "@/lib/utils";
import type { AnswerMode, Choice, HomeworkGrading, LibraryItem, Question } from "@/types/api";
import { FilesField } from "../files/files-field";
import { parsePoints, pointsText, splitEvenly, sumPoints } from "../grading/marks";
import { moved } from "../lessons/lesson-rules";
import { ItemPicker } from "../library/item-picker";
import { Options } from "./homework-body";
import { LETTERS, type ContentForm, type QuestionForm } from "./homework-form";

const fromBank = (q: Question): QuestionForm => ({ id: crypto.randomUUID(), type: "MULTIPLE_CHOICE", content: q.content, options: q.body.options.map((o) => o.text), correct: q.body.correct as Choice, explanation: q.explanation ?? "", points: "", bankId: q.id });
const newQuestion = (type: QuestionForm["type"]): QuestionForm => ({ id: crypto.randomUUID(), type, content: "", options: type === "OPEN" ? [] : ["", "", "", ""], correct: null, explanation: "", points: "", bankId: null });

/** Everything of a homework but when it is due. subject, level: of the bank the questions come from; without both the bank stays closed. onBusy: a file is on its way. */
export function HomeworkEditor({ value: f, onChange, subject, level, onBusy }: {
  value: ContentForm; onChange: (change: (f: ContentForm) => ContentForm) => void; subject: string; level: string; onBusy?: (busy: boolean) => void;
}) {
  const [picking, setPicking] = useState<"bank" | "reference" | null>(null);
  const [busy, setBusy] = useState<Record<string, boolean>>({});
  const topics = useTopics(subject, level).data ?? [];
  const set = (patch: Partial<ContentForm>) => onChange((now) => ({ ...now, ...patch }));
  const question = (id: string, patch: Partial<QuestionForm>) => onChange((now) => ({ ...now, questions: now.questions.map((q) => (q.id === id ? { ...q, ...patch } : q)) }));
  const wait = (what: string) => (on: boolean) => { const next = { ...busy, [what]: on }; setBusy(next); onBusy?.(Object.values(next).some(Boolean)); };
  const confirm = f.mode === "CONFIRM";
  const each = !confirm && f.grading === "PER_QUESTION";
  const sum = sumPoints(f.questions.map((q) => parsePoints(q.points) ?? 0).filter((n) => !Number.isNaN(n)));
  const max = parsePoints(f.maxPoints);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6 rounded-xl border bg-white p-4 text-sm md:p-6">
      <Words label="Nội dung và hướng dẫn" hint="Công thức viết giữa hai dấu $, ví dụ $x^2$." max={8000} value={f.instructions} onChange={(instructions) => set({ instructions })} />
      <FilesField label="Tệp đề" library max={20} files={f.files} onBusy={wait("files")} onChange={(change) => onChange((now) => ({ ...now, files: change(now.files) }))} />

      <section className="grid gap-4 sm:grid-cols-3">
        <Field label="Học sinh trả lời bằng"><NativeSelect value={f.mode} onChange={(e) => set({ mode: e.target.value as AnswerMode })}>{Object.entries(ANSWER_MODE).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</NativeSelect></Field>
        {!confirm && <Field label="Cách chấm"><NativeSelect value={f.grading} onChange={(e) => set({ grading: e.target.value as HomeworkGrading })}>{Object.entries(HOMEWORK_GRADING).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</NativeSelect></Field>}
        {!confirm && f.grading !== "COMMENT" && <Field label="Thang điểm"><Input inputMode="decimal" maxLength={6} value={f.maxPoints} onChange={(e) => set({ maxPoints: e.target.value })} /></Field>}
      </section>

      {!confirm && (
        <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="font-semibold text-heading">Câu hỏi <span className="font-normal text-muted-foreground">(tùy chọn)</span></h2>
            {each && f.questions.length > 0 && (
              <div className="flex flex-wrap items-center gap-2">
                <span role="status" className={cn("tabular-nums", sum !== max && "font-medium text-warning")}>Tổng {pointsText(sum)}/{f.maxPoints || "?"} điểm</span>
                {!!max && <Button type="button" size="sm" variant="outline" onClick={() => { const points = splitEvenly(max, f.questions.length); set({ questions: f.questions.map((q, i) => ({ ...q, points: pointsText(points[i]) })) }); }}>Chia đều điểm</Button>}
              </div>
            )}
          </div>
          <ol className="grid grid-cols-[minmax(0,1fr)] gap-3 empty:hidden">
            {f.questions.map((q, i) => (
              <li key={q.id} className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-xl border p-4">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-medium">Câu {i + 1}</span><span className="text-muted-foreground">{q.type === "OPEN" ? "Tự luận" : q.bankId ? "Trắc nghiệm từ ngân hàng" : "Trắc nghiệm"}</span>
                  {each && <label className="flex items-center gap-2"><Input inputMode="decimal" maxLength={6} className="w-20" aria-label={`Điểm câu ${i + 1}`} value={q.points} onChange={(e) => question(q.id, { points: e.target.value })} />điểm</label>}
                  <div className="ml-auto flex">
                    <Button type="button" variant="ghost" aria-label={`Đưa câu ${i + 1} lên`} disabled={i === 0} onClick={() => set({ questions: moved(f.questions, i, i - 1) })}><ChevronUp aria-hidden /></Button>
                    <Button type="button" variant="ghost" aria-label={`Đưa câu ${i + 1} xuống`} disabled={i === f.questions.length - 1} onClick={() => set({ questions: moved(f.questions, i, i + 1) })}><ChevronDown aria-hidden /></Button>
                    <Button type="button" variant="ghost" className="text-destructive" aria-label={`Xóa câu ${i + 1}`} onClick={() => set({ questions: f.questions.filter((x) => x.id !== q.id) })}><Trash2 aria-hidden /></Button>
                  </div>
                </div>
                {q.bankId ? <><MathText text={q.content} /><Options q={{ ...q, points: null }} /></> : (
                  <>
                    <Textarea aria-label={`Nội dung câu ${i + 1}`} placeholder="Nội dung câu hỏi" maxLength={4000} value={q.content} onChange={(e) => question(q.id, { content: e.target.value })} />
                    {q.type === "MULTIPLE_CHOICE" && (
                      <fieldset className="grid gap-2">
                        <legend className="mb-2 text-muted-foreground">Các lựa chọn, đánh dấu đáp án đúng</legend>
                        {q.options.map((o, k) => (
                          <div key={k} className="flex items-center gap-2">
                            <input type="radio" name={`right-${q.id}`} className="size-4 shrink-0 accent-primary" aria-label={`${LETTERS[k]} là đáp án đúng`} checked={q.correct === LETTERS[k]} onChange={() => question(q.id, { correct: LETTERS[k] })} />
                            <span className="w-4 font-medium">{LETTERS[k]}</span>
                            <Input aria-label={`Lựa chọn ${LETTERS[k]}`} maxLength={2000} value={o} onChange={(e) => question(q.id, { options: q.options.map((x, n) => (n === k ? e.target.value : x)) })} />
                            {q.options.length > 2 && <Button type="button" variant="ghost" aria-label={`Bỏ lựa chọn ${LETTERS[k]}`} onClick={() => question(q.id, { options: q.options.filter((_, n) => n !== k), correct: null })}><X aria-hidden /></Button>}
                          </div>
                        ))}
                        {q.options.length < 6 && <Button type="button" size="sm" variant="ghost" className="w-fit" onClick={() => question(q.id, { options: [...q.options, ""] })}><Plus aria-hidden /> Thêm lựa chọn</Button>}
                      </fieldset>
                    )}
                    <details open={!!q.explanation}><summary className="w-fit cursor-pointer text-muted-foreground">Lời giải (học sinh thấy khi mở đáp án)</summary><Textarea aria-label={`Lời giải câu ${i + 1}`} className="mt-2" maxLength={4000} value={q.explanation} onChange={(e) => question(q.id, { explanation: e.target.value })} /></details>
                    {[q.content, ...q.options].some((t) => t.includes("$")) && <div className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg bg-muted p-3"><p className="text-xs text-muted-foreground">Xem trước</p><MathText text={q.content} />{q.options.length > 0 && <Options q={{ ...q, points: null }} />}</div>}
                  </>
                )}
              </li>
            ))}
          </ol>
          {f.questions.length < 50 && (
            <div className="flex flex-wrap items-center gap-2">
              <Button type="button" size="sm" variant="outline" onClick={() => set({ questions: [...f.questions, newQuestion("OPEN")] })}><Plus aria-hidden /> Câu tự luận</Button>
              <Button type="button" size="sm" variant="outline" onClick={() => set({ questions: [...f.questions, newQuestion("MULTIPLE_CHOICE")] })}><Plus aria-hidden /> Câu trắc nghiệm</Button>
              <Button type="button" size="sm" variant="outline" disabled={!subject || !level} onClick={() => setPicking("bank")}><Plus aria-hidden /> Từ ngân hàng</Button>
              {(!subject || !level) && <span className="text-xs text-muted-foreground">Chọn môn và cấp để lấy câu từ ngân hàng.</span>}
            </div>
          )}
        </section>
      )}

      <section className="grid grid-cols-[minmax(0,1fr)] gap-2">
        <h2 className="font-semibold text-heading">Tài liệu tham khảo <span className="font-normal text-muted-foreground">(tùy chọn)</span></h2>
        <ul className="flex flex-wrap gap-2 empty:hidden">
          {f.references.map((r, i) => <li key={i} className="flex max-w-full items-center gap-1 rounded-lg bg-muted pl-3">{r.url && <Link2 className="size-4 shrink-0" aria-hidden />}<span className="min-w-0 wrap-anywhere">{r.title}</span><button type="button" aria-label={`Bỏ ${r.title}`} className="flex size-9 shrink-0 items-center justify-center rounded-lg hover:bg-border" onClick={() => set({ references: f.references.filter((_, k) => k !== i) })}><X className="size-4" aria-hidden /></button></li>)}
        </ul>
        {f.references.length < 20 && <Button type="button" size="sm" variant="outline" className="w-fit" onClick={() => setPicking("reference")}><Plus aria-hidden /> Thêm tài liệu</Button>}
      </section>

      <details className="rounded-xl border px-4 py-3" open={!!(f.solution || f.solutionFiles.length)}>
        <summary className="cursor-pointer font-semibold text-heading">Đáp án của bài</summary>
        <div className="mt-3 grid grid-cols-[minmax(0,1fr)] gap-4">
          <p className="text-muted-foreground">Học sinh chỉ thấy phần này khi đáp án đã mở.</p>
          <Words label="Đáp án" max={8000} value={f.solution} onChange={(solution) => set({ solution })} />
          <FilesField label="Tệp đáp án" library files={f.solutionFiles} onBusy={wait("solution")} onChange={(change) => onChange((now) => ({ ...now, solutionFiles: change(now.solutionFiles) }))} />
        </div>
      </details>

      <BankPicker classic open={picking === "bank"} onClose={() => setPicking(null)} draft={{ subjectCode: subject, levelCode: level }} questions={f.questions.map((q) => ({ sourceQuestionId: q.bankId }))} topics={topics}
        onAdd={async (_, all) => onChange((now) => ({ ...now, questions: [...now.questions, ...all.map(fromBank)].slice(0, 50) }))} />
      <ItemPicker title="Thêm tài liệu tham khảo" kinds={["DOC", "LINK"]} open={picking === "reference"} onClose={() => setPicking(null)}
        onPick={(items: LibraryItem[]) => onChange((now) => ({ ...now, references: [...now.references, ...items.map((i) => ({ title: i.title, file: i.version?.file ?? null, url: i.version?.url ?? null })).filter((r) => r.file || r.url)].slice(0, 20) }))} />
    </div>
  );
}

function Words({ label, hint, max, value, onChange }: { label: string; hint?: string; max: number; value: string; onChange: (text: string) => void }) {
  const id = useId();
  return (
    <div className="grid gap-1.5">
      <label htmlFor={id} className="font-medium">{label}</label>
      <Textarea id={id} maxLength={max} className="min-h-24" aria-describedby={hint && `${id}-hint`} value={value} onChange={(e) => onChange(e.target.value)} />
      {hint && <p id={`${id}-hint`} className="text-xs text-muted-foreground">{hint}</p>}
    </div>
  );
}
