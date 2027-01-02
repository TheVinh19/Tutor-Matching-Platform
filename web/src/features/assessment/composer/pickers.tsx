"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, Loading, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { topicLabel } from "@/features/assessment/topics";
import { FolderSelect } from "@/features/coursework/library/item-dialogs";
import { useLoad } from "@/hooks/use-load";
import { ApiError } from "@/lib/api";
import { cn } from "@/lib/utils";
import { useFolders } from "../library/shelf";
import { QuestionText } from "./question-text";
import type { DraftStore } from "./use-draft";
import type { Draft, DraftQuestion, DraftSummary, DraftView, FillCell, MissingCell, Page, Question, Topic } from "@/types/api";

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
            <QuestionText q={q} answers />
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

/** So many questions of each topic and difficulty, at random out of everything the tutor may use, a folder or a tag. */
export function FillPicker({ open, onClose, ...rest }: { open: boolean; onClose: () => void; topics: Topic[]; onFill: DraftStore["fill"] }) {
  return <Modal title="Lấy theo bộ câu" open={open} onClose={onClose}><Fill onClose={onClose} {...rest} /></Modal>;
}
type Line = { key: number; topicId: string; difficulty: string; count: string };
function Fill({ topics, onFill, onClose }: { topics: Topic[]; onFill: DraftStore["fill"]; onClose: () => void }) {
  const folders = useFolders();
  const [from, setFrom] = useState<"ALL" | "FOLDER" | "TAG">("ALL");
  const [folder, setFolder] = useState("");
  const [tag, setTag] = useState("");
  const [lines, setLines] = useState<Line[]>([{ key: 0, topicId: "", difficulty: "1", count: "5" }]);
  const [missing, setMissing] = useState<MissingCell[] | null>(null);
  const act = useAction();
  const change = (key: number, patch: Partial<Line>) => { setMissing(null); setLines(lines.map((l) => (l.key === key ? { ...l, ...patch } : l))); };
  const cells: FillCell[] = lines.map((l) => ({ topicId: l.topicId, difficulty: Number(l.difficulty), count: Number(l.count) }));
  const total = cells.reduce((sum, c) => sum + c.count, 0);
  const add = async (wanted: FillCell[]) => {
    const added = await act.run(async () => {
      try {
        await onFill({ cells: wanted, ...(from === "FOLDER" && { folderId: folder }), ...(from === "TAG" && { tag: tag.trim() }) });
      } catch (e) {
        if (e instanceof ApiError && e.code === "NOT_ENOUGH_QUESTIONS") setMissing(e.details as MissingCell[]);
        throw e;
      }
    });
    if (added) onClose();
  };
  /** What there is: a cell that has too few is asked for with what it has. */
  const found = missing && cells.map((c) => ({ ...c, count: Math.min(c.count, missing.find((m) => m.topicId === c.topicId && m.difficulty === c.difficulty && m.wanted === c.count)?.available ?? c.count) })).filter((c) => c.count > 0);
  return (
    <form className="grid gap-4 text-sm" onSubmit={(e) => { e.preventDefault(); void add(cells); }}>
      <Field label="Lấy từ">
        <NativeSelect value={from} onChange={(e) => { setMissing(null); setFrom(e.target.value as typeof from); }}>
          <option value="ALL">Ngân hàng chung và mọi câu riêng của tôi</option>
          <option value="FOLDER">Một thư mục trong kho của tôi</option>
          <option value="TAG">Câu riêng có nhãn</option>
        </NativeSelect>
      </Field>
      {from === "FOLDER" && (folders.data?.length === 0 ? <p className="text-muted-foreground">Kho chưa có thư mục nào.</p> : (
        <Field label="Thư mục" hint="Lấy cả câu trong thư mục con."><FolderSelect folders={folders.data ?? []} value={folder} onChange={(id) => { setMissing(null); setFolder(id); }} /></Field>
      ))}
      {from === "TAG" && <Field label="Nhãn"><Input required maxLength={30} value={tag} onChange={(e) => { setMissing(null); setTag(e.target.value); }} /></Field>}
      <fieldset className="grid gap-2">
        <legend className="mb-1 font-medium">Số câu mỗi loại</legend>
        {lines.map((l, i) => (
          <div key={l.key} className="grid grid-cols-[minmax(0,1fr)_auto] gap-2 rounded-lg border p-2 sm:grid-cols-[minmax(0,1fr)_auto_auto_auto] sm:border-0 sm:p-0">
            <NativeSelect required className="max-sm:col-span-2" aria-label={`Chủ đề, dòng ${i + 1}`} value={l.topicId} onChange={(e) => change(l.key, { topicId: e.target.value })}><option value="">Chọn chủ đề</option>{topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}</NativeSelect>
            <NativeSelect className="w-auto" aria-label={`Độ khó, dòng ${i + 1}`} value={l.difficulty} onChange={(e) => change(l.key, { difficulty: e.target.value })}>{[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}</NativeSelect>
            <Input type="number" required min={1} max={50} className="w-20" aria-label={`Số câu, dòng ${i + 1}`} value={l.count} onChange={(e) => change(l.key, { count: e.target.value })} />
            {lines.length > 1 && <Button type="button" variant="ghost" className="max-sm:col-span-2" aria-label={`Bỏ dòng ${i + 1}`} onClick={() => { setMissing(null); setLines(lines.filter((x) => x.key !== l.key)); }}>Bỏ</Button>}
          </div>
        ))}
        <Button type="button" variant="outline" className="w-fit" onClick={() => { setMissing(null); setLines([...lines, { key: Math.max(...lines.map((l) => l.key)) + 1, topicId: lines.at(-1)!.topicId, difficulty: String(Number(lines.at(-1)!.difficulty) % 3 + 1), count: "5" }]); }}>Thêm dòng</Button>
      </fieldset>
      {missing && found ? (
        <div role="alert" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <p className="font-medium">Chưa đủ câu nên chưa thêm câu nào.</p>
          <ul>{missing.map((m, i) => <li key={i}>{topics.find((t) => t.id === m.topicId)?.name} · {DIFFICULTY_LABEL[m.difficulty]}: cần {m.wanted}, có {m.available}</li>)}</ul>
          {found.length > 0 && <Button type="button" className="w-fit" disabled={act.pending} onClick={() => void add(found)}>Thêm số đang có</Button>}
        </div>
      ) : <ErrorBox error={act.error ?? folders.error} />}
      <p className="text-xs text-muted-foreground">Không lấy câu đã có trong đề. Câu có chung nội dung chỉ lấy một lần.</p>
      <Button type="submit" className="w-fit" disabled={act.pending || (from === "FOLDER" && !folder)}>{act.pending ? "Đang lấy…" : `Thêm ${total || ""} câu`}</Button>
    </form>
  );
}
