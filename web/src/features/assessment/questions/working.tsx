"use client";
import { useEffect, useRef, useState } from "react";
import { FilesField, FileList } from "@/features/coursework/files/files-field";
import { inTime, isOver, RETRY_AFTER_MS } from "@/features/assessment/attempt-sync";
import { api, ApiError } from "@/lib/api";
import { keep, kept } from "@/lib/keep";
import { MAX_PAGES, mergedPages, reopenedPages, samePages } from "./work-files";
import type { AttemptItem, UsedFile } from "@/types/api";

type Reply = { files: UsedFile[]; version: number };
/** busy: something is not on the server yet. */
export type Work = { count: number; busy: boolean };

const SAVE_AFTER_MS = 600;

/** Photos of the working for one question of an attempt. They save themselves, one request at a time. store: where the browser keeps those the server does not have yet. */
export function Working({ path, store, item, frozen, onWork }: { path: string; store: string; item: AttemptItem; frozen: boolean; onWork: (position: number, work: Work) => void }) {
  const key = `${store}:files:${item.position}`;
  const [files, setFiles] = useState(() => reopenedPages(kept(key), item.files));
  const [saved, setSaved] = useState<Reply>({ files: item.files, version: item.filesVersion });
  const [uploading, setUploading] = useState(false);
  const [trouble, setTrouble] = useState<{ text: string; final: boolean } | null>(null);
  const [turn, setTurn] = useState(0); // a request has ended
  const sending = useRef(false);
  const unsaved = !samePages(files, saved.files), tooMany = files.length > MAX_PAGES;
  useEffect(() => { keep(key, unsaved && !frozen ? { base: saved.files, files } : {}); }, [key, unsaved, frozen, saved, files]);

  useEffect(() => {
    if (!unsaved || tooMany || frozen || trouble?.final) return;
    const timer = setTimeout(async () => {
      if (sending.current) return; // the end of that request starts the next one
      sending.current = true;
      try {
        setSaved(await inTime((signal) => api<Reply>(`${path}/questions/${item.position}/files`, {
          method: "PUT", signal, body: { files: files.map((f) => ({ fileId: f.id, note: f.note })), version: saved.version },
        })));
        setTrouble(null);
      } catch (e) {
        if (e instanceof ApiError && e.code === "FILES_CHANGED") {
          const theirs = e.details as Reply;
          setFiles((mine) => mergedPages(saved.files, mine, theirs.files));
          setSaved(theirs);
        } else setTrouble({ text: e instanceof ApiError && e.status < 500 ? e.message : "Chưa lưu được ảnh, đang thử lại", final: isOver(e) || (e instanceof ApiError && e.status < 500) });
      } finally {
        sending.current = false;
        setTurn((n) => n + 1);
      }
    }, trouble ? RETRY_AFTER_MS : SAVE_AFTER_MS);
    return () => clearTimeout(timer);
  }, [files, saved, unsaved, tooMany, frozen, trouble, turn, path, item.position]);

  const busy = uploading || unsaved;
  const wrong = tooMany && !frozen ? `Có ${files.length} ảnh vì hai thiết bị cùng thêm. Bỏ bớt còn ${MAX_PAGES} ảnh thì mới lưu được.` : trouble?.text;
  useEffect(() => onWork(item.position, { count: files.length, busy }), [onWork, item.position, files.length, busy]);

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-1">
      {frozen ? <FileList files={saved.files} /> : (
        <FilesField label="Ảnh bài giải (tùy chọn)" pages max={MAX_PAGES} files={files} onBusy={setUploading} onChange={(change) => { setTrouble(null); setFiles(change); }}
          hint="Viết tay trên giấy rồi chụp cũng được. Ảnh phải gửi xong trước khi hết giờ. JPG, PNG, PDF." />
      )}
      <p role="status" className={wrong ? "text-sm text-destructive" : "text-xs text-muted-foreground"}>{wrong ?? (busy ? "Đang lưu ảnh…" : files.length > 0 ? "Đã lưu ảnh." : "")}</p>
    </div>
  );
}
