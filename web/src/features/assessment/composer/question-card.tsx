"use client";
import { memo, useId, useState } from "react";
import { ArrowDown, ArrowUp, BookOpenText, Check, Copy, FileText, GripVertical, Library, Lock, Pencil, Rows3, Sparkles, Trash2, TriangleAlert } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { RichEditor } from "@/components/rich-editor";
import { RichText } from "@/components/rich-text";
import { DIFFICULTY_LABEL, IMPORT_PROBLEM, QUESTION_TYPE } from "@/config/labels";
import { RowMenu } from "@/components/row-menu";
import { divided, sectionName, type Target } from "@/features/assessment/questions/groups";
import { shownCode } from "@/features/assessment/questions/answer-code";
import { readPoints } from "@/features/assessment/questions/points";
import { QuestionView } from "@/features/assessment/questions/question-view";
import { topicLabel } from "@/features/assessment/topics";
import { cn } from "@/lib/utils";
import { Compare } from "./compare";
import { AnswerEditor } from "./answer-editor";
import { enriched, isClassic } from "./body";
import { convert } from "./convert";
import { QuestionText } from "./question-text";
import { Preview } from "./text-preview";
import type { Assistant } from "./assistant";
import type { DraftStore } from "./use-draft";
import type { AiProposal, DraftIssue, DraftQuestion, ExamLayout, QuestionType, Topic } from "@/types/api";

/**
 * One question of a draft. Closed it reads like the exam will, or beside what AI proposes for it; open it can be edited in place and saves
 * itself.
 */
