"use client";
import { useRef, useState } from "react";
import { ArrowLeft, ArrowRight, Check, CircleCheck, Crop, EyeOff, ImagePlus, Loader2, Pencil, Plus, RotateCw, SquareDashedMousePointer, Trash2, Undo2 } from "lucide-react";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { QUESTION_TYPE } from "@/config/labels";
import { SectionDialog } from "@/features/assessment/composer/sections";
import { hasOptions } from "@/features/assessment/composer/body";
import { Details } from "@/features/assessment/composer/question-card";
import { PaperSplit, usePaper } from "@/features/assessment/paper-view";
import { AnswerInput } from "@/features/assessment/questions/answer-input";
import { readNumber } from "@/features/assessment/questions/answer-code";
import { grouped, sectionName } from "@/features/assessment/questions/groups";
import { readPoints } from "@/features/assessment/questions/points";
import { topicLabel } from "@/features/assessment/topics";
import { fileSrc } from "@/features/coursework/files/files";
import { fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import { PageView, placed, Region } from "./page-view";
import { turn } from "./page-tools";
import { toOriginal, toShown, type Box } from "./pages";
import { followed } from "./paper";
import { usePaperPages, type Drawn, type PaperPages } from "./use-paper-pages";
import type { DraftStore } from "@/features/assessment/composer/use-draft";
import type { Draft, DraftIssue, DraftQuestion, QuestionType, Topic } from "@/types/api";

/** Takes a PDF or photos and makes the pages of the exam out of them. */
function AddPages({ tool, label, disabled, variant = "outline" }: { tool: PaperPages; label: string; disabled?: boolean; variant?: "default" | "outline" }) {
  const input = useRef<HTMLInputElement>(null);
  const { run, error } = useAction();
  return (
    <div className="grid gap-2">
      <Button className="w-fit" variant={variant} disabled={disabled || tool.doing !== null || !tool.originals} onClick={() => input.current?.click()}><ImagePlus aria-hidden /> {label}</Button>
      <input ref={input} type="file" multiple accept=".pdf,.jpg,.jpeg,.png" className="sr-only" tabIndex={-1} aria-label={label} onChange={(e) => { const files = [...(e.target.files ?? [])]; e.target.value = ""; if (files.length > 0) void run(() => tool.add(files)); }} />
      <ErrorBox error={error} />
    </div>
  );
}

const Doing = ({ tool }: { tool: PaperPages }) => <p role="status" className="flex items-center gap-2 text-sm empty:hidden">{tool.doing && <><Loader2 className="size-4 animate-spin text-muted-foreground" aria-hidden /> {tool.doing} Giữ trang này mở.</>}</p>;

/** The other way to begin an empty draft: nothing is typed, the learner answers on a sheet beside the pages. */
export function PaperStart({ store }: { store: DraftStore }) {
  const tool = usePaperPages(store);
  return (
    <section aria-label="Làm trên trang đề" className="grid gap-2 rounded-xl border bg-white p-4 text-sm">
      <h2 className="font-semibold text-heading">Đã có đề in sẵn?</h2>
      <p className="text-muted-foreground">Cho học sinh làm ngay trên trang đề, không phải gõ lại câu nào: bạn chọn tệp PDF hoặc ảnh chụp, che chỗ có đáp án, rồi lập phiếu trả lời. Tệp gốc ở lại máy bạn.</p>
      <AddPages tool={tool} label="Chọn PDF hoặc ảnh đề" />
      <Doing tool={tool} />
    </section>
  );
}

/** An exam taken on its pages, as the tutor makes it: the pages on one side, the sheet with the right answers on the other. */
export function PaperSetup({ store, draft, questions, topics, issues, worth, open, chosen, readOnly, onOpen, onSelect, onCheck }: {
  store: DraftStore; draft: Draft; questions: DraftQuestion[]; topics: Topic[]; issues: Record<string, DraftIssue[]>; worth: (q: DraftQuestion) => string;
  /** The question whose details are open. */ open: string | null; chosen: string[]; readOnly: boolean; onOpen: (id: string | null) => void; onSelect: (id: string, on: boolean) => void; /** To see the pages as the learner gets them. */ onCheck: () => void;
}) {
  const tool = usePaperPages(store), { pages } = tool;
  const paper = usePaper();
  const [editing, setEditing] = useState<string | null>(null); // the page being changed
  const [framing, setFraming] = useState<string | null>(null); // the question to draw a frame for
  const [box, setBox] = useState<Box | null>(null);
  const [naming, setNaming] = useState<number | null>(null);
  const { run, error, pending } = useAction();
  const page = Math.min(paper.at.page, pages.length), file = pages[page - 1].fileId;
  const framed = questions.find((q) => q.id === framing), busy = pending || tool.doing !== null || store.busy;
  const order = (next: typeof pages, show: number) => void run(async () => { await store.paper.pages(next); paper.show({ page: show }); });
  const act = (icon: React.ReactNode, label: string, onClick: () => void, off = false) => <Button size="icon-lg" variant="ghost" aria-label={`${label}: trang ${page}`} title={label} disabled={busy || off} onClick={onClick}>{icon}</Button>;
  const frame = (q: DraftQuestion) => { setBox(q.body.paper!.box); setFraming(q.id); paper.open({ page: q.body.paper!.page }); };
  const unframed = questions.filter((q) => !q.content);
  const save = () => void run(async () => {
    await tool.frame(framed!, page, box!);
    setBox(null);
    const next = questions.slice(questions.indexOf(framed!) + 1).find((q) => !q.content);
    setFraming(next?.id ?? null); // the page stays: the next question is mostly on it
    if (!next) paper.close();
  });

  const bar = readOnly ? null : framed ? (
    <div className="flex w-full flex-wrap items-center gap-2 border-t pt-1">
      <span className="min-w-0 flex-1 basis-40">{box ? "Chỉnh khung cho vừa câu" : "Kéo một khung quanh câu"} {framed.body.paper!.no}.</span>
      <Button disabled={!box || busy} onClick={save}><Check aria-hidden /> Lưu vùng câu {framed.body.paper!.no}</Button>
      {framed.content && <Button variant="outline" disabled={busy} onClick={() => void run(async () => { await store.paper.region(framed.id, null, null); setFraming(null); setBox(null); })}>Bỏ vùng cũ</Button>}
      <Button variant="ghost" disabled={busy} onClick={() => { setFraming(null); setBox(null); paper.close(); }}>Xong</Button>
    </div>
  ) : (
    <span className="flex flex-wrap sm:ml-auto">
      {act(<ArrowLeft aria-hidden />, "Chuyển lên trước", () => order(pages.with(page - 1, pages[page - 2]).with(page - 2, pages[page - 1]), page - 1), page === 1)}
      {act(<ArrowRight aria-hidden />, "Chuyển ra sau", () => order(pages.with(page - 1, pages[page]).with(page, pages[page - 1]), page + 1), page === pages.length)}
      {act(<Trash2 aria-hidden />, "Bỏ", () => order(pages.toSpliced(page - 1, 1), Math.max(1, page - 1)))}
      <Button variant="outline" disabled={busy} onClick={() => setEditing(file)}><Crop aria-hidden /> Xoay, cắt, che</Button>
    </span>
  );
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 text-sm">
        {draft.paper!.checkedAt ? <span className="flex items-center gap-1.5 text-success"><CircleCheck className="size-4" aria-hidden /> Đã xem bản học sinh nhận</span> : <span className="text-warning">Che hết chỗ có đáp án, rồi xem bản học sinh nhận. Xác nhận xong mới giao được.</span>}
        <Button variant={draft.paper!.checkedAt ? "outline" : "default"} onClick={onCheck}>Bản học sinh nhận</Button>
        {!readOnly && <AddPages tool={tool} label="Thêm trang" disabled={busy} />}
      </div>
      <Doing tool={tool} />
      <ErrorBox error={error} />
      <PaperSplit pages={pages.map((p) => p.fileId)} paper={paper} bar={bar} over={framed && <Region label={`Trang ${page}`} value={box} onChange={setBox} />}
        instead={editing !== null && <PageEditor key={editing} tool={tool} fileId={editing} questions={questions} onDone={() => setEditing(null)} />}>
        <div className="grid grid-cols-[minmax(0,1fr)] gap-5">
          {questions.length > 0 && !readOnly && (
            <div className="grid gap-2 rounded-lg bg-muted px-3 py-2 text-sm">
              <p>{unframed.length === 0 ? "Mọi câu đã khoanh vùng, dùng lại riêng từng câu được." : `${unframed.length} câu chưa khoanh vùng. Học sinh vẫn làm và được chấm bình thường, nhưng câu chưa khoanh không lưu riêng hay luyện lại được.`}</p>
              {unframed.length > 0 && <Button className="w-fit" variant="outline" disabled={busy} onClick={() => frame(unframed[0])}><SquareDashedMousePointer aria-hidden /> Khoanh vùng từ câu {unframed[0].body.paper!.no}</Button>}
            </div>
          )}
          {questions.length > 0 && grouped(draft.layout, questions).map(({ section, items }, i) => (
            <section key={section.id ?? i} id={`section-${i + 1}`} tabIndex={-1} aria-label={sectionName(section, i)} className="grid scroll-mt-40 grid-cols-[minmax(0,1fr)] gap-2 outline-none">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="font-semibold wrap-anywhere text-heading">{sectionName(section, i)} <span className="text-sm font-normal text-muted-foreground">{items.length} câu</span></h2>
                {!readOnly && <span className="flex gap-1">
                  <Button variant="ghost" aria-label={`Sửa ${sectionName(section, i)}`} onClick={() => setNaming(i)}><Pencil aria-hidden /> Sửa phần</Button>
                  {items.length === 0 && draft.layout.sections.length > 1 && <Button variant="ghost" disabled={busy} onClick={() => void run(() => store.layout((l) => ({ ...l, sections: l.sections.toSpliced(i, 1) })))}><Trash2 aria-hidden /> Bỏ phần</Button>}
                </span>}
              </div>
              <ol className="grid grid-cols-[minmax(0,1fr)] gap-2">
                {items.map((q) => <Row key={q.id} q={q} topics={topics} pages={pages.length} points={worth(q)} issues={issues[q.id]} theirs={store.conflicts[q.id]} open={open === q.id && !readOnly} selected={chosen.includes(q.id)} active={framing === q.id} readOnly={readOnly} busy={busy}
                  onEdit={store.edit} onResolve={store.resolve} onOpen={onOpen} onSelect={onSelect} onFrame={() => frame(q)} onShow={() => { if (!framing) paper.show({ page: q.body.paper!.page, box: q.body.paper!.box }); }}
                  onPage={(to) => { for (const id of followed(questions, q.id, to)) { const x = questions.find((other) => other.id === id)!; store.edit(id, { body: { ...x.body, paper: { ...x.body.paper!, page: to, box: null } } }); } paper.show({ page: to }); }} />)}
              </ol>
              {!readOnly && items.length > 0 && <Button className="w-fit" variant="ghost" disabled={busy} onClick={() => void run(() => store.paper.more(items.at(-1)!))}><Plus aria-hidden /> Thêm một câu</Button>}
            </section>
          ))}
          {!readOnly && <RowForm key={questions.length} first={questions.length === 0} page={page} pages={pages.length} next={(questions.at(-1)?.body.paper?.no ?? 0) + 1} topics={topics} disabled={busy} onAdd={(row) => store.paper.rows(row)} />}
        </div>
      </PaperSplit>
      {naming !== null && draft.layout.sections[naming] && <SectionDialog fixed section={draft.layout.sections[naming]} first={false} onClose={() => setNaming(null)}
        onSave={(s) => store.layout((l) => ({ ...l, sections: l.sections.map((old, n) => (n === naming ? { ...old, ...s } : old)) }))} />}
    </div>
  );
}

