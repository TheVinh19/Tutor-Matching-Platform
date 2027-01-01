"use client";
import { useState } from "react";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { EditDialog, EditField, GuardedModal, useUnsaved, type Editing } from "@/components/edit-dialog";
import { Button } from "@/components/ui/button";
import { useTopics, topicLabel } from "@/features/assessment/topics";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { LibraryFolder, LibraryItem, StoredFile } from "@/types/api";
import { Uploader } from "../files/uploader";
import { folderTree } from "./folders";

const LINK = /^https:\/\/[^\s/?#@]+([/?#]\S*)?$/;
export const linkError = (url: string) => (LINK.test(url.trim()) ? "" : "Nhập liên kết bắt đầu bằng https://");

export function FolderSelect({ folders, value, onChange, without, ...rest }: { folders: LibraryFolder[]; value: string; onChange: (id: string) => void; without?: string; id?: string }) {
  return (
    <NativeSelect value={value} onChange={(e) => onChange(e.target.value)} {...rest}>
      <option value="">Ngoài cùng (không thư mục)</option>
      {folderTree(folders, without).map(({ folder: f, depth }) => <option key={f.id} value={f.id}>{"\u00a0\u00a0\u00a0".repeat(depth)}{f.name}</option>)}
    </NativeSelect>
  );
}

/** Sends files and makes each an item, or the next version of `version`. */
export function UploadDialog({ open, onClose, folder, version, onDone }: { open: boolean; onClose: () => void; folder: string | null; version?: LibraryItem; onDone: () => Promise<void> }) {
  return (
    <GuardedModal title={version ? "Đăng bản mới" : "Tải tệp lên kho"} open={open} onClose={onClose}>
      {(setDirty) => <UploadForm {...{ folder, version, onDone, onClose, setDirty }} />}
    </GuardedModal>
  );
}

function UploadForm({ folder, version, onDone, onClose, setDirty }: { folder: string | null; version?: LibraryItem; onDone: () => Promise<void>; onClose: () => void; setDirty: (dirty: boolean) => void }) {
  const [files, setFiles] = useState<StoredFile[]>([]);
  const [busy, setBusy] = useState(false);
  const { pending, error, run } = useAction();
  useUnsaved(setDirty, files.length > 0 || busy);
  const save = () => run(async () => {
    if (version) await api(`/v1/coursework/library/items/${version.id}/versions`, { method: "POST", body: { fileId: files[0].id } });
    // The file's own number for the item: pressed again after a lost answer, it stays one item.
    else for (const f of files) await api("/v1/coursework/library/items", { method: "POST", body: { id: f.id, kind: "DOC", folderId: folder, title: f.name.replace(/\.[^.]+$/, "") || f.name, fileId: f.id } });
    await onDone();
  });
  return (
    <div className="grid gap-4 text-sm">
      {version && <p className="text-muted-foreground">Các lớp đang dùng “{version.title}” giữ bản cũ cho tới khi bạn bấm cập nhật ở từng lớp.</p>}
      <Uploader max={version ? 1 : 20} onChange={(all, more) => { setFiles(all); setBusy(more); }} />
      <ErrorBox error={error} />
      <div className="flex justify-end gap-2">
        <Button disabled={pending || busy || !files.length} onClick={async () => { if (await save()) { setDirty(false); onClose(); } }}>
          {pending ? "Đang lưu…" : busy ? "Đang gửi tệp…" : version ? "Đăng bản mới" : files.length > 1 ? `Thêm ${files.length} tệp vào kho` : "Thêm vào kho"}
        </Button>
      </div>
    </div>
  );
}

type Form = { title: string; url: string; description: string; source: string; subjectCode: string; levelCode: string; topicId: string; tags: string };
const formOf = (i: LibraryItem | null): Form => ({ title: i?.title ?? "", url: i?.version?.url ?? "", description: i?.description ?? "", source: i?.source ?? "", subjectCode: i?.subjectCode ?? "", levelCode: i?.levelCode ?? "",
  topicId: i?.topicId ?? "", tags: i?.tags.join(", ") ?? "" });
const tagsOf = (text: string) => text.split(",").map((t) => t.trim()).filter(Boolean);

/** item null: a new link. */
export function ItemDialog({ open, onClose, item, folder, onDone }: { open: boolean; onClose: () => void; item: LibraryItem | null; folder: string | null; onDone: () => Promise<void> }) {
  const link = !item || item.kind === "LINK";
  const [id, setId] = useState(() => crypto.randomUUID());
  return (
    <EditDialog<Form> title={item ? "Sửa thông tin" : "Thêm liên kết"} open={open} onClose={onClose} start={formOf(item)} submit={item ? undefined : "Thêm vào kho"}
      check={(f) => ({ title: f.title.trim() ? "" : "Nhập tên", url: link ? linkError(f.url) : "", tags: tagsOf(f.tags).length > 10 ? "Tối đa 10 thẻ" : tagsOf(f.tags).some((t) => t.length > 30) ? "Mỗi thẻ tối đa 30 ký tự" : "",
        levelCode: !!f.subjectCode === !!f.levelCode ? "" : "Chọn cả môn và cấp" })}
      save={async (f) => {
        const about = { title: f.title.trim(), description: f.description.trim(), source: f.source.trim(), topicId: f.topicId || null, tags: tagsOf(f.tags) };
        if (!item) await api("/v1/coursework/library/items", { method: "POST", body: { ...about, id, kind: "LINK", folderId: folder, url: f.url.trim(), subjectCode: f.subjectCode || null, levelCode: f.levelCode || null } });
        else {
          // The address first: it counts as a version, and the details would then no longer be of the item shown.
          const now = link && f.url.trim() !== item.version?.url ? await api<LibraryItem>(`/v1/coursework/library/items/${item.id}/versions`, { method: "POST", body: { url: f.url.trim() } }) : item;
          await api(`/v1/coursework/library/items/${item.id}`, { method: "PATCH", body: { ...about, revision: now.revision, subjectCode: f.subjectCode, levelCode: f.levelCode } });
        }
        setId(crypto.randomUUID());
        await onDone();
      }}>
      {(editing) => (
        <>
          <EditField editing={editing} name="title" label="Tên" required max={160} />
          {link && <EditField editing={editing} name="url" label="Liên kết" required max={2000} type="url" placeholder="https://" hint="Lumi chỉ lưu địa chỉ, không kiểm tra nội dung trang." />}
          <Classify editing={editing} />
          <EditField editing={editing} name="tags" label="Thẻ" hint="Cách nhau bằng dấu phẩy" />
          <EditField editing={editing} name="description" label="Mô tả" max={1000} multiline />
          <EditField editing={editing} name="source" label="Nguồn" max={300} hint="Ví dụ: Sách giáo khoa Toán 9, trang 24" />
        </>
      )}
    </EditDialog>
  );
}

function Classify({ editing }: { editing: Editing<Form> }) {
  const { catalog } = useCatalog();
  const { form, set } = editing;
  const topics = useTopics(form.subjectCode, form.levelCode);
  return (
    <div className="grid gap-4 sm:grid-cols-2">
      <EditField editing={editing} name="subjectCode" label="Môn">
        {(c) => <NativeSelect {...c} value={form.subjectCode} onChange={(e) => set({ subjectCode: e.target.value, topicId: "" })}><option value="">Không chọn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect>}
      </EditField>
      <EditField editing={editing} name="levelCode" label="Cấp">
        {(c) => <NativeSelect {...c} value={form.levelCode} onChange={(e) => set({ levelCode: e.target.value, topicId: "" })}><option value="">Không chọn</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}</NativeSelect>}
      </EditField>
      {!!topics.data?.length && (
        <EditField editing={editing} name="topicId" label="Chủ đề">
          {(c) => <NativeSelect {...c} value={form.topicId} onChange={(e) => set({ topicId: e.target.value })}><option value="">Không chọn</option>{topics.data!.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}</NativeSelect>}
        </EditField>
      )}
    </div>
  );
}