export const QuestionCard = memo(function QuestionCard({
  q, points, layout, topics, issues, theirs, proposal, busy, open, selected, readOnly, drop, dragged, onGrab, onEdit, onSuggest, onResolve, onDecide, onAgain, onOpen, onSelect, onStep, onPlace, onCopy, onRemove, onSettle, children,
}: {
  q: DraftQuestion; points: string; layout: ExamLayout; topics: Topic[]; issues: DraftIssue[];
  /** The version saved elsewhere while this one was being changed. */
  theirs: DraftQuestion | undefined;
  /** busy: AI is at work for this draft. */
  proposal?: AiProposal; busy: boolean;
  open: boolean; selected: boolean; readOnly: boolean; onEdit: DraftStore["edit"]; onSuggest: DraftStore["suggest"]; onResolve: DraftStore["resolve"];
  /** Where the question being dragged would go beside this one. */
  drop?: "before" | "after"; dragged?: boolean; onGrab?: (id: string, e: React.PointerEvent) => void;
  onDecide?: Assistant["decide"]; onAgain?: Assistant["again"]; onSettle: DraftStore["settle"];
  /** More to do with the question, where it is read beside the file it came from. */ children?: React.ReactNode;
  onOpen: (id: string | null) => void; /** Left out where nothing is done to several questions at once. */ onSelect?: (id: string, on: boolean) => void;
  onStep: (id: string, by: 1 | -1) => void; onPlace: (id: string, target: Target | { text: string | null }) => void; onCopy: (id: string) => void; onRemove: (id: string) => void;
}) {
  const topic = topics.find((t) => t.id === q.topicId)?.name ?? q.topic ?? "Chưa chọn chủ đề";
  const shown = issues.filter((i) => i.code !== "UNRESOLVED" || readOnly); // these have buttons of their own
  return (
    <li id={`q-${q.id}`} tabIndex={-1} data-drop={`q:${q.id}`}
      className={cn("grid scroll-mt-40 gap-3 rounded-xl border bg-white p-4 outline-none", selected && "border-primary/50", open && "ring-2 ring-primary/20", dragged && "opacity-50",
        drop === "before" && "shadow-[0_-3px_0_var(--primary)]", drop === "after" && "shadow-[0_3px_0_var(--primary)]")}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 text-sm">
        <label className="flex min-h-9 items-center gap-2 font-semibold text-heading">
          {onSelect && <input type="checkbox" className="size-4" checked={selected} disabled={readOnly} onChange={(e) => onSelect(q.id, e.target.checked)} />}
          Câu {q.position}
        </label>
        <span className="text-muted-foreground">{q.type !== "MULTIPLE_CHOICE" && `${QUESTION_TYPE[q.type]} · `}{DIFFICULTY_LABEL[q.difficulty]} · {topic} · {points}</span>
        {q.locked && <Badge variant="outline"><Lock aria-hidden /> Đã khóa</Badge>}
        {!q.reviewed && <Badge variant="warning">{q.origin === "IMPORT" ? <FileText aria-hidden /> : <Sparkles aria-hidden />} {q.origin === "IMPORT" ? "Nhập từ tệp" : "AI soạn"} · Chưa xem</Badge>}
        {proposal && <Badge variant="info"><Sparkles aria-hidden /> Có đề xuất</Badge>}
        {!readOnly && (
          <span className="ml-auto flex items-center gap-1">
            <Button variant="outline" aria-expanded={open} onClick={() => onOpen(open ? null : q.id)}>
              {open ? <Check aria-hidden /> : <Pencil aria-hidden />} {open ? "Xong" : "Sửa"}
            </Button>
            {onGrab && <Button id={`grip-${q.id}`} size="icon-lg" variant="ghost" className="cursor-grab touch-none active:cursor-grabbing" aria-label={`Chuyển câu ${q.position}: kéo, hoặc dùng phím mũi tên lên và xuống`} title="Kéo để chuyển câu"
              onPointerDown={(e) => onGrab(q.id, e)} onKeyDown={(e) => { if (e.key === "ArrowUp" || e.key === "ArrowDown") { e.preventDefault(); onStep(q.id, e.key === "ArrowUp" ? -1 : 1); } }}>
              <GripVertical aria-hidden />
            </Button>}
            <RowMenu label={`câu ${q.position}`} actions={[
              { label: "Chuyển lên", icon: ArrowUp, run: () => onStep(q.id, -1) },
              { label: "Chuyển xuống", icon: ArrowDown, run: () => onStep(q.id, 1) },
              ...(divided(layout) ? layout.sections.map((s, i) => s.id !== q.sectionId && { label: `Chuyển tới ${sectionName(s, i)}`, icon: Rows3, run: () => onPlace(q.id, { at: "end", section: i }) }) : []),
              ...layout.stimuli.map((s, i) => s.id !== q.stimulusId && { label: `Gắn với ngữ liệu ${i + 1}: ${s.content.slice(0, 30)}…`, icon: BookOpenText, run: () => onPlace(q.id, { text: s.id }) }),
              q.stimulusId !== null && { label: "Tách khỏi ngữ liệu", icon: BookOpenText, run: () => onPlace(q.id, { text: null }) },
              { label: "Nhân đôi", icon: Copy, run: () => onCopy(q.id) },
              { label: "Xóa câu", icon: Trash2, danger: true, run: () => onRemove(q.id) },
            ]} />
          </span>
        )}
      </div>
      {theirs && <Conflict mine={q} theirs={theirs} topics={topics} onChoose={(mine) => onResolve(q.id, mine)} />}
      {open ? <Editor q={q} topics={topics} onEdit={onEdit} onSuggest={onSuggest} />
        : proposal && onDecide && onAgain ? <Compare q={q} topic={topic} p={proposal} busy={busy} onDecide={onDecide} onAgain={onAgain} onOpen={onOpen} />
          : <div className={readOnly ? undefined : "cursor-text"} onClick={readOnly ? undefined : () => onOpen(q.id)}><QuestionText q={q} answers /></div>}
      {q.problems.length > 0 && !readOnly && <ToSettle q={q} onSettle={onSettle} />}
      {children}
      {shown.length > 0 && (
        <ul className="grid gap-1 text-sm">
          {shown.map((i, n) => (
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

function ToSettle({ q, onSettle }: { q: DraftQuestion; onSettle: DraftStore["settle"] }) {
  const { run, error, pending } = useAction();
  return (
    <div data-field="problems" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3 text-sm">
      {q.problems.map((p) => (
        <div key={p} className="flex flex-wrap items-center justify-between gap-2">
          <p className="min-w-0 flex-1 basis-56">{IMPORT_PROBLEM[p][0]}{p.startsWith("ANSWER_") && " Chọn đáp án đúng trong câu là xong."}</p>
          <Button variant="outline" disabled={pending} aria-label={`${IMPORT_PROBLEM[p][1]}: câu ${q.position}`} onClick={() => void run(() => onSettle(q.id, [p]))}>{IMPORT_PROBLEM[p][1]}</Button>
        </div>
      ))}
      <ErrorBox error={error} />
    </div>
  );
}

const HINT = "Đặt công thức giữa hai dấu $, ví dụ $x^2 + 1$. Viết \\$ để có dấu đô la.";
/** onSuggest left out: a question by itself in the library, which is worth nothing until it is in an exam. */
export function Editor({ q, topics, onEdit, onSuggest }: { q: DraftQuestion; topics: Topic[]; onEdit: DraftStore["edit"]; onSuggest?: DraftStore["suggest"] }) {
  const id = useId();
  const essay = q.type === "ESSAY";
  const [losing, setLosing] = useState<{ to: QuestionType; lost: string[] } | null>(null);
  const text = JSON.stringify([q.content, q.body, q.explanation, q.topicId, q.difficulty]);
  const [sent, setSent] = useState<string | null>(null); // the text that was sent; a changed one can be sent too
  const act = useAction();
  return (
    <div className="grid gap-4 text-sm">
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-type`}>Dạng câu</Label>
        <NativeSelect id={`${id}-type`} value={q.type} onChange={(e) => {
          const to = e.target.value as QuestionType, { question, lost } = convert(q, to);
          if (lost.length > 0) setLosing({ to, lost });
          else { setLosing(null); onEdit(q.id, question); }
        }}>
          {(Object.keys(QUESTION_TYPE) as QuestionType[]).map((t) => <option key={t} value={t}>{QUESTION_TYPE[t]}</option>)}
        </NativeSelect>
        {losing && (
          <div role="alert" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
            <p>Đổi sang {QUESTION_TYPE[losing.to].toLowerCase()} thì mất {losing.lost.join("; ")}. Bấm Hoàn tác để lấy lại.</p>
            <div className="flex flex-wrap gap-2">
              <Button autoFocus onClick={() => { onEdit(q.id, convert(q, losing.to).question); setLosing(null); }}>Đổi dạng</Button>
              <Button variant="outline" onClick={() => setLosing(null)}>Giữ dạng cũ</Button>
            </div>
          </div>
        )}
        {!isClassic(q) && <p className="text-xs text-muted-foreground">Trợ lý AI và bài tập về nhà chưa dùng được câu này: chúng chỉ nhận câu một đáp án với bốn phương án bằng chữ.</p>}
      </div>
      <div data-field="content" className="grid gap-1.5">
        <Label htmlFor={`${id}-content`}>{essay ? "Đề bài" : "Nội dung câu hỏi"}</Label>
        <RichEditor id={`${id}-content`} autoFocus maxLength={4000} aria-describedby={`${id}-hint`} value={q.content} format={q.body.format}
          onChange={(content, rich) => onEdit(q.id, { ...(rich && enriched(q)), content }, "content")} />
        <p id={`${id}-hint`} className="text-xs text-muted-foreground">{HINT}</p>
        <Preview text={q.content} format={q.body.format} />
      </div>
      <Details q={q} topics={topics} onEdit={onEdit} alone={!onSuggest} />
      {!essay && onSuggest && <div className="grid gap-2 border-t pt-3">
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

/** All there is to a question besides its text: what it is worth, its answer, where it belongs and the explanation. */
export function Details({ q, topics, onEdit, alone }: { q: DraftQuestion; topics: Topic[]; onEdit: DraftStore["edit"]; /** In no exam: without points. */ alone?: boolean }) {
  const id = useId();
  return (
    <>
      {!alone && <div data-field="points"><Points id={`${id}-points`} essay={q.type === "ESSAY"} value={q.maxPoints} onChange={(maxPoints) => onEdit(q.id, { maxPoints }, "maxPoints")} /></div>}
      <div data-field="answer"><AnswerEditor q={q} onChange={(body, typing) => onEdit(q.id, { ...(body.format === "RICH" && enriched(q)), body }, typing)} /></div>
      <div className="grid gap-3 sm:grid-cols-2">
        <div data-field="topic" className="grid gap-1.5">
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
      <div data-field="explanation" className="grid gap-1.5">
        <Label htmlFor={`${id}-explanation`}>{q.type === "ESSAY" ? "Gợi ý làm bài" : "Lời giải"} (học sinh xem sau khi nộp)</Label>
        <RichEditor id={`${id}-explanation`} maxLength={4000} value={q.explanation} format={q.body.format}
          onChange={(explanation, rich) => onEdit(q.id, { ...(rich && enriched(q)), explanation }, "explanation")} />
        <Preview text={q.explanation} format={q.body.format} />
      </div>
      {!q.reviewed && (
        <label data-field="reviewed" className="flex min-h-9 items-center gap-2">
          <input type="checkbox" className="size-4" checked={q.reviewed} disabled={q.problems.length > 0} onChange={() => onEdit(q.id, { reviewed: true })} />
          Tôi đã đọc và kiểm tra câu {q.origin === "IMPORT" ? "nhập từ tệp" : "do AI soạn"} này
        </label>
      )}
    </>
  );
}

/** What the question is worth, when it is not an equal share. What cannot be saved stays in the field and is not sent. */
function Points({ id, essay, value, onChange }: { id: string; essay: boolean; value: number | null; onChange: (points: number | null) => void }) {
  const [text, setText] = useState(value?.toString() ?? "");
  const wrong = text !== "" && readPoints(text) === null;
  const shown = wrong || readPoints(text) === value ? text : value?.toString() ?? ""; // changed by undo or another tab
  return (
    <div className="grid gap-1.5">
      <Label htmlFor={id}>Điểm của câu{!essay && <span className="font-normal text-muted-foreground"> (tùy chọn)</span>}</Label>
      <Input id={id} type="number" className="w-32" min={0.25} max={100} step="0.25" aria-invalid={wrong} aria-describedby={`${id}-hint`} value={shown}
        onChange={(e) => {
          setText(e.target.value);
          if (e.target.value === "" || readPoints(e.target.value) !== null) onChange(readPoints(e.target.value));
        }} />
      <p id={`${id}-hint`} className={cn("text-xs", wrong ? "text-destructive" : "text-muted-foreground")}>
        {wrong ? "Nhập số lớn hơn 0 và không quá 100, tối đa 2 chữ số thập phân." : essay ? "Bạn chấm câu này. Các câu chưa có điểm riêng chia đều phần điểm còn lại." : "Để trống thì câu này chia đều phần điểm còn lại với các câu khác."}
      </p>
    </div>
  );
}

const FIELD_LABEL = { content: "Nội dung", maxPoints: "Điểm của câu", type: "Dạng câu", body: "Phương án và đáp án", topicId: "Chủ đề", difficulty: "Độ khó", explanation: "Lời giải" } as const;

function Conflict({ mine, theirs, topics, onChoose }: { mine: DraftQuestion; theirs: DraftQuestion; topics: Topic[]; onChoose: (mine: boolean) => void }) {
  const show = (q: DraftQuestion, field: keyof typeof FIELD_LABEL) => {
    switch (field) {
      case "type": return QUESTION_TYPE[q.type];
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
                {f === "body" ? <QuestionView question={{ type: q.type, format: q.body.format, content: "Câu hỏi", options: q.options }} label="câu hỏi" solution={{ ...q.body, correct: shownCode(q.body) }} /> : <RichText text={show(q, f) || "(trống)"} format={f === "content" || f === "explanation" ? q.body.format : "PLAIN"} />}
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