/** A question on the sheet: its right answer at once, the rest when it is opened. */
function Row({ q, topics, pages, points, issues, theirs, open, selected, active, readOnly, busy, onEdit, onResolve, onOpen, onSelect, onFrame, onShow, onPage }: {
  q: DraftQuestion; topics: Topic[]; pages: number; points: string; issues?: DraftIssue[]; theirs?: DraftQuestion; open: boolean; selected: boolean; active: boolean; readOnly: boolean; busy: boolean;
  onEdit: DraftStore["edit"]; onResolve: DraftStore["resolve"]; onOpen: (id: string | null) => void; onSelect: (id: string, on: boolean) => void; onFrame: () => void; onShow: () => void; onPage: (page: number) => void;
}) {
  const { no, page } = q.body.paper!, { accepted } = q.body;
  const topic = topics.find((t) => t.id === q.topicId)?.name ?? q.topic;
  return (
    <li id={`q-${q.id}`} tabIndex={-1} onFocusCapture={onShow} className={cn("grid scroll-mt-40 grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-white p-3 text-sm outline-none", (active || open) && "ring-2 ring-primary/20")}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <label className="flex min-h-9 items-center gap-2 font-medium"><input type="checkbox" className="size-4" checked={selected} disabled={readOnly} onChange={(e) => onSelect(q.id, e.target.checked)} /> Câu {no}</label>
        <span className="text-muted-foreground">{points}{topic && ` · ${topic}`}</span>
        {q.content && <Badge variant="outline">Đã khoanh</Badge>}
        {!readOnly && <span className="ml-auto flex items-center gap-1">
          {pages > 1 && <NativeSelect className="w-auto" aria-label={`Trang của câu ${no}`} disabled={busy} value={page} onChange={(e) => onPage(Number(e.target.value))}>{Array.from({ length: pages }, (_, i) => <option key={i} value={i + 1}>Trang {i + 1}</option>)}</NativeSelect>}
          <Button size="icon-lg" variant="ghost" aria-label={`Khoanh vùng câu ${no}`} title="Khoanh vùng" disabled={busy} onClick={onFrame}><SquareDashedMousePointer aria-hidden /></Button>
          <Button size="icon-lg" variant="ghost" aria-expanded={open} aria-label={`Chi tiết câu ${no}`} title="Điểm, chủ đề, lời giải" onClick={() => onOpen(open ? null : q.id)}>{open ? <Check aria-hidden /> : <Pencil aria-hidden />}</Button>
        </span>}
      </div>
      {theirs && (
        <div role="alert" className="flex flex-wrap items-center gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <span className="w-full">Câu này vừa được sửa ở nơi khác, ví dụ một tab khác. Chọn bản muốn giữ.</span>
          <Button size="sm" onClick={() => onResolve(q.id, true)}>Giữ bản của tôi</Button>
          <Button size="sm" variant="outline" onClick={() => onResolve(q.id, false)}>Dùng bản đã lưu</Button>
        </div>
      )}
      {!open && (hasOptions(q.type) ? <AnswerInput question={{ type: q.type, options: q.options, format: q.body.format }} label={`Đáp án câu ${no}`} value={q.body.correct} disabled={readOnly} onPick={(correct) => onEdit(q.id, { body: { ...q.body, correct } })} />
        : q.type === "ESSAY" ? <p className="text-muted-foreground">Tự luận, bạn chấm.</p>
          : accepted.length > 1 ? <p>Đáp án: {accepted.map((a) => a.value).join(" hoặc ")}</p>
            : <Input className="max-w-60" aria-label={`Đáp án câu ${no}`} placeholder="Đáp án" maxLength={200} disabled={readOnly} value={accepted[0]?.value ?? ""} onChange={(e) => {
              const value = e.target.value, kind = readNumber(value) === null ? "TEXT" : "NUMBER";
              onEdit(q.id, { body: { ...q.body, accepted: value ? [{ ...(accepted[0] ?? { matchCase: false, spaces: null }), kind, value, tolerance: kind === "NUMBER" ? accepted[0]?.tolerance ?? null : null }] : [] } }, "accepted");
            }} />)}
      {open && (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4 border-t pt-3">
          <Numbered key={no} q={q} onEdit={onEdit} />
          {hasOptions(q.type) && <p className="text-xs text-muted-foreground">Phương án đã in trên trang đề nên để trống nội dung là được.</p>}
          <Details q={q} topics={topics} onEdit={onEdit} />
        </div>
      )}
      {issues && issues.length > 0 && <ul className="grid gap-1">{issues.map((i, n) => <li key={n} className={i.level === "ERROR" ? "text-destructive" : "text-warning"}>{i.message}</li>)}</ul>}
    </li>
  );
}

