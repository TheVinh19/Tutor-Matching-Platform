"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useDeferredValue, useState } from "react";
import { BookOpenText, CopyPlus, FilePlus2, FileText, Folder, FolderInput, FolderPlus, Image as Picture, Link2, NotebookPen, Pencil, RotateCcw, Send, Share2, Star, Trash2, Upload, type LucideIcon } from "lucide-react";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle, TabBar, useAction } from "@/components/common";
import { RowMenu } from "@/components/row-menu";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ITEM_KIND } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useKeptText } from "@/hooks/use-kept-text";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { api, fmtDate } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { ItemKind, LessonPlan, LibraryFolder, LibraryItem, LibraryPage, StorageUse } from "@/types/api";
import { fmtSize, hostOf } from "../files/files";
import { Viewer } from "../files/viewer";
import { ShareDialog } from "../materials/share-dialog";
import { pathOf } from "./folders";
import { FolderDialog, ItemDialog, MoveDialog, PurgeDialog, TrashDialog, UploadDialog } from "./item-dialogs";

const PAGE = 40;
const isUuid = (v: string) => /^[0-9a-f-]{36}$/.test(v);
const TABS = [["kho", "Trong kho"], ["thung-rac", "Thùng rác"]] as const;
const KINDS = ["DOC", "LINK", "LESSON", "HOMEWORK"] as const;
const SORTS = [["updated", "Mới sửa"], ["name", "Tên A–Z"], ["size", "Dung lượng"]] as const;

export const iconOf = (i: { kind: ItemKind; version?: LibraryItem["version"] }): LucideIcon =>
  i.kind === "LINK" ? Link2 : i.kind === "LESSON" ? BookOpenText : i.kind === "HOMEWORK" ? NotebookPen : i.version?.file?.mime.startsWith("image/") ? Picture : FileText;
export const EMPTY_LESSON: LessonPlan = { goals: [], preparation: "", activities: [], examples: "", practice: "", homeworkItemId: null, answers: "", privateNotes: "", attachments: [] };

export function LibraryView() {
  const [tab, setTab] = useUrlState<(typeof TABS)[number][0]>("muc", "kho", (v) => TABS.some(([t]) => t === v));
  const [saved, setSaved] = useState(0); // asks for the space left again
  const changed = () => setSaved((n) => n + 1);
  return (
    <>
      <PageTitle title="Kho học liệu" description="Tài liệu, liên kết, giáo án và bài tập mẫu của riêng bạn. Học sinh chỉ thấy phần bạn chia sẻ vào lớp."><StorageBar key={saved} /></PageTitle>
      <TabBar tabs={TABS} value={tab} onChange={setTab} />
      {tab === "kho" ? <Shelf onSaved={changed} /> : <Bin onSaved={changed} />}
    </>
  );
}

function StorageBar() {
  const { data } = useLoad<StorageUse>("/v1/coursework/storage");
  if (!data) return null;
  const part = data.maxBytes ? data.usedBytes / data.maxBytes : 1;
  return (
    <div className="grid w-60 gap-1 text-xs text-muted-foreground">
      <span>Đã dùng {fmtSize(data.usedBytes)} / {fmtSize(data.maxBytes)}</span>
      <div className="h-1.5 overflow-hidden rounded-full bg-border"><div className={cn("h-full", part > 0.9 ? "bg-destructive" : "bg-primary")} style={{ width: `${Math.min(100, part * 100)}%` }} /></div>
      {part > 0.9 && <span className="text-destructive">Sắp hết chỗ. Hãy xóa hẳn tệp không cần trong thùng rác.</span>}
    </div>
  );
}

type Dialog = { what: "upload" | "link" | "folder" } | { what: "edit" | "version" | "move" | "trash" | "share"; item: LibraryItem } | { what: "rename" | "moveFolder" | "trashFolder"; folder: LibraryFolder };

