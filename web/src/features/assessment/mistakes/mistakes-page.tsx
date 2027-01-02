"use client";
import { useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, Loading, NativeSelect, PageTitle, Pager, StatusBadge, useAction } from "@/components/common";
import { RichText } from "@/components/rich-text";
import { DIFFICULTY_LABEL, MISTAKE_SOURCE, MISTAKE_STATUS, QUESTION_TYPE } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { api, ApiError, fmtDate } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { isUuid } from "@/lib/url-state";
import { cn } from "@/lib/utils";
import { PractiseNews, type News } from "./practise-news";
import { MAX_PRACTICE, usePractise } from "./practise";
import type { Mistake, MistakeList, MistakeTopic, Reminders } from "@/types/api";

const SIZE = 20;
/** In the address, as a status: only what is to be reviewed now. */
const DUE = "DUE";
const DAY = /^\d{4}-\d{2}-\d{2}$/;
export const UNKNOWN_TOPIC = "Chưa rõ chủ đề";

/** /learner/mistakes: every question that went wrong, one line each, wherever it was asked. One subject at a time, as a practice session has one. */
export function MistakesPage() {
  const topics = useLoad<MistakeTopic[]>("/v1/assessments/mistakes/summary");
  const { subject: nameOf } = useCatalog();
  const [picked, setPicked] = useUrlState<string>("mon", "", (v) => /^[A-Z0-9_]{2,32}$/.test(v));
  const dueOf = (s: string) => (topics.data ?? []).reduce((n, t) => n + (t.subjectCode === s ? t.due : 0), 0);
  const subject = picked || (topics.data ?? []).map((t) => t.subjectCode).sort((a, b) => dueOf(b) - dueOf(a))[0] || ""; // the most to review first
  const subjects = [...new Set([...(topics.data ?? []).map((t) => t.subjectCode), ...(subject ? [subject] : [])])];
  return (
    <>
      <PageTitle title="Sổ tay lỗi sai" description="Những câu bạn từng làm sai trong bài kiểm tra, tự luyện và bài tập. Mỗi câu một dòng, chỉ mình bạn thấy." />
      {topics.error && <ErrorBox error={topics.error} onRetry={() => void topics.reload()} />}
      {(topics.error as ApiError | null)?.code === "EXAM_IN_PROGRESS" && <Link href="/learner/exams" className="mt-3 inline-block text-sm text-primary hover:underline">Về bài kiểm tra đang làm</Link>}
      {!topics.data ? !topics.error && <Loading className="h-96" /> : (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
          <Remind />
          {subjects.length > 1 && (
            <div className="flex flex-wrap gap-2" role="group" aria-label="Môn">
              {subjects.map((s) => <Button key={s} size="sm" variant={s === subject ? "default" : "outline"} aria-pressed={s === subject} onClick={() => setPicked(s)}>{nameOf(s)}{dueOf(s) > 0 && ` · ${dueOf(s)} cần ôn`}</Button>)}
            </div>
          )}
          <Notebook key={subject} subject={subject} topics={topics.data.filter((t) => t.subjectCode === subject)} />
        </div>
      )}
    </>
  );
}

function Remind() {
  const { data, error, reload } = useLoad<Reminders>("/v1/assessments/mistakes/reminders");
  const { run, pending, error: failed } = useAction();
  if (!data) return error && <ErrorBox error={error} onRetry={() => void reload()} />;
  return (
    <div className="grid gap-2">
      <label className="flex w-fit cursor-pointer items-start gap-3 text-sm">
        <input type="checkbox" className="mt-0.5 size-5 shrink-0 accent-primary" checked={data.enabled} disabled={pending}
          onChange={(e) => { const enabled = e.target.checked; void run(async () => { await api("/v1/assessments/mistakes/reminders", { method: "PUT", body: { enabled } }); await reload(); }); }} />
        <span>Nhắc tôi lúc 18:00 khi có câu cần ôn<span className="block text-muted-foreground">Mỗi ngày nhiều nhất một thông báo trên Lumi, chỉ nói số câu.</span></span>
      </label>
      <ErrorBox error={failed ?? error} />
    </div>
  );
}