/** The number printed on the page. */
function Numbered({ q, onEdit }: { q: DraftQuestion; onEdit: DraftStore["edit"] }) {
  const paper = q.body.paper!, [text, setText] = useState(String(paper.no));
  const fine = (t: string) => /^\d{1,3}$/.test(t) && Number(t) >= 1 && Number(t) <= 200;
  return (
    <Field label="Số câu in trên trang">
      <Input className="w-24" inputMode="numeric" aria-invalid={!fine(text)} value={text} onChange={(e) => setText(e.target.value)} onBlur={() => { if (fine(text) && Number(text) !== paper.no) onEdit(q.id, { body: { ...q.body, paper: { ...paper, no: Number(text) } } }); }} />
    </Field>
  );
}

/** Adds a part to the sheet: so many questions of one type. */
function RowForm({ first, page, pages, next, topics, disabled, onAdd }: { first: boolean; page: number; pages: number; next: number; topics: Topic[]; disabled: boolean; onAdd: DraftStore["paper"]["rows"] }) {
  const [shown, setShown] = useState(first);
  const [f, setForm] = useState({ title: "", type: "MULTIPLE_CHOICE" as QuestionType, count: "10", options: "4", points: "0.25", from: String(next), page: "", topicId: "" });
  const set = (patch: Partial<typeof f>) => setForm((now) => ({ ...now, ...patch }));
  const { run, error, pending } = useAction();
  const points = readPoints(f.points);
  if (!shown) return <Button className="w-fit" variant="outline" disabled={disabled} onClick={() => setShown(true)}><Plus aria-hidden /> Thêm phần vào phiếu</Button>;
  return (
    <form aria-label="Thêm phần vào phiếu" className="grid gap-3 rounded-xl border bg-white p-4 text-sm" onSubmit={(e) => {
      e.preventDefault();
      if (points !== null) void run(() => onAdd({ title: f.title.trim(), type: f.type, count: Number(f.count), points, page: Number(f.page || page), first: Number(f.from), ...(hasOptions(f.type) && { options: Number(f.options) }), ...(f.topicId && { topicId: f.topicId }) }));
    }}>
      <p className="font-semibold text-heading">{first ? "Lập phiếu trả lời" : "Thêm phần vào phiếu"}</p>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Dạng câu"><NativeSelect value={f.type} onChange={(e) => set({ type: e.target.value as QuestionType })}>{(Object.keys(QUESTION_TYPE) as QuestionType[]).map((t) => <option key={t} value={t}>{QUESTION_TYPE[t]}</option>)}</NativeSelect></Field>
        <Field label="Số câu"><Input type="number" required min={1} max={50} value={f.count} onChange={(e) => set({ count: e.target.value })} /></Field>
        <Field label="Bắt đầu từ câu số"><Input type="number" required min={1} max={200} value={f.from} onChange={(e) => set({ from: e.target.value })} /></Field>
        <Field label="Điểm mỗi câu"><Input required inputMode="decimal" aria-invalid={points === null} value={f.points} onChange={(e) => set({ points: e.target.value })} /></Field>
        {hasOptions(f.type) && <Field label={f.type === "TRUE_FALSE" ? "Số ý mỗi câu" : "Số phương án mỗi câu"}><Input type="number" required min={f.type === "TRUE_FALSE" ? 1 : 2} max={10} value={f.options} onChange={(e) => set({ options: e.target.value })} /></Field>}
        {pages > 1 && <Field label="Nằm từ trang"><NativeSelect value={f.page || String(page)} onChange={(e) => set({ page: e.target.value })}>{Array.from({ length: pages }, (_, i) => <option key={i} value={i + 1}>Trang {i + 1}</option>)}</NativeSelect></Field>}
        <Field label="Tên phần" optional><Input maxLength={200} value={f.title} onChange={(e) => set({ title: e.target.value })} /></Field>
        <Field label="Chủ đề cho mọi câu" optional><NativeSelect value={f.topicId} onChange={(e) => set({ topicId: e.target.value })}><option value="">Chọn sau, từng câu</option>{topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}</NativeSelect></Field>
      </div>
      {points === null && <p role="alert" className="text-destructive">Điểm là số lớn hơn 0 và không quá 100, tối đa 2 chữ số thập phân.</p>}
      <ErrorBox error={error} />
      <div className="flex gap-2">
        <Button type="submit" disabled={disabled || pending || points === null}>{pending ? "Đang thêm…" : first ? "Lập phiếu" : "Thêm phần"}</Button>
        {!first && <Button variant="ghost" onClick={() => setShown(false)}>Hủy</Button>}
      </div>
    </form>
  );
}

