"use client";
import { useCallback, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { Copy, Eye, History, Library, Lock, LockOpen, Plus, Redo2, Repeat2, Send, Settings2, Trash2, Undo2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Empty, ErrorBox, NativeSelect, Skeleton, useAction } from "@/components/common";
import { DIFFICULTY_LABEL, EXAM_KIND } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { topicLabel, useTopics } from "@/features/assessment/topics";
import { useLoad } from "@/hooks/use-load";
import { fmtClock, fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { AssignDialog, PreviewDialog, SettingsDialog, VersionsDialog } from "./dialogs";
import { BankPicker, ReusePicker } from "./pickers";
import { QuestionCard } from "./question-card";
import { useDraft, type DraftStore } from "./use-draft";
import type { Draft, DraftIssue, DraftQuestion } from "@/types/api";

const NO_ISSUES: DraftIssue[] = [];

/** /tutor/exams/drafts/[id]: write an exam question by question, then give it to a learner. Everything saves itself. */
export function Composer({ id, accountId }: { id: string; accountId: string }) {
  const store = useDraft(id, accountId);
  return (
    <>
      <Link href="/tutor/exams?tab=drafts" className="mb-4 inline-block text-sm text-primary hover:underline">← Đề của tôi</Link>
      {store.draft && store.questions
        ? <Workbench store={store} draft={store.draft} questions={store.questions} />
        : store.loadError
          ? <ErrorBox error={store.loadError} onRetry={() => void store.reload()} />
          : <div className="grid gap-4"><span role="status" className="sr-only">Đang tải đề…</span><Skeleton className="h-16" /><Skeleton className="h-40" /><Skeleton className="h-40" /></div>}
    </>
  );
}

type Panel = "settings" | "versions" | "preview" | "assign" | "bank" | "reuse";

function Workbench({ store, draft, questions }: { store: DraftStore; draft: Draft; questions: DraftQuestion[] }) {
  const { subject, level } = useCatalog();
  const topics = useTopics(draft.subjectCode, draft.levelCode).data ?? [];
  const [panel, setPanel] = useState<Panel | null>(null);
  const [open, setOpen] = useState<string | null>(null);
  const [selected, setSelected] = useState<string[]>([]);
  const [shuffle, setShuffle] = useState(true);
  const { data: check } = useLoad<{ ready: boolean; issues: DraftIssue[] }>(`/v1/assessments/drafts/${draft.id}/validation?shuffle=${shuffle}&r=${draft.revision}`);
  const issues = check?.issues ?? NO_ISSUES;
  const { run, error, pending } = useAction();

  const readOnly = draft.status === "ARCHIVED";
  const chosen = questions.filter((q) => selected.includes(q.id)).map((q) => q.id); // a deleted question leaves the selection by itself
  const byQuestion = useMemo(() => {
    const map: Record<string, DraftIssue[]> = {};
    for (const i of issues) if (i.questionId) (map[i.questionId] ??= []).push(i);
    return map;
  }, [issues]);
  const essay = questions.reduce((sum, q) => sum + (q.maxPoints ?? 0), 0);
  const choiceCount = questions.filter((q) => q.type === "MULTIPLE_CHOICE").length;

  const { move } = store;
  const select = useCallback((qid: string, on: boolean) => setSelected((now) => (on ? [...now, qid] : now.filter((x) => x !== qid))), []);
  const onMove = useCallback((qid: string, position: number) => void run(() => move(qid, position)), [run, move]);
  const target = useRef<string | null>(null);
  const show = (qid: string) => { target.current = qid; setPanel(null); setOpen(qid); };
  /** The question chosen in a dialog, once the dialog is gone. */
  const shown = () => {
    const card = target.current && document.getElementById(`q-${target.current}`);
    target.current = null;
    if (!card) return null;
    card.scrollIntoView({ block: "start" });
    return card.querySelector("textarea");
  };
  const close = () => setPanel(null);

  return (
    <div className="grid gap-4">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{draft.title}</h1>
          <p className="mt-1 text-sm text-muted-foreground">
            {EXAM_KIND[draft.kind]} · {subject(draft.subjectCode)} {level(draft.levelCode)} · {questions.length} câu · {draft.durationMinutes} phút · 10 điểm
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {readOnly ? (
            <Button disabled={pending} onClick={() => void run(() => store.settings({ status: "ACTIVE" }))}>Khôi phục đề</Button>
          ) : (
            <>
              <Button variant="outline" onClick={() => setPanel("settings")}><Settings2 aria-hidden /> Cấu hình</Button>
              <Button variant="outline" onClick={() => setPanel("versions")}><History aria-hidden /> Phiên bản</Button>
            </>
          )}
          <Button variant="outline" onClick={() => setPanel("preview")}><Eye aria-hidden /> Xem trước</Button>
          {!readOnly && <Button onClick={() => setPanel("assign")}><Send aria-hidden /> Giao bài</Button>}
        </div>
      </header>

      {readOnly ? (
        <p className="rounded-lg border bg-white px-3 py-2 text-sm">Đề đang được lưu trữ nên chỉ xem được. Khôi phục đề để sửa hoặc giao bài.</p>
      ) : (
        <div className="sticky top-14 z-10 grid gap-2 rounded-lg border bg-white px-3 py-2">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <label className="flex min-h-9 items-center gap-2 text-sm">
              <input type="checkbox" className="size-4" disabled={questions.length === 0} checked={questions.length > 0 && chosen.length === questions.length}
                onChange={(e) => setSelected(e.target.checked ? questions.map((q) => q.id) : [])} />
              {chosen.length > 0 ? `Đã chọn ${chosen.length}` : "Chọn tất cả"}
            </label>
            <SaveState store={store} />
            <span className="ml-auto flex gap-1">
              <Button size="icon-lg" variant="ghost" className="data-disabled:opacity-50" focusableWhenDisabled aria-label="Hoàn tác" title="Hoàn tác"
                disabled={!store.canUndo} onClick={() => void run(store.undo)}><Undo2 aria-hidden /></Button>
              <Button size="icon-lg" variant="ghost" className="data-disabled:opacity-50" focusableWhenDisabled aria-label="Làm lại" title="Làm lại"
                disabled={!store.canRedo} onClick={() => void run(store.redo)}><Redo2 aria-hidden /></Button>
            </span>
          </div>
          {chosen.length > 0 && (
            <div role="group" aria-label={`Thao tác với ${chosen.length} câu đã chọn`} className="flex flex-wrap items-center gap-2 border-t pt-2">
              <Button variant="outline" disabled={pending} onClick={() => void run(() => store.lock(chosen, true))}><Lock aria-hidden /> Khóa</Button>
              <Button variant="outline" disabled={pending} onClick={() => void run(() => store.lock(chosen, false))}><LockOpen aria-hidden /> Mở khóa</Button>
              <Button variant="outline" disabled={pending} onClick={() => void run(() => store.duplicate(chosen))}><Copy aria-hidden /> Nhân đôi</Button>
              <Button variant="destructive" disabled={pending} onClick={() => void run(() => store.remove(chosen))}><Trash2 aria-hidden /> Xóa</Button>
              <NativeSelect className="w-auto max-w-44" aria-label="Đặt chủ đề cho các câu đã chọn" disabled={pending} value=""
                onChange={(e) => { const topic = e.target.value; void run(() => store.setAll(chosen, "topicId", topic)); }}>
                <option value="" disabled>Chủ đề…</option>
                {topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}
              </NativeSelect>
              <NativeSelect className="w-auto" aria-label="Đặt độ khó cho các câu đã chọn" disabled={pending} value=""
                onChange={(e) => { const difficulty = Number(e.target.value); void run(() => store.setAll(chosen, "difficulty", difficulty)); }}>
                <option value="" disabled>Độ khó…</option>
                {[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}
              </NativeSelect>
            </div>
          )}
        </div>
      )}
      <ErrorBox error={error} />

      {questions.length === 0 && (
        <Empty>{readOnly ? "Đề này chưa có câu nào." : "Đề chưa có câu nào. Tự viết câu mới, lấy từ ngân hàng hoặc dùng lại câu trong đề khác của bạn."}</Empty>
      )}
      <ol className="grid gap-3">
        {questions.map((q) => (
          <QuestionCard key={q.id} q={q} points={`${fmtScore(Math.round((q.maxPoints ?? (10 - essay) / choiceCount) * 100) / 100)}đ`} count={questions.length} topics={topics}
            issues={byQuestion[q.id] ?? NO_ISSUES} theirs={store.conflicts[q.id]} open={open === q.id && !readOnly} selected={chosen.includes(q.id)} readOnly={readOnly}
            onEdit={store.edit} onResolve={store.resolve} onOpen={setOpen} onSelect={select} onMove={onMove} />
        ))}
      </ol>
      {!readOnly && (
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" disabled={pending} onClick={() => void run(async () => setOpen((await store.addBlank())[0]))}><Plus aria-hidden /> Thêm câu</Button>
          <Button variant="outline" onClick={() => setPanel("bank")}><Library aria-hidden /> Lấy từ ngân hàng</Button>
          <Button variant="outline" onClick={() => setPanel("reuse")}><Repeat2 aria-hidden /> Dùng lại câu</Button>
        </div>
      )}

      <SettingsDialog open={panel === "settings"} onClose={close} draft={draft} onSave={store.settings} />
      <VersionsDialog open={panel === "versions"} onClose={close} draft={draft} onSave={store.saveVersion} onRestore={store.restore} />
      <PreviewDialog open={panel === "preview"} onClose={close} draft={draft} questions={questions} />
      <AssignDialog open={panel === "assign"} onClose={close} draft={draft} issues={issues} shuffle={shuffle} onShuffle={setShuffle} onAssign={store.assign} onShow={show} focusAfter={shown} />
      <BankPicker open={panel === "bank"} onClose={close} draft={draft} questions={questions} topics={topics} onAdd={store.copyFrom} onPick={store.pick} />
      <ReusePicker open={panel === "reuse"} onClose={close} draft={draft} onAdd={store.copyFrom} />
    </div>
  );
}

function SaveState({ store: { saving, conflicts, unsaved } }: { store: DraftStore }) {
  const bad = saving.kind === "offline" || saving.kind === "refused";
  const text = saving.kind === "offline" ? "Mất kết nối. Thay đổi được giữ trên máy này và sẽ tự gửi lại."
    : saving.kind === "refused" ? `Chưa lưu được: ${saving.message}`
      : Object.keys(conflicts).length > 0 ? "Có câu vừa được sửa ở nơi khác, chờ bạn chọn bản muốn giữ."
        : saving.kind === "saving" || unsaved ? "Đang lưu…"
          : saving.at ? `Đã lưu lúc ${fmtClock(new Date(saving.at).toISOString())}` : "Đã lưu";
  return <span role="status" className={cn("text-sm", bad ? "font-medium text-destructive" : "text-muted-foreground")}>{text}</span>;
}
