"use client";
import { useState } from "react";
import { ArrowDown, ArrowUp, BookOpenText, Pencil, Plus, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { EditDialog, EditField, GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { RichEditor } from "@/components/rich-editor";
import { RichText } from "@/components/rich-text";
import { RowMenu } from "@/components/row-menu";
import { ErrorBox, useAction } from "@/components/common";
import { divided, grouped, sectionName, type Target } from "@/features/assessment/questions/groups";
import { readPoints } from "@/features/assessment/questions/points";
import { fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { Preview } from "./text-preview";
import type { DraftStore } from "./use-draft";
import type { DraftQuestion, ExamLayout, ExamSection, Stimulus } from "@/types/api";

type Form = { title: string; instructions: string; points: string; shuffle: boolean };
/** index: of the section to change; null for a new one. */
type Dialog = { kind: "section"; index: number | null } | { kind: "text"; text: Stimulus | null; section: number };

/** The questions of a draft in their sections, with the texts they share, and everything that changes how they are arranged. */
export function Outline({ layout, questions, points, readOnly, over, render, onLayout, onAdd }: {
  layout: ExamLayout; questions: DraftQuestion[]; /** What each question is worth. */ points: Map<string, number>; readOnly: boolean; over: Target | null; render: (q: DraftQuestion) => React.ReactNode;
  onLayout: DraftStore["layout"]; onAdd: (at: { sectionId: string | null; stimulusId: string | null }) => void;
}) {
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const { run, error, pending } = useAction();
  const named = divided(layout), sections = grouped(layout, questions);
  const change = (next: (l: ExamLayout) => ExamLayout) => void run(() => onLayout(next));
  const swap = (i: number, by: 1 | -1) => change((l) => ({ ...l, sections: l.sections.with(i, l.sections[i + by]).with(i + by, l.sections[i]) }));
  const remove = (i: number) => change(({ sections: all, stimuli }) => {
    const rest = all.toSpliced(i, 1);
    return { sections: rest, stimuli: stimuli.map((s) => (s.sectionId === all[i].id ? { ...s, sectionId: rest[0].id } : s)) };
  });
  const text = (s: Stimulus, here: DraftQuestion[], section: number) => (
    <div key={s.id} className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-xl border border-info/40 bg-info-soft/40 p-3">
      <div id={`text-${s.id}`} tabIndex={-1} data-drop={here.length > 0 ? `t:${s.id}` : undefined} className={cn("grid scroll-mt-40 outline-none grid-cols-[minmax(0,1fr)] gap-2 rounded-lg bg-white p-3 text-sm", over && "stimulus" in over && over.stimulus === s.id && "shadow-[0_-3px_0_var(--primary)]")}>
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-medium text-heading"><BookOpenText aria-hidden className="mr-1 inline size-4 align-text-bottom" />
            {here.length === 0 ? "Ngữ liệu chưa có câu nào" : `Ngữ liệu cho câu ${here[0].position}${here.length > 1 ? `–${here.at(-1)!.position}` : ""}`}</span>
          {!readOnly && <span className="ml-auto flex items-center gap-1">
            <Button variant="outline" onClick={() => setDialog({ kind: "text", text: s, section })}><Pencil aria-hidden /> Sửa</Button>
            <RowMenu label="ngữ liệu" actions={[
              { label: "Thêm câu dùng ngữ liệu này", icon: Plus, run: () => onAdd({ sectionId: s.sectionId, stimulusId: s.id }) },
              { label: here.length > 0 ? "Bỏ ngữ liệu, giữ câu hỏi" : "Bỏ ngữ liệu", icon: Trash2, danger: true, run: () => change((l) => ({ ...l, stimuli: l.stimuli.filter((x) => x.id !== s.id) })) },
            ]} />
          </span>}
        </div>
        {s.content ? <RichText text={s.content} format={s.format} className="leading-relaxed" /> : <p className="text-muted-foreground italic">Chưa có nội dung</p>}
        {here.length === 0 && !readOnly && <p className="text-muted-foreground">Học sinh chỉ thấy ngữ liệu khi có câu dùng nó. <button type="button" className="text-primary hover:underline" onClick={() => onAdd({ sectionId: s.sectionId, stimulusId: s.id })}>Thêm câu</button></p>}
      </div>
      {here.length > 0 && <ol className="grid grid-cols-[minmax(0,1fr)] gap-3">{here.map(render)}</ol>}
    </div>
  );

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      {sections.map(({ section, items, groups }, i) => {
        const worth = items.reduce((sum, q) => sum + (points.get(q.id) ?? 0), 0);
        const wrong = section.points !== null && Math.abs(worth - section.points) > 0.005;
        const mine = (at: string) => over && "section" in over && over.section === i && over.at === at;
        return (
          <section key={section.id ?? i} id={`section-${i + 1}`} tabIndex={-1} aria-label={named ? sectionName(section, i) : "Câu hỏi"} className="grid scroll-mt-40 grid-cols-[minmax(0,1fr)] gap-3 outline-none">
            {named && (
              <div data-drop={`start:${i}`} className={cn("grid gap-1 border-b pb-2", mine("start") && "shadow-[0_3px_0_var(--primary)]")}>
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                  <h2 className="text-lg font-semibold wrap-anywhere text-heading">{sectionName(section, i)}</h2>
                  <span className={cn("text-sm tabular-nums", wrong ? "text-destructive" : "text-muted-foreground")}>{items.length} câu · {fmtScore(Math.round(worth * 100) / 100)}{section.points !== null && `/${fmtScore(section.points)}`} điểm</span>
                  {!readOnly && <span className="ml-auto flex items-center gap-1">
                    <Button variant="outline" onClick={() => setDialog({ kind: "section", index: i })}><Pencil aria-hidden /> Sửa phần</Button>
                    <RowMenu label={sectionName(section, i)} actions={[
                      i > 0 && { label: "Chuyển phần lên", icon: ArrowUp, run: () => swap(i, -1) },
                      i < sections.length - 1 && { label: "Chuyển phần xuống", icon: ArrowDown, run: () => swap(i, 1) },
                      sections.length > 1 && { label: items.length > 0 ? `Bỏ phần, chuyển ${items.length} câu sang phần ${i === 0 ? 2 : 1}` : "Bỏ phần", icon: Trash2, danger: true, run: () => remove(i) },
                    ]} />
                  </span>}
                </div>
                {section.instructions && <p className="text-sm whitespace-pre-line wrap-anywhere text-muted-foreground">{section.instructions}</p>}
              </div>
            )}
            {groups.map(({ stimulus, items: some }) => (stimulus ? text(stimulus, some, i)
              : <ol key={some[0].id} className="grid grid-cols-[minmax(0,1fr)] gap-3">{some.map(render)}</ol>))}
            {layout.stimuli.filter((s) => Math.max(0, layout.sections.findIndex((x) => x.id === s.sectionId)) === i && !items.some((q) => q.stimulusId === s.id)).map((s) => text(s, [], i))}
            {!readOnly && (
              <div data-drop={`end:${i}`} className={cn("flex flex-wrap gap-2", mine("end") && "shadow-[0_-3px_0_var(--primary)]")}>
                {named && <Button variant="outline" disabled={pending} onClick={() => onAdd({ sectionId: section.id, stimulusId: null })}><Plus aria-hidden /> Thêm câu vào phần {i + 1}</Button>}
                <Button variant="ghost" disabled={layout.stimuli.length >= 50} onClick={() => setDialog({ kind: "text", text: null, section: i })}><BookOpenText aria-hidden /> Thêm ngữ liệu chung</Button>
                {i === sections.length - 1 && <Button variant="ghost" disabled={sections.length >= 20} onClick={() => setDialog({ kind: "section", index: named ? null : 0 })}><Plus aria-hidden /> {named ? "Thêm phần" : "Chia đề thành phần"}</Button>}
              </div>
            )}
          </section>
        );
      })}
      <ErrorBox error={error} />
      {dialog?.kind === "section" && <SectionDialog section={dialog.index === null ? null : layout.sections[dialog.index]} first={!named} onClose={() => setDialog(null)}
        onSave={(s) => onLayout((l) => ({ ...l, sections: dialog.index === null ? [...l.sections, { ...s, id: crypto.randomUUID() }] : l.sections.map((old, n) => (n === dialog.index ? { ...old, ...s } : old)) }))} />}
      {dialog?.kind === "text" && <TextDialog text={dialog.text} onClose={() => setDialog(null)} onSave={(content, format) => onLayout((l) => ({
        ...l, stimuli: dialog.text ? l.stimuli.map((s) => (s.id === dialog.text!.id ? { ...s, content, format } : s)) : [...l.stimuli, { id: crypto.randomUUID(), sectionId: l.sections[dialog.section].id, content, format }],
      }))} />}
    </div>
  );
}

export function SectionDialog({ section, first, fixed, onClose, onSave }: { /** The questions of this exam are never mixed. */ fixed?: boolean; section: ExamSection | null; /** The draft has no sections yet. */ first: boolean; onClose: () => void; onSave: (s: Omit<ExamSection, "id">) => Promise<unknown> }) {
  const start: Form = { title: section?.title ?? "", instructions: section?.instructions ?? "", points: section?.points?.toString() ?? "", shuffle: section?.shuffle ?? true };
  return (
    <EditDialog<Form> open title={section ? first ? "Đặt tên cho phần đầu" : "Sửa phần" : "Thêm phần"} submit={section ? "Lưu" : "Thêm phần"} onClose={onClose} start={start}
      check={(f) => ({ title: first && !f.title.trim() ? "Nhập tên phần" : undefined, points: f.points.trim() && readPoints(f.points) === null ? "Nhập số lớn hơn 0 và không quá 100, tối đa 2 chữ số thập phân" : undefined })}
      save={(f) => onSave({ title: f.title.trim(), instructions: f.instructions.trim(), points: f.points.trim() ? readPoints(f.points) : null, shuffle: f.shuffle })}>
      {(editing) => (
        <>
          {first && <p className="text-muted-foreground">Mọi câu đang có thuộc phần này. Lưu xong bạn thêm được các phần sau.</p>}
          <EditField editing={editing} name="title" label="Tên phần" required={first} max={200} placeholder="Ví dụ: Trắc nghiệm nhiều lựa chọn" />
          <EditField editing={editing} name="instructions" label="Hướng dẫn cho học sinh" max={2000} multiline />
          <EditField editing={editing} name="points" label="Tổng điểm của phần" hint="Câu không có điểm riêng chia đều số điểm này. Để trống thì câu nào cũng phải có điểm riêng.">
            {(control) => <Input {...control} inputMode="decimal" className="w-32" value={editing.form.points} onChange={(e) => editing.set({ points: e.target.value })} />}
          </EditField>
          {!fixed && <label className="flex min-h-9 items-center gap-2"><input type="checkbox" className="size-4" checked={editing.form.shuffle} onChange={(e) => editing.set({ shuffle: e.target.checked })} /> Được đảo câu trong phần này</label>}
        </>
      )}
    </EditDialog>
  );
}

function TextDialog({ text, onClose, onSave }: { text: Stimulus | null; onClose: () => void; onSave: (content: string, format: Stimulus["format"]) => Promise<unknown> }) {
  return <GuardedModal title={text ? "Sửa ngữ liệu" : "Thêm ngữ liệu chung"} open wide full onClose={onClose}>{(setDirty) => <TextForm {...{ text, onClose, onSave, setDirty }} />}</GuardedModal>;
}
function TextForm({ text, onClose, onSave, setDirty }: React.ComponentProps<typeof TextDialog> & { setDirty: (dirty: boolean) => void }) {
  const [{ content, format }, setForm] = useState<Pick<Stimulus, "content" | "format">>({ content: text?.content ?? "", format: text?.format ?? "PLAIN" });
  const save = useAction();
  useUnsaved(setDirty, content !== (text?.content ?? ""));
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
      <p className="text-muted-foreground">Đoạn văn, bảng số liệu hoặc hình mà nhiều câu cùng dùng. Học sinh thấy ngữ liệu bên cạnh các câu đó.</p>
      <RichEditor autoFocus label="Nội dung ngữ liệu" className="[&_textarea]:min-h-48" maxLength={20_000} value={content} format={format}
        onChange={(next, rich) => setForm((now) => ({ content: next, format: rich ? "RICH" : now.format }))} />
      <Preview text={content} format={format} />
      <ErrorBox error={save.error} />
      <Button className="w-fit" disabled={save.pending || !content.trim()} onClick={async () => { if (await save.run(() => onSave(content, format))) { setDirty(false); onClose(); } }}>{save.pending ? "Đang lưu…" : "Lưu ngữ liệu"}</Button>
    </div>
  );
}
