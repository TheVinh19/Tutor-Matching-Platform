"use client";
import { useState } from "react";
import { Empty, ErrorBox, Loading, NativeSelect, StatusBadge } from "@/components/common";
import { MathText } from "@/components/math-text";
import { SUBMISSION_STATE } from "@/config/labels";
import { useHashTarget } from "@/hooks/use-hash-target";
import { useLoad } from "@/hooks/use-load";
import { fmtDateTime } from "@/lib/api";
import type { HomeworkQuestion, HomeworkResult, LearnerSubmission, SubmissionLine } from "@/types/api";
import { FileList } from "../files/files-field";
import { HomeworkBody, Options, Question, RedoNote, shownToLearner } from "../homework/homework-body";
import { pointsText } from "./marks";

/** "8,5/10 điểm" */
export const scoreText = (score: number | null, max: number | null) => (score === null ? "" : `${pointsText(score)}${max ? `/${pointsText(max)}` : ""} điểm`);

/** One result as it was returned. max null: only remarks. questions: also says what was given to each; the newest result has that beside the answers. */
export function ResultCard({ r, max, newest, questions = [] }: { r: HomeworkResult; max: number | null; newest: boolean; questions?: { id: string; points: number | null }[] }) {
  const each = questions.flatMap((q, i) => (r.marks.points[q.id] !== undefined || r.marks.notes[q.id] ? [{ ...q, no: i + 1, got: r.marks.points[q.id], note: r.marks.notes[q.id] }] : []));
  return (
    <section className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-xl border bg-white p-4 text-sm">
      <div className="flex flex-wrap items-baseline justify-between gap-2"><h3 className="text-base font-semibold text-heading">{r.score === null ? "Nhận xét của gia sư" : scoreText(r.score, max)}</h3><span className="text-xs text-muted-foreground">{r.actorId ? "" : "Chấm tự động · "}{fmtDateTime(r.createdAt)}{!newest && " · đã được sửa"}</span></div>
      {r.reason && <p className="rounded-lg bg-warning-soft px-3 py-2 text-warning"><span className="font-medium">Lý do sửa kết quả:</span> {r.reason}</p>}
      {r.marks.comment && <MathText text={r.marks.comment} />}
      {each.length > 0 && <ul className="grid gap-2">{each.map((q) => <li key={q.id}><p className="font-medium">Câu {q.no}{q.got !== undefined && `: ${scoreText(q.got, q.points)}`}</p>{q.note && <MathText text={q.note} />}</li>)}</ul>}
      <FileList files={r.files} />
    </section>
  );
}

/** What was answered to one question, and what was said about it. */
export function Answered({ q, no, answer, right, result, children }: { q: HomeworkQuestion; no: number; answer?: string; right?: boolean; result?: HomeworkResult; children?: React.ReactNode }) {
  const points = result?.marks.points[q.id];
  const note = result?.marks.notes[q.id];
  return (
    <Question q={q} no={no}>
      {q.options.length > 0 ? <Options q={q} chosen={answer} right={right} /> : answer ? <div className="rounded-lg bg-muted px-3 py-2"><MathText text={answer} /></div> : null}
      {!answer && <p className="text-muted-foreground italic">Không trả lời</p>}
      {(points !== undefined || note) && <div className="rounded-lg border-l-4 border-primary bg-accent px-3 py-2">{points !== undefined && <p className="font-medium">{pointsText(points)}{q.points !== null && `/${pointsText(q.points)}`} điểm</p>}{note && <MathText text={note} />}</div>}
      {children}
    </Question>
  );
}

/** Everything the learner handed in, one submission at a time, with what came back. */
export function MyResults({ id, lines, no, onNo }: { id: string; lines: SubmissionLine[]; no: number; onNo: (no: number) => void }) {
  const line = lines.find((l) => l.no === no) ?? lines[0];
  const loaded = useLoad<LearnerSubmission>(line ? `/v1/coursework/homework/${id}/submissions/${line.no}` : null);
  const [older, setOlder] = useState(false);
  useHashTarget(!!loaded.data);
  if (!line) return <Empty>Bạn chưa nộp bài này.</Empty>;
  const s = loaded.data?.no === line.no ? loaded.data : null;
  const results = [...(s?.results ?? [])].reverse();
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <div className="flex flex-wrap items-center gap-3">
        {lines.length > 1 ? <label className="flex items-center gap-2">Lần nộp<NativeSelect className="w-auto" value={line.no} onChange={(e) => onNo(Number(e.target.value))}>{lines.map((l) => <option key={l.no} value={l.no}>{l.no} · {fmtDateTime(l.submittedAt)}</option>)}</NativeSelect></label> : <span>Nộp {fmtDateTime(line.submittedAt)}</span>}
        <StatusBadge value={SUBMISSION_STATE[line.state]} />{line.late && <StatusBadge value={["Nộp muộn", "warning"]} />}{line.correction && <StatusBadge value={["Bài sửa", "outline"]} />}
      </div>
      {loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : !s ? <Loading className="h-64" /> : (
        <>
          {results.length > 0 ? <ResultCard r={results[0]} max={s.content.maxPoints} newest /> : s.content.mode !== "CONFIRM" && line.state !== "REDO" && line.state !== "REPLACED" && <p className="text-muted-foreground">{line.state === "GRADING" ? "Gia sư đang chấm bài này." : "Bài đang chờ gia sư chấm. Kết quả hiện ở đây khi gia sư trả bài."}</p>}
          {results.length > 1 && <details open={older} onToggle={(e) => setOlder(e.currentTarget.open)}><summary className="w-fit cursor-pointer text-muted-foreground">Xem {results.length - 1} kết quả trước khi sửa</summary><div className="mt-2 grid gap-2">{results.slice(1).map((r) => <ResultCard key={r.no} r={r} max={s.content.maxPoints} questions={s.content.questions} newest={false} />)}</div></details>}
          {s.redo && <RedoNote redo={s.redo} questions={s.content.questions} />}
          <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
            <h3 className="text-base font-semibold text-heading">Bài đã nộp</h3>
            {s.text && <div className="rounded-xl border bg-white p-4"><MathText text={s.text} /></div>}
            <FileList files={s.files} />
            <HomeworkBody c={{ ...shownToLearner(s.content) }} question={(q, n) => <Answered key={q.id} q={q} no={n} answer={s.answers[q.id]} right={s.right?.[q.id]} result={results[0]} />} />
          </section>
        </>
      )}
    </div>
  );
}
