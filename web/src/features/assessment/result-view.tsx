"use client";
import { useCallback, useEffect, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { RichText } from "@/components/rich-text";
import { Explain } from "@/features/assessment/explain";
import { EXAM_KIND, OUTCOME, QUESTION_TYPE } from "@/config/labels";
import { FileList } from "@/features/coursework/files/files-field";
import { useLeaveGuard } from "@/features/coursework/lessons/use-leave-guard";
import { useHashTarget } from "@/hooks/use-hash-target";
import { fmtDateTime, fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { GradeForm, HandBack } from "./grade-exam";
import { AskByNumber, AskReview, DecideReview, ReviewOutcome } from "./score-review";
import { QuestionView } from "./questions/question-view";
import { numberOf } from "./questions/groups";
import { Sections } from "./questions/sections";
import { PaperSplit, usePaper } from "./paper-view";
import type { AttemptSummary, ExamResult, PaperPlace, ResultItem } from "@/types/api";

/**
 * Graded attempt (P16): score, the tutor's comment, then, unless the tutor keeps the answers closed, per-topic scores and every question with the
 * chosen and the correct answer and the explanation. children go between the scores and the questions. onChanged: loads the result again after the tutor marked something or the learner asked about it.
 * onUnsaved: whether the tutor typed something that is not saved.
 */
export function ResultView({ result: r, tutor, onChanged, onUnsaved, children }: { result: ExamResult; tutor?: boolean; onChanged: () => Promise<void>; onUnsaved?: (any: boolean) => void; children?: React.ReactNode }) {
  const a = r.attempt, path = `/v1/assessments/exams/${r.exam.id}/attempts/${a.id}`;
  const essays = r.exam.questionCount > a.total;
  const byPoints = r.items.some((i) => i.type !== "MULTIPLE_CHOICE"); // right or wrong does not tell it all
  const waiting = r.items.filter((i) => i.type === "ESSAY" && i.points === null).map((i) => numberOf(i.position, i.paper));
  const [unsaved, setUnsaved] = useState<number[]>([]);
  const onDirty = useCallback((no: number, dirty: boolean) => setUnsaved((now) => (now.includes(no) === dirty ? now : dirty ? [...now, no].sort((a, b) => a - b) : now.filter((n) => n !== no))), []);
  const typing = unsaved.length > 0;
  useLeaveGuard(typing);
  useEffect(() => { onUnsaved?.(typing); return () => onUnsaved?.(false); }, [typing, onUnsaved]);
  const paper = usePaper(), { open } = paper;
  useHashTarget(true);
  const questions = <Sections layout={r} items={r.items} render={(item) => <Item key={item.position} item={item} tutor={tutor} attempt={a} path={path} onChanged={onChanged} onDirty={onDirty} onPage={open} />} />;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <Card>
        <CardHeader><CardTitle>{EXAM_KIND[r.exam.kind]} · {r.exam.title}</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <div className="flex flex-wrap items-baseline gap-x-4 gap-y-1">
            {a.score === null ? <Badge variant={a.waiting ? "warning" : "outline"} className="self-center">{a.waiting ? "Chờ chấm tự luận" : "Chưa mở điểm"}</Badge>
              : <span className="text-3xl font-semibold text-primary">{fmtScore(a.score)}<span className="text-base font-normal text-muted-foreground">/10 điểm</span></span>}
            <span>{[a.total > 0 && a.correctCount !== null && `${a.correctCount}/${a.total} câu ${essays ? "máy chấm " : ""}đúng`, r.percent !== null && `${fmtScore(r.percent)}%`].filter(Boolean).join(" · ")}</span>
            {r.exam.maxAttempts > 1 && <span>Lượt {a.no}/{r.exam.maxAttempts}</span>}
            {a.variantCode && <span>Mã đề {a.variantCode}</span>}
            <span className="text-muted-foreground">Nộp lúc {fmtDateTime(a.submittedAt)}</span>
            {a.late && <Badge variant="destructive">Nộp muộn</Badge>}
            {a.submitKind === "AUTO" && <Badge variant="outline">Tự nộp khi hết giờ</Badge>}
          </div>
          {a.waiting && (
            tutor ? <HandBack path={path} waiting={waiting} unsaved={unsaved} onDone={onChanged} />
              : <p className="rounded-lg bg-warning-soft px-3 py-2">Gia sư đang chấm phần tự luận. Bạn nhận thông báo khi bài được trả.</p>
          )}
          {r.byTopic.length > 0 && <div className="grid gap-2">
            <span className="font-medium">Theo chủ đề</span>
            {r.byTopic.map((t) => (
              <div key={t.topic} className="grid grid-cols-[minmax(0,10rem)_1fr_auto] items-center gap-3">
                <span className="truncate" title={t.topic}>{t.topic}</span>
                <div aria-hidden className="h-2 overflow-hidden rounded-full bg-muted"><div className="h-full rounded-full bg-primary" style={{ width: `${t.percent ?? 0}%` }} /></div>
                <span className={cn("text-right tabular-nums text-muted-foreground", byPoints ? "w-32" : "w-24")}>
                  {t.percent === null ? "Chờ chấm" : `${byPoints ? `${fmtScore(t.points)}/${fmtScore(t.maxPoints)}đ` : `${t.correct}/${t.total}`} · ${fmtScore(t.percent)}%`}
                </span>
              </div>
            ))}
          </div>}
        </CardContent>
      </Card>
      {children}
      {!tutor && r.exam.tutorComment && (
        <Card>
          <CardHeader><CardTitle>Nhận xét của gia sư</CardTitle></CardHeader>
          <CardContent><p className="text-sm whitespace-pre-line wrap-anywhere">{r.exam.tutorComment}</p></CardContent>
        </Card>
      )}
      {!r.answersVisible && (
        <p className="rounded-lg border border-dashed px-4 py-3 text-sm text-muted-foreground">
          Đáp án của bài này chưa mở{r.exam.answerPolicy === "AFTER_DUE" && r.exam.dueAt ? `, chờ tới sau hạn nộp ${fmtDateTime(r.exam.dueAt)}` : r.exam.answerPolicy === "AFTER_SUBMIT" ? " vì bạn còn lượt thi" : ""}. Khi đáp án mở, bạn xem được câu đúng, câu sai và điểm theo chủ đề.
        </p>
      )}
      {!tutor && !r.answersVisible && a.score !== null && a.score < 10 && <AskByNumber path={path} count={r.exam.questionCount} until={a.reviewUntil} onDone={onChanged} />}
      {r.answersVisible && !r.explanationsVisible && <p className="text-sm text-muted-foreground">Lời giải của bài này chưa mở.</p>}
      {r.pages.length > 0 ? <PaperSplit pages={r.pages} paper={paper}>{questions}</PaperSplit> : questions}
    </div>
  );
}

function Item({ item, tutor, attempt, path, onChanged, onDirty, onPage }: {
  onPage: (at: PaperPlace) => void; item: ResultItem; tutor?: boolean; attempt: AttemptSummary; path: string; onChanged: () => Promise<void>; onDirty: (no: number, dirty: boolean) => void;
}) {
  const essay = item.type === "ESSAY", { paper } = item, no = numberOf(item.position, paper);
  const [outcome, tone] = OUTCOME[item.outcome];
  const classic = item.type === "MULTIPLE_CHOICE" && item.format === "PLAIN" && item.options.length === 4 && !item.stimulusId; // all AI explains
  return (
    <li id={`q${item.position}`} className="grid scroll-mt-20 grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-white p-3 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-medium">Câu {no}{item.type !== "MULTIPLE_CHOICE" && ` · ${QUESTION_TYPE[item.type]}`}</span>
        <span className="flex flex-wrap items-center gap-2">
          {paper && <Button size="sm" variant="ghost" className="text-primary" aria-label={`Xem câu ${no} ở trang ${paper.page}`} onClick={() => onPage(paper)}>Trang {paper.page}</Button>}
          {item.points !== null && <span className="text-muted-foreground tabular-nums">{fmtScore(item.points)}/{fmtScore(item.maxPoints)} điểm</span>}
          {(!essay || item.points === null || item.outcome === "BLANK") && <Badge variant={tone}>{outcome}</Badge>}
        </span>
      </div>
      <QuestionView question={item} label={`câu ${no}`} answer={item.chosen} solution={{ correct: item.correctOption, accepted: item.accepted }} by={tutor ? "Học sinh trả lời" : "Bạn trả lời"} />
      {item.text !== null && (
        <div className="grid gap-1 rounded-md border px-3 py-2">
          <span className="text-xs text-muted-foreground">{tutor ? "Bài làm của học sinh" : "Bài làm của bạn"}</span>
          <p className="leading-relaxed whitespace-pre-line wrap-anywhere">{item.text}</p>
        </div>
      )}
      {item.files.length > 0 && <div className="grid gap-1"><span className="text-xs text-muted-foreground">Ảnh bài giải</span><FileList files={item.files} /></div>}
      {item.explanation && <div className="rounded-md bg-muted px-2 py-1.5 text-muted-foreground">{essay ? "Gợi ý làm bài" : "Giải thích"}: <RichText text={item.explanation} format={item.format} /></div>}
      {item.criteria && (!tutor || item.review?.status === "OPEN") && (
        <ul className="grid gap-1 rounded-md border px-3 py-2">{item.rubric.map((c) => <li key={c.id} className="flex justify-between gap-3"><span className="wrap-anywhere">{c.name}</span><span className="shrink-0 tabular-nums">{fmtScore(item.criteria![c.id])}/{fmtScore(c.points)}</span></li>)}</ul>
      )}
      {!tutor && item.comment && <div className="grid gap-1 rounded-md bg-accent px-3 py-2"><span className="text-xs">Nhận xét của gia sư</span><p className="whitespace-pre-line wrap-anywhere">{item.comment}</p></div>}
      {!tutor && item.marked.length > 0 && <div className="grid gap-1"><span className="text-xs text-muted-foreground">Bài gia sư đã chữa</span><FileList files={item.marked} /></div>}
      <ReviewOutcome item={item} />
      {tutor ? (item.review?.status === "OPEN" ? <DecideReview review={item.review} item={item} no={no} onDone={onChanged} onDirty={onDirty} />
        : !(essay && item.outcome === "BLANK") && <GradeForm path={path} item={item} no={no} returned={attempt.returnedAt !== null} onSaved={onChanged} onDirty={onDirty} />)
        : <AskReview path={path} item={item} no={no} until={attempt.reviewUntil} onDone={onChanged} />}
      {classic && item.outcome !== "RIGHT" && <Explain path={path} position={item.position} role={tutor ? "TUTOR" : "LEARNER"} />}
      <span className="text-xs text-muted-foreground">Chủ đề: {item.topic}</span>
    </li>
  );
}
