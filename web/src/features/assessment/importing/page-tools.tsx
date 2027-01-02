"use client";
import { useState } from "react";
import { ArrowLeft, ArrowRight, Crop, Loader2, RotateCcw, RotateCw, Trash2, Undo2 } from "lucide-react";
import { ErrorBox, Loading } from "@/components/common";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { PageView, Region } from "./page-view";
import { MAX_PAGES, moved, pageKey, toOriginal, toShown, type Box, type Page, type Shape, type Turns } from "./pages";
import type { PageTool } from "./use-pages";

/** The pages of an exam before they are read: turned, cropped, left out, put in order. names: of the files. */
export function PageTools({ tool, names }: { tool: PageTool; names: Map<string, string> }) {
  const { originals, pages, setPages, change, states, running } = tool;
  const [cropping, setCropping] = useState<string | null>(null);
  const [dragged, setDragged] = useState<number | null>(null);
  if (tool.loadError) return <ErrorBox error={tool.loadError} onRetry={tool.reload} />;
  if (!originals || pages.length === 0) return <Loading className="h-40" />;
  const used = pages.filter((p) => !p.removed), done = used.filter((p) => states[pageKey(p)]?.state === "read").length;
  const edited = pages.find((p) => pageKey(p) === cropping);
  if (edited) return <Cropper tool={tool} page={edited} onDone={() => setCropping(null)} />;
  const put = (from: number, to: number) => setPages((all) => { const rest = all.toSpliced(from, 1); return rest.toSpliced(to, 0, all[from]); });
  return (
    <section aria-label="Các trang" className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p role="status">{running ? <span className="flex items-center gap-2"><Loader2 className="size-4 animate-spin text-muted-foreground" aria-hidden /> Đang đọc trang {Math.min(done + 1, used.length)}/{used.length}. Giữ trang này mở.</span>
          : `Đọc ${used.length} trang, theo thứ tự dưới đây.`}</p>
        {running && <Button type="button" variant="outline" onClick={tool.stop}>Dừng</Button>}
      </div>
      {used.length > MAX_PAGES && <p role="alert" className="text-destructive">Mỗi lần nhập tối đa {MAX_PAGES} trang. Bỏ bớt {used.length - MAX_PAGES} trang.</p>}
      <ol className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        {pages.map((p, i) => {
          const key = pageKey(p), state = states[key], name = `trang ${i + 1}`;
          const act = (icon: React.ReactNode, label: string, onClick: () => void, off = false) =>
            <Button type="button" size="icon-lg" variant="ghost" aria-label={`${label} ${name}`} title={label} disabled={running || off} onClick={onClick}>{icon}</Button>;
          return (
            <li key={key} draggable={!running} onDragStart={() => setDragged(i)} onDragEnd={() => setDragged(null)} onDragOver={(e) => { if (dragged !== null) e.preventDefault(); }}
              onDrop={(e) => { if (dragged === null) return; e.preventDefault(); put(dragged, i); setDragged(null); }}
              className={cn("grid grid-cols-[minmax(0,1fr)] content-between gap-2 rounded-xl border bg-white p-2", dragged === i && "opacity-50")}>
              <p className="truncate text-xs text-muted-foreground" title={names.get(p.fileId)}><span className="font-medium text-foreground">{i + 1}.</span> {names.get(p.fileId)}{p.index > 0 && `, trang ${p.index + 1}`}</p>
              <div className={cn("mx-auto w-full max-w-44", p.removed && "opacity-30")}><PageView originals={originals} page={p} longest={420} label={`Trang ${i + 1}`} /></div>
              <div className="grid gap-1">
                <p className={cn("min-h-4 text-center text-xs", state?.state === "failed" ? "text-destructive" : "text-muted-foreground")}>
                  {p.removed ? "Không đọc" : state?.state === "reading" ? "Đang đọc…" : state?.state === "read" ? (state.by === "text" ? "Đã đọc chữ trong tệp" : "Đã đọc chữ từ ảnh") : state?.message}
                </p>
                {p.removed ? <Button type="button" variant="outline" disabled={running} onClick={() => change(key, { removed: false })}><Undo2 aria-hidden /> Lấy lại</Button> : (
                  <>
                    <div className="flex flex-wrap justify-center">
                      {act(<ArrowLeft aria-hidden />, "Chuyển lên trước", () => setPages((all) => moved(all, i, -1)), i === 0)}
                      {act(<ArrowRight aria-hidden />, "Chuyển ra sau", () => setPages((all) => moved(all, i, 1)), i === pages.length - 1)}
                      {act(<RotateCw aria-hidden />, "Xoay", () => change(key, turn(p)))}
                      {act(<Crop aria-hidden />, "Cắt", () => setCropping(key))}
                      {act(<Trash2 aria-hidden />, "Bỏ", () => change(key, { removed: true }))}
                      {(state?.state === "read" || state?.state === "failed") && act(<RotateCcw aria-hidden />, "Đọc lại", () => tool.forget(key))}
                    </div>
                    <label className="flex min-h-9 items-center justify-center gap-2 text-xs"><input type="checkbox" className="size-4 accent-primary" disabled={running} checked={p.ocr} onChange={(e) => change(key, { ocr: e.target.checked })} /> Đọc như ảnh chụp</label>
                  </>
                )}
              </div>
            </li>
          );
        })}
      </ol>
      <p className="text-muted-foreground">Chọn “Đọc như ảnh chụp” khi chữ trong PDF bị lỗi phông. Công thức và hình không đọc được thành chữ; bạn giữ chúng bằng ảnh ở bước sau.</p>
    </section>
  );
}

/** A quarter turn to the right; what was cropped stays cropped. */
export function turn(p: Shape): Shape {
  const turns = ((p.turns + 1) % 4) as Turns;
  return { turns, crop: p.crop && toShown({ turns, crop: null }, toOriginal({ turns: p.turns, crop: null }, p.crop)) };
}

function Cropper({ tool, page, onDone }: { tool: PageTool; page: Page; onDone: () => void }) {
  const [box, setBox] = useState<Box | null>(page.crop);
  return (
    <section aria-label="Cắt trang" className="grid grid-cols-[minmax(0,1fr)] gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p>Kéo một khung quanh phần cần đọc.</p>
        <div className="flex flex-wrap gap-2">
          <Button type="button" variant="outline" onClick={onDone}>Hủy</Button>
          {page.crop && <Button type="button" variant="outline" onClick={() => { tool.change(pageKey(page), { crop: null }); onDone(); }}>Lấy cả trang</Button>}
          <Button type="button" disabled={!box} onClick={() => { tool.change(pageKey(page), { crop: box }); onDone(); }}>Cắt theo khung</Button>
        </div>
      </div>
      <Whole tool={tool} page={page}><Region value={box} onChange={setBox} label="Trang cần cắt" /></Whole>
    </section>
  );
}

function Whole({ tool, page: { fileId, index, turns }, children }: { tool: PageTool; page: Page; children: React.ReactNode }) {
  const [page] = useState({ fileId, index, turns, crop: null });
  return <div className="mx-auto w-full max-w-xl"><PageView originals={tool.originals!} page={page} longest={1400} label="Trang cần cắt">{children}</PageView></div>;
}
