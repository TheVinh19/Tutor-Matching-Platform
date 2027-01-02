"use client";
import { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { Check, Download, KeyRound, Loader2, Redo2, RotateCcw, Undo2 } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { ErrorBox, Loading, TabBar, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { Modal } from "@/components/modal";
import { SaveState } from "@/features/assessment/composer/composer";
import { useDraft } from "@/features/assessment/composer/use-draft";
import { downloadSrc } from "@/features/coursework/files/files";
import { sendFile } from "@/features/coursework/files/uploader";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";
import { Changes } from "./changes";
import { KeyTable } from "./key-table";
import { ReviewList, type Send } from "./review-list";
import { pictureFile } from "./originals";
import { withPicture, withText } from "./keep";
import { PageTools } from "./page-tools";
import { MAX_PAGES } from "./pages";
import { SourcePages, type Cut } from "./source-pages";
import { SourceWord } from "./source-word";
import { useOriginals, usePages } from "./use-pages";
import type { DraftQuestion, ExamImport, SourceBlock } from "@/types/api";

const POLL_MS = 1500;
const NOTHING: SourceBlock[] = [];

/** /tutor/exams/imports/[id]: waits for the file to be read, then shows it beside the questions that came out. */
export function ImportPage({ id, accountId }: { id: string; accountId: string }) {
  const { data, error, reload } = useLoad<ExamImport>(`/v1/assessments/imports/${id}`);
  const reading = data?.read.status === "READING";
  useEffect(() => {
    if (!reading) return;
    const timer = setInterval(() => void reload(), POLL_MS);
    return () => clearInterval(timer);
  }, [reading, reload]);
  const act = useAction();
  const [paging, setPaging] = useState(false); // the pages are read in the browser, so they are put right here first
  const retry = async (blocks?: SourceBlock[]) => { await api(`/v1/assessments/imports/${id}/retry`, { method: "POST", body: { blocks } }); await reload(); };
  const again = () => (data?.kind === "PAGES" ? setPaging(true) : void act.run(() => retry()));
  return (
    <>
      <Link href="/tutor/exams?tab=drafts" className="max-md:tap mb-4 inline-block text-sm text-primary hover:underline">← Đề của tôi</Link>
      {error && <ErrorBox error={error} onRetry={reload} />}
      {!data && !error && <Loading className="h-64" />}
      {data && (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
          {data.shared && <p role="alert" className="rounded-lg border border-warning/40 bg-warning-soft px-3 py-2 text-sm">Học sinh đang mở được chính tệp này trong tài liệu lớp. Nếu tệp có đáp án, thu hồi tài liệu trước khi giao bài.</p>}
          {reading && (
            <p role="status" className="flex items-center gap-2 rounded-lg border bg-white px-3 py-2 text-sm">
              <Loader2 className="size-4 animate-spin text-muted-foreground" aria-hidden /> {data.read.waiting ? "Đang chờ tới lượt đọc. Bạn có thể rời trang này rồi quay lại." : "Đang đọc tệp…"}
            </p>
          )}
          {data.read.status === "FAILED" && (
            <div role="alert" className="grid gap-2 rounded-lg border border-destructive/40 bg-white px-3 py-2 text-sm">
              <p className="text-destructive">{data.read.message ?? "Không đọc được tệp."}</p>
              <p className="text-muted-foreground">Sửa tệp rồi nhập lại thành đề mới, hoặc đọc lại tệp này. <a className="text-primary hover:underline" href="/mau-de/mau-de-lumi.docx" download>Tải đề mẫu</a></p>
              <Button variant="outline" className="w-fit" disabled={act.pending} onClick={again}><RotateCcw aria-hidden /> Đọc lại tệp</Button>
            </div>
          )}
          <ErrorBox error={act.error} />
          {data.pending ? <Changes key={data.read.no} view={data} onDone={() => void reload()} />
            : data.appliedNo !== null && <Review key={data.appliedNo} view={data} accountId={accountId} reload={reload} onAgain={again} busy={act.pending || reading} />}
          <GuardedModal wide full title="Đọc lại các trang" open={paging} onClose={() => setPaging(false)}>
            {(setDirty) => <PagesAgain files={data.files} setDirty={setDirty} onRead={async (blocks) => { await retry(blocks); setPaging(false); }} />}
          </GuardedModal>
        </div>
      )}
    </>
  );
}

function PagesAgain({ files, setDirty, onRead }: { files: ExamImport["files"]; setDirty: (dirty: boolean) => void; onRead: (blocks: SourceBlock[]) => Promise<void> }) {
  const tool = usePages(files), { run, error, pending } = useAction();
  const names = useMemo(() => new Map(files.map((f) => [f.id, f.name])), [files]);
  const count = tool.pages.filter((p) => !p.removed).length;
  useUnsaved(setDirty, tool.running);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <PageTools tool={tool} names={names} />
      <ErrorBox error={error} />
      <Button className="w-fit" disabled={pending || count === 0 || count > MAX_PAGES} onClick={() => void run(async () => { const blocks = await tool.read(); if (blocks) { setDirty(false); await onRead(blocks); } })}>{tool.running ? "Đang đọc các trang…" : "Đọc lại"}</Button>
    </div>
  );
}

function Review({ view, accountId, reload, onAgain, busy }: { view: ExamImport; accountId: string; reload: () => Promise<void>; onAgain: () => void; busy: boolean }) {
  const store = useDraft(view.draftId, accountId);
  const { draft, questions, request, reload: reloadDraft } = store;
  const [side, setSide] = useState<"goc" | "chuyen">("chuyen"); // on a narrow screen
  const [selected, setSelected] = useState<string | null>(null);
  const [pairing, setPairing] = useState(false);
  const { run, error, pending } = useAction();
  const send: Send = useCallback(async (path, body) => {
    try {
      await request((d) => api(`/v1/assessments${path}`, { method: "POST", body: { revision: d.revision, ...body } }), true);
    } finally {
      await Promise.all([reload(), reloadDraft()]);
    }
  }, [request, reload, reloadDraft]);
  const originals = useOriginals();
  const current = questions?.find((q) => q.id === selected) ?? null;
  const put = async (q: DraftQuestion, cuts: Cut[]) => {
    const ids: string[] = [];
    for (const { box, ...page } of cuts) {
      const file = await pictureFile(await originals!.draw({ ...page, turns: 0, crop: box }, 1600), `hinh-cau-${q.position}.jpg`);
      ids.push((await sendFile(crypto.randomUUID(), file, () => {}, new AbortController().signal)).id);
    }
    store.editWith(q.id, (now) => ids.reduce<Pick<DraftQuestion, "content" | "explanation" | "body">>((t, id) => ({ ...t, ...withPicture(t, id, `Hình câu ${q.position}`) }), { content: now.content, explanation: now.explanation, body: now.body }));
  };
  const unreadable = useMemo(() => new Map(view.questions.map((o) => [o.questionId, view.blocks.filter((b) => b.kind === "UNREADABLE" && o.blocks.includes(b.id)).flatMap((b): Cut[] => (b.page && b.box ? [{ ...b.page, box: b.box }] : []))])), [view]);
  const marked = useMemo(() => {
    const ids = view.questions.find((q) => q.questionId === selected)?.blocks ?? [];
    return ids.length > 0 ? view.blocks.filter((b) => ids.includes(b.id)) : NOTHING;
  }, [view, selected]);
  if (store.loadError) return <ErrorBox error={store.loadError} onRetry={() => void reloadDraft()} />;
  if (!draft || !questions) return <Loading className="h-64" />;
  const readOnly = draft.status === "ARCHIVED";
  const unsure = questions.filter((q) => q.problems.length > 0).length, unread = questions.filter((q) => !q.reviewed).length;
  const places = view.questions.flatMap((o) => { const q = questions.find((x) => x.id === o.questionId); return q && o.refs.length === 1 ? [{ ref: o.refs[0], position: q.position }] : []; }).sort((a, b) => a.position - b.position);
  const file = view.files[0];
  return (
    <>
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-2xl font-bold tracking-tight wrap-anywhere text-heading">{draft.title}</h1>
          <p className="mt-1 text-sm text-muted-foreground">{questions.length} câu · {unsure > 0 ? `${unsure} câu có chỗ chưa rõ · ` : ""}{unread > 0 ? `${unread} câu chưa xem` : "đã xem hết"}</p>
        </div>
        <div className="flex flex-wrap gap-2">
          {!readOnly && <Button variant="outline" disabled={busy} onClick={onAgain}><RotateCcw aria-hidden /> Đọc lại tệp</Button>}
          {!readOnly && view.keyTable && <Button variant="outline" onClick={() => setPairing(true)}><KeyRound aria-hidden /> Bảng đáp án</Button>}
          <Link href={`/tutor/exams/drafts/${draft.id}`} className={buttonVariants()}>Mở trình soạn đề</Link>
        </div>
      </header>
      {view.missing.length > 0 && !readOnly && <p role="alert" className="rounded-lg border border-warning/40 bg-warning-soft px-3 py-2 text-sm">Không thấy câu {view.missing.join(", ")} của bản gốc. Câu đó có thể nằm lẫn trong câu trước: bấm “Tách câu” ở câu đó, hoặc thêm câu mới.</p>}
      {view.keyTable && !view.keyTable.matched && !readOnly && (
        <p role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-warning/40 bg-warning-soft px-3 py-2 text-sm">Bảng đáp án không khớp số câu nên chưa dùng đáp án nào trong bảng.
          <Button variant="outline" onClick={() => setPairing(true)}>Ghép bảng đáp án</Button></p>
      )}
      <div className="lg:hidden"><TabBar tabs={[["chuyen", "Bản chuyển đổi"], ["goc", "Bản gốc"]] as const} value={side} onChange={setSide} /></div>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
        <section aria-label="Bản gốc" className={cn("lg:block", side === "chuyen" && "hidden")}>
          <div className="sticky top-16 flex h-[calc(100dvh-5rem)] flex-col overflow-hidden rounded-xl border bg-white">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b px-3 py-2 text-sm">
              <span className="min-w-0 wrap-anywhere text-muted-foreground">{file.name}{view.files.length > 1 && ` và ${view.files.length - 1} tệp khác`}</span>
              {!file.purged && view.files.length === 1 && <a href={downloadSrc(file.id)} className="flex items-center gap-1 text-primary hover:underline"><Download className="size-4" aria-hidden /> Tải về</a>}
            </div>
            <div className="min-h-0 flex-1">{file.purged ? <p className="p-4 text-sm text-muted-foreground">Tệp gốc đã xóa vì hết thời hạn lưu.</p> : view.kind === "DOCX" ? <SourceWord fileId={file.id} blocks={marked} visible={side === "goc"} />
              : !originals ? <Loading className="m-4 h-40" /> : <SourcePages originals={originals} blocks={view.blocks} marked={marked} visible={side === "goc"} target={current && `câu ${current.position}`}
                onPicture={readOnly ? undefined : async (cut) => { if (current) await put(current, [cut]); }} onText={(text) => { if (current) store.edit(current.id, withText(current, text)); }} />}</div>
          </div>
        </section>
        <section aria-label="Bản chuyển đổi" className={cn("min-w-0 lg:block", side === "goc" && "hidden")}>
          {!readOnly && (
            <div className="sticky top-14 z-10 mb-4 flex flex-wrap items-center gap-2 rounded-lg border bg-white px-3 py-2">
              <SaveState store={store} />
              <span className="ml-auto flex gap-1">
                <Button size="icon-lg" variant="ghost" aria-label="Hoàn tác" title="Hoàn tác" disabled={!store.canUndo} onClick={() => void run(store.undo)}><Undo2 aria-hidden /></Button>
                <Button size="icon-lg" variant="ghost" aria-label="Làm lại" title="Làm lại" disabled={!store.canRedo} onClick={() => void run(store.redo)}><Redo2 aria-hidden /></Button>
              </span>
              {unread > unsure && <Button variant="outline" disabled={pending} onClick={() => void run(() => store.setAll(questions.filter((q) => !q.reviewed && q.problems.length === 0).map((q) => q.id), "reviewed", true))}><Check aria-hidden /> Đã đọc {unread - unsure} câu không có vấn đề</Button>}
            </div>
          )}
          <ErrorBox error={error} />
          <ReviewList store={store} draft={draft} questions={questions} view={view} selected={selected} onSelect={setSelected} onShow={(id) => { setSelected(id); setSide("goc"); }} send={send}
            unreadable={originals && view.kind === "PAGES" ? unreadable : undefined} onKeep={async (q) => { await put(q, unreadable.get(q.id)!); await store.settle(q.id, ["UNREADABLE"]); }} />
        </section>
      </div>
      <Modal title="Bảng đáp án trong tệp" open={pairing} onClose={() => setPairing(false)}>
        {view.keyTable && <KeyTable table={view.keyTable} places={places} onPair={(body) => send(`/imports/${view.id}/keys`, body)} />}
      </Modal>
    </>
  );
}