/** Name of a new folder, or of an old one. */
export function FolderDialog({ open, onClose, folder, parent, onDone }: { open: boolean; onClose: () => void; folder: LibraryFolder | null; parent: string | null; onDone: () => Promise<void> }) {
  return (
    <EditDialog title={folder ? "Đổi tên thư mục" : "Thư mục mới"} open={open} onClose={onClose} start={{ name: folder?.name ?? "" }} submit={folder ? undefined : "Tạo thư mục"} check={(f) => ({ name: f.name.trim() ? "" : "Nhập tên thư mục" })}
      save={async (f) => {
        if (folder) await api(`/v1/coursework/library/folders/${folder.id}`, { method: "PATCH", body: { name: f.name.trim() } });
        else await api("/v1/coursework/library/folders", { method: "POST", body: { id: crypto.randomUUID(), name: f.name.trim(), parentId: parent } });
        await onDone();
      }}>
      {(editing) => <EditField editing={editing} name="name" label="Tên thư mục" required max={100} />}
    </EditDialog>
  );
}

/** path: "items/…" or "folders/…". */
export function MoveDialog({ path, title, from, folders, without, onClose, onDone }: { path: string | null; title: string; from: string | null; folders: LibraryFolder[]; without?: string; onClose: () => void; onDone: () => Promise<void> }) {
  return (
    <EditDialog title={`Chuyển “${title}”`} open={path !== null} onClose={onClose} start={{ folder: from ?? "" }} submit="Chuyển"
      save={async (f) => { await api(`/v1/coursework/library/${path}/move`, { method: "POST", body: { folderId: f.folder || null } }); await onDone(); }}>
      {(editing) => <EditField editing={editing} name="folder" label="Tới thư mục" required>{(c) => <FolderSelect id={c.id} folders={folders} without={without} value={editing.form.folder} onChange={(folder) => editing.set({ folder })} />}</EditField>}
    </EditDialog>
  );
}

