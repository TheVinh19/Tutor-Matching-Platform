"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, Loading, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { topicLabel } from "@/features/assessment/topics";
import { useLoad } from "@/hooks/use-load";
import { cn } from "@/lib/utils";
import { questionText, QuestionText } from "./question-text";
import type { DraftStore } from "./use-draft";
import type { Draft, DraftQuestion, DraftSummary, DraftView, Page, Question, Topic } from "@/types/api";

const toggle = (ids: string[], id: string, on: boolean) => (on ? [...ids, id] : ids.filter((x) => x !== id));

function Choice({ id, note, checked, disabled, onChange, children }: {
  id: string; note: string; checked: boolean; disabled?: boolean; onChange: (id: string, on: boolean) => void; children: React.ReactNode;
}) {
  return (
    <li className={cn("grid gap-1 rounded-lg border p-3 has-checked:border-primary/50", disabled && "opacity-60")}>
      <label className="flex min-h-9 items-center gap-2 text-xs text-muted-foreground">
        <input type="checkbox" className="size-4 shrink-0" aria-describedby={`pick-${id}`} checked={checked} disabled={disabled} onChange={(e) => onChange(id, e.target.checked)} />
        {note}
      </label>
      <div id={`pick-${id}`}>{children}</div>
    </li>
  );
}

