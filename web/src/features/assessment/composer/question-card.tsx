"use client";
import { memo, useId, useState } from "react";
import { ArrowDown, ArrowUp, Check, Library, Lock, Pencil, Sparkles, TriangleAlert } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { topicLabel } from "@/features/assessment/topics";
import { cn } from "@/lib/utils";
import { Compare } from "./compare";
import { LETTERS, QuestionText } from "./question-text";
import type { Assistant } from "./assistant";
import type { DraftStore } from "./use-draft";
import type { AiProposal, DraftIssue, DraftQuestion, Topic } from "@/types/api";

/**
 * One question of a draft. Closed it reads like the exam will, or beside what AI proposes for it; open it can be edited in place and saves
 * itself.
 */
export const QuestionCard = memo(function QuestionCard({
  q, points, count, topics, issues, theirs, proposal, busy, open, selected, readOnly, onEdit, onSuggest, onResolve, onDecide, onAgain, onOpen, onSelect, onMove,
}: {
  q: DraftQuestion; points: string; count: number; topics: Topic[]; issues: DraftIssue[];
  /** The version saved elsewhere while this one was being changed. */
  theirs: DraftQuestion | undefined;
  /** busy: AI is at work for this draft. */
  proposal: AiProposal | undefined; busy: boolean;
  open: boolean; selected: boolean; readOnly: boolean; onEdit: DraftStore["edit"]; onSuggest: DraftStore["suggest"]; onResolve: DraftStore["resolve"];
  onDecide: Assistant["decide"]; onAgain: Assistant["again"];
  onOpen: (id: string | null) => void; onSelect: (id: string, on: boolean) => void; onMove: (id: string, position: number) => void;
}) {
  const topic = topics.find((t) => t.id === q.topicId)?.name ?? q.topic ?? "Chưa chọn chủ đề";
  return (
    <li id={`q-${q.id}`} tabIndex={-1}
      className={cn("grid scroll-mt-40 gap-3 rounded-xl border bg-white p-4 outline-none", selected && "border-primary/50", open && "ring-2 ring-primary/20")}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 text-sm">
        <label className="flex min-h-9 items-center gap-2 font-semibold text-heading">
          <input type="checkbox" className="size-4" checked={selected} disabled={readOnly} onChange={(e) => onSelect(q.id, e.target.checked)} />
          Câu {q.position}
        </label>
        <span className="text-muted-foreground">{q.type === "ESSAY" && "Bài viết · "}{DIFFICULTY_LABEL[q.difficulty]} · {topic} · {points}</span>
        {q.locked && <Badge variant="outline"><Lock aria-hidden /> Đã khóa</Badge>}
        {!q.reviewed && <Badge variant="warning"><Sparkles aria-hidden /> AI soạn · Chưa xem</Badge>}
        {proposal && <Badge variant="info"><Sparkles aria-hidden /> Có đề xuất</Badge>}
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
      {open ? <Editor q={q} topics={topics} onEdit={onEdit} onSuggest={onSuggest} />
        : proposal ? <Compare q={q} topic={topic} p={proposal} busy={busy} onDecide={onDecide} onAgain={onAgain} onOpen={onOpen} />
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

function Editor({ q, topics, onEdit, onSuggest }: { q: DraftQuestion; topics: Topic[]; onEdit: DraftStore["edit"]; onSuggest: DraftStore["suggest"] }) {
  const id = useId();
  const essay = q.type === "ESSAY";
  const text = JSON.stringify([q.content, q.options, q.correct, q.explanation, q.topicId, q.difficulty]);
  const [sent, setSent] = useState<string | null>(null); // the text that was sent; a changed one can be sent too
  const act = useAction();
  return (
    <div className="grid gap-4 text-sm">
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-content`}>{essay ? "Đề bài" : "Nội dung câu hỏi"}</Label>
        <Textarea id={`${id}-content`} autoFocus maxLength={4000} aria-describedby={`${id}-hint`} value={q.content}
          onChange={(e) => onEdit(q.id, { content: e.target.value }, "content")} />
        <p id={`${id}-hint`} className="text-xs text-muted-foreground">{HINT}</p>
        <Preview text={q.content} />
      </div>
      {essay ? <Points id={`${id}-points`} value={q.maxPoints} onChange={(maxPoints) => onEdit(q.id, { maxPoints }, "maxPoints")} /> : <fieldset className="grid gap-2">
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
      </fieldset>}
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
        <Label htmlFor={`${id}-explanation`}>{essay ? "Gợi ý làm bài" : "Lời giải"} (học sinh xem sau khi nộp)</Label>
        <Textarea id={`${id}-explanation`} maxLength={4000} value={q.explanation} onChange={(e) => onEdit(q.id, { explanation: e.target.value }, "explanation")} />
        <Preview text={q.explanation} />
      </div>
      {!q.reviewed && (
        <label className="flex min-h-9 items-center gap-2">
          <input type="checkbox" className="size-4" checked={q.reviewed} onChange={() => onEdit(q.id, { reviewed: true })} />
          Tôi đã đọc và kiểm tra câu do AI soạn này
        </label>
      )}
      {!essay && <div className="grid gap-2 border-t pt-3">
        {sent === text ? <p role="status" className="font-medium text-success">Đã gửi câu này. Quản trị viên duyệt xong thì mọi gia sư dùng được.</p> : (
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <Button variant="outline" disabled={act.pending} onClick={() => void act.run(async () => { await onSuggest(q.id); setSent(text); })}>
              <Library aria-hidden /> {act.pending ? "Đang gửi…" : "Đề xuất vào ngân hàng chung"}
            </Button>
            <span className="text-xs text-muted-foreground">Gửi một bản sao cho quản trị viên duyệt. Câu trong đề không đổi.</span>
          </div>
        )}
        <ErrorBox error={act.error} />
      </div>}
    </div>
  );
}

const POINTS = /^\d{1,2}(\.\d{1,2})?$/;
/** The most an essay can get. What cannot be saved stays in the field and is not sent. */
function Points({ id, value, onChange }: { id: string; value: number | null; onChange: (points: number | null) => void }) {
  const [text, setText] = useState(value?.toString() ?? "");
  const read = (t: string) => (POINTS.test(t) && Number(t) > 0 && Number(t) <= 10 ? Number(t) : null);
  const wrong = text !== "" && read(text) === null;
  const shown = wrong || read(text) === value ? text : value?.toString() ?? ""; // changed by undo or another tab
  return (
    <div className="grid gap-1.5">
      <Label htmlFor={id}>Điểm tối đa</Label>
      <Input id={id} type="number" className="w-32" min={0.25} max={10} step="0.25" aria-invalid={wrong} aria-describedby={`${id}-hint`} value={shown}
        onChange={(e) => {
          setText(e.target.value);
          if (e.target.value === "" || read(e.target.value) !== null) onChange(read(e.target.value));
        }} />
      <p id={`${id}-hint`} className={cn("text-xs", wrong ? "text-destructive" : "text-muted-foreground")}>
        {wrong ? "Nhập số lớn hơn 0 và không quá 10, tối đa 2 chữ số thập phân." : "Bạn chấm bài này. Phần còn lại của 10 điểm chia đều cho các câu trắc nghiệm."}
      </p>
    </div>
  );
}

const FIELD_LABEL = { content: "Nội dung", maxPoints: "Điểm tối đa", options: "Phương án", correct: "Đáp án đúng", topicId: "Chủ đề", difficulty: "Độ khó", explanation: "Lời giải" } as const;

function Conflict({ mine, theirs, topics, onChoose }: { mine: DraftQuestion; theirs: DraftQuestion; topics: Topic[]; onChoose: (mine: boolean) => void }) {
  const show = (q: DraftQuestion, field: keyof typeof FIELD_LABEL) => {
    switch (field) {
      case "options": return q.options.map((o, i) => `${LETTERS[i]}. ${o}`).join("\n");
      case "topicId": return topics.find((t) => t.id === q.topicId)?.name ?? q.topic ?? "Chưa chọn";
      case "difficulty": return DIFFICULTY_LABEL[q.difficulty];
      default: return String(q[field] ?? "");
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