function Notebook({ subject, topics }: { subject: string; topics: MistakeTopic[] }) {
  const [topic, setTopic] = useUrlState<string>("chu-de", "", isUuid);
  const [source, setSource] = useUrlState<string>("nguon", "", (v) => v in MISTAKE_SOURCE);
  const [status, setStatus] = useUrlState<string>("trang-thai", "", (v) => v === DUE || v in MISTAKE_STATUS);
  const [from, setFrom] = useUrlState<string>("tu", "", (v) => DAY.test(v));
  const [to, setTo] = useUrlState<string>("den", "", (v) => DAY.test(v));
  const filter = new URLSearchParams(Object.entries({ subject, topicId: topics.some((t) => t.topicId === topic) ? topic : "", source, ...(status === DUE ? { due: "true" } : { status }), from, to }).filter(([, v]) => v)).toString();
  return (
    <>
      {topics.length > 0 && (
        <ul className="grid gap-2 sm:grid-cols-2 xl:grid-cols-3" aria-label="Theo chủ đề">
          {topics.map((t) => <li key={t.topicId ?? ""}><TopicCard topic={t} chosen={!!topic && t.topicId === topic} onChoose={() => setTopic(t.topicId === topic ? "" : t.topicId!)} /></li>)}
        </ul>
      )}
      <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          <Field label="Nguồn" optional><NativeSelect value={source} onChange={(e) => setSource(e.target.value)}>
            <option value="">Mọi nguồn</option>{Object.entries(MISTAKE_SOURCE).map(([v, label]) => <option key={v} value={v}>{label}</option>)}
          </NativeSelect></Field>
          <Field label="Trạng thái" optional><NativeSelect value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="">Mọi câu sai</option><option value={DUE}>Cần ôn hôm nay</option>{Object.entries(MISTAKE_STATUS).map(([v, [label]]) => <option key={v} value={v}>{label}</option>)}
          </NativeSelect></Field>
          <Field label="Sai từ ngày" optional><Input type="date" max={to || undefined} value={from} onChange={(e) => setFrom(e.target.value)} /></Field>
          <Field label="Đến ngày" optional><Input type="date" min={from || undefined} value={to} onChange={(e) => setTo(e.target.value)} /></Field>
        </div>
        <Questions key={filter} filter={filter} plain={!topic && !source && !status && !from && !to} onWaiting={status === "WAITING" ? undefined : () => setStatus("WAITING")} />
      </div>
    </>
  );
}

function TopicCard({ topic: t, chosen, onChoose }: { topic: MistakeTopic; chosen: boolean; onChoose: () => void }) {
  const body = (
    <>
      <span className="font-medium wrap-anywhere">{t.topic ?? UNKNOWN_TOPIC}</span>
      <span aria-hidden className="h-2 overflow-hidden rounded-full bg-muted"><span className="block h-full rounded-full bg-success" style={{ width: `${(t.mastered / t.total) * 100}%` }} /></span>
      <span className="text-muted-foreground tabular-nums">{t.total} câu sai · {t.mastered} đã nắm vững{t.due > 0 && <span className="font-medium text-warning"> · {t.due} cần ôn</span>}</span>
    </>
  );
  const className = "grid h-full w-full content-start gap-1.5 rounded-lg border bg-white p-3 text-left text-sm";
  if (!t.topicId) return <div className={className}>{body}</div>;
  return <button type="button" aria-pressed={chosen} onClick={onChoose} className={cn(className, "hover:border-primary/50 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none", chosen && "border-primary bg-accent")}>{body}</button>;
}