/** Questions of the shared bank and my own ones: chosen by hand or at random. */
export function BankPicker({ open, onClose, ...rest }: {
  open: boolean; onClose: () => void;
} & BankProps) {
  return <Modal title="Lấy câu từ ngân hàng" open={open} onClose={onClose} wide><Bank onClose={onClose} {...rest} /></Modal>;
}
/** onPick: takes some at random; left out where that is not offered. */
type BankProps = {
  draft: Pick<Draft, "subjectCode" | "levelCode">; questions: Pick<DraftQuestion, "sourceQuestionId">[]; topics: Topic[]; onAdd: (ids: string[], questions: Question[]) => Promise<unknown>; onPick?: DraftStore["pick"];
  /** Only questions with four plain options and one answer. */
  classic?: boolean;
};
function Bank({ onClose, draft, questions, topics, onAdd, onPick, classic }: { onClose: () => void } & BankProps) {
  const [topic, setTopic] = useState("");
  const [difficulty, setDifficulty] = useState("");
  const [typed, setTyped] = useState("");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const [picked, setPicked] = useState<Question[]>([]);
  const chosen = picked.map((q) => q.id);
  const [count, setCount] = useState("10");
  const query = new URLSearchParams(Object.entries({ subject: draft.subjectCode, level: draft.levelCode, topicId: topic, difficulty, q: search, page: String(page), size: "10", classic: classic ? "true" : "" }).filter(([, v]) => v));
  const { data, error } = useLoad<Page<Question>>(`/v1/assessments/questions/bank?${query}`);
  const add = useAction();
  const used = questions.map((q) => q.sourceQuestionId);
  const pages = data ? Math.ceil(data.total / data.size) : 0;
  const run = async (task: () => Promise<unknown>) => { if (await add.run(task)) onClose(); };
  return (
    <div className="grid gap-4 text-sm">
      <form className="grid gap-3 sm:grid-cols-[1fr_auto_1fr_auto] sm:items-end" onSubmit={(e) => { e.preventDefault(); setSearch(typed.trim()); setPage(0); }}>
        <Field label="Chủ đề" optional>
          <NativeSelect value={topic} onChange={(e) => { setTopic(e.target.value); setPage(0); }}>
            <option value="">Mọi chủ đề</option>
            {topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}
          </NativeSelect>
        </Field>
        <Field label="Độ khó" optional>
          <NativeSelect value={difficulty} onChange={(e) => { setDifficulty(e.target.value); setPage(0); }}>
            <option value="">Mọi độ khó</option>
            {[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}
          </NativeSelect>
        </Field>
        <Field label="Từ trong câu hỏi" optional><Input value={typed} onChange={(e) => setTyped(e.target.value)} /></Field>
        <Button type="submit" variant="outline">Tìm</Button>
      </form>
      {onPick && <form className="flex flex-wrap items-center gap-2 rounded-lg bg-muted px-3 py-2" onSubmit={(e) => { e.preventDefault(); void run(() => onPick(Number(count), topic ? [topic] : [])); }}>
        <label className="flex items-center gap-2">
          Lấy ngẫu nhiên
          <Input type="number" required min={1} max={50} className="w-20 bg-white" value={count} onChange={(e) => setCount(e.target.value)} />
          câu
        </label>
        <Button type="submit" variant="outline" disabled={add.pending}>Lấy {topic ? "từ chủ đề đang lọc" : "từ mọi chủ đề"}</Button>
        <span className="w-full text-xs text-muted-foreground">Khoảng 30% dễ, 50% trung bình, 20% khó. Không lấy câu đã có trong đề.</span>
      </form>}
      <ErrorBox error={add.error ?? error} />
      <p role="status" className="text-muted-foreground">{data ? `${data.total} câu phù hợp` : "Đang tìm…"}</p>
      <ul className="grid gap-2">
        {data?.items.map((q) => (
          <Choice key={q.id} id={q.id} checked={chosen.includes(q.id)} disabled={used.includes(q.id)} onChange={(_, on) => setPicked(on ? [...picked, q] : picked.filter((x) => x.id !== q.id))}
            note={`${q.topic} · ${DIFFICULTY_LABEL[q.difficulty]}${q.ownerTutorId ? " · Câu của tôi" : ""}${used.includes(q.id) ? " · Đã có trong đề" : ""}`}>
            <QuestionText q={questionText(q)} answers />
          </Choice>
        ))}
      </ul>
      <div className="sticky -bottom-1 flex flex-wrap items-center gap-2 border-t bg-white py-3">
        <Button disabled={chosen.length === 0 || add.pending} onClick={() => void run(() => onAdd(chosen, picked))}>Thêm {chosen.length > 0 && `${chosen.length} `}câu đã chọn</Button>
        {pages > 1 && (
          <span className="ml-auto flex items-center gap-2">
            <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>Trước</Button>
            <span className="tabular-nums">{page + 1}/{pages}</span>
            <Button variant="outline" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Sau</Button>
          </span>
        )}
      </div>
    </div>
  );
}

/** Questions of my other drafts of the same subject and level. */
export function ReusePicker({ open, onClose, draft, onAdd }: { open: boolean; onClose: () => void; draft: Draft; onAdd: DraftStore["copyFrom"] }) {
  return <Modal title="Dùng lại câu trong đề khác" open={open} onClose={onClose} wide><Reuse draft={draft} onClose={onClose} onAdd={onAdd} /></Modal>;
}
function Reuse({ draft, onClose, onAdd }: { draft: Draft; onClose: () => void; onAdd: DraftStore["copyFrom"] }) {
  // shortcut: looks at the 50 drafts changed last, add a subject filter to the API when tutors keep more
  const { data, error } = useLoad<Page<DraftSummary>>("/v1/assessments/drafts?size=50");
  const others = data?.items.filter((d) => d.id !== draft.id && d.subjectCode === draft.subjectCode && d.levelCode === draft.levelCode && d.questionCount > 0);
  const [from, setFrom] = useState("");
  const source = others?.find((d) => d.id === from) ?? others?.[0];
  const { data: view, error: viewError } = useLoad<DraftView>(source ? `/v1/assessments/drafts/${source.id}` : null);
  const [chosen, setChosen] = useState<string[]>([]);
  const add = useAction();
  if (!others) return error ? <ErrorBox error={error} /> : <Loading className="h-32" />;
  if (!source) return <p className="text-sm">Bạn chưa có đề nào khác cùng môn và cấp. Muốn dùng lại bài đã giao, mở tab Bài đã giao rồi chọn “Soạn đề từ bài này”.</p>;
  return (
    <div className="grid gap-4 text-sm">
      <Field label="Đề">
        <NativeSelect value={source.id} onChange={(e) => { setFrom(e.target.value); setChosen([]); }}>
          {others.map((d) => <option key={d.id} value={d.id}>{d.title} · {d.questionCount} câu</option>)}
        </NativeSelect>
      </Field>
      <ErrorBox error={add.error ?? viewError} />
      <ul className="grid gap-2">
        {view?.draft.id === source.id && view.questions.map((q) => (
          <Choice key={q.id} id={q.id} checked={chosen.includes(q.id)} onChange={(id, on) => setChosen(toggle(chosen, id, on))}
            note={`Câu ${q.position} · ${q.topic ?? "Chưa chọn chủ đề"} · ${DIFFICULTY_LABEL[q.difficulty]}`}>
            <QuestionText q={q} answers />
          </Choice>
        ))}
      </ul>
      <div className="sticky -bottom-1 border-t bg-white py-3">
        <Button disabled={chosen.length === 0 || add.pending} onClick={async () => { if (await add.run(() => onAdd(chosen))) onClose(); }}>
          Thêm {chosen.length > 0 && `${chosen.length} `}câu đã chọn
        </Button>
      </div>
    </div>
  );
}