/** Says who still uses an item before it goes to the bin. */
export function TrashDialog({ item, onClose, onDone }: { item: LibraryItem | null; onClose: () => void; onDone: () => Promise<void> }) {
  const uses = useLoad<{ classes: number; lessons: number; homework: number }>(item && `/v1/coursework/library/items/${item.id}/uses`);
  const { pending, error, run } = useAction();
  const used = uses.data && [[uses.data.classes, "lớp"], [uses.data.lessons, "giáo án"], [uses.data.homework, "bài tập"]].filter(([n]) => Number(n) > 0).map(([n, what]) => `${n} ${what}`).join(", ");
  return (
    <ConfirmModal title="Bỏ vào thùng rác?" action="Bỏ vào thùng rác" variant="destructive" open={!!item} pending={pending} error={error} onClose={onClose}
      onConfirm={async () => { if (await run(async () => { await api(`/v1/coursework/library/items/${item!.id}`, { method: "DELETE" }); await onDone(); })) onClose(); }}>
      <p className="wrap-anywhere">“{item?.title}” ở trong thùng rác 30 ngày rồi bị xóa hẳn. Trong thời gian đó bạn khôi phục được.</p>
      {used && <p className="rounded-lg bg-warning-soft px-3 py-2 text-warning">Đang dùng ở {used}. Những nơi đó vẫn giữ tệp của mình.</p>}
    </ConfirmModal>
  );
}

/** The last step: cannot be undone. */
export function PurgeDialog({ path, title, onClose, onDone }: { path: string | null; title: string; onClose: () => void; onDone: () => Promise<void> }) {
  const { pending, error, run } = useAction();
  return (
    <ConfirmModal title="Xóa hẳn?" action="Xóa hẳn" variant="destructive" open={path !== null} pending={pending} error={error} onClose={onClose}
      onConfirm={async () => { if (await run(async () => { await api(`/v1/coursework/library/${path}/purge`, { method: "POST" }); await onDone(); })) onClose(); }}>
      <p className="wrap-anywhere">“{title}” bị xóa khỏi kho và không khôi phục được. Lớp nào đang dùng vẫn giữ tệp của mình.</p>
    </ConfirmModal>
  );
}

