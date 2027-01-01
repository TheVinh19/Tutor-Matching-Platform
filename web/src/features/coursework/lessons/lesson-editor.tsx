"use client";
import { useEffect, useId, useState } from "react";
import { ChevronDown, ChevronUp, Paperclip, Plus, Trash2, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { LessonActivity, LessonMaterial, LessonPlan, LibraryItem } from "@/types/api";
import { hostOf } from "../files/files";
import { Viewer } from "../files/viewer";
import { HomeworkSlot } from "./homework-slot";
import { ItemPicker } from "../library/item-picker";
import { moved, newActivity, timeText, totalMinutes } from "./lesson-rules";

const materialOf = (i: LibraryItem): LessonMaterial => ({ id: i.id, kind: i.kind, title: i.title, url: i.version?.url ?? null, file: i.version?.file ?? null, gone: !!i.deletedAt });

/** Names of the library items a plan uses. known: those that came with the plan; the others are asked for once. */
export function useMaterials(ids: string[], known: LessonMaterial[]) {
  const [found, setFound] = useState<Record<string, LessonMaterial>>({});
  const all = { ...found, ...Object.fromEntries(known.map((m) => [m.id, m])) };
  const missing = [...new Set(ids)].filter((id) => !all[id]).join(",");
  useEffect(() => {
    if (!missing) return;
    let gone = false;
    void Promise.all(missing.split(",").map((id) => api<LibraryItem>(`/v1/coursework/library/items/${id}`).then(materialOf, (): LessonMaterial => ({ id, kind: "DOC", title: "Tài liệu không còn trong kho", url: null, file: null, gone: true }))))
      .then((list) => { if (!gone) setFound((f) => ({ ...f, ...Object.fromEntries(list.map((m) => [m.id, m])) })); });
    return () => { gone = true; };
  }, [missing]);
  return { all, add: (items: LibraryItem[]) => setFound((f) => ({ ...f, ...Object.fromEntries(items.map((i) => [i.id, materialOf(i)])) })) };
}

/** The whole plan as a form. minutes: how long the lesson is. give: where the homework of this lesson is given from. */
export function LessonEditor({ value, onChange, minutes, known = [], taught, onTaught, give }: {
  value: LessonPlan; onChange: (plan: LessonPlan) => void; minutes: number; known?: LessonMaterial[]; taught?: string[]; onTaught?: (ids: string[]) => void; give?: (itemId: string) => string;
}) {
  const set = (patch: Partial<LessonPlan>) => onChange({ ...value, ...patch });
  const activity = (id: string, patch: Partial<LessonActivity>) => set({ activities: value.activities.map((a) => (a.id === id ? { ...a, ...patch } : a)) });
  const { all, add } = useMaterials([...value.attachments, ...value.activities.flatMap((a) => a.itemIds)], known);
  const [picking, setPicking] = useState<string | null>(null); // "": the attachments; else an activity
  const [viewing, setViewing] = useState<LessonMaterial | null>(null);
  const time = timeText(totalMinutes(value), minutes);
  const chips = (ids: string[], onRemove: (id: string) => void) => (
    <ul className="flex flex-wrap gap-2 empty:hidden">
      {ids.map((id) => {
        const m = all[id];
        return (
          <li key={id} className={cn("flex max-w-full items-center gap-1 rounded-lg bg-muted pl-3 text-sm", m?.gone && "text-muted-foreground")}>
            {m?.file ? <button type="button" className="min-w-0 text-left wrap-anywhere hover:underline" onClick={() => setViewing(m)}>{m.title}</button>
              : m?.url ? <a href={m.url} target="_blank" rel="noopener noreferrer" className="min-w-0 wrap-anywhere hover:underline">{m.title} ({hostOf(m.url)})</a> : <span className="min-w-0 wrap-anywhere">{m?.title ?? "Đang tải…"}</span>}
            <button type="button" aria-label={`Bỏ ${m?.title ?? "tài liệu"}`} className="flex size-9 shrink-0 items-center justify-center rounded-lg hover:bg-border" onClick={() => onRemove(id)}><X className="size-4" aria-hidden /></button>
          </li>
        );
      })}
    </ul>
  );
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6 rounded-xl border bg-white p-4 text-sm md:p-6">
      <section className="grid gap-2">
        <h2 className="font-semibold text-heading">Mục tiêu</h2>
        {value.goals.map((g, i) => (
          <div key={i} className="flex gap-2">
            <Input aria-label={`Mục tiêu ${i + 1}`} maxLength={300} value={g} onChange={(e) => set({ goals: value.goals.map((x, k) => (k === i ? e.target.value : x)) })} />
            <Button type="button" variant="ghost" aria-label={`Bỏ mục tiêu ${i + 1}`} onClick={() => set({ goals: value.goals.filter((_, k) => k !== i) })}><X aria-hidden /></Button>
          </div>
        ))}
        {value.goals.length < 10 && <Button type="button" size="sm" variant="outline" className="w-fit" onClick={() => set({ goals: [...value.goals, ""] })}><Plus aria-hidden /> Thêm mục tiêu</Button>}
      </section>

      <section className="grid gap-2">
        <h2 className="font-semibold text-heading">Giáo án có sẵn và tài liệu của gia sư</h2>
        <p className="text-muted-foreground">Chỉ bạn thấy phần này. Có giáo án Word hoặc PDF rồi thì đính kèm là đủ, không cần soạn lại bên dưới.</p>
        {chips(value.attachments, (id) => set({ attachments: value.attachments.filter((x) => x !== id) }))}
        {value.attachments.length < 20 && <Button type="button" size="sm" variant="outline" className="w-fit" onClick={() => setPicking("")}><Paperclip aria-hidden /> Đính kèm tài liệu</Button>}
      </section>

      <Words label="Chuẩn bị trước buổi" hint="Chỉ bạn thấy." max={2000} value={value.preparation} onChange={(preparation) => set({ preparation })} />

      <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
        <div className="flex flex-wrap items-baseline justify-between gap-2"><h2 className="font-semibold text-heading">Hoạt động</h2><p role="status" className={cn("tabular-nums", time.over ? "font-medium text-warning" : "text-muted-foreground")}>{time.text}</p></div>
        <ol className="grid grid-cols-[minmax(0,1fr)] gap-3">
          {value.activities.map((a, i) => (
            <li key={a.id} className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-xl border p-4">
              <div className="flex flex-wrap items-end gap-2">
                <label className="grid min-w-0 flex-1 basis-52 gap-1.5 font-medium">Hoạt động {i + 1}<Input maxLength={200} placeholder="Ví dụ: Chữa bài về nhà" value={a.name} onChange={(e) => activity(a.id, { name: e.target.value })} /></label>
                <label className="grid w-24 gap-1.5 font-medium">Số phút<Input type="number" inputMode="numeric" min={0} max={600} value={Number.isNaN(a.minutes) ? "" : a.minutes} onChange={(e) => activity(a.id, { minutes: e.target.value === "" ? NaN : Number(e.target.value) })} /></label>
                <div className="flex">
                  <Button type="button" variant="ghost" aria-label={`Đưa hoạt động ${i + 1} lên`} disabled={i === 0} onClick={() => set({ activities: moved(value.activities, i, i - 1) })}><ChevronUp aria-hidden /></Button>
                  <Button type="button" variant="ghost" aria-label={`Đưa hoạt động ${i + 1} xuống`} disabled={i === value.activities.length - 1} onClick={() => set({ activities: moved(value.activities, i, i + 1) })}><ChevronDown aria-hidden /></Button>
                  <Button type="button" variant="ghost" className="text-destructive" aria-label={`Xóa hoạt động ${i + 1}`} onClick={() => set({ activities: value.activities.filter((x) => x.id !== a.id) })}><Trash2 aria-hidden /></Button>
                </div>
              </div>
              <Words label="Nội dung" hint="Học sinh thấy phần này khi bạn công bố hoạt động." max={8000} value={a.content} onChange={(content) => activity(a.id, { content })} />
              <Words label="Cách dạy" hint="Chỉ bạn thấy." max={2000} value={a.method} onChange={(method) => activity(a.id, { method })} />
              {chips(a.itemIds, (id) => activity(a.id, { itemIds: a.itemIds.filter((x) => x !== id) }))}
              <div className="flex flex-wrap items-center justify-between gap-2">
                {a.itemIds.length < 10 && <Button type="button" size="sm" variant="outline" onClick={() => setPicking(a.id)}><Paperclip aria-hidden /> Gắn tài liệu</Button>}
                {taught && onTaught && <label className="flex items-center gap-2"><input type="checkbox" className="size-4 accent-primary" checked={taught.includes(a.id)} onChange={(e) => onTaught(e.target.checked ? [...taught, a.id] : taught.filter((x) => x !== a.id))} />Đã dạy xong</label>}
              </div>
            </li>
          ))}
        </ol>
        {value.activities.length < 30 && <Button type="button" variant="outline" className="w-fit" onClick={() => set({ activities: [...value.activities, newActivity(crypto.randomUUID())] })}><Plus aria-hidden /> Thêm hoạt động</Button>}
      </section>

      <details className="rounded-xl border px-4 py-3" open={!!(value.examples || value.practice || value.answers || value.privateNotes)}>
        <summary className="cursor-pointer font-semibold text-heading">Ví dụ, luyện tập, đáp án, ghi chú riêng</summary>
        <div className="mt-3 grid gap-4">
          <p className="text-muted-foreground">Chỉ bạn thấy cả bốn ô này. Muốn học sinh xem ví dụ thì đưa vào nội dung một hoạt động.</p>
          <Words label="Ví dụ" max={8000} value={value.examples} onChange={(examples) => set({ examples })} />
          <Words label="Bài luyện tại lớp" max={8000} value={value.practice} onChange={(practice) => set({ practice })} />
          <Words label="Đáp án" max={8000} value={value.answers} onChange={(answers) => set({ answers })} />
          <Words label="Ghi chú riêng" max={4000} value={value.privateNotes} onChange={(privateNotes) => set({ privateNotes })} />
        </div>
      </details>
      <HomeworkSlot value={value.homeworkItemId} onChange={(homeworkItemId) => set({ homeworkItemId })} give={give} />

      <ItemPicker key={picking ?? "none"} title={picking ? "Gắn tài liệu vào hoạt động" : "Đính kèm tài liệu"} kinds={["DOC", "LINK"]} open={picking !== null} onClose={() => setPicking(null)}
        onPick={(items) => {
          add(items);
          const more = (now: string[], max: number) => [...new Set([...now, ...items.map((i) => i.id)])].slice(0, max);
          if (picking) activity(picking, { itemIds: more(value.activities.find((a) => a.id === picking)?.itemIds ?? [], 10) });
          else set({ attachments: more(value.attachments, 20) });
        }} />
      <Viewer files={viewing?.file ? [{ file: viewing.file, title: viewing.title }] : []} index={viewing?.file ? 0 : null} onIndex={(i) => { if (i === null) setViewing(null); }} />
    </div>
  );
}

function Words({ label, hint, max, value, onChange }: { label: string; hint?: string; max: number; value: string; onChange: (text: string) => void }) {
  const id = useId();
  return (
    <div className="grid gap-1.5">
      <label htmlFor={id} className="font-medium">{label}</label>
      <Textarea id={id} maxLength={max} className="min-h-20" aria-describedby={hint && `${id}-hint`} value={value} onChange={(e) => onChange(e.target.value)} />
      {hint && <p id={`${id}-hint`} className="text-xs text-muted-foreground">{hint}</p>}
    </div>
  );
}
