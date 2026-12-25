"use client";
import { memo, useId } from "react";
import { ArrowDown, ArrowUp, Check, Lock, Pencil, Sparkles, TriangleAlert } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { NativeSelect } from "@/components/common";
import { MathText } from "@/components/math-text";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { topicLabel } from "@/features/assessment/topics";
import { cn } from "@/lib/utils";
import type { DraftStore } from "./use-draft";
import type { Choice, DraftIssue, DraftQuestion, Topic } from "@/types/api";

export const LETTERS: Choice[] = ["A", "B", "C", "D"];

/** One question of a draft. Closed it reads like the exam will; open it can be edited in place and saves itself. */
export const QuestionCard = memo(function QuestionCard({ q, points, count, topics, issues, theirs, open, selected, readOnly, onEdit, onResolve, onOpen, onSelect, onMove }: {
  q: DraftQuestion; points: string; count: number; topics: Topic[]; issues: DraftIssue[];
  /** The version saved elsewhere while this one was being changed. */
  theirs: DraftQuestion | undefined;
  open: boolean; selected: boolean; readOnly: boolean; onEdit: DraftStore["edit"]; onResolve: DraftStore["resolve"];
  onOpen: (id: string | null) => void; onSelect: (id: string, on: boolean) => void; onMove: (id: string, position: number) => void;
}) {
  const topic = topics.find((t) => t.id === q.topicId)?.name ?? q.topic;
  return (
    <li id={`q-${q.id}`} className={cn("grid scroll-mt-40 gap-3 rounded-xl border bg-white p-4", selected && "border-primary/50", open && "ring-2 ring-primary/20")}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 text-sm">
        <label className="flex min-h-9 items-center gap-2 font-semibold text-heading">
          <input type="checkbox" className="size-4" checked={selected} disabled={readOnly} onChange={(e) => onSelect(q.id, e.target.checked)} />
          Câu {q.position}
        </label>
        <span className="text-muted-foreground">{DIFFICULTY_LABEL[q.difficulty]} · {topic ?? "Chưa chọn chủ đề"} · {points}</span>
        {q.locked && <Badge variant="outline"><Lock aria-hidden /> Đã khóa</Badge>}
        {!q.reviewed && <Badge variant="warning"><Sparkles aria-hidden /> AI soạn · Chưa xem</Badge>}
        {!readOnly && (
          <span className="ml-auto flex items-center gap-1">
            <Button variant="outline" aria-expanded={open} onClick={() => onOpen(open ? null : q.id)}>
              {open ? <Check aria-hidden /> : <Pencil aria-hidden />} {open ? "Xong" : "Sửa"}
            </Button>
            {/* Focusable at the ends of the list too: a keyboard user who moves a question to the top keeps the place. */}
            <Button size="icon-lg" variant="ghost" className="data-disabled:opacity-50" focusableWhenDisabled aria-label={`Chuyển câu ${q.position} lên`}
              disabled={q.position === 1} onClick={() => onMove(q.id, q.position - 1)}>
              <ArrowUp aria-hidden />
            </Button>
            <Button size="icon-lg" variant="ghost" className="data-disabled:opacity-50" focusableWhenDisabled aria-label={`Chuyển câu ${q.position} xuống`}
              disabled={q.position === count} onClick={() => onMove(q.id, q.position + 1)}>
              <ArrowDown aria-hidden />
            </Button>
            <NativeSelect className="w-auto px-1.5" aria-label={`Vị trí của câu ${q.position}`} value={q.position} onChange={(e) => onMove(q.id, Number(e.target.value))}>
              {Array.from({ length: count }, (_, i) => <option key={i} value={i + 1}>{i + 1}</option>)}
            </NativeSelect>
          </span>
        )}
      </div>
      {theirs && <Conflict mine={q} theirs={theirs} topics={topics} onChoose={(mine) => onResolve(q.id, mine)} />}
      {open
        ? <Editor q={q} topics={topics} onEdit={onEdit} />
        : <div className={readOnly ? undefined : "cursor-text"} onClick={readOnly ? undefined : () => onOpen(q.id)}><QuestionText q={q} answers /></div>}
      {issues.length > 0 && (
        <ul className="grid gap-1 text-sm">
          {issues.map((i, n) => (
            <li key={n} className={cn("flex items-start gap-1.5", i.level === "ERROR" ? "text-destructive" : "text-warning")}>
              <TriangleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
              <span><span className="sr-only">{i.level === "ERROR" ? "Lỗi: " : "Cảnh báo: "}</span>{i.message}</span>
            </li>
          ))}
        </ul>
      )}
    </li>
  );
});

