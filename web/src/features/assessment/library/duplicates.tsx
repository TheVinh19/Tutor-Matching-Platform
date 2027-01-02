"use client";
import { useState } from "react";
import { ErrorBox, Field, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FolderSelect } from "@/features/coursework/library/item-dialogs";
import { api, ApiError } from "@/lib/api";
import { QuestionText } from "../composer/question-text";
import { tagsError, tagsOf, useFolders } from "./shelf";
import type { DraftStore } from "../composer/use-draft";
import type { DraftQuestion, Duplicate, DuplicateDecision, KeptQuestions } from "@/types/api";

type Problem = { questionId: string; position: number; message: string };
const CHOICES: [DuplicateDecision, string][] = [["KEEP_OLD", "Giữ câu trong kho"], ["KEEP_BOTH", "Giữ cả hai"], ["REPLACE", "Thay câu trong kho"]];

/** Puts questions of a draft into the tutor's library. What is there in the same words is settled one by one before anything is saved. */
export function KeepDialog({ open, onClose, ...rest }: { open: boolean; onClose: () => void; store: DraftStore; chosen: DraftQuestion[] }) {
  return <Modal title="Lưu vào kho câu hỏi" wide open={open} onClose={onClose}><Keep onClose={onClose} {...rest} /></Modal>;
}
function Keep({ store, chosen, onClose }: { store: DraftStore; chosen: DraftQuestion[]; onClose: () => void }) {
  const folders = useFolders();
  const [folder, setFolder] = useState("");
  const [tags, setTags] = useState("");
  const [pairs, setPairs] = useState<Duplicate[]>([]);
  const [decisions, setDecisions] = useState<Record<string, DuplicateDecision>>({});
  const [problems, setProblems] = useState<Problem[]>([]);
  const [done, setDone] = useState<KeptQuestions | null>(null);
  const act = useAction();
  const open = pairs.filter((p) => !decisions[p.questionId]).length;
  const save = () => act.run(async () => {
    setProblems([]);
    try {
      setDone(await store.request((draft) => api<KeptQuestions>("/v1/assessments/questions/from-draft", { method: "POST", body: { draftId: draft.id, questionIds: chosen.map((q) => q.id), decisions, folderId: folder || "top", tags: tagsOf(tags) } }), true));
    } catch (e) {
      if (!(e instanceof ApiError)) throw e;
      if (e.code === "DUPLICATES") return setPairs((now) => [...now.filter((p) => decisions[p.questionId]), ...(e.details as Duplicate[])]);
      if (e.code === "QUESTION_NOT_READY") setProblems(e.details as Problem[]);
      throw e;
    }
    await store.reload(); // the questions know now where they are in the library
  });
  const at = (id: string) => chosen.find((q) => q.id === id)?.position;
  if (done) {
    const count = (outcome: string) => done.saved.filter((s) => s.outcome === outcome).length;
    return (
      <div className="grid gap-4 text-sm">
        <p role="status">{[[count("ADDED"), "câu đã thêm vào kho"], [count("REPLACED"), "câu trong kho đã thay"], [count("KEPT"), "câu có sẵn trong kho"]].filter(([n]) => Number(n) > 0).map(([n, what]) => `${n} ${what}`).join(", ")}.</p>
        {done.similar.length > 0 && (
          <div className="grid gap-1 rounded-lg bg-warning-soft px-3 py-2">
            <p className="font-medium">Gần giống câu có sẵn, nên xem lại:</p>
            <ul className="grid gap-1">{done.similar.map((s) => <li key={s.questionId} className="wrap-anywhere">Câu {at(s.questionId)} giống “{s.content.slice(0, 120)}”</li>)}</ul>
          </div>
        )}
        <Button className="w-fit" onClick={onClose}>Xong</Button>
      </div>
    );
  }
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <p>Lưu {chosen.length} câu đã chọn. Câu dùng chung ngữ liệu được lưu kèm ngữ liệu.</p>
      <div className="grid items-start gap-4 sm:grid-cols-2">
        <Field label="Thư mục" optional><FolderSelect folders={folders.data ?? []} value={folder} onChange={setFolder} /></Field>
        <Field label="Nhãn" optional hint={tagsError(tags) || "Cách nhau bằng dấu phẩy"}><Input value={tags} onChange={(e) => setTags(e.target.value)} /></Field>
      </div>
      {pairs.length > 0 && (
        <section aria-label="Câu trùng" className="grid gap-3">
          <p role="status" className="font-medium text-warning">{pairs.length} câu đã có trong kho. {open > 0 ? `Chọn cách xử lý ${open} câu rồi lưu.` : "Đã chọn đủ, bấm Lưu vào kho."}</p>
          {pairs.map((p) => {
            const mine = chosen.find((q) => q.id === p.questionId), other = p.existing ?? chosen.find((q) => q.id === p.sameAs);
            return (
              <fieldset key={p.questionId} className="grid gap-3 rounded-lg border p-3">
                <legend className="px-1 font-medium">Câu {at(p.questionId)}</legend>
                <div className="grid gap-3 sm:grid-cols-2">
                  <div className="min-w-0 rounded-lg bg-muted p-3"><p className="mb-1 text-xs text-muted-foreground">{p.existing ? "Trong kho" : `Câu ${at(p.sameAs ?? "")} của đề này`}</p>{other && <QuestionText q={other} answers />}</div>
                  <div className="min-w-0 rounded-lg bg-muted p-3"><p className="mb-1 text-xs text-muted-foreground">Trong đề</p>{mine && <QuestionText q={mine} answers />}</div>
                </div>
                <div className="flex flex-wrap gap-x-4">
                  {CHOICES.map(([value, label]) => (
                    <label key={value} className="flex min-h-9 items-center gap-2"><input type="radio" name={`dup-${p.questionId}`} className="size-4" checked={decisions[p.questionId] === value} onChange={() => setDecisions({ ...decisions, [p.questionId]: value })} />{label}</label>
                  ))}
                </div>
              </fieldset>
            );
          })}
        </section>
      )}
      <ErrorBox error={act.error ?? folders.error} />
      {problems.length > 0 && <ul className="grid gap-1 text-destructive">{problems.map((p) => <li key={p.questionId}>Câu {p.position}: {p.message}</li>)}</ul>}
      <div className="sticky -bottom-1 border-t bg-white py-3">
        <Button disabled={act.pending || open > 0 || !!tagsError(tags) || !chosen.length} onClick={() => void save()}>{act.pending ? "Đang lưu…" : "Lưu vào kho"}</Button>
      </div>
    </div>
  );
}
