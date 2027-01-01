"use client";
import { useEffect, useRef, useState } from "react";
import type { PDFDocumentProxy } from "pdfjs-dist";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { ErrorBox, Loading } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

/**
 * The pages of a PDF, each drawn when it comes near the screen. Chrome on Android shows no PDF inside a page, and the service always sends one
 * as a download. pdf.js is loaded only here.
 */
export function PdfPages({ src, zoom }: { src: string; zoom: number }) {
  const [doc, setDoc] = useState<PDFDocumentProxy | null>(null);
  const [error, setError] = useState<Error | null>(null);
  const [round, setRound] = useState(0);
  const [ratio, setRatio] = useState(1.4);
  const [now, setNow] = useState(1);
  const [typed, setTyped] = useState<string | null>(null);
  const pages = useRef<HTMLDivElement>(null);
  useEffect(() => {
    let gone = false;
    let close = () => {};
    void (async () => {
      try {
        const pdf = await import("pdfjs-dist");
        pdf.GlobalWorkerOptions.workerSrc = new URL("pdfjs-dist/build/pdf.worker.min.mjs", import.meta.url).toString();
        // Read first: the message of the server says why it refused, pdf.js would not.
        const response = await fetch(src);
        if (!response.ok) throw new Error(((await response.json().catch(() => null)) as { message?: string } | null)?.message ?? "Không mở được tệp");
        const task = pdf.getDocument({ data: await response.arrayBuffer() });
        close = () => void task.destroy();
        const loaded = await task.promise;
        const first = (await loaded.getPage(1)).getViewport({ scale: 1 });
        if (gone) return close();
        setRatio(first.height / first.width);
        setDoc(loaded);
      } catch (e) {
        if (!gone) setError(new Error(e instanceof Error && e.name !== "InvalidPDFException" && e.name !== "PasswordException" ? e.message : "Tệp PDF bị hỏng hoặc có mật khẩu. Hãy tải về để mở."));
      }
    })();
    return () => { gone = true; close(); setDoc(null); setError(null); };
  }, [src, round]);
  if (error) return <ErrorBox error={error} onRetry={() => setRound((n) => n + 1)} />;
  if (!doc) return <Loading className="h-96" />;
  const go = (no: number) => { const to = Math.min(Math.max(no, 1), doc.numPages); setNow(to); pages.current?.children[to - 1]?.scrollIntoView({ block: "start" }); };
  const typedIn = () => { if (typed !== null && Number(typed) >= 1) go(Math.round(Number(typed))); setTyped(null); };
  return (
    <>
      <div className="overflow-x-auto"><div ref={pages} className="grid justify-center justify-items-center gap-3">{Array.from({ length: doc.numPages }, (_, i) => <Page key={i} doc={doc} no={i + 1} zoom={zoom} ratio={ratio} onSeen={setNow} />)}</div></div>
      {doc.numPages > 1 && (
        <nav aria-label="Trang của tệp" className="sticky bottom-0 mt-2 flex items-center justify-center gap-2 border-t bg-white py-2 text-sm">
          <Button size="sm" variant="outline" aria-label="Trang trước" disabled={now === 1} onClick={() => go(now - 1)}><ChevronLeft aria-hidden /></Button>
          <label className="flex items-center gap-1.5">Trang <Input inputMode="numeric" className="h-8 w-14 text-center" value={typed ?? String(now)} onChange={(e) => setTyped(e.target.value.replace(/\D/g, ""))} onBlur={typedIn} onKeyDown={(e) => { if (e.key === "Enter") typedIn(); }} /> / {doc.numPages}</label>
          <Button size="sm" variant="outline" aria-label="Trang sau" disabled={now === doc.numPages} onClick={() => go(now + 1)}><ChevronRight aria-hidden /></Button>
        </nav>
      )}
    </>
  );
}

const roomOf = (page: HTMLElement) => Math.min(page.parentElement!.parentElement!.clientWidth - 8, 900);

function Page({ doc, no, zoom, ratio, onSeen }: { doc: PDFDocumentProxy; no: number; zoom: number; /** Of the first page: how high the others are until they are drawn. */ ratio: number; onSeen: (no: number) => void }) {
  const box = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [near, setNear] = useState(no <= 2);
  const [height, setHeight] = useState<number | null>(null);
  const [room, setRoom] = useState(600);
  useEffect(() => {
    const seen = new IntersectionObserver(([e]) => setNear(e.isIntersecting), { rootMargin: "800px" });
    // The page across the middle of the screen is the one being read.
    const read = new IntersectionObserver(([e]) => { if (e.isIntersecting) onSeen(no); }, { rootMargin: "-50% 0px -50% 0px" });
    if (box.current) {
      setRoom(roomOf(box.current));
      seen.observe(box.current);
      read.observe(box.current);
    }
    return () => { seen.disconnect(); read.disconnect(); };
  }, [no, onSeen]);
  useEffect(() => {
    if (!near) return;
    let gone = false;
    let stop = () => {};
    void (async () => {
      const page = await doc.getPage(no);
      const at = canvas.current;
      if (gone || !at || !box.current) return;
      const view = page.getViewport({ scale: (roomOf(box.current) / page.getViewport({ scale: 1 }).width) * zoom });
      const sharp = Math.min(window.devicePixelRatio || 1, 2);
      at.width = view.width * sharp;
      at.height = view.height * sharp;
      at.style.width = `${view.width}px`;
      at.style.height = `${view.height}px`;
      setHeight(view.height);
      const task = page.render({ canvas: at, viewport: view, transform: sharp === 1 ? undefined : [sharp, 0, 0, sharp, 0, 0] });
      stop = () => task.cancel();
      await task.promise.catch(() => {}); // cancelled: another size is on its way
    })();
    return () => { gone = true; stop(); };
  }, [doc, no, zoom, near]);
  // Pages far away give their memory back; a phone has little of it.
  return <div ref={box} className="scroll-mt-14" style={{ minHeight: height ?? room * ratio * zoom }}>{near && <canvas ref={canvas} role="img" aria-label={`Trang ${no} trên ${doc.numPages}`} className="border bg-white shadow-sm" />}</div>;
}