/** Question, options and, for the tutor, the right answer and the explanation. */
export function QuestionText({ q, answers }: { q: Pick<DraftQuestion, "content" | "options" | "correct"> & { explanation: string | null }; answers?: boolean }) {
  return (
    <div className="@container grid gap-2 text-sm">
      {q.content ? <MathText text={q.content} /> : <p className="text-muted-foreground italic">Chưa có nội dung</p>}
      <ol className="grid gap-1 @md:grid-cols-2">
        {q.options.map((o, i) => {
          const right = answers && LETTERS[i] === q.correct;
          return (
            <li key={i} className={cn("flex min-w-0 items-start gap-1.5 rounded-lg px-2 py-1", right && "bg-success-soft text-success")}>
              <span className="font-medium">{LETTERS[i]}.</span>
              {o ? <MathText text={o} className="min-w-0" /> : <span className="text-muted-foreground italic">Trống</span>}
              {right && <Check className="mt-0.5 size-4 shrink-0" aria-label="Đáp án đúng" />}
            </li>
          );
        })}
      </ol>
      {answers && q.explanation && (
        <details onClick={(e) => e.stopPropagation()}>
          <summary className="w-fit cursor-pointer text-muted-foreground hover:text-foreground">Lời giải</summary>
          <MathText text={q.explanation} className="mt-1 rounded-lg bg-muted px-3 py-2" />
        </details>
      )}
    </div>
  );
}

const HINT = "Đặt công thức giữa hai dấu $, ví dụ $x^2 + 1$. Viết \\$ để có dấu đô la.";
/** Shown only when it differs from what is typed. */
function Preview({ text, className }: { text: string; className?: string }) {
  if (!/[$\\]/.test(text)) return null;
  return (
    <div className={cn("flex items-baseline gap-2 rounded-lg bg-muted px-3 py-2 text-sm", className)}>
      <span className="shrink-0 text-xs text-muted-foreground">Xem trước</span>
      <MathText text={text} className="min-w-0" />
    </div>
  );
}