function Questions({ filter, plain, onWaiting }: { filter: string; plain: boolean; onWaiting?: () => void }) {
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useLoad<MistakeList>(`/v1/assessments/mistakes?${filter}&page=${page}`);
  const [chosen, setChosen] = useState<string[]>([]);
  const [news, setNews] = useState<News | null>(null);
  const practise = usePractise((text, href) => setNews({ text, href }));
  if (!data) return error ? <ErrorBox error={error} onRetry={() => void reload()} /> : <Loading className="h-64" />;
  const possible = data.items.filter((m) => m.practicable).map((m) => m.key);
  const keys = chosen.length ? chosen : possible;
  return (
    <div className={cn("grid grid-cols-[minmax(0,1fr)] gap-3", loading && "opacity-60")} aria-busy={loading}>
      <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
        <span role="status" className="text-muted-foreground tabular-nums">{data.total} câu{data.waiting > 0 && onWaiting && <> · <button type="button" className="max-md:tap text-primary hover:underline" onClick={onWaiting}>{data.waiting} câu đang chờ gia sư chấm</button></>}</span>
      </div>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data.items.length === 0 ? <Empty>{plain ? "Chưa có câu sai nào. Câu bạn làm sai sẽ tự vào đây khi đáp án được mở." : "Không có câu nào khớp bộ lọc."}</Empty> : (
        <ul className="grid gap-2" aria-label="Câu trong sổ tay">
          {data.items.map((m) => <li key={m.key}><Line m={m} chosen={chosen.includes(m.key)} full={chosen.length >= MAX_PRACTICE}
            onChoose={(on) => { setNews(null); setChosen(on ? [...chosen, m.key] : chosen.filter((k) => k !== m.key)); }} /></li>)}
        </ul>
      )}
      <Pager page={page} size={SIZE} total={data.total} onPage={setPage} />
      <ErrorBox error={practise.error} />
      <PractiseNews news={news} />
      {keys.length > 0 && (
        <div className="sticky bottom-0 z-10 -mx-4 flex flex-wrap items-center gap-2 border-t bg-white px-4 py-3 md:mx-0 md:rounded-t-xl">
          <Button disabled={practise.pending} onClick={() => void practise.start(keys)}>{practise.pending ? "Đang tạo…" : chosen.length ? `Luyện ${keys.length} câu đã chọn` : `Luyện ${keys.length} câu trên trang này`}</Button>
          {chosen.length > 0 && <Button variant="ghost" onClick={() => setChosen([])}>Bỏ chọn</Button>}
          {chosen.length >= MAX_PRACTICE && <span className="text-sm text-muted-foreground">Mỗi lần luyện tối đa {MAX_PRACTICE} câu.</span>}
        </div>
      )}
    </div>
  );
}

/** When to look at it again, or nothing once it is known well. */
export const reviewText = (at: string | null, now: number) => (at === null ? "" : Date.parse(at) <= now ? "Cần ôn" : `Ôn lại ${fmtDate(at)}`);

function Line({ m, chosen, full, onChoose }: { m: Mistake; chosen: boolean; full: boolean; onChoose: (on: boolean) => void }) {
  const review = reviewText(m.nextReview, appNow());
  return (
    <div className={cn("flex gap-3 rounded-lg border bg-white p-3 text-sm", chosen && "border-primary bg-accent")}>
      {m.practicable
        ? <label className="-m-2 flex h-fit cursor-pointer p-2"><input type="checkbox" className="size-5 accent-primary" aria-label={`Chọn câu: ${m.content.slice(0, 60)}`} checked={chosen} disabled={full && !chosen} onChange={(e) => onChoose(e.target.checked)} /></label>
        : <span aria-hidden className="w-5 shrink-0" />}
      <div className="grid min-w-0 flex-1 gap-1.5">
        <Link href={`/learner/mistakes/${m.key}`} className="line-clamp-3 rounded-sm font-medium hover:text-primary focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
          {m.content ? <RichText text={m.content} format={m.format} /> : m.paper ? `Câu ${m.paper.no} ở trang ${m.paper.page} của đề` : "Câu không có nội dung"}
        </Link>
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-muted-foreground">
          <StatusBadge value={MISTAKE_STATUS[m.status]} />
          {m.selfCheckedAt && m.status !== "MASTERED" && <StatusBadge value={["Tự đánh giá: làm lại được", "outline"]} />}
          {m.wrong > 0 && <span>Sai {m.wrong} lần</span>}
          <span>{m.sources.map((s) => MISTAKE_SOURCE[s]).join(", ")}</span>
          {review && <span className={cn(review === "Cần ôn" && "font-medium text-warning")}>{review}</span>}
        </div>
        <span className="text-xs text-muted-foreground">{m.topic ?? UNKNOWN_TOPIC} · {DIFFICULTY_LABEL[m.difficulty]}{m.type !== "MULTIPLE_CHOICE" && ` · ${QUESTION_TYPE[m.type]}`}</span>
      </div>
    </div>
  );
}
