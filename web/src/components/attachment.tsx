import { FileText } from "lucide-react";
import { fmtBytes } from "@/features/care/conversation";
import { fmtDate } from "@/lib/api";

export type AttachedFile = { name: string; mime: string; size: number; purgedAt: string | null };

/** A private file behind the session cookie: a picture shows, a PDF downloads. src: its address under /bff. */
export function Attachment({ file, src }: { file: AttachedFile; src: string }) {
  const line = <span className="flex items-center gap-1.5 text-sm"><FileText className="size-4 shrink-0" aria-hidden /><span className="wrap-anywhere">{file.name}</span><span className="shrink-0 text-xs text-muted-foreground">{fmtBytes(file.size)}</span></span>;
  if (file.purgedAt) return <div className="grid gap-1">{line}<span className="text-xs text-muted-foreground">Đã xóa ngày {fmtDate(file.purgedAt)} vì hết thời hạn lưu</span></div>;
  return (
    <a href={src} target="_blank" rel="noreferrer" className="grid w-fit gap-1 rounded-lg outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
      {/* eslint-disable-next-line @next/next/no-img-element -- behind the session cookie, so next/image cannot fetch it */}
      {file.mime.startsWith("image/") && <img src={src} alt={file.name} loading="lazy" className="h-40 w-full max-w-64 rounded-md border bg-white object-contain" />}
      {line}
    </a>
  );
}
