"use client";
import { useEffect, useState } from "react";
import Link from "next/link";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Loading, PageTitle, StatusBadge, useAction } from "@/components/common";
import { RichText } from "@/components/rich-text";
import { useToast } from "@/components/toast";
import { DIFFICULTY_LABEL, MISTAKE_SOURCE, MISTAKE_STATUS, OUTCOME } from "@/config/labels";
import { placed } from "@/features/assessment/importing/page-view";
import { QuestionView } from "@/features/assessment/questions/question-view";
import { fileSrc } from "@/features/coursework/files/files";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDate, fmtDateTime } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { reviewText, UNKNOWN_TOPIC } from "./mistakes-page";
import { Analysis } from "./analysis";
import { PractiseNews, type News } from "./practise-news";
import { usePractise } from "./practise";
import { SimilarButtons } from "./similar";
import type { MistakeAnswer, MistakeView } from "@/types/api";

const POLL_MS = 2000;
const wrong = (a: MistakeAnswer) => a.outcome === "WRONG" || a.outcome === "PARTIAL" || a.outcome === "BLANK";

/** /learner/mistakes/[key]: every answer given to one question, the latest first, and what to do about it. */
export function MistakeDetail({ id }: { id: string }) {
  const path = `/v1/assessments/mistakes/${id}`;
  const { data: m, error, reload } = useLoad<MistakeView>(path);
  const { subject } = useCatalog();
  const { toast, say } = useToast();
  const [news, setNews] = useState<News | null>(null);
  const running = !!m?.answers.some((a) => a.analyses.some((x) => x.status === "RUNNING"));
  useEffect(() => {
    if (!running) return;
    const timer = setInterval(() => void reload(), POLL_MS);
    return () => clearInterval(timer);
  }, [running, reload]);
  const practise = usePractise((text, href) => setNews({ text, href }));
  const check = useAction();
  const back = <Link href="/learner/mistakes" className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Sổ tay lỗi sai</Link>;
  if (!m) {
    return (
      <>
        {back}<PageTitle title="Câu trong sổ tay" />
        {error ? <ErrorBox error={error} onRetry={() => void reload()} /> : <Loading className="h-96" />}
        {error instanceof ApiError && error.code === "MISTAKE_NOT_FOUND" && <p className="mt-3 text-sm text-muted-foreground">Câu rời sổ tay khi điểm được sửa thành đúng hoặc gia sư đóng đáp án. Ghi chú của bạn vẫn được giữ.</p>}
      </>
    );
  }
  const last = m.type === "ESSAY" ? undefined : m.answers.find(wrong);
  const review = reviewText(m.nextReview, appNow());
  return (
    <>
      {toast}
      {back}
      <PageTitle title={m.topic ?? UNKNOWN_TOPIC} description={`${subject(m.subjectCode)} · ${DIFFICULTY_LABEL[m.difficulty]}`}><StatusBadge value={MISTAKE_STATUS[m.status]} /></PageTitle>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
        <Card><CardContent className="grid gap-3 text-sm">
          <p>{m.status === "MASTERED" ? "Bạn đã làm đúng ba lần liên tiếp, trong ít nhất hai ngày." : m.status === "WAITING" ? "Gia sư chưa chấm câu này."
            : m.type === "ESSAY" ? "Câu tự luận được tính là nắm vững khi gia sư chấm đủ điểm ba lần liên tiếp." : `Làm đúng ba lần liên tiếp trong ít nhất hai ngày để nắm vững. Hiện đúng ${m.streak} lần liên tiếp.`}
            {review && ` ${review}.`}</p>
          {m.selfCheckedAt && <p className="text-muted-foreground">Bạn đã tự đánh giá là làm lại được ngày {fmtDate(m.selfCheckedAt)}.</p>}
          <ErrorBox error={practise.error ?? check.error} />
          <PractiseNews news={news} />
          {m.practicable ? <Button className="w-fit" disabled={practise.pending} onClick={() => void practise.start([id])}>{practise.pending ? "Đang tạo…" : "Luyện lại câu này"}</Button>
            : m.type !== "ESSAY" ? <p className="text-muted-foreground">Câu này chỉ có trên trang đề nên chưa luyện riêng được. Mở bài gốc để xem lại.</p>
              : m.status !== "WAITING" && <Button variant="outline" className="w-fit" disabled={check.pending} onClick={() => void check.run(async () => { await api(`${path}/self-check`, { method: "POST" }); await reload(); say("Đã ghi lại"); })}>Đã làm lại được</Button>}
          {last && <SimilarButtons mistake={id} occurrence={last} />}
        </CardContent></Card>
        <Note path={path} saved={m.note} onSaved={() => say("Đã lưu ghi chú")} />
        <h2 className="text-lg font-semibold text-heading">Các lần đã làm</h2>
        <ol className="grid grid-cols-[minmax(0,1fr)] gap-3">{m.answers.map((a) => <li key={a.link}><Answer a={a} mistake={id} onChange={reload} /></li>)}</ol>
        {m.similar.length > 0 && <>
          <h2 className="text-lg font-semibold text-heading">Các phiên câu tương tự</h2>
          <ul className="grid gap-2 text-sm">{m.similar.map((s) => (
            <li key={s.sessionId} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border bg-white px-3 py-2">
              <span><Link href={`/learner/practice/${s.sessionId}`} className="text-primary hover:underline">Đúng {s.right}/{s.total} câu</Link> <span className="text-muted-foreground">{fmtDateTime(s.at)}</span></span>
              {s.outcome ? <StatusBadge value={OUTCOME[s.outcome]} /> : <span className="text-muted-foreground">Chưa tính, cần ít nhất 3 câu đã trả lời</span>}
            </li>
          ))}</ul>
        </>}
      </div>
    </>
  );
}

