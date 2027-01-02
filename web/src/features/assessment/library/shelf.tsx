"use client";
import { useDeferredValue, useState } from "react";
import Link from "next/link";
import { CopyPlus, FolderInput, FolderPlus, RotateCcw, Star, Trash2 } from "lucide-react";
import { Empty, ErrorBox, Loading, NativeSelect, Pager, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { EditDialog, EditField } from "@/components/edit-dialog";
import { RowMenu, type RowAction } from "@/components/row-menu";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { topicLabel, useTopics } from "@/features/assessment/topics";
import { FolderList, FolderPath } from "@/features/coursework/library/folder-list";
import { FolderDialog, FolderSelect } from "@/features/coursework/library/item-dialogs";
import { useCatalog } from "@/features/tutors/catalog";
import { useKeptText } from "@/hooks/use-kept-text";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { api, fmtDate } from "@/lib/api";
import { isUuid } from "@/lib/url-state";
import { cn } from "@/lib/utils";
import type { Kept, LibraryFolder, Page } from "@/types/api";

const SIZE = 20;
const CODE = /^[A-Z0-9_]+$/;
const BIN = "TRASH";

export const useFolders = () => useLoad<LibraryFolder[]>("/v1/coursework/library/folders");
export const tagsOf = (text: string) => [...new Set(text.split(",").map((t) => t.trim()).filter(Boolean))];
export const tagsError = (text: string) => (tagsOf(text).length > 10 ? "Tối đa 10 nhãn" : tagsOf(text).some((t) => t.length > 30) ? "Mỗi nhãn tối đa 30 ký tự" : "");

/** What a list of the library gives to each of its rows. */
export type Row = { bin: boolean; /** The folder that is open. */ folder: string | null; /** "•••", with more actions first. */ menu: (more?: RowAction[]) => React.ReactNode; star: React.ReactNode; reload: () => Promise<void>; say: (words: string) => void };

/**
 * The tutor's exams or questions, in the same folders as the learning materials: looked for in all of them, or read folder by folder.
 * path: the endpoint of the list; what: "đề" or "câu hỏi"; states: more choices beside what is in use and the bin.
 */
export function Shelf<T extends Kept>({ path, list = path, what, name, states = [], tools, empty, purged, children }: {
  path: string; list?: string; what: string; name: (item: T) => string; states?: [string, string][]; tools: (folder: string | null, reload: (words: string) => Promise<void>) => React.ReactNode; empty: string;
  /** What stays when an item is gone for good. */ purged: string; children: (item: T, row: Row) => React.ReactNode;
}) {
  const { catalog } = useCatalog();
  const [inFolder, setFolder] = useUrlState<string>("thu-muc", "", isUuid, true);
  const [subject, setSubject] = useUrlState<string>("mon", "", (v) => CODE.test(v));
  const [level, setLevel] = useUrlState<string>("cap", "", (v) => CODE.test(v));
  const [topicId, setTopic] = useUrlState<string>("chu-de", "", isUuid);
  const [difficulty, setDifficulty] = useUrlState<string>("do-kho", "", (v) => /^[123]$/.test(v));
  const [star, setStar] = useUrlState<string>("dau-sao", "", (v) => v === "1");
  const [state, setState] = useUrlState<string>("trang-thai", "", (v) => v === BIN || states.some(([s]) => s === v));
  const [text, setText] = useKeptText(path);
  const typed = useDeferredValue(text.trim());
  const [page, setPage] = useState(0);
  const [dialog, setDialog] = useState<{ what: "place" | "purge" | "folder"; item?: T } | null>(null);
  const topics = useTopics(subject, level).data ?? [];
  const { toast, say } = useToast();
  const act = useAction();

  const bin = state === BIN;
  const folders = useFolders();
  const searching = !!(typed || subject || level || topicId || difficulty || star || state);
  const query = new URLSearchParams(Object.entries({ size: String(SIZE), page: String(page), folderId: searching ? "" : inFolder || "top", q: typed, subject, level, topicId, difficulty, starred: star && "true", trash: bin ? "true" : "", status: bin ? "" : state }).filter(([, v]) => v));
  const items = useLoad<Page<T>>(`${list}?${query}`);
  const reload = async () => { await Promise.all([items.reload(), folders.reload()]); };
  const done = async (words: string) => { await reload(); say(words); };
  const filter = (set: () => void) => { set(); setPage(0); };
  const clear = () => filter(() => { setText(""); setSubject(""); setLevel(""); setTopic(""); setDifficulty(""); setStar(""); setState(""); });
  const close = () => setDialog(null);
  const send = (item: T, call: { method: string; path?: string; body?: object }, words: string) => void act.run(async () => { await api(`${path}/${item.id}${call.path ?? ""}`, call); await done(words); });
  const at = dialog?.item;

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {toast}
      <div className="flex flex-wrap gap-2">
        {tools(inFolder || null, done)}
        <Button variant="outline" onClick={() => setDialog({ what: "folder" })}><FolderPlus aria-hidden /> Thư mục mới</Button>
      </div>
      <div className="flex flex-wrap gap-2">
        <Input type="search" aria-label={`Tìm ${what}`} placeholder="Tìm theo nội dung hoặc nhãn" maxLength={100} className="w-auto min-w-0 flex-1 basis-64" value={text} onChange={(e) => filter(() => setText(e.target.value))} />
        <NativeSelect aria-label="Môn" className="w-auto" value={subject} onChange={(e) => filter(() => { setSubject(e.target.value); setTopic(""); })}><option value="">Mọi môn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect>
        <NativeSelect aria-label="Cấp" className="w-auto" value={level} onChange={(e) => filter(() => { setLevel(e.target.value); setTopic(""); })}><option value="">Mọi cấp</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}</NativeSelect>
        {topics.length > 0 && <NativeSelect aria-label="Chủ đề" className="w-auto max-w-56" value={topicId} onChange={(e) => filter(() => setTopic(e.target.value))}><option value="">Mọi chủ đề</option>{topics.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}</NativeSelect>}
        <NativeSelect aria-label="Độ khó" className="w-auto" value={difficulty} onChange={(e) => filter(() => setDifficulty(e.target.value))}><option value="">Mọi độ khó</option>{[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}</NativeSelect>
        <NativeSelect aria-label="Trạng thái" className="w-auto" value={state} onChange={(e) => filter(() => setState(e.target.value))}><option value="">Đang dùng</option>{states.map(([v, l]) => <option key={v} value={v}>{l}</option>)}<option value={BIN}>Thùng rác</option></NativeSelect>
        <Button variant={star ? "default" : "outline"} aria-pressed={!!star} onClick={() => filter(() => setStar(star ? "" : "1"))}><Star aria-hidden /> Có dấu sao</Button>
      </div>
      {!dialog && <ErrorBox error={act.error} />}
      {searching ? (
        <p className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground" aria-live="polite">{items.data ? `${items.data.total} kết quả trong ${bin ? "thùng rác" : "cả kho"}` : "Đang tìm…"}<Button size="sm" variant="ghost" onClick={clear}>Xóa bộ lọc</Button></p>
      ) : <FolderPath top="Kho" folders={folders.data ?? []} at={inFolder || null} onOpen={(id) => filter(() => setFolder(id))} />}
      {bin && <p className="text-sm text-muted-foreground">Mục trong thùng rác bị xóa hẳn sau 30 ngày. Thư mục đã xóa nằm ở <Link href="/tutor/library?muc=thung-rac" className="text-primary hover:underline">thùng rác của Kho học liệu</Link>.</p>}
      <ErrorBox error={folders.error} onRetry={folders.reload} />
      {!searching && <FolderList folders={folders.data ?? []} parent={inFolder || null} onOpen={(id) => filter(() => setFolder(id))} onChanged={done} />}
      {items.error ? <ErrorBox error={items.error} onRetry={items.reload} /> : !items.data ? <Loading className="h-48" /> : !items.data.items.length ? <Empty>{bin ? "Thùng rác trống." : searching ? `Không có ${what} nào khớp.` : inFolder ? `Thư mục này chưa có ${what} nào.` : empty}</Empty> : (
        <ul className={cn("grid gap-2", items.loading && "opacity-60")}>
          {items.data.items.map((i) => { const gone = i.deletedAt !== null; return ( // not bin: until the bin has loaded, the list still holds what is in use
            <li key={i.id} className="rounded-xl border bg-white p-3 text-sm">
              {children(i, {
                bin: gone, folder: inFolder || null, reload, say,
                star: !gone && (
                  <button type="button" aria-pressed={i.starred} aria-label={`Dấu sao cho ${name(i)}`} className="flex size-9 shrink-0 items-center justify-center rounded-lg hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
                    onClick={() => send(i, { method: "PATCH", body: { starred: !i.starred } }, i.starred ? "Đã bỏ dấu sao" : "Đã gắn dấu sao")}>
                    <Star className={cn("size-4", i.starred ? "fill-highlight text-highlight" : "text-muted-foreground")} aria-hidden />
                  </button>
                ),
                menu: (more = []) => gone ? (
                  <span className="flex flex-wrap gap-2">
                    <Button size="sm" variant="outline" disabled={act.pending} aria-label={`Lấy lại ${name(i)}`} onClick={() => send(i, { method: "POST", path: "/restore" }, "Đã lấy lại")}><RotateCcw aria-hidden /> Lấy lại</Button>
                    <Button size="sm" variant="ghost" className="text-destructive" aria-label={`Xóa hẳn ${name(i)}`} onClick={() => setDialog({ what: "purge", item: i })}>Xóa hẳn</Button>
                  </span>
                ) : <RowMenu label={name(i)} actions={[...more,
                  { label: "Tạo bản sao", icon: CopyPlus, run: () => send(i, { method: "POST", path: "/copy" }, "Đã tạo bản sao") },
                  { label: "Thư mục và nhãn", icon: FolderInput, run: () => setDialog({ what: "place", item: i }) },
                  { label: "Bỏ vào thùng rác", icon: Trash2, danger: true, run: () => send(i, { method: "DELETE" }, "Đã bỏ vào thùng rác, giữ 30 ngày") },
                ]} />,
              })}
              {(i.tags.length > 0 || i.deletedAt) && <p className="mt-1 text-xs text-muted-foreground wrap-anywhere">{[...i.tags.map((t) => `#${t}`), i.deletedAt && `xóa hẳn ngày ${fmtDate(new Date(Date.parse(i.deletedAt) + 30 * 86_400_000).toISOString())}`].filter(Boolean).join(" · ")}</p>}
            </li>
          ); })}
        </ul>
      )}
      <Pager page={page} size={SIZE} total={items.data?.total ?? 0} onPage={setPage} />
      <FolderDialog open={dialog?.what === "folder"} folder={null} parent={inFolder || null} onClose={close} onDone={() => done("Đã tạo thư mục")} />
      <EditDialog key={at?.id ?? "none"} title="Thư mục và nhãn" open={dialog?.what === "place"} onClose={close} start={{ folder: at?.folderId ?? "", tags: at?.tags.join(", ") ?? "" }} check={(f) => ({ tags: tagsError(f.tags) })}
        save={async (f) => { await api(`${path}/${at!.id}`, { method: "PATCH", body: { folderId: f.folder || "top", tags: tagsOf(f.tags) } }); await done("Đã lưu"); }}>
        {(editing) => (
          <>
            <EditField editing={editing} name="folder" label="Thư mục">{(c) => <FolderSelect id={c.id} folders={folders.data ?? []} value={editing.form.folder} onChange={(folder) => editing.set({ folder })} />}</EditField>
            <EditField editing={editing} name="tags" label="Nhãn" hint="Cách nhau bằng dấu phẩy" />
          </>
        )}
      </EditDialog>
      <ConfirmModal title="Xóa hẳn?" action="Xóa hẳn" variant="destructive" open={dialog?.what === "purge"} pending={act.pending} error={act.error} onClose={close}
        onConfirm={async () => { if (await act.run(async () => { await api(`${path}/${at!.id}/purge`, { method: "POST" }); await done("Đã xóa hẳn"); })) close(); }}>
        <p className="wrap-anywhere">{at && name(at)} bị xóa khỏi kho và không lấy lại được. {purged}</p>
      </ConfirmModal>
    </div>
  );
}
