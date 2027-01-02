"use client";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import { CircleCheck, FileUp, Loader2, RotateCcw, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ApiError, uploadWithProgress } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { StoredFile } from "@/types/api";
import { ACCEPT, fmtSize, MAX_FILE } from "./files";
import { uploadQueue, type Sending } from "./upload-queue";

/** Sends one file; asks again by itself when the server only has too much to do at the moment. */
export async function sendFile(clientId: string, data: File, onProgress: (percent: number) => void, signal: AbortSignal): Promise<StoredFile> {
  if (data.size > MAX_FILE) throw new Error("Tệp lớn hơn 10 MB");
  for (let tries = 1; ; tries++) {
    const form = new FormData();
    form.set("clientId", clientId);
    form.set("file", data);
    try {
      return await uploadWithProgress<StoredFile>("/v1/coursework/files", form, onProgress, signal);
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "FILES_BUSY") || tries === 3) throw e;
      await new Promise((r) => setTimeout(r, 2000 * tries));
    }
  }
}

/** Takes files by button, drop or paste and sends them at once. onChange: everything that has arrived; busy: something has not yet. */
export function Uploader({ onChange, max = 20, accept = ACCEPT, hint = "PDF, JPG, PNG, DOCX, PPTX. Tối đa 10 MB mỗi tệp.", prepare, children }: {
  onChange: (files: StoredFile[], busy: boolean) => void; max?: number; accept?: string; hint?: string; /** Changes a file before it is sent. */ prepare?: (file: File) => Promise<File>; children?: React.ReactNode;
}) {
  const [all, setAll] = useState<Sending[]>([]);
  const [over, setOver] = useState(false);
  const [refused, setRefused] = useState("");
  const input = useRef<HTMLInputElement>(null);
  const id = useId();
  const change = useRef(onChange);
  const ready = useRef(prepare);
  useEffect(() => { change.current = onChange; ready.current = prepare; });
  const queue = useMemo(() => uploadQueue({
    send: async (clientId, data, progress, signal) => sendFile(clientId, ready.current ? await ready.current(data) : data, progress, signal),
    show: (now) => {
      setAll(now);
      change.current(now.flatMap((x) => (x.file ? [x.file] : [])), now.some((x) => x.state === "waiting" || x.state === "sending"));
    },
  }), []);
  // Leaving the form stops what is still on its way.
  useEffect(() => () => queue.clear(), [queue]);

  const add = (files: File[]) => {
    const room = Math.max(0, max - all.length);
    setRefused(files.length > room ? `Chỉ nhận tối đa ${max} tệp mỗi lần.` : "");
    queue.add(files.slice(0, room));
  };
  return (
    <div className="grid gap-3" onPaste={(e) => { if (e.clipboardData.files.length) { e.preventDefault(); add([...e.clipboardData.files]); } }}>
      <div onDragOver={(e) => { e.preventDefault(); setOver(true); }} onDragLeave={() => setOver(false)} onDrop={(e) => { e.preventDefault(); setOver(false); add([...e.dataTransfer.files]); }}
        className={cn("grid justify-items-center gap-2 rounded-xl border border-dashed border-input px-4 py-6 text-center text-sm", over && "border-primary bg-accent")}>
        <FileUp className="size-6 text-muted-foreground" aria-hidden />
        <div className="flex flex-wrap justify-center gap-2">
          <Button type="button" size="sm" variant="outline" aria-describedby={`${id}-hint`} disabled={all.length >= max} onClick={() => input.current?.click()}>Chọn tệp</Button>
          {children}
        </div>
        <p id={`${id}-hint`} className="text-muted-foreground"><span className="max-md:hidden">Hoặc kéo thả tệp vào đây. </span>{hint}</p>
        <input ref={input} type="file" multiple={max > 1} accept={accept} className="sr-only" tabIndex={-1} aria-label="Chọn tệp" onChange={(e) => { add([...(e.target.files ?? [])]); e.target.value = ""; }} />
      </div>
      {refused && <p role="alert" className="text-sm text-destructive">{refused}</p>}
      <ul aria-live="polite" className="grid gap-2 empty:hidden">
        {all.map((f) => (
          <li key={f.id} className="grid grid-cols-[minmax(0,1fr)] gap-1.5 rounded-lg border px-3 py-2 text-sm">
            <div className="flex items-center gap-2">
              {f.state === "done" ? <CircleCheck className="size-4 shrink-0 text-success" aria-hidden /> : f.state !== "failed" && <Loader2 className="size-4 shrink-0 animate-spin text-muted-foreground" aria-hidden />}
              <span className="min-w-0 flex-1 wrap-anywhere">{f.name} <span className="text-xs text-muted-foreground">{fmtSize(f.size)}</span></span>
              <span className="shrink-0 text-xs text-muted-foreground tabular-nums">{f.state === "waiting" ? "Đang chờ" : f.state === "sending" ? (f.percent < 100 ? `${f.percent}%` : "Đang kiểm tra") : f.state === "done" ? "Đã gửi" : ""}</span>
              {f.state === "failed" && <Button type="button" size="sm" variant="outline" onClick={() => queue.retry(f.id)}><RotateCcw aria-hidden /> Thử lại</Button>}
              <button type="button" aria-label={`Bỏ ${f.name}`} onClick={() => queue.remove(f.id)} className="flex size-9 shrink-0 items-center justify-center rounded-lg hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"><X className="size-4" aria-hidden /></button>
            </div>
            {f.state === "sending" && <div className="h-1 overflow-hidden rounded-full bg-muted"><div className="h-full bg-primary transition-[width]" style={{ width: `${f.percent}%` }} /></div>}
            {f.error && <p className="text-destructive">{f.error}</p>}
          </li>
        ))}
      </ul>
    </div>
  );
}
