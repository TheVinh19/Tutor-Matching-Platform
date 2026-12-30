"use client";
import { useEffect, useRef, useState } from "react";
import { ErrorBox, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";
import { cropOf } from "@/lib/crop";
import { cn } from "@/lib/utils";

/**
 * Chooses a picture and cuts it to size in the browser, so a photo of any size from a phone fits the server's limit and stands upright.
 * onRemove: only when there is a picture to remove. children: other choices, such as the ready-made covers.
 */
export function PhotoPicker({ title, width, height, round, open, onClose, onSave, onRemove, children }: {
  title: string; width: number; height: number; round?: boolean; open: boolean; onClose: () => void;
  onSave: (picture: Blob) => Promise<unknown>; onRemove?: () => Promise<unknown>; children?: React.ReactNode;
}) {
  return (
    <Modal title={title} open={open} onClose={onClose}>
      <Picker {...{ width, height, round, onClose, onSave, onRemove, children }} />
    </Modal>
  );
}

function Picker({ width, height, round, onClose, onSave, onRemove, children }: Omit<React.ComponentProps<typeof PhotoPicker>, "title" | "open">) {
  const input = useRef<HTMLInputElement>(null);
  const [picture, setPicture] = useState<{ url: string; bitmap: ImageBitmap } | null>(null);
  const [at, setAt] = useState(0.5);
  const { pending, error, run } = useAction();
  useEffect(() => () => { if (picture) { URL.revokeObjectURL(picture.url); picture.bitmap.close(); } }, [picture]);

  const choose = (file: File) => run(async () => {
    const bitmap = await createImageBitmap(file).catch(() => { throw new Error("Không đọc được ảnh này. Hãy chọn ảnh JPG hoặc PNG."); });
    setAt(0.5);
    setPicture({ url: URL.createObjectURL(file), bitmap });
  });
  const save = () => run(async () => {
    const canvas = Object.assign(document.createElement("canvas"), { width, height });
    const cut = cropOf(picture!.bitmap.width, picture!.bitmap.height, width / height, at);
    const g = canvas.getContext("2d")!;
    // JPEG has no transparency: without white underneath, a clear background would turn black.
    g.fillStyle = "#fff";
    g.fillRect(0, 0, width, height);
    g.drawImage(picture!.bitmap, cut.x, cut.y, cut.width, cut.height, 0, 0, width, height);
    const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, "image/jpeg", 0.9));
    if (!blob) throw new Error("Không xử lý được ảnh này. Hãy thử ảnh khác.");
    await onSave(blob);
    onClose();
  });

  return (
    <div className="grid gap-4">
      <input ref={input} type="file" accept="image/*" className="sr-only" tabIndex={-1} aria-hidden
        onChange={(e) => { const file = e.target.files?.[0]; e.target.value = ""; if (file) void choose(file); }} />
      {picture && (
        <>
          <img src={picture.url} alt="Ảnh sẽ dùng" style={{ aspectRatio: width / height, objectPosition: `${at * 100}% ${at * 100}%` }}
            className={cn("mx-auto w-full object-cover", round ? "max-w-56 rounded-full" : "rounded-lg")} />
          <label className="grid gap-1.5 text-sm font-medium">
            Vị trí ảnh trong khung
            <input type="range" min={0} max={100} value={at * 100} onChange={(e) => setAt(Number(e.target.value) / 100)} className="h-9 w-full accent-primary" />
          </label>
        </>
      )}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        {picture && <Button disabled={pending} onClick={() => void save()}>{pending ? "Đang lưu…" : "Lưu ảnh"}</Button>}
        <Button variant="outline" disabled={pending} onClick={() => input.current?.click()}>{picture ? "Chọn ảnh khác" : "Tải ảnh lên"}</Button>
        {onRemove && !picture && <Button variant="ghost" disabled={pending} onClick={() => void run(async () => { await onRemove(); onClose(); })}>Gỡ ảnh</Button>}
      </div>
      {!picture && children}
    </div>
  );
}
