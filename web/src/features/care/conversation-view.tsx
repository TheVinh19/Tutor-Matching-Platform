"use client";
import { useLayoutEffect, useRef, useState } from "react";
import { FileText, Paperclip } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, useAction } from "@/components/common";
import { FILE_TYPES, MAX_FILES_AT_ONCE, MAX_FILE_BYTES } from "@/config/support";
import { fmtBytes, type Pending } from "@/features/care/conversation";
import { fmtDate, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { TicketFile, TicketMessage } from "@/types/api";

/** An internal note or step, shown to staff between the messages. */
export type Note = { id: number; at: string; who: string; text: string };

function Attachment({ file }: { file: TicketFile }) {
  const href = `/bff/v1/care/files/${file.id}`;
  const line = <span className="flex items-center gap-1.5 text-sm"><FileText className="size-4 shrink-0" aria-hidden /><span className="wrap-anywhere">{file.name}</span><span className="shrink-0 text-xs text-muted-foreground">{fmtBytes(file.size)}</span></span>;
  if (file.purgedAt) return <div className="grid gap-1">{line}<span className="text-xs text-muted-foreground">Đã xóa ngày {fmtDate(file.purgedAt)} vì hết thời hạn lưu</span></div>;
  return (
    <a href={href} target="_blank" rel="noreferrer" className="grid gap-1 rounded-lg outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
      {/* eslint-disable-next-line @next/next/no-img-element -- behind the session cookie, so next/image cannot fetch it */}
      {file.mime.startsWith("image/") && <img src={href} alt={file.name} loading="lazy" className="h-40 w-full max-w-64 rounded-md border bg-white object-contain" />}
      {line}
    </a>
  );
}

/** The messages of a request, oldest first, kept at the end while the reader is there. mine: which side the reader writes on. */
export function Conversation({ messages, pending, notes = [], mine, name, more, onOlder, onRetry, onDrop, className }: {
  messages: TicketMessage[]; pending: Pending[]; notes?: Note[]; mine: (role: TicketMessage["authorRole"]) => boolean; name: (role: TicketMessage["authorRole"]) => string;
  more: boolean; onOlder: () => Promise<unknown>; onRetry: (p: Pending) => void; onDrop: (p: Pending) => void; className?: string;
}) {
  const box = useRef<HTMLDivElement>(null);
  const atEnd = useRef(true);
  const older = useAction();
  const count = messages.length + pending.length + notes.length;
  useLayoutEffect(() => {
    if (atEnd.current && box.current) box.current.scrollTop = box.current.scrollHeight;
  }, [count, className]); // className: a lower box would hide the last messages
  // Notes from before the oldest message shown would pile up at the top.
  const from = more && messages.length > 0 ? messages[0].createdAt : "";
  const lines = [
    ...messages.map((m) => ({ at: m.createdAt, message: m, note: null })),
    ...notes.filter((n) => !from || Date.parse(n.at) >= Date.parse(from)).map((n) => ({ at: n.at, message: null, note: n })),
  ].sort((a, b) => Date.parse(a.at) - Date.parse(b.at)); // stable: messages of one moment keep their order
  const showOlder = async () => {
    const el = box.current!;
    const below = el.scrollHeight - el.scrollTop;
    if (await older.run(onOlder)) requestAnimationFrame(() => { el.scrollTop = el.scrollHeight - below; });
  };
  return (
    <div ref={box} role="log" aria-label="Nội dung trao đổi" tabIndex={0} className={cn("grid content-start gap-3 overflow-y-auto p-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring", className)}
      onScroll={(e) => { const el = e.currentTarget; atEnd.current = el.scrollHeight - el.scrollTop - el.clientHeight < 60; }}>
      {more && <Button size="sm" variant="ghost" className="justify-self-center" disabled={older.pending} onClick={() => void showOlder()}>{older.pending ? "Đang tải…" : "Xem tin cũ hơn"}</Button>}
      <ErrorBox error={older.error} />
      {lines.map(({ message: m, note: n }) => n ? (
        <div key={`n${n.id}`} className="grid gap-0.5 rounded-lg border border-dashed border-warning/50 bg-warning-soft px-3 py-2">
          <span className="text-xs text-warning">Chỉ nhân viên thấy · {n.who} · {fmtDateTime(n.at)}</span>
          <p className="whitespace-pre-line wrap-anywhere">{n.text}</p>
        </div>
      ) : m!.authorRole === "SYSTEM" ? (
        <p key={m!.id} className="justify-self-center text-center text-xs text-muted-foreground wrap-anywhere">{m!.body} · {fmtDateTime(m!.createdAt)}</p>
      ) : (
        <div key={m!.id} className={cn("grid max-w-[85%] gap-1", mine(m!.authorRole) ? "justify-self-end" : "justify-self-start")}>
          <span className={cn("text-xs text-muted-foreground", mine(m!.authorRole) && "text-right")}>{name(m!.authorRole)} · {fmtDateTime(m!.createdAt)}</span>
          <div className={cn("rounded-2xl px-3 py-2", mine(m!.authorRole) ? "justify-self-end rounded-br-sm bg-accent" : "justify-self-start rounded-bl-sm bg-muted")}>
            {m!.file ? <Attachment file={m!.file} /> : <p className="whitespace-pre-line wrap-anywhere">{m!.body}</p>}
          </div>
        </div>
      ))}
      {pending.map((p) => (
        <div key={p.clientId} className="grid max-w-[85%] gap-1 justify-self-end">
          <p className={cn("justify-self-end rounded-2xl rounded-br-sm bg-accent px-3 py-2 whitespace-pre-line wrap-anywhere", !p.error && "opacity-60")}>{p.body}</p>
          {p.error ? (
            <span role="alert" className="flex flex-wrap items-center justify-end gap-1.5 text-xs text-destructive">
              Chưa gửi được: {p.error}
              <Button size="sm" variant="outline" onClick={() => onRetry(p)}>Gửi lại</Button>
              <Button size="sm" variant="ghost" onClick={() => onDrop(p)}>{p.file ? "Bỏ" : "Sửa"}</Button>
            </span>
          ) : <span className="text-right text-xs text-muted-foreground">Đang gửi…</span>}
        </div>
      ))}
    </div>
  );
}

function refusal(files: File[]): string | null {
  if (files.length > MAX_FILES_AT_ONCE) return `Mỗi lần gửi tối đa ${MAX_FILES_AT_ONCE} tệp`;
  const wrong = files.find((f) => !FILE_TYPES.includes(f.type));
  if (wrong) return `${wrong.name}: chỉ nhận PDF, JPG hoặc PNG`;
  const big = files.find((f) => f.size > MAX_FILE_BYTES);
  return big ? `${big.name}: mỗi tệp tối đa 10 MB` : null;
}

/** Enter sends on a computer, Shift+Enter starts a line; on a phone Enter only starts a line. onFiles left out: no attachments. */
export function Composer({ text, onText, onSend, onFiles, label, placeholder, submit = "Gửi", maxLength = 4000, busy, note, children }: {
  text: string; onText: (text: string) => void; onSend: () => void; onFiles?: (files: File[]) => void; label: string; placeholder: string; submit?: string;
  maxLength?: number; busy?: boolean; note?: boolean; children?: React.ReactNode;
}) {
  const picker = useRef<HTMLInputElement>(null);
  const [refused, setRefused] = useState<string | null>(null);
  const ready = !busy && text.trim().length > 0;
  return (
    <form className="grid gap-2 border-t p-3" onSubmit={(e) => { e.preventDefault(); if (ready) onSend(); }}>
      <Textarea aria-label={label} placeholder={placeholder} maxLength={maxLength} value={text} className={cn("max-h-48 min-h-16", note && "border-warning/50 bg-warning-soft")}
        onChange={(e) => onText(e.target.value)}
        onKeyDown={(e) => {
          if (e.key !== "Enter" || e.shiftKey || e.nativeEvent.isComposing || !window.matchMedia("(pointer: fine)").matches) return;
          e.preventDefault();
          if (ready) onSend();
        }} />
      {refused && <p role="alert" className="text-xs text-destructive">{refused}</p>}
      <div className="flex flex-wrap items-center gap-2">
        {onFiles && (
          <>
            <input ref={picker} type="file" multiple hidden accept={FILE_TYPES.join(",")} onChange={(e) => {
              const files = [...(e.target.files ?? [])];
              e.target.value = "";
              const problem = refusal(files);
              setRefused(problem);
              if (!problem && files.length > 0) onFiles(files);
            }} />
            <Button type="button" variant="outline" size="icon" className="size-9" aria-label="Đính kèm PDF, JPG, PNG, tối đa 10 MB mỗi tệp" title="PDF, JPG, PNG, tối đa 10 MB mỗi tệp" onClick={() => picker.current?.click()}>
              <Paperclip aria-hidden />
            </Button>
          </>
        )}
        {children}
        <Button type="submit" className="ml-auto h-9" disabled={!ready}>{submit}</Button>
      </div>
    </form>
  );
}
