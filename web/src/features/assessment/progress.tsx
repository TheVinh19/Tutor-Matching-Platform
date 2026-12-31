"use client";
import { useState } from "react";
import Link from "next/link";
import { Minus, TrendingDown, TrendingUp, TriangleAlert } from "lucide-react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, Skeleton } from "@/components/common";
import { EXAM_KIND, TREND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { useCatalog } from "@/features/tutors/catalog";
import { defaultPick, MAX_COMPARED, signed, warningTexts } from "@/features/assessment/comparing";
import { submittedExams } from "@/features/assessment/gradebook";
import { examName, ScoreLine, TopicBars, TopicRadar, topicName } from "@/features/assessment/progress-charts";
import { Reports } from "@/features/assessment/reports";
import type { ExamComparison, Gradebook } from "@/types/api";

/** /…/plans/[id]/progress: submitted exams of the period and its renewals side by side (P16), and the tutor's reports on them. Every judgement comes from the server. */
export function Progress({ planId, base }: { planId: string; base: "/learner" | "/tutor" }) {
  const { data: book, error, reload } = useLoad<Gradebook>(`/v1/assessments/plans/${planId}/gradebook`);
  const { subject, level } = useCatalog();
  const done = submittedExams(book);
  const [picked, setPicked] = useState<string[] | null>(null); // null: the default choice
  const all = done.map((e) => e.exam.id);
  const chosen = picked === null ? defaultPick(all) : all.filter((id) => picked.includes(id));
  const enough = chosen.length >= 2;
  const result = useLoad<ExamComparison>(enough ? `/v1/assessments/plans/${planId}/compare?examIds=${chosen}` : null);
  const chained = (book?.planChain.length ?? 0) > 1;
  return (
    <>
      <Link href={`${base}/plans/${planId}?tab=bai-kiem-tra`} className="max-md:tap mb-4 inline-block text-sm text-primary hover:underline">← Kỳ học</Link>
      <PageTitle title={done[0] ? `Tiến bộ ${subject(done[0].exam.subjectCode)} ${level(done[0].exam.levelCode)}` : "Tiến bộ"}
        description={chained ? `Gồm bài của ${book!.planChain.length} kỳ nối tiếp (gia hạn).` : undefined} />
      {error ? <ErrorBox error={error} onRetry={() => void reload()} />
        : !book ? <p role="status" className="text-sm text-muted-foreground">Đang tải…</p>
          : done.length < 1 ? <Empty>Chưa có bài nào được nộp. Kết quả hiện ở đây sau bài đầu tiên.</Empty> : (
            <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
              <fieldset className="grid gap-2 text-sm">
                <legend className="mb-2 font-medium">Chọn bài để so sánh</legend>
                <div className="flex flex-wrap gap-2">
                  {done.map(({ exam: e, attempt }) => {
                    const on = chosen.includes(e.id);
                    return (
                      <label key={e.id} className="flex min-h-9 items-center gap-2 rounded-lg border bg-white px-3 py-1.5 has-checked:border-primary has-disabled:opacity-60">
                        <input type="checkbox" className="size-4 shrink-0 accent-primary" checked={on} disabled={!on && chosen.length >= MAX_COMPARED}
                          onChange={() => setPicked(on ? chosen.filter((id) => id !== e.id) : [...chosen, e.id])} />
                        <span className="min-w-0 wrap-anywhere">
                          {chained && `Kỳ ${book.planChain.indexOf(e.planId) + 1} · `}{EXAM_KIND[e.kind]} · {e.title}{" "}
                          <span className="whitespace-nowrap text-muted-foreground">{fmtDate(attempt?.submittedAt)}</span>
                        </span>
                      </label>
                    );
                  })}
                </div>
                {done.length > MAX_COMPARED && <p className="text-xs text-muted-foreground">So tối đa {MAX_COMPARED} bài một lần.</p>}
              </fieldset>
              {!enough ? <Empty>{done.length < 2 ? "Cần ít nhất 2 bài đã nộp để so sánh." : "Chọn ít nhất 2 bài để so sánh."}</Empty>
                : result.error ? <ErrorBox error={result.error} onRetry={() => void result.reload()} />
                  : !result.data ? <><Skeleton className="h-64 rounded-xl" /><p role="status" className="sr-only">Đang so sánh…</p></>
                    : <div aria-busy={result.loading} className={cn("grid grid-cols-[minmax(0,1fr)] gap-4", result.loading && "opacity-60")}><Compared data={result.data} base={base} /></div>}
              <Reports planId={planId} base={base} chosen={chosen} />
            </div>
          )}
    </>
  );
}

function Compared({ data: { exams, overall, topics, warnings }, base }: { data: ExamComparison; base: string }) {
  const comparable = topics.filter((t) => t.change !== null);
  const line = overall.change !== null;
  const radar = comparable.length >= 3 && comparable.length <= 10;
  return (
    <>
      {warnings.length > 0 && (
        <ul className="grid gap-1.5 rounded-lg bg-warning-soft px-4 py-3 text-sm text-warning">
          {warningTexts(warnings).map((t) => <li key={t} className="flex gap-2"><TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />{t}</li>)}
        </ul>
      )}
      <div className={cn("grid grid-cols-[minmax(0,1fr)] gap-4", (line || radar) && "xl:grid-cols-2")}>
        {(line || radar) && (
          <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-4">
            {line && (
              <Card>
                <CardHeader><CardTitle>Điểm cả bài</CardTitle></CardHeader>
                <CardContent><ScoreLine exams={exams} /></CardContent>
              </Card>
            )}
            {radar && (
              <Card>
                <CardHeader><CardTitle>Bài đầu và bài cuối</CardTitle></CardHeader>
                <CardContent><TopicRadar exams={exams} topics={comparable} /></CardContent>
              </Card>
            )}
          </div>
        )}
        {comparable.length > 0 && (
          <Card className="self-start">
            <CardHeader><CardTitle>Theo chủ đề</CardTitle></CardHeader>
            <CardContent><TopicBars exams={exams} topics={comparable} /></CardContent>
          </Card>
        )}
      </div>
      <Card>
        <CardHeader><CardTitle>Số liệu</CardTitle></CardHeader>
        <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
          <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Số liệu">
            <table className="w-full text-left [&_td]:px-3 [&_td]:py-2 [&_th]:px-3 [&_th]:py-2 [&_th:first-child]:pl-0">
              <thead>
                <tr className="border-b align-bottom">
                  <th scope="col" className="font-medium">Chủ đề</th>
                  {exams.map((e, i) => (
                    <th key={e.exam.id} scope="col" className="font-medium whitespace-nowrap">
                      <Link href={`${base}/exams/${e.exam.id}`} title={e.exam.title} className="text-primary hover:underline">{examName(exams, i)}</Link>
                      <span className="block text-xs font-normal text-muted-foreground">{fmtDate(e.attempt.submittedAt)}</span>
                    </th>
                  ))}
                  <th scope="col" className="font-medium">Thay đổi</th>
                </tr>
              </thead>
              <tbody className="tabular-nums">
                {topics.map((t) => (
                  <tr key={topicName(t)} className="border-b">
                    <th scope="row" className="min-w-36 font-normal">{topicName(t)}</th>
                    {t.cells.map((c, i) => <td key={i} className="whitespace-nowrap">{c ? <>{fmtScore(c.percent)}% <span className="text-muted-foreground">({c.total})</span></> : "—"}</td>)}
                    <td><Change value={t} /></td>
                  </tr>
                ))}
                <tr className="border-b">
                  <th scope="row" className="font-medium">Cả bài</th>
                  {exams.map((e) => <td key={e.exam.id} className="font-medium whitespace-nowrap">{fmtScore(e.percent)}% <span className="font-normal text-muted-foreground">({e.exam.questionCount})</span></td>)}
                  <td><Change value={overall} /></td>
                </tr>
                <tr className="text-muted-foreground">
                  <th scope="row" className="font-normal">Độ khó trung bình</th>
                  {exams.map((e) => <td key={e.exam.id}>{fmtScore(e.averageDifficulty)}</td>)}
                  <td className="text-xs whitespace-nowrap">1 dễ – 3 khó</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p className="text-xs text-muted-foreground">
            Số trong ngoặc là số câu. Thay đổi tính từ bài đầu đến bài cuối đang chọn, bằng điểm phần trăm; lệch từ 20 trở lên mới coi là tiến bộ hoặc giảm.
            Chủ đề có bài dưới 4 câu thì chưa đủ dữ liệu.
          </p>
        </CardContent>
      </Card>
    </>
  );
}

function Change({ value: { change, trend } }: { value: ExamComparison["overall"] }) {
  const Icon = trend === "IMPROVED" ? TrendingUp : trend === "DECLINED" ? TrendingDown : Minus;
  return (
    <span className={cn("flex items-center gap-1.5 whitespace-nowrap", trend === "IMPROVED" ? "text-success" : trend === "DECLINED" ? "text-destructive" : "text-muted-foreground")}>
      {change !== null && <><Icon aria-hidden className="size-4" />{signed(change)}</>} {TREND[trend]}
    </span>
  );
}
