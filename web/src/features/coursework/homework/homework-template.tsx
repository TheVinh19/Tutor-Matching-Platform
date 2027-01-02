"use client";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { Send } from "lucide-react";
import { ErrorBox, Field, Loading, NativeSelect, PageTitle, useAction } from "@/components/common";
import { useToast } from "@/components/toast";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { HomeworkContent, LibraryItem, UsedFile } from "@/types/api";
import { AiPanel } from "../ai/ai-panel";
import { intoHomework, type Piece } from "../ai/insert";
import { useLeaveGuard } from "../lessons/use-leave-guard";
import { HomeworkEditor } from "./homework-editor";
import { contentBody, contentError, contentForm, EMPTY_HOMEWORK } from "./homework-form";

/** /tutor/library/homework/{id}: homework of the library, for any class. id "new": it comes into the library with the first save, as it may not be empty. */
export function HomeworkTemplate({ id }: { id: string }) {
  const fresh = id === "new";
  const item = useLoad<LibraryItem>(fresh ? null : `/v1/coursework/library/items/${id}`);
  const files = useLoad<UsedFile[]>(fresh ? null : `/v1/coursework/library/items/${id}/files`);
  const back = <Link href="/tutor/library" className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Kho học liệu</Link>;
  if (fresh) return <>{back}<Editor item={null} files={[]} reload={item.reload} /></>;
  if (!item.data || !files.data) return <>{back}<PageTitle title="Bài tập mẫu" />{item.error ?? files.error ? <ErrorBox error={item.error ?? files.error} onRetry={() => { void item.reload(); void files.reload(); }} /> : <Loading className="h-96" />}</>;
  return <>{back}<Editor item={item.data} files={files.data} reload={item.reload} /></>;
}

function Editor({ item, files, reload }: { item: LibraryItem | null; files: UsedFile[]; reload: () => Promise<void> }) {
  const { catalog } = useCatalog();
  const router = useRouter();
  const folder = useSearchParams().get("thu-muc");
  const [newId] = useState(() => crypto.randomUUID()); // the same when it is sent again
  const [saved, setSaved] = useState(() => ({ title: item?.title ?? "", subjectCode: item?.subjectCode ?? "", levelCode: item?.levelCode ?? "", content: contentForm((item?.content as HomeworkContent | undefined) ?? EMPTY_HOMEWORK, files) }));
  const [form, setForm] = useState(saved);
  const [busy, setBusy] = useState(false);
  const { pending, error, run } = useAction();
  const { toast, say } = useToast();
  const dirty = JSON.stringify(form) !== JSON.stringify(saved);
  useLeaveGuard(dirty);
  const wrong = !form.title.trim() ? "Nhập tên bài" : !!form.subjectCode !== !!form.levelCode ? "Chọn cả môn và cấp" : contentError(form.content);
  const same = form.subjectCode === (item?.subjectCode ?? "") && form.levelCode === (item?.levelCode ?? "");
  const now = useRef(form.content); // several pieces may go in before React shows the first
  useEffect(() => { now.current = form.content; }, [form.content]);
  const insert = (piece: Piece) => {
    const content = intoHomework(now.current, piece, crypto.randomUUID());
    if (!content) return false;
    now.current = content;
    setForm((x) => ({ ...x, content }));
    return true;
  };
  const save = () => run(async () => {
    const body = { title: form.title.trim(), subjectCode: form.subjectCode, levelCode: form.levelCode, content: contentBody(form.content) };
    if (!item) {
      await api("/v1/coursework/library/items", { method: "POST", body: { ...body, id: newId, kind: "HOMEWORK", folderId: folder, subjectCode: form.subjectCode || null, levelCode: form.levelCode || null } });
      setSaved(form);
      return router.replace(`/tutor/library/homework/${newId}`);
    }
    await api(`/v1/coursework/library/items/${item.id}`, { method: "PATCH", body: { ...body, revision: item.revision, topicId: same ? item.topicId : null } });
    setSaved(form);
    await reload();
    say("Đã lưu bài tập mẫu");
  });
  return (
    <>
      {toast}
      <PageTitle title={item?.title ?? "Soạn bài tập mẫu"} description="Bài tập mẫu. Sửa mẫu không đổi bài đã giao cho các lớp.">
        {item && <Link href={`/tutor/homework/new?mau=${item.id}`} className={buttonVariants({ variant: "outline" })}><Send aria-hidden /> Giao cho lớp</Link>}
      </PageTitle>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        <fieldset disabled={pending} className="contents">
          <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_10rem_10rem]">
            <Field label="Tên bài"><Input maxLength={160} value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} /></Field>
            <Field label="Môn" optional><NativeSelect value={form.subjectCode} onChange={(e) => setForm({ ...form, subjectCode: e.target.value })}><option value="">Không chọn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect></Field>
            <Field label="Cấp" optional><NativeSelect value={form.levelCode} onChange={(e) => setForm({ ...form, levelCode: e.target.value })}><option value="">Không chọn</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}</NativeSelect></Field>
          </div>
          {item ? <AiPanel item={item} subject={form.subjectCode} level={form.levelCode} locked={pending} onInsert={insert} /> : <p className="text-sm text-muted-foreground">Lưu bài tập mẫu lần đầu xong thì dùng được AI để viết câu hỏi.</p>}
          <HomeworkEditor value={form.content} subject={form.subjectCode} level={form.levelCode} onBusy={setBusy} onChange={(change) => setForm((x) => ({ ...x, content: change(x.content) }))} />
        </fieldset>
        <div className="sticky bottom-0 z-10 -mx-4 grid gap-2 border-t bg-white px-4 py-3 md:mx-0 md:rounded-t-xl">
          <ErrorBox error={error} />
          <div className="flex flex-wrap items-center gap-2">
            <Button disabled={!dirty || !!wrong || pending || busy} onClick={() => void save()}>{pending ? "Đang lưu…" : busy ? "Đang gửi tệp…" : "Lưu bài tập mẫu"}</Button>
            <span role="status" className="text-sm text-muted-foreground">{dirty ? wrong || "Có thay đổi chưa lưu" : item ? "Đã lưu" : ""}</span>
          </div>
        </div>
      </div>
    </>
  );
}
