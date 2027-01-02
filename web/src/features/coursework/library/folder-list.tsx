"use client";
import { useState } from "react";
import { Folder, FolderInput, Pencil, Star, Trash2 } from "lucide-react";
import { ErrorBox, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { RowMenu } from "@/components/row-menu";
import { api } from "@/lib/api";
import type { LibraryFolder } from "@/types/api";
import { insideOf, pathOf } from "./folders";
import { FolderDialog, MoveDialog } from "./item-dialogs";

/** Where I am; "" opens the top. */
export function FolderPath({ top, folders, at, onOpen }: { top: string; folders: LibraryFolder[]; at: string | null; onOpen: (id: string) => void }) {
  return (
    <nav aria-label="Thư mục" className="flex flex-wrap items-center gap-x-1 text-sm">
      <button type="button" className="max-md:tap rounded px-1 hover:underline" onClick={() => onOpen("")}>{top}</button>
      {pathOf(folders, at).map((f) => <span key={f.id} className="wrap-anywhere">/ <button type="button" aria-current={f.id === at || undefined} className="max-md:tap rounded px-1 font-medium hover:underline" onClick={() => onOpen(f.id)}>{f.name}</button></span>)}
    </nav>
  );
}

/** The folders in one folder. They hold learning materials, exams and questions alike, so each says what is in it. onChanged: what was done, in words. */
export function FolderList({ folders, parent, onOpen, onChanged }: { folders: LibraryFolder[]; parent: string | null; onOpen: (id: string) => void; onChanged: (words: string) => Promise<void> }) {
  const [dialog, setDialog] = useState<{ what: "rename" | "move" | "trash"; folder: LibraryFolder } | null>(null);
  const act = useAction();
  const below = folders.filter((f) => f.parentId === parent);
  const on = dialog?.folder, close = () => setDialog(null);
  return (
    <>
      {!dialog && <ErrorBox error={act.error} />}
      {below.length > 0 && (
        <ul className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
          {below.map((f) => (
            <li key={f.id} className="flex items-center gap-1 rounded-xl border bg-white pl-3">
              <button type="button" onClick={() => onOpen(f.id)} className="flex min-h-12 min-w-0 flex-1 items-center gap-2 py-1 text-left text-sm font-medium hover:underline focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
                <Folder className="size-5 shrink-0 text-primary" aria-hidden />
                <span className="grid min-w-0"><span className="wrap-anywhere">{f.name}</span><span className="text-xs font-normal text-muted-foreground">{insideOf(f)}</span></span>
                {f.starred && <Star className="size-4 shrink-0 fill-highlight text-highlight" aria-label="Có dấu sao" />}
              </button>
              <RowMenu label={`thư mục ${f.name}`} actions={[
                { label: "Đổi tên", icon: Pencil, run: () => setDialog({ what: "rename", folder: f }) },
                { label: f.starred ? "Bỏ dấu sao" : "Gắn dấu sao", icon: Star, run: () => void act.run(async () => { await api(`/v1/coursework/library/folders/${f.id}`, { method: "PATCH", body: { starred: !f.starred } }); await onChanged(f.starred ? "Đã bỏ dấu sao" : "Đã gắn dấu sao"); }) },
                { label: "Chuyển chỗ", icon: FolderInput, run: () => setDialog({ what: "move", folder: f }) },
                { label: "Bỏ vào thùng rác", icon: Trash2, danger: true, run: () => setDialog({ what: "trash", folder: f }) },
              ]} />
            </li>
          ))}
        </ul>
      )}
      <FolderDialog key={on?.id ?? "none"} open={dialog?.what === "rename"} folder={on ?? null} parent={parent} onClose={close} onDone={() => onChanged("Đã đổi tên")} />
      <MoveDialog key={`move${on?.id ?? ""}`} path={dialog?.what === "move" ? `folders/${on!.id}` : null} title={on?.name ?? ""} from={on?.parentId ?? null} folders={folders} without={on?.id} onClose={close} onDone={() => onChanged("Đã chuyển")} />
      <ConfirmModal title="Bỏ thư mục vào thùng rác?" action="Bỏ vào thùng rác" variant="destructive" open={dialog?.what === "trash"} pending={act.pending} error={act.error} onClose={close}
        onConfirm={async () => { if (await act.run(async () => { await api(`/v1/coursework/library/folders/${on!.id}`, { method: "DELETE" }); await onChanged("Đã bỏ thư mục vào thùng rác"); })) close(); }}>
        <p className="wrap-anywhere">“{on?.name}” cùng mọi tài liệu, đề, câu hỏi và thư mục bên trong ở trong thùng rác 30 ngày rồi bị xóa hẳn. Lấy lại ở Kho học liệu, mục Thùng rác.</p>
      </ConfirmModal>
    </>
  );
}
