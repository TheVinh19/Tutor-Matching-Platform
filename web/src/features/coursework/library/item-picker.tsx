"use client";
import { useDeferredValue, useState } from "react";
import { Empty, ErrorBox, Loading, NativeSelect, TabBar, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ITEM_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { ItemKind, LibraryItem, LibraryPage, StoredFile } from "@/types/api";
import { fmtSize } from "../files/files";
import { Uploader } from "../files/uploader";

type Props = {
  title: string; /** More than one: the person chooses between them. */ kinds: ItemKind[]; /** false: one click picks it. */ many?: boolean; /** Files sent here may stay out of the library. */ classOnly?: boolean;
  action?: string; onPick: (items: LibraryItem[]) => void;
};

/** Takes items of the library, or files sent on the spot. */
export function ItemPicker({ open, onClose, ...rest }: Props & { open: boolean; onClose: () => void }) {
  return <GuardedModal title={rest.title} open={open} onClose={onClose}>{(setDirty) => <Picker {...rest} setDirty={setDirty} onClose={onClose} />}</GuardedModal>;
}

function Picker({ kinds, many = true, classOnly, action = "Chọn", onPick, onClose, setDirty }: Props & { onClose: () => void; setDirty: (dirty: boolean) => void }) {
  const [tab, setTab] = useState<"kho" | "tai-len">("kho");
  const [chosen, setChosen] = useState<LibraryItem[]>([]);
  const [files, setFiles] = useState<StoredFile[]>([]);
  const [busy, setBusy] = useState(false);
  const [keep, setKeep] = useState(true);
  const { pending, error, run } = useAction();
  useUnsaved(setDirty, chosen.length + files.length > 0 || busy);
  const uploads = many && kinds.includes("DOC");
  const pick = (items: LibraryItem[]) => { setDirty(false); onPick(items); onClose(); };
  const done = () => run(async () => {
    const made: LibraryItem[] = [];
    for (const f of files) made.push(await api<LibraryItem>("/v1/coursework/library/items", { method: "POST", body: { id: f.id, kind: "DOC", title: f.name.replace(/\.[^.]+$/, "") || f.name, fileId: f.id, inLibrary: keep || !classOnly } }));
    pick([...chosen, ...made]);
  });
  const count = chosen.length + files.length;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {uploads && <TabBar tabs={[["kho", "Từ kho"], ["tai-len", "Tải tệp mới"]] as const} value={tab} onChange={setTab} />}
      <div hidden={tab !== "kho"}><Shelf kinds={kinds} many={many} chosen={chosen} onChange={(items) => (many ? setChosen(items) : pick(items))} /></div>
      {uploads && (
        <div hidden={tab !== "tai-len"} className="grid gap-3">
          <Uploader onChange={(all, more) => { setFiles(all); setBusy(more); }} />
          {classOnly && <label className="flex items-start gap-2"><input type="checkbox" className="mt-0.5 size-4 accent-primary" checked={keep} onChange={(e) => setKeep(e.target.checked)} />Lưu vào kho để dùng lại cho lớp khác</label>}
        </div>
      )}
      <ErrorBox error={error} />
      {many && (
        <div className="sticky -bottom-1 -mb-1 flex items-center justify-between gap-2 border-t bg-white pt-3 pb-1">
          <span className="text-muted-foreground">{count ? `Đã chọn ${count} mục` : "Chưa chọn mục nào"}</span>
          <Button disabled={!count || busy || pending} onClick={() => void done()}>{pending ? "Đang lưu…" : busy ? "Đang gửi tệp…" : action}</Button>
        </div>
      )}
    </div>
  );
}

function Shelf({ kinds, many, chosen, onChange }: { kinds: ItemKind[]; many: boolean; chosen: LibraryItem[]; onChange: (items: LibraryItem[]) => void }) {
  const [kind, setKind] = useState(kinds[0]);
  const [text, setText] = useState("");
  const [page, setPage] = useState(0);
  const q = useDeferredValue(text.trim());
  const found = useLoad<LibraryPage>(`/v1/coursework/library?${new URLSearchParams({ kind, page: String(page), ...(q && { q }) })}`);
  const has = (i: LibraryItem) => chosen.some((x) => x.id === i.id);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="flex flex-wrap gap-2">
        <Input type="search" aria-label="Tìm trong kho" placeholder="Tìm theo tên hoặc thẻ" maxLength={100} className="min-w-0 flex-1 basis-52" value={text} onChange={(e) => { setText(e.target.value); setPage(0); }} />
        {kinds.length > 1 && <NativeSelect aria-label="Loại" className="w-auto" value={kind} onChange={(e) => { setKind(e.target.value as ItemKind); setPage(0); }}>{kinds.map((k) => <option key={k} value={k}>{ITEM_KIND[k]}</option>)}</NativeSelect>}
      </div>
      {found.error ? <ErrorBox error={found.error} onRetry={found.reload} /> : !found.data ? <Loading className="h-40" /> : !found.data.items.length ? <Empty>{q ? "Không có mục nào khớp." : `Kho chưa có ${ITEM_KIND[kind].toLowerCase()} nào.`}</Empty> : (
        <ul className="grid max-h-80 gap-px overflow-y-auto rounded-lg border bg-border">
          {found.data.items.map((i) => (
            <li key={i.id} className="bg-white">
              {many ? (
                <label className="flex min-h-11 items-center gap-3 px-3 py-2 has-checked:bg-accent">
                  <input type="checkbox" className="size-4 shrink-0 accent-primary" checked={has(i)} disabled={!has(i) && chosen.length >= 20} onChange={() => onChange(has(i) ? chosen.filter((x) => x.id !== i.id) : [...chosen, i])} />
                  <Name item={i} />
                </label>
              ) : <button type="button" className="flex min-h-11 w-full items-center px-3 py-2 text-left outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset" onClick={() => onChange([i])}><Name item={i} /></button>}
            </li>
          ))}
        </ul>
      )}
      {!!found.data && found.data.total > (page + 1) * 40 && <Button size="sm" variant="outline" className="w-fit" onClick={() => setPage(page + 1)}>Trang sau</Button>}
      {page > 0 && <Button size="sm" variant="outline" className="w-fit" onClick={() => setPage(page - 1)}>Trang trước</Button>}
    </div>
  );
}

const Name = ({ item: i }: { item: LibraryItem }) => <span className="min-w-0 flex-1 wrap-anywhere">{i.title}{i.size > 0 && <span className="text-xs text-muted-foreground"> {fmtSize(i.size)}</span>}</span>;
