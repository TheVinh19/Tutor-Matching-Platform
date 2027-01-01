"use client";
import { useState } from "react";
import { Check, ExternalLink, FileText, Image as Picture, Link2, Star } from "lucide-react";
import { ErrorBox, StatusBadge, useAction } from "@/components/common";
import { RowMenu, type RowAction } from "@/components/row-menu";
import { Button } from "@/components/ui/button";
import type { Role } from "@/features/booking/plan/session-state";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { Share } from "@/types/api";
import { fmtSize, hostOf } from "../files/files";
import { Viewer } from "../files/viewer";
import { releaseText, viewText } from "./release-text";

/** Materials of a class, opened in the page. about: more words under a title; actions: what the tutor can do with one. */
export function MaterialList({ shares, role, onChange, about, actions }: { shares: Share[]; role: Role; onChange: () => Promise<unknown>; about?: (s: Share) => string | null; actions?: (s: Share) => RowAction[] }) {
  const [at, setAt] = useState<number | null>(null);
  const { pending, error, run } = useAction();
  const learner = role === "LEARNER";
  const files = shares.filter((s) => s.file);
  const opened = (s: Share) => { if (learner) void api(`/v1/coursework/materials/${s.id}/opened`, { method: "POST" }).catch(() => {}); }; // only a count, never in the way of reading
  const show = (index: number | null) => { setAt(index); if (index === null) { if (learner) void onChange(); } else opened(files[index]); };
  const read = (s: Share) => run(async () => { await api(`/v1/coursework/materials/${s.id}/read`, { method: "POST" }); await onChange(); });
  return (
    <>
      <ErrorBox error={error} />
      <ul className="grid gap-px overflow-hidden rounded-xl border bg-border">
        {shares.map((s) => {
          const Icon = s.url ? Link2 : s.file?.mime.startsWith("image/") ? Picture : FileText;
          const line = [about?.(s), s.url ? hostOf(s.url) : s.file ? fmtSize(s.file.size) : "Tệp đã được dọn", s.source && `Nguồn: ${s.source}`, !learner && s.releasedAt && viewText(s.view), !learner && !s.canDownload && "chỉ xem"].filter(Boolean).join(" · ");
          const text = <><Icon className="size-5 shrink-0 text-muted-foreground" aria-hidden /><span className="grid min-w-0"><span className="font-medium wrap-anywhere">{s.title}{s.url && <ExternalLink className="ml-1 inline size-3.5" aria-label="mở trang khác" />}</span><span className="text-xs text-muted-foreground wrap-anywhere">{line}</span></span></>;
          const open = "flex min-h-12 min-w-0 flex-1 basis-56 items-center gap-3 text-left text-sm outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";
          return (
            <li key={s.id} className="flex flex-wrap items-center gap-x-2 gap-y-1 bg-white py-1.5 pr-1 pl-3">
              {s.url ? <a href={s.url} target="_blank" rel="noopener noreferrer" className={open} onClick={() => opened(s)}>{text}</a>
                : s.file ? <button type="button" className={open} onClick={() => show(files.indexOf(s))}>{text}</button> : <div className={cn(open, "hover:no-underline")}>{text}</div>}
              {learner ? (
                <div className="flex items-center gap-1">
                  {s.view.readAt ? <span className="flex items-center gap-1 text-xs text-success"><Check className="size-4" aria-hidden /> Đã đọc</span> : <Button size="sm" variant="ghost" disabled={pending} onClick={() => void read(s)}>Đánh dấu đã đọc</Button>}
                  <button type="button" aria-pressed={s.view.starred} aria-label={`Dấu sao cho ${s.title}`} disabled={pending} className="flex size-9 items-center justify-center rounded-lg hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
                    onClick={() => void run(async () => { await api(`/v1/coursework/materials/${s.id}/star`, { method: "PUT", body: { starred: !s.view.starred } }); await onChange(); })}>
                    <Star className={cn("size-4", s.view.starred ? "fill-highlight text-highlight" : "text-muted-foreground")} aria-hidden />
                  </button>
                </div>
              ) : (
                <div className="flex min-w-0 items-center gap-1">
                  <StatusBadge value={releaseText(s)} />
                  {s.latestVersion > s.version && !s.revokedAt && <StatusBadge value={["Có bản mới", "info"]} />}
                  {actions && <RowMenu label={s.title} actions={actions(s)} />}
                </div>
              )}
            </li>
          );
        })}
      </ul>
      <Viewer files={files.map((s) => ({ file: s.file!, title: s.title, share: learner ? s.id : undefined, canDownload: !learner || s.canDownload }))} index={at} onIndex={show}>
        {(i) => learner && files[i] && (files[i].view.readAt ? <p className="flex items-center gap-1 text-sm text-success"><Check className="size-4" aria-hidden /> Bạn đã đánh dấu đã đọc</p>
          : <Button className="w-fit" disabled={pending} onClick={() => void read(files[i])}>Đánh dấu đã đọc</Button>)}
      </Viewer>
    </>
  );
}
