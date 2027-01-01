"use client";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import { Camera, ChevronDown, ChevronUp, FileText, FileUp, FolderOpen, GripVertical, Image as Picture, Loader2, RefreshCw, RotateCcw, RotateCw, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";
import type { StoredFile, UsedFile } from "@/types/api";
import { toUpload } from "../homework/photo";
import { ItemPicker } from "../library/item-picker";
import { moved } from "../lessons/lesson-rules";
import { ACCEPT, fileSrc, fmtSize } from "./files";
import { uploadQueue, type Sending } from "./upload-queue";
import { sendFile } from "./uploader";
import { Viewer, type Viewed } from "./viewer";

const used = (f: StoredFile): UsedFile => ({ id: f.id, name: f.name, mime: f.mime, size: f.size, note: "", purged: false });
const isPicture = (f: StoredFile) => f.mime.startsWith("image/");

/** Names of files that open in the page. */
export function FileList({ files, empty }: { files: readonly UsedFile[]; empty?: string }) {
  const [at, setAt] = useState<number | null>(null);
  const open: Viewed[] = files.filter((f) => !f.purged).map((file) => ({ file }));
  if (!files.length) return empty ? <p className="text-sm text-muted-foreground">{empty}</p> : null;
  return (
    <>
      <ul className="grid gap-px overflow-hidden rounded-lg border bg-border text-sm">
        {files.map((f) => {
          const Icon = isPicture(f) ? Picture : FileText;
          const text = <><Icon className="size-5 shrink-0 text-muted-foreground" aria-hidden /><span className="grid min-w-0"><span className="wrap-anywhere">{f.name}</span>{f.note && <span className="text-muted-foreground wrap-anywhere">{f.note}</span>}<span className="text-xs text-muted-foreground">{f.purged ? "Tệp đã được dọn" : fmtSize(f.size)}</span></span></>;
          return (
            <li key={f.id} className="bg-white">
              {f.purged ? <div className="flex min-h-11 items-center gap-3 px-3 py-2">{text}</div>
                : <button type="button" className="flex min-h-11 w-full items-center gap-3 px-3 py-2 text-left outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset" onClick={() => setAt(open.findIndex((o) => o.file.id === f.id))}>{text}</button>}
            </li>
          );
        })}
      </ul>
      <Viewer files={open} index={at} onIndex={setAt} />
    </>
  );
}

/**
 * Files of a form, in order. They are sent as soon as they are chosen and come into the list when they have arrived. onChange gets a function, as several may arrive at once.
 * pages: pages of handwritten work, with a camera button, turning, replacing and a note for each. library: the tutor may also take them from the library.
 */
export function FilesField({ label, files, onChange, onBusy, max = 10, hint, pages, library }: {
  label: string; files: UsedFile[]; onChange: (change: (files: UsedFile[]) => UsedFile[]) => void; /** Something has not arrived yet, or failed. */ onBusy?: (busy: boolean) => void; max?: number; hint?: string; pages?: boolean; library?: boolean;
}) {
  const [sending, setSending] = useState<Sending[]>([]);
  const [refused, setRefused] = useState("");
  const [turning, setTurning] = useState<string | null>(null);
  const [picking, setPicking] = useState(false);
  const [viewing, setViewing] = useState<number | null>(null);
  const [dragged, setDragged] = useState<number | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const camera = useRef<HTMLInputElement>(null);
  const other = useRef<HTMLInputElement>(null);
  const replacing = useRef<string | null>(null);
  const now = useRef({ onChange, onBusy });
  useEffect(() => { now.current = { onChange, onBusy }; });
  const id = useId();
  const queue = useMemo(() => {
    const arrived = new Set<string>();
    const q = uploadQueue({
      send: async (clientId, data, progress, signal) => sendFile(clientId, pages ? await toUpload(data) : data, progress, signal),
      show: (all) => {
        setSending(all);
        for (const s of all) {
          if (!s.file || arrived.has(s.id)) continue;
          arrived.add(s.id);
          const file = used(s.file);
          q.remove(s.id);
          now.current.onChange((list) => (list.some((f) => f.id === file.id) ? list : [...list, file]));
        }
      },
    });
    return q;
  }, [pages]);
  useEffect(() => () => queue.clear(), [queue]);
  const working = sending.length > 0 || turning !== null;
  useEffect(() => {
    if (!working) return;
    now.current.onBusy?.(true);
    return () => now.current.onBusy?.(false);
  }, [working]);

  const room = Math.max(0, max - files.length - sending.length);
  const add = (list: File[]) => { setRefused(list.length > room ? `Chỉ nhận tối đa ${max} tệp.` : ""); queue.add(list.slice(0, room)); };
  const change = (fileId: string, patch: Partial<UsedFile>) => onChange((list) => list.map((f) => (f.id === fileId ? { ...f, ...patch } : f)));
  /** Puts another file in the place of one, its note stays. */
  const swap = async (old: UsedFile, make: () => Promise<File>) => {
    setTurning(old.id);
    setRefused("");
    try {
      const made = await sendFile(crypto.randomUUID(), await make(), () => {}, new AbortController().signal);
      change(old.id, { id: made.id, name: made.name, mime: made.mime, size: made.size });
    } catch (e) {
      setRefused(e instanceof Error ? e.message : "Không gửi được tệp");
    } finally {
      setTurning(null);
    }
  };
  // shortcut: turns what was already sent, so each turn compresses once more; keep the first photo if pages get blurred
  const turn = (f: UsedFile) => swap(f, async () => {
    const r = await fetch(fileSrc(f.id));
    if (!r.ok) throw new Error("Chưa tải được ảnh để xoay. Hãy thử lại");
    return toUpload(new File([await r.blob()], f.name, { type: f.mime }), 1);
  });
  const move = (from: number, to: number) => onChange((list) => moved(list, from, to));
  const shown: Viewed[] = files.filter((f) => !f.purged).map((file) => ({ file }));
  const icon = "flex size-9 shrink-0 items-center justify-center rounded-lg hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none disabled:opacity-40";
  const accept = pages ? "image/jpeg,image/png,application/pdf" : ACCEPT; // without HEIC in the list an iPhone sends JPG
  return (
    <div role="group" aria-labelledby={`${id}-label`} className="grid grid-cols-[minmax(0,1fr)] gap-2 text-sm" onPaste={(e) => { if (e.clipboardData.files.length) { e.preventDefault(); add([...e.clipboardData.files]); } }}
      onDragOver={(e) => e.preventDefault()} onDrop={(e) => { e.preventDefault(); if (e.dataTransfer.files.length) add([...e.dataTransfer.files]); }}>
      <p id={`${id}-label`} className="font-medium">{label}</p>
      <ol className="grid gap-2 empty:hidden">
        {files.map((f, i) => (
          <li key={f.id} draggable={files.length > 1} onDragStart={() => setDragged(i)} onDragEnd={() => setDragged(null)} onDrop={(e) => { if (dragged === null) return; e.preventDefault(); e.stopPropagation(); move(dragged, i); }}
            className={cn("grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border p-2", dragged === i && "opacity-50")}>
            <div className="flex flex-wrap items-center gap-2">
              {files.length > 1 && <GripVertical className="size-4 shrink-0 cursor-grab text-muted-foreground max-md:hidden" aria-hidden />}
              <button type="button" disabled={f.purged} aria-label={`Xem ${f.name}`} onClick={() => setViewing(shown.findIndex((s) => s.file.id === f.id))} className="flex min-w-0 flex-1 basis-40 items-center gap-3 rounded text-left outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
                {/* eslint-disable-next-line @next/next/no-img-element -- behind the session cookie, so next/image cannot fetch it */}
                {pages && isPicture(f) ? <img src={fileSrc(f.id)} alt="" className="h-20 w-16 shrink-0 rounded border bg-white object-contain" /> : <FileText className="size-5 shrink-0 text-muted-foreground" aria-hidden />}
                <span className="min-w-0 wrap-anywhere">{pages && files.length > 1 && <span className="font-medium">Trang {i + 1}: </span>}{f.name} <span className="text-xs text-muted-foreground">{f.purged ? "đã được dọn" : fmtSize(f.size)}</span></span>
              </button>
              <div className="ml-auto flex">
                {turning === f.id && <span className="flex size-9 items-center justify-center"><Loader2 className="size-4 animate-spin" aria-label="Đang xử lý" /></span>}
                {files.length > 1 && <><button type="button" className={icon} disabled={i === 0} aria-label={`Đưa ${f.name} lên`} onClick={() => move(i, i - 1)}><ChevronUp className="size-4" aria-hidden /></button>
                  <button type="button" className={icon} disabled={i === files.length - 1} aria-label={`Đưa ${f.name} xuống`} onClick={() => move(i, i + 1)}><ChevronDown className="size-4" aria-hidden /></button></>}
                {pages && isPicture(f) && <button type="button" className={icon} disabled={!!turning} aria-label={`Xoay ${f.name}`} onClick={() => void turn(f)}><RotateCw className="size-4" aria-hidden /></button>}
                {pages && <button type="button" className={icon} disabled={!!turning} aria-label={`Thay ${f.name} bằng tệp khác`} onClick={() => { replacing.current = f.id; other.current?.click(); }}><RefreshCw className="size-4" aria-hidden /></button>}
                <button type="button" className={icon} disabled={!!turning} aria-label={`Bỏ ${f.name}`} onClick={() => onChange((list) => list.filter((x) => x.id !== f.id))}><X className="size-4" aria-hidden /></button>
              </div>
            </div>
            {pages && <Input aria-label={`Ghi chú cho ${f.name}`} placeholder="Ghi chú cho trang này (tùy chọn)" maxLength={500} value={f.note} onChange={(e) => change(f.id, { note: e.target.value })} />}
          </li>
        ))}
      </ol>
      <ul aria-live="polite" className="grid gap-2 empty:hidden">
        {sending.map((s) => (
          <li key={s.id} className="grid gap-1.5 rounded-lg border px-3 py-2">
            <div className="flex items-center gap-2">
              {s.state !== "failed" && <Loader2 className="size-4 shrink-0 animate-spin text-muted-foreground" aria-hidden />}
              <span className="min-w-0 flex-1 wrap-anywhere">{s.name}</span>
              <span className="text-xs text-muted-foreground tabular-nums">{s.state === "waiting" ? "Đang chờ" : s.state === "sending" ? (s.percent < 100 ? `${s.percent}%` : "Đang kiểm tra") : ""}</span>
              {s.state === "failed" && <Button type="button" size="sm" variant="outline" onClick={() => queue.retry(s.id)}><RotateCcw aria-hidden /> Thử lại</Button>}
              <button type="button" className={icon} aria-label={`Bỏ ${s.name}`} onClick={() => queue.remove(s.id)}><X className="size-4" aria-hidden /></button>
            </div>
            {s.error && <p className="text-destructive">{s.error}</p>}
          </li>
        ))}
      </ul>
      {refused && <p role="alert" className="text-destructive">{refused}</p>}
      <div className="flex flex-wrap items-center gap-2">
        {pages && <Button type="button" size="sm" variant="outline" className="md:hidden" disabled={!room} onClick={() => camera.current?.click()}><Camera aria-hidden /> Chụp ảnh</Button>}
        <Button type="button" size="sm" variant="outline" disabled={!room} aria-describedby={`${id}-hint`} onClick={() => input.current?.click()}><FileUp aria-hidden /> {pages ? "Chọn ảnh hoặc PDF" : "Tải tệp lên"}</Button>
        {library && <Button type="button" size="sm" variant="outline" disabled={!room} onClick={() => setPicking(true)}><FolderOpen aria-hidden /> Lấy từ kho</Button>}
      </div>
      <p id={`${id}-hint`} className="text-xs text-muted-foreground">{hint ?? (pages ? "JPG, PNG, PDF." : "PDF, JPG, PNG, DOCX, PPTX.")} Tối đa {max} tệp, mỗi tệp 10 MB.</p>
      <input ref={input} type="file" multiple accept={accept} className="sr-only" tabIndex={-1} aria-hidden onChange={(e) => { add([...(e.target.files ?? [])]); e.target.value = ""; }} />
      {pages && <input ref={camera} type="file" accept="image/jpeg,image/png" capture="environment" className="sr-only" tabIndex={-1} aria-hidden onChange={(e) => { add([...(e.target.files ?? [])]); e.target.value = ""; }} />}
      {pages && <input ref={other} type="file" accept={accept} className="sr-only" tabIndex={-1} aria-hidden onChange={(e) => { const file = e.target.files?.[0]; const old = files.find((f) => f.id === replacing.current); e.target.value = ""; if (file && old) void swap(old, () => toUpload(file)); }} />}
      {library && <ItemPicker title="Lấy tệp từ kho" kinds={["DOC"]} open={picking} onClose={() => setPicking(false)} onPick={(items) => onChange((list) => [...list, ...items.flatMap((i) => (i.version?.file && !list.some((f) => f.id === i.version!.file!.id) ? [used(i.version.file)] : []))].slice(0, max))} />}
      <Viewer files={shown} index={viewing} onIndex={setViewing} />
    </div>
  );
}
