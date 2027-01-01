"use client";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { ErrorBox, Field, Loading, NativeSelect, PageTitle, useAction } from "@/components/common";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useCatalog } from "@/features/tutors/catalog";
import { useDraft } from "@/hooks/use-draft";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { LessonPlan, LibraryItem } from "@/types/api";
import { AiPanel } from "../ai/ai-panel";
import { intoLesson, type Piece } from "../ai/insert";
import { LessonEditor } from "./lesson-editor";
import { cleaned, planError, planForm } from "./lesson-rules";
import { useLeaveGuard } from "./use-leave-guard";

/** /tutor/library/lessons/{id}: a plan of the library, for any class. */
export function LessonTemplate({ id }: { id: string }) {
  const loaded = useLoad<LibraryItem>(`/v1/coursework/library/items/${id}`);
  const back = <Link href="/tutor/library" className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Kho học liệu</Link>;
  if (!loaded.data) return <>{back}<PageTitle title="Giáo án" />{loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : <Loading className="h-96" />}</>;
  return <>{back}<Editor item={loaded.data} reload={loaded.reload} /></>;
}

function Editor({ item, reload }: { item: LibraryItem; reload: () => Promise<void> }) {
  const { catalog } = useCatalog();
  const start = { title: item.title, subjectCode: item.subjectCode ?? "", levelCode: item.levelCode ?? "", plan: planForm(item.content as LessonPlan) };
  const [form, setForm] = useDraft(start);
  const [minutes, setMinutes] = useState(120);
  const { pending, error, run } = useAction();
  const { toast, say } = useToast();
  const dirty = JSON.stringify(form) !== JSON.stringify(start);
  useLeaveGuard(dirty);
  const wrong = !form.title.trim() ? "Nhập tên giáo án" : !!form.subjectCode !== !!form.levelCode ? "Chọn cả môn và cấp" : planError(form.plan);
  const now = useRef(form.plan); // several pieces may go in before React shows the first
  useEffect(() => { now.current = form.plan; }, [form.plan]);
  const insert = (piece: Piece) => {
    const plan = intoLesson(now.current, piece, crypto.randomUUID());
    if (!plan) return false;
    now.current = plan;
    setForm({ ...form, plan });
    return true;
  };
  const save = () => run(async () => {
    const plan = cleaned(form.plan);
    await api(`/v1/coursework/library/items/${item.id}`, { method: "PATCH", body: { revision: item.revision, title: form.title.trim(), subjectCode: form.subjectCode, levelCode: form.levelCode, topicId: form.subjectCode === (item.subjectCode ?? "") && form.levelCode === (item.levelCode ?? "") ? item.topicId : null, content: plan } });
    setForm({ ...form, title: form.title.trim(), plan });
    await reload();
    say("Đã lưu giáo án");
  });
  return (
    <>
      {toast}
      <PageTitle title={item.title} description="Giáo án mẫu. Áp dụng vào buổi học từ trang của buổi đó; sửa mẫu không đổi giáo án các buổi đã áp dụng." />
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        {/* What is typed while it is being saved would be lost when the answer comes. */}
        <fieldset disabled={pending} className="contents">
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-[minmax(0,1fr)_10rem_10rem_10rem]">
          <Field label="Tên giáo án"><Input maxLength={160} value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} /></Field>
          <Field label="Môn" optional><NativeSelect value={form.subjectCode} onChange={(e) => setForm({ ...form, subjectCode: e.target.value })}><option value="">Không chọn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect></Field>
          <Field label="Cấp" optional><NativeSelect value={form.levelCode} onChange={(e) => setForm({ ...form, levelCode: e.target.value })}><option value="">Không chọn</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}</NativeSelect></Field>
          <Field label="Thời lượng dự kiến" optional><Input type="number" min={15} max={600} step={15} value={minutes} onChange={(e) => setMinutes(Number(e.target.value))} /></Field>
        </div>
        <AiPanel item={item} subject={form.subjectCode} level={form.levelCode} minutes={minutes} locked={pending} onInsert={insert} />
        <LessonEditor value={form.plan} minutes={minutes} onChange={(plan) => setForm({ ...form, plan })} />
        </fieldset>
        <SaveBar dirty={dirty} wrong={wrong} pending={pending} error={error} onSave={() => void save()} />
      </div>
    </>
  );
}

/** Stays at the foot of the screen: a plan is longer than one. */
export function SaveBar({ dirty, wrong, pending, error, onSave, children }: { dirty: boolean; wrong: string; pending: boolean; error: Error | null; onSave: () => void; children?: React.ReactNode }) {
  return (
    <div className="sticky bottom-0 z-10 -mx-4 grid gap-2 border-t bg-white px-4 py-3 md:mx-0 md:rounded-t-xl">
      <ErrorBox error={error} />
      <div className="flex flex-wrap items-center gap-2">
        <Button disabled={!dirty || !!wrong || pending} onClick={onSave}>{pending ? "Đang lưu…" : "Lưu giáo án"}</Button>
        {children}
        <span role="status" className="text-sm text-muted-foreground">{dirty ? wrong || "Có thay đổi chưa lưu" : "Đã lưu"}</span>
      </div>
    </div>
  );
}
