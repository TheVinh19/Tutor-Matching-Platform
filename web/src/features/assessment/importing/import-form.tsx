"use client";
import { useState } from "react";
import { useRouter } from "next/navigation";
import { Library } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { useTopics, topicLabel } from "@/features/assessment/topics";
import { Uploader } from "@/features/coursework/files/uploader";
import { ItemPicker } from "@/features/coursework/library/item-picker";
import { useCatalog } from "@/features/tutors/catalog";
import { api } from "@/lib/api";
import type { ExamImport, StoredFile } from "@/types/api";

/** From a Word file to a draft that is checked beside it. */
export function ImportDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  return <GuardedModal title="Nhập đề từ tệp" open={open} onClose={onClose}>{(setDirty) => <Form setDirty={setDirty} />}</GuardedModal>;
}

function Form({ setDirty }: { setDirty: (dirty: boolean) => void }) {
  const router = useRouter();
  const { catalog } = useCatalog();
  const [sent, setSent] = useState<StoredFile[]>([]);
  const [shelf, setShelf] = useState<StoredFile | null>(null);
  const [picking, setPicking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [subject, setSubject] = useState("");
  const [level, setLevel] = useState("");
  const [topic, setTopic] = useState("");
  const topics = useTopics(subject, level).data ?? [];
  const [requestId] = useState(() => crypto.randomUUID());
  const { run, error, pending } = useAction();
  const file = shelf ?? sent[0];
  useUnsaved(setDirty, !!file || busy);
  const start = () => run(async () => {
    // The file is part of the number: another file is another import, the same click twice is not.
    const made = await api<ExamImport>("/v1/assessments/imports", { method: "POST", body: { clientRequestId: mixed(requestId, file.id), fileIds: [file.id], kind: "DOCX", subject, level, topicId: topic || null } });
    setDirty(false);
    router.push(`/tutor/exams/imports/${made.id}`);
  });
  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm" onSubmit={(e) => { e.preventDefault(); void start(); }}>
      <p>Mỗi câu bắt đầu bằng “Câu 1.”, phương án bằng “A.”. Đáp án viết ở dòng “Đáp án: B” hoặc trong bảng cuối đề. <a className="text-primary hover:underline" href="/mau-de/mau-de-lumi.docx" download>Tải đề mẫu</a></p>
      {shelf ? (
        <p className="flex flex-wrap items-center justify-between gap-2 rounded-lg border px-3 py-2"><span className="min-w-0 wrap-anywhere">{shelf.name}</span><Button type="button" size="sm" variant="outline" onClick={() => setShelf(null)}>Chọn tệp khác</Button></p>
      ) : (
        <Uploader max={1} accept=".docx" hint="Tệp Word .docx, tối đa 10 MB và 50 câu." onChange={(files, more) => { setSent(files); setBusy(more); }}>
          <Button type="button" size="sm" variant="outline" onClick={() => setPicking(true)}><Library aria-hidden /> Chọn từ kho</Button>
        </Uploader>
      )}
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Môn">
          <NativeSelect required value={subject} onChange={(e) => { setSubject(e.target.value); setTopic(""); }}>
            <option value="" disabled>Chọn môn</option>
            {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
          </NativeSelect>
        </Field>
        <Field label="Cấp">
          <NativeSelect required value={level} onChange={(e) => { setLevel(e.target.value); setTopic(""); }}>
            <option value="" disabled>Chọn cấp</option>
            {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
          </NativeSelect>
        </Field>
        <Field label="Chủ đề cho mọi câu" optional>
          <NativeSelect value={topic} onChange={(e) => setTopic(e.target.value)}>
            <option value="">Chọn sau, từng câu</option>
            {topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}
          </NativeSelect>
        </Field>
      </div>
      <ErrorBox error={error} />
      <Button type="submit" className="w-fit" disabled={!file || busy || pending}>{pending ? "Đang bắt đầu…" : busy ? "Đang gửi tệp…" : "Đọc đề"}</Button>
      <ItemPicker title="Chọn đề trong kho" kinds={["DOC"]} many={false} open={picking} onClose={() => setPicking(false)} onPick={([item]) => setShelf(item.version?.file ?? null)} />
    </form>
  );
}

/** A new id out of two, always the same one for the same two. */
function mixed(a: string, b: string) {
  const [x, y] = [a, b].map((id) => id.replaceAll("-", ""));
  const hex = [...x].map((c, i) => (parseInt(c, 16) ^ parseInt(y[i], 16)).toString(16)).join("");
  return hex.replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, "$1-$2-$3-$4-$5");
}