function Editor({ q, topics, onEdit }: { q: DraftQuestion; topics: Topic[]; onEdit: DraftStore["edit"] }) {
  const id = useId();
  return (
    <div className="grid gap-4 text-sm">
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-content`}>Nội dung câu hỏi</Label>
        <Textarea id={`${id}-content`} autoFocus maxLength={4000} aria-describedby={`${id}-hint`} value={q.content}
          onChange={(e) => onEdit(q.id, { content: e.target.value }, "content")} />
        <p id={`${id}-hint`} className="text-xs text-muted-foreground">{HINT}</p>
        <Preview text={q.content} />
      </div>
      <fieldset className="grid gap-2">
        <legend className="mb-1.5 font-medium">Phương án (chọn phương án đúng)</legend>
        {q.options.map((o, i) => (
          <div key={i} className="grid gap-1.5">
            <div className="flex items-center gap-2">
              <input type="radio" name={`${id}-correct`} className="size-4 shrink-0" aria-label={`${LETTERS[i]} là đáp án đúng`} checked={q.correct === LETTERS[i]}
                onChange={() => onEdit(q.id, { correct: LETTERS[i] })} />
              <span className="w-4 font-medium" aria-hidden>{LETTERS[i]}</span>
              <Input maxLength={1000} aria-label={`Phương án ${LETTERS[i]}`} value={o}
                onChange={(e) => onEdit(q.id, { options: q.options.map((old, j) => (j === i ? e.target.value : old)) }, `option${i}`)} />
            </div>
            <Preview text={o} className="ml-12 py-1" />
          </div>
        ))}
      </fieldset>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="grid gap-1.5">
          <Label htmlFor={`${id}-topic`}>Chủ đề</Label>
          <NativeSelect id={`${id}-topic`} value={q.topicId ?? ""} onChange={(e) => onEdit(q.id, { topicId: e.target.value })}>
            <option value="" disabled>Chọn chủ đề</option>
            {q.topicId && !topics.some((t) => t.id === q.topicId) && <option value={q.topicId}>{q.topic}</option>}
            {topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}
          </NativeSelect>
        </div>
        <div className="grid gap-1.5">
          <Label htmlFor={`${id}-difficulty`}>Độ khó</Label>
          <NativeSelect id={`${id}-difficulty`} value={q.difficulty} onChange={(e) => onEdit(q.id, { difficulty: Number(e.target.value) })}>
            {[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}
          </NativeSelect>
        </div>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-explanation`}>Lời giải (học sinh xem sau khi nộp)</Label>
        <Textarea id={`${id}-explanation`} maxLength={4000} value={q.explanation} onChange={(e) => onEdit(q.id, { explanation: e.target.value }, "explanation")} />
        <Preview text={q.explanation} />
      </div>
      {!q.reviewed && (
        <label className="flex min-h-9 items-center gap-2">
          <input type="checkbox" className="size-4" checked={q.reviewed} onChange={() => onEdit(q.id, { reviewed: true })} />
          Tôi đã đọc và kiểm tra câu do AI soạn này
        </label>
      )}
    </div>
  );
}

const FIELD_LABEL = { content: "Nội dung", options: "Phương án", correct: "Đáp án đúng", topicId: "Chủ đề", difficulty: "Độ khó", explanation: "Lời giải" } as const;

function Conflict({ mine, theirs, topics, onChoose }: { mine: DraftQuestion; theirs: DraftQuestion; topics: Topic[]; onChoose: (mine: boolean) => void }) {
  const show = (q: DraftQuestion, field: keyof typeof FIELD_LABEL) => {
    switch (field) {
      case "options": return q.options.map((o, i) => `${LETTERS[i]}. ${o}`).join("\n");
      case "topicId": return topics.find((t) => t.id === q.topicId)?.name ?? q.topic ?? "Chưa chọn";
      case "difficulty": return DIFFICULTY_LABEL[q.difficulty];
      default: return q[field] ?? "";
    }
  };
  const changed = (Object.keys(FIELD_LABEL) as (keyof typeof FIELD_LABEL)[]).filter((f) => JSON.stringify(mine[f]) !== JSON.stringify(theirs[f]));
  return (
    <div role="alert" className="grid gap-3 rounded-lg border border-warning/40 bg-warning-soft p-3 text-sm">
      <p className="font-medium text-warning">Câu này vừa được sửa ở nơi khác, ví dụ một tab khác. Chọn bản muốn giữ.</p>
      <div className="grid gap-3 sm:grid-cols-2">
        {([["Bản của tôi", mine], ["Bản đã lưu", theirs]] as const).map(([title, q]) => (
          <div key={title} className="grid content-start gap-2 rounded-lg bg-white p-3">
            <span className="font-medium text-heading">{title}</span>
            {changed.map((f) => (
              <div key={f} className="grid gap-0.5">
                <span className="text-xs text-muted-foreground">{FIELD_LABEL[f]}</span>
                <MathText text={show(q, f) || "(trống)"} />
              </div>
            ))}
          </div>
        ))}
      </div>
      <div className="flex flex-wrap gap-2">
        <Button size="sm" onClick={() => onChoose(true)}>Giữ bản của tôi</Button>
        <Button size="sm" variant="outline" onClick={() => onChoose(false)}>Dùng bản đã lưu</Button>
      </div>
    </div>
  );
}