function Shelf({ onSaved }: { onSaved: () => void }) {
  const router = useRouter();
  const { catalog, subjectLevel } = useCatalog();
  const [inFolder, setFolder] = useUrlState<string>("thu-muc", "", isUuid, true);
  const [kind, setKind] = useUrlState<string>("loai", "", (v) => (KINDS as readonly string[]).includes(v));
  const [subject, setSubject] = useUrlState<string>("mon", "", (v) => /^[A-Z0-9_]+$/.test(v));
  const [sort, setSort] = useUrlState<string>("sap-xep", "updated", (v) => SORTS.some(([s]) => s === v));
  const [star, setStar] = useUrlState<string>("dau-sao", "", (v) => v === "1");
  const [text, setText] = useKeptText("library");
  const typed = useDeferredValue(text.trim());
  const [page, setPage] = useState(0);
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const [viewing, setViewing] = useState<number | null>(null);
  const { toast, say } = useToast();
  const act = useAction();

  const folders = useLoad<LibraryFolder[]>("/v1/coursework/library/folders");
  const folder = folders.data?.find((f) => f.id === inFolder) ?? null;
  const searching = !!(typed || kind || subject || star);
  const query = new URLSearchParams({ sort, page: String(page), ...(searching ? {} : { folder: inFolder || "top" }), ...(typed && { q: typed }), ...(kind && { kind }), ...(subject && { subject }), ...(star && { starred: "true" }) });
  const items = useLoad<LibraryPage>(`/v1/coursework/library?${query}`);
  const reload = async () => { await Promise.all([items.reload(), folders.reload()]); };
  const filter = (set: () => void) => { set(); setPage(0); };
  const clear = () => filter(() => { setText(""); setKind(""); setSubject(""); setStar(""); });
  const close = () => setDialog(null);
  const done = (words: string) => async () => { await reload(); onSaved(); say(words); };

  const files = (items.data?.items ?? []).flatMap((i) => (i.version?.file ? [{ file: i.version.file, title: i.title }] : []));
  const newLesson = (from?: LibraryItem) => act.run(async () => {
    const made = await api<LibraryItem>("/v1/coursework/library/items", { method: "POST", body: { id: crypto.randomUUID(), kind: "LESSON", folderId: from ? from.folderId : inFolder || null, title: from ? `Giáo án ${from.title}`.slice(0, 160) : "Giáo án chưa đặt tên",
      subjectCode: from?.subjectCode ?? null, levelCode: from?.levelCode ?? null, content: { ...EMPTY_LESSON, attachments: from ? [from.id] : [] } } });
    router.push(`/tutor/library/lessons/${made.id}`);
  });
  const below = (folders.data ?? []).filter((f) => f.parentId === (inFolder || null));
  const at = dialog && "item" in dialog ? dialog.item : null;
  const on = dialog && "folder" in dialog ? dialog.folder : null;

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {toast}
      <div className="flex flex-wrap gap-2">
        <Button onClick={() => setDialog({ what: "upload" })}><Upload aria-hidden /> Tải tệp lên</Button>
        <Button variant="outline" onClick={() => setDialog({ what: "link" })}><Link2 aria-hidden /> Thêm liên kết</Button>
        <Button variant="outline" disabled={act.pending} onClick={() => void newLesson()}><BookOpenText aria-hidden /> Soạn giáo án</Button>
        <Button variant="outline" onClick={() => router.push(`/tutor/library/homework/new${inFolder ? `?thu-muc=${inFolder}` : ""}`)}><NotebookPen aria-hidden /> Soạn bài tập</Button>
        <Button variant="outline" onClick={() => setDialog({ what: "folder" })}><FolderPlus aria-hidden /> Thư mục mới</Button>
      </div>
      <div className="flex flex-wrap gap-2">
        <Input type="search" aria-label="Tìm trong kho" placeholder="Tìm theo tên hoặc thẻ" maxLength={100} className="w-auto min-w-0 flex-1 basis-64" value={text} onChange={(e) => filter(() => setText(e.target.value))} />
        <NativeSelect aria-label="Loại" className="w-auto" value={kind} onChange={(e) => filter(() => setKind(e.target.value))}><option value="">Mọi loại</option>{KINDS.map((k) => <option key={k} value={k}>{ITEM_KIND[k]}</option>)}</NativeSelect>
        <NativeSelect aria-label="Môn" className="w-auto" value={subject} onChange={(e) => filter(() => setSubject(e.target.value))}><option value="">Mọi môn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect>
        <NativeSelect aria-label="Sắp xếp" className="w-auto" value={sort} onChange={(e) => filter(() => setSort(e.target.value))}>{SORTS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</NativeSelect>
        <Button variant={star ? "default" : "outline"} aria-pressed={!!star} onClick={() => filter(() => setStar(star ? "" : "1"))}><Star aria-hidden /> Có dấu sao</Button>
      </div>
      <ErrorBox error={act.error} />
      {searching ? (
        <p className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground" aria-live="polite">{items.data ? `${items.data.total} kết quả trong cả kho` : "Đang tìm…"}<Button size="sm" variant="ghost" onClick={clear}>Xóa bộ lọc</Button></p>
      ) : (
        <nav aria-label="Thư mục" className="flex flex-wrap items-center gap-x-1 text-sm">
          <button type="button" className="max-md:tap rounded px-1 hover:underline" onClick={() => filter(() => setFolder(""))}>Kho</button>
          {pathOf(folders.data ?? [], inFolder || null).map((f) => <span key={f.id} className="wrap-anywhere">/ <button type="button" aria-current={f.id === inFolder || undefined} className="max-md:tap rounded px-1 font-medium hover:underline" onClick={() => filter(() => setFolder(f.id))}>{f.name}</button></span>)}
        </nav>
      )}
      <ErrorBox error={folders.error} onRetry={folders.reload} />
      {!searching && below.length > 0 && (
        <ul className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
          {below.map((f) => (
            <li key={f.id} className="flex items-center gap-1 rounded-xl border bg-white pl-3">
              <button type="button" onClick={() => filter(() => setFolder(f.id))} className="flex min-h-12 min-w-0 flex-1 items-center gap-2 text-left text-sm font-medium hover:underline focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
                <Folder className="size-5 shrink-0 text-primary" aria-hidden /><span className="min-w-0 wrap-anywhere">{f.name}</span>{f.starred && <Star className="size-4 shrink-0 fill-highlight text-highlight" aria-label="Có dấu sao" />}<span className="text-xs font-normal text-muted-foreground">{f.items}</span>
              </button>
              <RowMenu label={`thư mục ${f.name}`} actions={[
                { label: "Đổi tên", icon: Pencil, run: () => setDialog({ what: "rename", folder: f }) },
                { label: f.starred ? "Bỏ dấu sao" : "Gắn dấu sao", icon: Star, run: () => void act.run(async () => { await api(`/v1/coursework/library/folders/${f.id}`, { method: "PATCH", body: { starred: !f.starred } }); await folders.reload(); }) },
                { label: "Chuyển chỗ", icon: FolderInput, run: () => setDialog({ what: "moveFolder", folder: f }) },
                { label: "Bỏ vào thùng rác", icon: Trash2, danger: true, run: () => void act.run(async () => { await api(`/v1/coursework/library/folders/${f.id}`, { method: "DELETE" }); await done("Đã bỏ thư mục vào thùng rác")(); }) },
              ]} />
            </li>
          ))}
        </ul>
      )}
      {items.error ? <ErrorBox error={items.error} onRetry={items.reload} /> : !items.data ? <Loading className="h-48" /> : !items.data.items.length ? (
        (searching || !below.length) && <Empty>{searching ? "Không có mục nào khớp." : folder ? "Thư mục này còn trống." : "Kho còn trống. Tải tệp đầu tiên lên để dùng lại cho nhiều lớp."}</Empty>
      ) : (
        <ul className={cn("grid gap-px overflow-hidden rounded-xl border bg-border", items.loading && "opacity-60")}>
          {items.data.items.map((i) => {
            const Icon = iconOf(i);
            const name = <><Icon className="size-5 shrink-0 text-muted-foreground" aria-hidden /><span className="grid min-w-0"><span className="font-medium wrap-anywhere">{i.title}</span>
              <span className="text-xs text-muted-foreground wrap-anywhere">{[ITEM_KIND[i.kind], i.subjectCode && i.levelCode ? subjectLevel({ subjectCode: i.subjectCode, levelCode: i.levelCode }) : null, i.version?.url ? hostOf(i.version.url) : null,
                i.size ? fmtSize(i.size) : null, i.version && i.version.no > 1 ? `bản ${i.version.no}` : null, `sửa ${fmtDate(i.updatedAt)}`, ...i.tags.map((t) => `#${t}`)].filter(Boolean).join(" · ")}</span></span></>;
            const open = "flex min-h-14 min-w-0 flex-1 items-center gap-3 py-2 text-left text-sm outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";
            return (
              <li key={i.id} className="flex items-center gap-1 bg-white pr-1 pl-3">
                {i.kind === "LINK" ? <a href={i.version!.url!} target="_blank" rel="noopener noreferrer" className={open}>{name}</a>
                  : i.kind === "DOC" ? <button type="button" className={open} onClick={() => setViewing(files.findIndex((f) => f.file.id === i.version?.file?.id))}>{name}</button>
                    : <Link href={`/tutor/library/${i.kind === "HOMEWORK" ? "homework" : "lessons"}/${i.id}`} className={open}>{name}</Link>}
                <button type="button" aria-pressed={i.starred} aria-label={`Dấu sao cho ${i.title}`} className="flex size-9 shrink-0 items-center justify-center rounded-lg hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
                  onClick={() => void act.run(async () => { await api(`/v1/coursework/library/items/${i.id}`, { method: "PATCH", body: { revision: i.revision, starred: !i.starred } }); await items.reload(); })}>
                  <Star className={cn("size-4", i.starred ? "fill-highlight text-highlight" : "text-muted-foreground")} aria-hidden />
                </button>
                <RowMenu label={i.title} actions={[
                  i.version && { label: "Chia sẻ vào lớp", icon: Share2, run: () => setDialog({ what: "share", item: i }) },
                  i.version && { label: "Soạn giáo án từ mục này", icon: BookOpenText, run: () => void newLesson(i) },
                  i.kind === "HOMEWORK" && { label: "Giao cho lớp", icon: Send, run: () => router.push(`/tutor/homework/new?mau=${i.id}`) },
                  { label: "Sửa thông tin", icon: Pencil, run: () => setDialog({ what: "edit", item: i }) },
                  i.kind === "DOC" && { label: "Đăng bản mới", icon: FilePlus2, run: () => setDialog({ what: "version", item: i }) },
                  { label: "Chuyển thư mục", icon: FolderInput, run: () => setDialog({ what: "move", item: i }) },
                  { label: "Tạo bản sao", icon: CopyPlus, run: () => void act.run(async () => { await api(`/v1/coursework/library/items/${i.id}/copy`, { method: "POST", body: { id: crypto.randomUUID() } }); await done("Đã tạo bản sao")(); }) },
                  { label: "Bỏ vào thùng rác", icon: Trash2, danger: true, run: () => setDialog({ what: "trash", item: i }) },
                ]} />
              </li>
            );
          })}
        </ul>
      )}
      <Pager page={page} total={items.data?.total ?? 0} onPage={setPage} />
      <Viewer files={files} index={viewing === -1 ? null : viewing} onIndex={setViewing} />
      <UploadDialog open={dialog?.what === "upload" || dialog?.what === "version"} version={dialog?.what === "version" ? dialog.item : undefined} folder={inFolder || null} onClose={close} onDone={done("Đã lưu vào kho")} />
      <ItemDialog key={at?.id ?? "new"} open={dialog?.what === "link" || dialog?.what === "edit"} item={dialog?.what === "edit" ? dialog.item : null} folder={inFolder || null} onClose={close} onDone={done("Đã lưu")} />
      <FolderDialog key={on?.id ?? "new-folder"} open={dialog?.what === "folder" || dialog?.what === "rename"} folder={dialog?.what === "rename" ? dialog.folder : null} parent={inFolder || null} onClose={close} onDone={reload} />
      <MoveDialog key={`move${at?.id ?? on?.id ?? ""}`} path={dialog?.what === "move" ? `items/${at!.id}` : dialog?.what === "moveFolder" ? `folders/${on!.id}` : null} title={at?.title ?? on?.name ?? ""} from={at ? at.folderId : on?.parentId ?? null}
        folders={folders.data ?? []} without={on?.id} onClose={close} onDone={done("Đã chuyển")} />
      <TrashDialog item={dialog?.what === "trash" ? dialog.item : null} onClose={close} onDone={done("Đã bỏ vào thùng rác")} />
      <ShareDialog items={dialog?.what === "share" ? [dialog.item] : null} onClose={close} onDone={async (n) => say(`Đã chia sẻ vào ${n} lớp`)} />
    </div>
  );
}

