"use client";
import dynamic from "next/dynamic";
import { useEffect, useState } from "react";
import { ChevronLeft, ChevronRight, Download, ZoomIn, ZoomOut } from "lucide-react";
import { Loading } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button, buttonVariants } from "@/components/ui/button";
import type { StoredFile } from "@/types/api";
import { canPreview, downloadSrc, fileSrc, fmtSize } from "./files";

const PdfPages = dynamic(() => import("./pdf-pages").then((m) => m.PdfPages), { ssr: false, loading: () => <Loading className="h-96" /> });

/** share: where in the class it is opened from. canDownload false: the button goes, and the server refuses too. */
export type Viewed = { file: StoredFile; title?: string; share?: string; canDownload?: boolean };
const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2, 3];

/** Files one after the other, in the page. index null: closed. */
export function Viewer({ files, index, onIndex, children }: { files: Viewed[]; index: number | null; onIndex: (index: number | null) => void; /** Under the file shown. */ children?: (at: number) => React.ReactNode }) {
  const now = index === null ? null : files[index];
  return (
    <Modal title={now ? now.title ?? now.file.name : ""} open={!!now} onClose={() => onIndex(null)} wide full>
      {now && index !== null && <Shown key={now.file.id + (now.share ?? "")} {...now} at={index} of={files.length} onIndex={onIndex}>{children?.(index)}</Shown>}
    </Modal>
  );
}

function Shown({ file, share, canDownload = true, at, of, onIndex, children }: Viewed & { at: number; of: number; onIndex: (index: number) => void; children?: React.ReactNode }) {
  const [zoom, setZoom] = useState(ZOOMS.indexOf(1));
  const [broken, setBroken] = useState(false);
  useEffect(() => {
    const key = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement) return;
      if (e.key === "ArrowLeft" && at > 0) onIndex(at - 1);
      if (e.key === "ArrowRight" && at < of - 1) onIndex(at + 1);
    };
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  }, [at, of, onIndex]);
  const preview = canPreview(file);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="sticky top-0 z-10 flex flex-wrap items-center gap-2 bg-white pb-2">
        {of > 1 && (
          <>
            <Button size="sm" variant="outline" aria-label="Tệp trước" disabled={at === 0} onClick={() => onIndex(at - 1)}><ChevronLeft aria-hidden /></Button>
            <span className="text-sm text-muted-foreground tabular-nums">{at + 1}/{of}</span>
            <Button size="sm" variant="outline" aria-label="Tệp sau" disabled={at === of - 1} onClick={() => onIndex(at + 1)}><ChevronRight aria-hidden /></Button>
          </>
        )}
        {preview && (
          <>
            <Button size="sm" variant="outline" aria-label="Thu nhỏ" disabled={zoom === 0} onClick={() => setZoom(zoom - 1)}><ZoomOut aria-hidden /></Button>
            <span className="text-sm text-muted-foreground tabular-nums">{ZOOMS[zoom] * 100}%</span>
            <Button size="sm" variant="outline" aria-label="Phóng to" disabled={zoom === ZOOMS.length - 1} onClick={() => setZoom(zoom + 1)}><ZoomIn aria-hidden /></Button>
          </>
        )}
        {canDownload ? <a href={downloadSrc(file.id, share)} className={buttonVariants({ size: "sm", variant: "outline", className: "ml-auto" })}><Download aria-hidden /> Tải về</a>
          : <span className="ml-auto text-xs text-muted-foreground">Gia sư chỉ cho xem trong Lumi</span>}
      </div>
      {!preview ? (
        <div className="grid justify-items-center gap-3 rounded-lg bg-muted px-4 py-10 text-center text-sm">
          <p className="wrap-anywhere">{file.name} <span className="text-muted-foreground">{fmtSize(file.size)}</span></p>
          <p className="text-muted-foreground">Loại tệp này chỉ tải về, không xem trực tiếp được.</p>
        </div>
      ) : file.mime === "application/pdf" ? <div className="overflow-x-auto"><PdfPages src={fileSrc(file.id, share)} zoom={ZOOMS[zoom]} /></div>
        : broken ? <p role="alert" className="text-sm text-destructive">Không mở được ảnh. Hãy thử lại sau ít phút.</p> : (
          <div className="overflow-auto">
            {/* eslint-disable-next-line @next/next/no-img-element -- behind the session cookie, so next/image cannot fetch it */}
            <img src={fileSrc(file.id, share)} alt={file.name} onError={() => setBroken(true)} className="mx-auto max-w-none rounded-md border bg-white" style={{ width: `${ZOOMS[zoom] * 100}%` }} />
          </div>
        )}
      {children}
    </div>
  );
}
