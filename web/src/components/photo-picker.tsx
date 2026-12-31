"use client";
import { useEffect, useRef, useState } from "react";
import { ErrorBox, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { Button } from "@/components/ui/button";
import { CENTERED, cropOf, dragged, type View } from "@/lib/crop";
import { cn } from "@/lib/utils";

/** What the pictures of a profile are cut to. The cover shows as 4:1 on a wide screen and only its middle on a phone. */
export const PHOTO = { avatar: { width: 512, height: 512, round: true }, cover: { width: 1600, height: 400, round: false } } as const;

type Props = {
  kind: keyof typeof PHOTO; open: boolean; onClose: () => void; onSave: (picture: Blob) => Promise<unknown>;
  /** Only when there is a picture to remove. */ onRemove?: () => Promise<unknown>; removeLabel?: string; saveLabel?: string;
  /** What happens to a new picture, such as waiting for an admin. */ note?: string;
  /** Before a file is chosen: the picture now, or the ready-made covers. */ children?: React.ReactNode;
};

/**
 * Chooses a picture and cuts it to size in the browser, so a photo of any size from a phone fits the server's limit and stands upright.
 * It is moved by dragging or with the arrow keys and enlarged with the slider. Closing with a picture not saved asks first.
 */
export function PhotoPicker({ open, ...props }: Props) {
  return (
    <GuardedModal title={props.kind === "avatar" ? "Ảnh đại diện" : "Ảnh bìa"} open={open} onClose={props.onClose}>
      {(setDirty) => <Picker {...props} setDirty={setDirty} />}
    </GuardedModal>
  );
}

function Picker({ kind, onClose, onSave, onRemove, removeLabel = "Gỡ ảnh", saveLabel = "Lưu ảnh", note, children, setDirty }: Omit<Props, "open"> & { setDirty: (dirty: boolean) => void }) {
  const { width, height, round } = PHOTO[kind];
  const input = useRef<HTMLInputElement>(null);
  const [picture, setPicture] = useState<{ url: string; bitmap: ImageBitmap } | null>(null);
  const [view, setView] = useState(CENTERED);
  const { pending, error, run } = useAction();
  useUnsaved(setDirty, picture !== null);
  useEffect(() => () => { if (picture) { URL.revokeObjectURL(picture.url); picture.bitmap.close(); } }, [picture]);

  const choose = (file: File) => run(async () => {
    const bitmap = await createImageBitmap(file).catch(() => { throw new Error("Không đọc được ảnh này. Hãy chọn ảnh JPG hoặc PNG."); });
    setView(CENTERED);
    setPicture({ url: URL.createObjectURL(file), bitmap });
  });
  const save = () => run(async () => {
    const canvas = Object.assign(document.createElement("canvas"), { width, height });
    const cut = cropOf(picture!.bitmap.width, picture!.bitmap.height, width / height, view);
    const g = canvas.getContext("2d")!;
    // JPEG has no transparency: without white underneath, a clear background would turn black.
    g.fillStyle = "#fff";
    g.fillRect(0, 0, width, height);
    g.imageSmoothingQuality = "high";
    g.drawImage(picture!.bitmap, cut.x, cut.y, cut.width, cut.height, 0, 0, width, height);
    const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, "image/jpeg", 0.9));
    if (!blob) throw new Error("Không xử lý được ảnh này. Hãy thử ảnh khác.");
    await onSave(blob);
    onClose();
  });

  return (
    <div className="grid gap-4 text-sm">
      <input ref={input} type="file" accept="image/jpeg,image/png,image/webp" className="sr-only" tabIndex={-1} aria-hidden
        onChange={(e) => { const file = e.target.files?.[0]; e.target.value = ""; if (file) void choose(file); }} />
      {picture ? (
        <>
          <Frame url={picture.url} width={picture.bitmap.width} height={picture.bitmap.height} ratio={width / height} round={round} view={view} onView={setView} />
          <p className="text-muted-foreground">Kéo ảnh hoặc dùng phím mũi tên để chỉnh vị trí.{!round && " Phần giữa hai vạch luôn hiện trên điện thoại."}</p>
          <label className="flex items-center gap-3 font-medium">
            Phóng to
            <input type="range" min={1} max={3} step={0.01} value={view.zoom} onChange={(e) => setView({ ...view, zoom: Number(e.target.value) })} className="h-9 min-w-0 flex-1 accent-primary" />
          </label>
        </>
      ) : <>{children}<p className="text-muted-foreground">Ảnh JPG hoặc PNG. Bạn cắt ảnh ở bước sau.</p></>}
      {note && <p className="rounded-lg bg-info-soft px-3 py-2">{note}</p>}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        {picture && <Button disabled={pending} onClick={() => void save()}>{pending ? "Đang lưu…" : saveLabel}</Button>}
        <Button variant={picture ? "outline" : "default"} disabled={pending} onClick={() => input.current?.click()}>{picture ? "Chọn ảnh khác" : "Tải ảnh lên"}</Button>
        {onRemove && !picture && <Button variant="ghost" disabled={pending} onClick={() => void run(async () => { await onRemove(); onClose(); })}>{removeLabel}</Button>}
      </div>
    </div>
  );
}

const STEP: Record<string, [number, number]> = { ArrowLeft: [0.03, 0], ArrowRight: [-0.03, 0], ArrowUp: [0, 0.03], ArrowDown: [0, -0.03] };

/** What will be saved, exactly. Sizes are parts of the frame, so it needs no measuring. */
function Frame({ url, width, height, ratio, round, view, onView }: { url: string; width: number; height: number; ratio: number; round: boolean; view: View; onView: (change: (now: View) => View) => void }) {
  const last = useRef<{ x: number; y: number } | null>(null);
  const cut = cropOf(width, height, ratio, view);
  const move = (dx: number, dy: number) => onView((now) => dragged(width, height, ratio, now, dx, dy));
  return (
    <div role="group" tabIndex={0} aria-label="Khung cắt ảnh. Dùng phím mũi tên để di chuyển ảnh."
      style={{ aspectRatio: ratio }}
      className={cn("relative mx-auto w-full cursor-grab touch-none overflow-hidden bg-heading outline-none select-none focus-visible:ring-3 focus-visible:ring-ring active:cursor-grabbing", round ? "max-w-64 rounded-full" : "rounded-lg")}
      onPointerDown={(e) => { last.current = { x: e.clientX, y: e.clientY }; e.currentTarget.setPointerCapture(e.pointerId); }}
      onPointerMove={(e) => {
        if (!last.current) return;
        const box = e.currentTarget.getBoundingClientRect();
        move((e.clientX - last.current.x) / box.width, (e.clientY - last.current.y) / box.height);
        last.current = { x: e.clientX, y: e.clientY };
      }}
      onPointerUp={() => { last.current = null; }} onPointerCancel={() => { last.current = null; }}
      onKeyDown={(e) => { const step = STEP[e.key]; if (step) { e.preventDefault(); move(...step); } }}>
      <img src={url} alt="Ảnh sẽ dùng" draggable={false} className="pointer-events-none absolute max-w-none"
        style={{ width: `${(width / cut.width) * 100}%`, height: `${(height / cut.height) * 100}%`, left: `${(-cut.x / cut.width) * 100}%`, top: `${(-cut.y / cut.height) * 100}%` }} />
      {!round && <span aria-hidden className="pointer-events-none absolute inset-x-[17%] inset-y-0 border-x border-dashed border-white" />}
    </div>
  );
}