function Pager({ page, total, onPage }: { page: number; total: number; onPage: (page: number) => void }) {
  if (total <= PAGE && page === 0) return null;
  return (
    <div className="flex flex-wrap items-center justify-center gap-3 text-sm">
      <Button size="sm" variant="outline" disabled={page === 0} onClick={() => onPage(page - 1)}>Trang trước</Button>
      <span className="text-muted-foreground tabular-nums">{page + 1}/{Math.max(1, Math.ceil(total / PAGE))}</span>
      <Button size="sm" variant="outline" disabled={(page + 1) * PAGE >= total} onClick={() => onPage(page + 1)}>Trang sau</Button>
    </div>
  );
}

const goneOn = (deletedAt: string) => fmtDate(new Date(Date.parse(deletedAt) + 30 * 86_400_000).toISOString());

function Bin({ onSaved }: { onSaved: () => void }) {
  const [page, setPage] = useState(0);
  const folders = useLoad<LibraryFolder[]>("/v1/coursework/library/folders?trash=true");
  const items = useLoad<LibraryPage>(`/v1/coursework/library?trash=true&page=${page}`);
  const [purging, setPurging] = useState<{ path: string; title: string } | null>(null);
  const { toast, say } = useToast();
  const { pending, error, run } = useAction();
  const reload = async () => { await Promise.all([folders.reload(), items.reload()]); };
  if (folders.error ?? items.error) return <ErrorBox error={folders.error ?? items.error} onRetry={() => void reload()} />;
  if (!folders.data || !items.data) return <Loading className="h-48" />;
  const rows = [...folders.data.map((f) => ({ path: `folders/${f.id}`, title: f.name, about: `Thư mục, ${f.items} mục`, at: f.deletedAt!, icon: Folder })),
    ...items.data.items.map((i) => ({ path: `items/${i.id}`, title: i.title, about: [ITEM_KIND[i.kind], i.size ? fmtSize(i.size) : null].filter(Boolean).join(" · "), at: i.deletedAt!, icon: iconOf(i) }))];
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {toast}
      <ErrorBox error={error} />
      {!rows.length ? <Empty>Thùng rác trống.</Empty> : (
        <ul className="grid gap-px overflow-hidden rounded-xl border bg-border">
          {rows.map(({ path, title, about, at, icon: Icon }) => (
            <li key={path} className="flex flex-wrap items-center gap-2 bg-white px-3 py-2 text-sm">
              <Icon className="size-5 shrink-0 text-muted-foreground" aria-hidden />
              <span className="grid min-w-0 flex-1 basis-48"><span className="font-medium wrap-anywhere">{title}</span><span className="text-xs text-muted-foreground">{about} · xóa hẳn ngày {goneOn(at)}</span></span>
              <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(async () => { await api(`/v1/coursework/library/${path}/restore`, { method: "POST" }); await reload(); say("Đã khôi phục"); })}><RotateCcw aria-hidden /> Khôi phục</Button>
              <Button size="sm" variant="ghost" className="text-destructive" onClick={() => setPurging({ path, title })}>Xóa hẳn</Button>
            </li>
          ))}
        </ul>
      )}
      <Pager page={page} total={items.data.total} onPage={setPage} />
      <PurgeDialog path={purging?.path ?? null} title={purging?.title ?? ""} onClose={() => setPurging(null)} onDone={async () => { await reload(); onSaved(); }} />
    </div>
  );
}