/** One page: turned, cropped, and its answers covered. Saved, it is a new picture, so nothing can be found under a cover. */
function PageEditor({ tool, fileId, questions, onDone }: { tool: PaperPages; fileId: string; questions: DraftQuestion[]; onDone: () => void }) {
  const [start] = useState<Drawn>(() => tool.made(fileId)), [page, setPage] = useState(start);
  const [box, setBox] = useState<Box | null>(null);
  const { run, error } = useAction();
  const busy = tool.doing !== null, changed = page !== start;
  const change = (next: Partial<Drawn>) => { setPage({ ...page, ...next }); setBox(null); };
  const crop = (): Box => { const [x, y, w, h] = page.crop ?? [0, 0, 1, 1], [l, t, wide, high] = box!; return [x + l * w, y + t * h, wide * w, high * h]; };
  return (
    <>
      <div className="grid gap-2 border-b px-3 py-2 text-sm">
        <p>{box ? "Dùng khung này để che hoặc để cắt." : "Kéo một khung: che chỗ có đáp án, hoặc cắt lấy phần cần dùng."}</p>
        <div className="flex flex-wrap gap-2">
          <Button disabled={!box || busy} onClick={() => change({ masks: [...page.masks, toOriginal(page, box!)] })}><EyeOff aria-hidden /> Che vùng này</Button>
          <Button variant="outline" disabled={!box || busy} onClick={() => change({ crop: crop() })}><Crop aria-hidden /> Cắt theo khung</Button>
          <Button variant="outline" disabled={busy} onClick={() => change(turn(page))}><RotateCw aria-hidden /> Xoay</Button>
          {page.masks.length > 0 && <Button variant="ghost" disabled={busy} onClick={() => change({ masks: page.masks.slice(0, -1) })}><Undo2 aria-hidden /> Bỏ vùng che cuối</Button>}
          {page.crop && <Button variant="ghost" disabled={busy} onClick={() => change({ crop: null })}>Lấy cả trang</Button>}
        </div>
        <div className="flex flex-wrap items-center gap-2 border-t pt-2">
          <Button disabled={!changed || busy} onClick={() => void run(async () => { await tool.redraw(fileId, page, questions); onDone(); })}>{busy ? "Đang lưu…" : "Lưu trang"}</Button>
          <Button variant="ghost" disabled={busy} onClick={onDone}>Hủy</Button>
          <span className="text-xs text-muted-foreground">Rời trang soạn đề rồi thì vùng đã che không mở lại được.</span>
        </div>
        <ErrorBox error={error} />
      </div>
      <div className="min-h-0 flex-1 overflow-auto bg-muted/40 p-3 pb-20 lg:pb-3">
        {tool.originals && <PageView className="overflow-hidden" originals={tool.originals} page={{ ...page, ...page.from }} longest={1400} label="Trang đang sửa">
          {page.masks.map((m, i) => <div key={i} aria-hidden className="absolute bg-black" style={placed(toShown(page, m))} />)}
          <Region label="Trang đang sửa" value={box} onChange={setBox} />
        </PageView>}
      </div>
    </>
  );
}

