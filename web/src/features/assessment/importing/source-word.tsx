"use client";
import { useEffect, useRef, useState } from "react";
import { Loading } from "@/components/common";
import { downloadSrc } from "@/features/coursework/files/files";
import type { SourceBlock } from "@/types/api";

/** Nothing of the file runs, and nothing it names is fetched. */
const FRAME = `<!doctype html><html lang="vi"><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data: blob:; font-src data:; style-src 'unsafe-inline'">
<style>body{margin:0;background:#fff}.docx-wrapper{background:#fff!important;padding:0!important}.docx-wrapper>section.docx{box-shadow:none!important;margin:0!important;padding:16px!important;width:auto!important;min-height:0!important}
img{max-width:100%;height:auto}table{max-width:100%}.here{outline:2px solid #1f6f9f;outline-offset:2px;background:#fff6d6!important}</style></head><body></body></html>`;

/** The Word file as it looks, with the blocks of one question marked. visible: the tab it is behind on a phone is chosen. */
export function SourceWord({ fileId, blocks, visible }: { fileId: string; blocks: SourceBlock[]; visible: boolean }) {
  const frame = useRef<HTMLIFrameElement>(null);
  const [loaded, setLoaded] = useState(false); // the empty page of the frame
  const [state, setState] = useState<"loading" | "ready" | "failed">("loading");

  useEffect(() => {
    const page = frame.current?.contentDocument;
    if (!loaded || !page) return;
    let gone = false;
    void (async () => {
      const [{ renderDocument, parseAsync, defaultOptions }, file] = await Promise.all([import("docx-preview"), fetch(downloadSrc(fileId)).then((r) => { if (!r.ok) throw new Error(String(r.status)); return r.blob(); })]);
      const options = {
        breakPages: false, ignoreWidth: true, ignoreHeight: true, useBase64URL: true, renderHeaders: false, renderFooters: false, renderFootnotes: false, renderEndnotes: false, renderAltChunks: false,
        // Built for the page of the frame, whose rules hold from the start; a link would lead the frame to another site.
        h: (e: Parameters<typeof defaultOptions.h>[0]) => page.adoptNode(defaultOptions.h(typeof e === "object" && "tagName" in e && e.tagName === "a" ? { ...e, href: undefined } : e)),
      };
      const nodes = await renderDocument(await parseAsync(file, options), options);
      if (gone) return;
      page.body.replaceChildren(...nodes);
      setState("ready");
    })().catch(() => { if (!gone) setState("failed"); });
    return () => { gone = true; };
  }, [fileId, loaded]);

  useEffect(() => {
    const view = frame.current?.contentWindow, page = frame.current?.contentDocument;
    if (state !== "ready" || !view || !page || !frame.current?.clientHeight) return; // behind the tab: again once it is shown
    page.querySelectorAll(".here").forEach((e) => e.classList.remove("here"));
    const paragraphs = page.querySelectorAll("p");
    const marked = blocks.flatMap((b) => { const p = paragraphs[b.no - 1]; return p ? [b.kind === "TABLE" ? p.closest("table") ?? p : p] : []; });
    marked.forEach((e) => e.classList.add("here"));
    if (marked[0]) view.scrollTo({ top: marked[0].getBoundingClientRect().top + view.scrollY - 24 });
  }, [blocks, state, visible]);

  return (
    <div className="relative h-full min-h-0">
      {state === "loading" && <Loading className="absolute inset-4 h-40" />}
      {state === "failed" && <p role="alert" className="p-4 text-sm text-destructive">Không hiện được tệp gốc. Tải tệp về để xem bằng Word.</p>}
      <iframe ref={frame} title="Tệp gốc" sandbox="allow-same-origin" srcDoc={FRAME} onLoad={() => setLoaded(true)} hidden={state === "failed"} className="size-full border-0" />
    </div>
  );
}