function Note({ path, saved, onSaved }: { path: string; saved: string; onSaved: () => void }) {
  const [kept, setKept] = useState(saved);
  const [note, setNote] = useState(saved);
  const act = useAction();
  return (
    <Card>
      <CardHeader><CardTitle>Ghi chú của bạn</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); void act.run(async () => { await api(`${path}/note`, { method: "PUT", body: { note } }); setKept(note); onSaved(); }); }}>
          <Textarea aria-label="Ghi chú của bạn" rows={3} maxLength={2000} placeholder="VD: quên đổi dấu khi chuyển vế" value={note} onChange={(e) => setNote(e.target.value)} />
          <ErrorBox error={act.error} />
          <Button type="submit" variant="outline" className="w-fit" disabled={act.pending || note === kept}>{act.pending ? "Đang lưu…" : "Lưu ghi chú"}</Button>
        </form>
      </CardContent>
    </Card>
  );
}

function Answer({ a, mistake, onChange }: { a: MistakeAnswer; mistake: string; onChange: () => Promise<void> }) {
  const when = `${MISTAKE_SOURCE[a.source]} ngày ${fmtDate(a.at)}`;
  return (
    <article aria-label={when} className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-white p-3 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="min-w-0"><span className="font-medium wrap-anywhere">{MISTAKE_SOURCE[a.source]}{a.title && ` · ${a.title}`}</span> <span className="text-muted-foreground">{fmtDateTime(a.at)}</span></span>
        <StatusBadge value={OUTCOME[a.outcome]} />
      </div>
      {a.passage && <RichText text={a.passage} format={a.passageFormat} className="rounded-md border px-3 py-2 leading-relaxed" />}
      {a.paper && !a.content && a.pages[a.paper.page - 1] && (
        <div className="max-h-96 overflow-auto rounded-md border" role="group" tabIndex={0} aria-label={`Trang ${a.paper.page} của đề, cuộn để xem`}>
          <div className="relative min-w-120">
            {/* A picture of any size from our own server. */}
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={fileSrc(a.pages[a.paper.page - 1])} alt={`Trang ${a.paper.page} của đề, có câu ${a.paper.no}`} className="block w-full" />
            {a.paper.box && <div aria-hidden className="pointer-events-none absolute outline-2 outline-offset-2 outline-info" style={placed(a.paper.box)} />}
          </div>
        </div>
      )}
      {a.paper && !a.content && <p className="text-muted-foreground">Câu {a.paper.no} ở trang {a.paper.page} của đề.</p>}
      <QuestionView question={a} label="câu này" answer={a.chosen} solution={{ correct: a.correctOption, accepted: a.accepted }} by="Bạn trả lời" />
      {a.text && <div className="grid gap-1 rounded-md border px-3 py-2"><span className="text-xs text-muted-foreground">Bài làm của bạn</span><p className="leading-relaxed whitespace-pre-line wrap-anywhere">{a.text}</p></div>}
      {!a.chosen && !a.text && a.type !== "ESSAY" && <p className="text-xs text-muted-foreground">Không trả lời.</p>}
      {a.explanation && <div className="rounded-md bg-muted px-2 py-1.5 text-muted-foreground">{a.type === "ESSAY" ? "Gợi ý làm bài" : "Giải thích"}: <RichText text={a.explanation} format={a.format} /></div>}
      {a.explanationClosed && <p className="text-muted-foreground">Lời giải: chưa mở.</p>}
      {a.comment && <div className="grid gap-1 rounded-md bg-accent px-3 py-2"><span className="text-xs">Nhận xét của gia sư</span><p className="whitespace-pre-line wrap-anywhere">{a.comment}</p></div>}
      {wrong(a) && <Analysis mistake={mistake} answer={a} onChange={onChange} />}
      <Link href={a.link} className={buttonVariants({ size: "sm", variant: "outline", className: "w-fit" })}>Mở bài gốc</Link>
    </article>
  );
}