/** Exactly what the learner gets, from the server. An exam can be given only after the tutor saw it. */
export function PaperCheck({ open, onClose, draft, onConfirm }: { open: boolean; onClose: () => void; draft: Draft; onConfirm: () => Promise<unknown> }) {
  return <Modal title="Bản học sinh nhận" open={open} onClose={onClose} wide full><Pages key={draft.revision} draft={draft} onClose={onClose} onConfirm={onConfirm} /></Modal>;
}
function Pages({ draft, onClose, onConfirm }: Omit<React.ComponentProps<typeof PaperCheck>, "open">) {
  const { pages, checkedAt } = draft.paper!;
  const [seen, setSeen] = useState<string[]>([]);
  const [failed, setFailed] = useState(false);
  const { run, error, pending } = useAction();
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <p>Học sinh nhận đúng các ảnh dưới đây, không nhận tệp gốc. Xem hết từng trang: không còn đáp án, lời giải hay thông tin riêng.</p>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      {pages.map((p, i) => <img key={p.fileId} src={fileSrc(p.fileId)} alt={`Trang ${i + 1} học sinh nhận`} className="min-h-40 w-full border bg-white" onLoad={() => setSeen((all) => [...all, p.fileId])} onError={() => setFailed(true)} />)}
      {failed && <p role="alert" className="text-destructive">Có trang chưa tải được. Đóng cửa sổ này rồi mở lại.</p>}
      <ErrorBox error={error} />
      {checkedAt ? <p className="flex items-center gap-1.5 text-success"><CircleCheck className="size-4" aria-hidden /> Bạn đã xác nhận lúc {fmtDateTime(checkedAt)}. Đổi trang thì xem lại.</p>
        : draft.status === "ACTIVE" && <Button className="w-fit" disabled={seen.length < pages.length || pending} onClick={async () => { if (await run(onConfirm)) onClose(); }}>{pending ? "Đang lưu…" : "Đã xem hết, đúng bản cần giao"}</Button>}
    </div>
  );
}
