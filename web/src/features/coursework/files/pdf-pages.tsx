"use client";
import { useEffect, useRef, useState } from "react";
import type { PDFDocumentProxy } from "pdfjs-dist";
import { ErrorBox, Loading } from "@/components/common";

/**
 * The pages of a PDF, each drawn when it comes near the screen. Chrome on Android shows no PDF inside a page, and the service always sends one
 * as a download. pdf.js is loaded only here.
 */
export function PdfPages({ src, zoom }: { src: string; zoom: number }) {
  const [doc, setDoc] = useState<PDFDocumentProxy | null>(null);
  const [error, setError] = useState<Error | null>(null);
  const [round, setRound] = useState(0);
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
        if (gone) close(); else setDoc(loaded);
      } catch (e) {
        if (!gone) setError(new Error(e instanceof Error && e.name !== "InvalidPDFException" && e.name !== "PasswordException" ? e.message : "Tệp PDF bị hỏng hoặc có mật khẩu. Hãy tải về để mở."));
      }
    })();
    return () => { gone = true; close(); setDoc(null); setError(null); };
  }, [src, round]);
  if (error) return <ErrorBox error={error} onRetry={() => setRound((n) => n + 1)} />;
  if (!doc) return <Loading className="h-96" />;
  return <div className="grid justify-center gap-3 justify-items-center">{Array.from({ length: doc.numPages }, (_, i) => <Page key={i} doc={doc} no={i + 1} zoom={zoom} />)}</div>;
}

function Page({ doc, no, zoom }: { doc: PDFDocumentProxy; no: number; zoom: number }) {
  const box = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [near, setNear] = useState(no <= 2);
  const [height, setHeight] = useState(400);
  useEffect(() => {
    const seen = new IntersectionObserver(([e]) => setNear(e.isIntersecting), { rootMargin: "800px" });
    if (box.current) seen.observe(box.current);
    return () => seen.disconnect();
  }, []);
  useEffect(() => {
    if (!near) return;
    let gone = false;
    let stop = () => {};
    void (async () => {
      const page = await doc.getPage(no);
      const at = canvas.current;
      if (gone || !at || !box.current) return;
      const room = box.current.parentElement!.parentElement!.clientWidth - 8;
      const view = page.getViewport({ scale: (Math.min(room, 900) / page.getViewport({ scale: 1 }).width) * zoom });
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
  return <div ref={box} style={{ minHeight: height }}>{near && <canvas ref={canvas} role="img" aria-label={`Trang ${no} trên ${doc.numPages}`} className="border bg-white shadow-sm" />}</div>;
}
