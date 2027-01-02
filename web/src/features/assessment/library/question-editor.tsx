"use client";
import { useState } from "react";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { RichEditor } from "@/components/rich-editor";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useTopics } from "@/features/assessment/topics";
import { useCatalog } from "@/features/tutors/catalog";
import { api, ApiError } from "@/lib/api";
import { blankBody } from "../composer/body";
import { Editor } from "../composer/question-card";
import { Preview } from "../composer/text-preview";
import type { DraftQuestion, OwnQuestion, QuestionVersion } from "@/types/api";

type Text = QuestionVersion["question"];
const BLANK: Text = { type: "MULTIPLE_CHOICE", topicId: null, difficulty: 2, content: "", body: blankBody("MULTIPLE_CHOICE"), explanation: "", source: "", passage: "", passageFormat: "PLAIN" };
const textOf = (q: Text): Text => ({ type: q.type, topicId: q.topicId, difficulty: q.difficulty, content: q.content, body: q.body, explanation: q.explanation ?? "", source: q.source ?? "", passage: q.passage, passageFormat: q.passageFormat });

/** One question of the library, of any type. question null: a new one, in this folder. */
export function QuestionDialog({ open, question, folder, onClose, onSaved }: { open: boolean; question: OwnQuestion | null; folder: string | null; onClose: () => void; onSaved: () => Promise<void> }) {
  return (
    <GuardedModal title={question ? "Sửa câu hỏi" : "Thêm câu hỏi riêng"} wide full open={open} onClose={onClose}>
      {(setDirty) => <Form {...{ question, folder, onSaved, onClose, setDirty }} />}
    </GuardedModal>
  );
}

function Form({ question, folder, onSaved, onClose, setDirty }: { question: OwnQuestion | null; folder: string | null; onSaved: () => Promise<void>; onClose: () => void; setDirty: (dirty: boolean) => void }) {
  const { catalog, subject, level } = useCatalog();
  const [base, setBase] = useState(question); // what the server had when this text was begun
  const [text, setText] = useState<Text>(question ? textOf(question) : BLANK);
  const [subjectCode, setSubject] = useState(question?.subjectCode ?? "");
  const [levelCode, setLevel] = useState(question?.levelCode ?? "");
  const [theirs, setTheirs] = useState<OwnQuestion | null>(null);
  const topics = useTopics(subjectCode, levelCode);
  const act = useAction();
  const set = (patch: Partial<Text>) => setText((now) => ({ ...now, ...patch }));
  useUnsaved(setDirty, JSON.stringify(text) !== JSON.stringify(base ? textOf(base) : BLANK));

  const save = async (version = base?.version) => {
    const saved = await act.run(async () => {
      try {
        if (base) await api(`/v1/assessments/questions/${base.id}`, { method: "PATCH", body: { ...text, version } });
        else await api("/v1/assessments/questions", { method: "POST", body: { ...text, subjectCode, levelCode, folderId: folder ?? "top" } });
      } catch (e) {
        if (e instanceof ApiError && e.code === "QUESTION_CHANGED") setTheirs(e.details as OwnQuestion);
        throw e;
      }
      await onSaved();
    });
    if (saved) { setDirty(false); onClose(); }
  };
  const shown: DraftQuestion = { ...text, explanation: text.explanation ?? "", id: base?.id ?? "new", position: 0, maxPoints: null, topic: base?.topic ?? null, options: [], correct: null, version: 0, locked: false, reviewed: true,
    origin: "MANUAL", lastChangedBy: "TUTOR", sourceQuestionId: null, sectionId: null, stimulusId: null, pinned: false, problems: [] };
  return (
    <fieldset disabled={act.pending} className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {base ? <p className="text-muted-foreground">{subject(subjectCode)} {level(levelCode)}. Sửa câu trong kho không làm đổi đề đang soạn hay bài đã giao.</p> : (
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Môn"><NativeSelect required value={subjectCode} onChange={(e) => { setSubject(e.target.value); set({ topicId: null }); }}><option value="">Chọn môn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect></Field>
          <Field label="Cấp"><NativeSelect required value={levelCode} onChange={(e) => { setLevel(e.target.value); set({ topicId: null }); }}><option value="">Chọn cấp</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}</NativeSelect></Field>
        </div>
      )}
      <Editor q={shown} topics={topics.data ?? []} onEdit={(_, fields) => set(fields as Partial<Text>)} />
      <details open={!!text.passage} className="rounded-lg border p-3">
        <summary className="cursor-pointer font-medium">Ngữ liệu đi kèm {!text.passage && <span className="font-normal text-muted-foreground">(tùy chọn)</span>}</summary>
        <div className="mt-3 grid gap-1.5">
          <RichEditor label="Ngữ liệu đi kèm" maxLength={20_000} value={text.passage} format={text.passageFormat} onChange={(passage, rich) => set({ passage, ...(rich && { passageFormat: "RICH" }) })} />
          <Preview text={text.passage} format={text.passageFormat} />
        </div>
      </details>
      <Field label="Nguồn" optional hint="Không chép câu hỏi từ sách tham khảo hoặc trang luyện thi có bản quyền."><Input maxLength={300} value={text.source ?? ""} onChange={(e) => set({ source: e.target.value })} /></Field>
      {theirs ? (
        <div role="alert" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <p>Câu này vừa được sửa ở nơi khác. Chọn bản muốn giữ.</p>
          <div className="flex flex-wrap gap-2">
            <Button disabled={act.pending} onClick={() => { setTheirs(null); void save(theirs.version); }}>Giữ bản của tôi</Button>
            <Button variant="outline" disabled={act.pending} onClick={() => { setBase(theirs); setText(textOf(theirs)); setTheirs(null); }}>Dùng bản đã lưu</Button>
          </div>
        </div>
      ) : <ErrorBox error={act.error ?? topics.error} />}
      <div className="sticky -bottom-1 flex justify-end border-t bg-white pt-3 pb-1">
        <Button onClick={() => void save()} disabled={act.pending || !text.topicId || !!theirs}>{act.pending ? "Đang lưu…" : base ? "Lưu câu hỏi" : "Thêm vào kho"}</Button>
      </div>
    </fieldset>
  );
}
