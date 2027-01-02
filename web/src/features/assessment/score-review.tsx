"use client";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { useNow } from "@/hooks/use-now";
import { api, fmtDateTime, fmtScore } from "@/lib/api";
import { PointsInput } from "./grade-exam";
import { given, sameMarks, typedOf } from "./grading";
import type { ResultItem, ScoreReview } from "@/types/api";

/** What was asked about the points of a question, what the tutor said, and every change since the attempt was handed back. */
export function ReviewOutcome({ item: { review, changes } }: { item: ResultItem }) {
  if (!review && changes.length === 0) return null;
  return (
    <div className="grid gap-1 rounded-md border px-3 py-2">
      {review && <p className="wrap-anywhere"><span className="font-medium">Xin xem lại điểm:</span> {review.reason}</p>}
      {review && <p className="wrap-anywhere">{review.status === "OPEN" ? <span className="text-muted-foreground">Gia sư chưa trả lời.</span> : <><span className="font-medium">Gia sư {review.status === "KEPT" ? "giữ điểm" : "đổi điểm"}:</span> {review.answer}</>}</p>}
      {changes.map((c) => (
        <p key={c.createdAt} className="text-muted-foreground wrap-anywhere">Điểm đổi từ {fmtScore(c.before)} thành {fmtScore(c.after)} lúc {fmtDateTime(c.createdAt)}{c.reason !== review?.answer && `: ${c.reason}`}</p>
      ))}
    </div>
  );
}

/** The learner asks once for each question, as long as the days for it last. */
export function AskReview({ path, item, no, until, onDone }: { /** Of the attempt. */ path: string; item: ResultItem; no: number; until: string | null; onDone: () => Promise<void> }) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState("");
  const { run, pending, error } = useAction();
  const now = useNow();
  if (item.review || item.points === null || item.points >= item.maxPoints || !until || now >= Date.parse(until)) return null;
  if (!open) return <Button size="sm" variant="ghost" className="w-fit text-primary" aria-label={`Xin xem lại điểm câu ${no}`} onClick={() => setOpen(true)}>Xin xem lại điểm</Button>;
  return (
    <form className="grid gap-2 rounded-lg border p-3" onSubmit={(e) => { e.preventDefault(); void run(async () => { await api(`${path}/questions/${item.position}/review`, { method: "POST", body: { reason } }); await onDone(); }); }}>
      <Field label="Vì sao cần xem lại?" hint={`Mỗi câu hỏi được một lần, tới ${fmtDateTime(until)}.`}>
        <Textarea required autoFocus maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} />
      </Field>
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" size="sm" disabled={pending || !reason.trim()}>{pending ? "Đang gửi…" : "Gửi gia sư"}</Button>
        <Button size="sm" variant="ghost" disabled={pending} onClick={() => setOpen(false)}>Đóng</Button>
      </div>
    </form>
  );
}

/** While the answers are closed the questions are not shown, but the days to ask pass: the learner names one by its number. */
export function AskByNumber({ path, count, until, onDone }: { /** Of the attempt. */ path: string; count: number; until: string | null; onDone: () => Promise<void> }) {
  const [open, setOpen] = useState(false);
  const [no, setNo] = useState("");
  const [reason, setReason] = useState("");
  const [sent, setSent] = useState<string | null>(null);
  const { run, pending, error } = useAction();
  const now = useNow();
  if (!until || now >= Date.parse(until)) return null;
  const send = async () => {
    if (!(await run(async () => { await api(`${path}/questions/${no}/review`, { method: "POST", body: { reason } }); }))) return;
    setSent(no); setNo(""); setReason(""); setOpen(false);
    void onDone();
  };
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2 text-sm">
      {sent && <p role="status">Đã gửi yêu cầu cho câu {sent}.</p>}
      {!open ? <Button variant="outline" className="w-fit" onClick={() => setOpen(true)}>Xin xem lại điểm</Button> : (
        <form className="grid gap-3 rounded-lg border bg-white p-3" onSubmit={(e) => { e.preventDefault(); void send(); }}>
          <Field label="Câu cần xem lại" hint="Đếm theo thứ tự câu trong bài bạn đã làm.">
            <NativeSelect required autoFocus value={no} onChange={(e) => setNo(e.target.value)}><option value="">Chọn câu</option>{Array.from({ length: count }, (_, i) => <option key={i} value={i + 1}>Câu {i + 1}</option>)}</NativeSelect>
          </Field>
          <Field label="Vì sao cần xem lại?" hint={`Mỗi câu hỏi được một lần, tới ${fmtDateTime(until)}.`}><Textarea required maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
          <ErrorBox error={error} />
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={pending || !no || !reason.trim()}>{pending ? "Đang gửi…" : "Gửi gia sư"}</Button>
            <Button variant="ghost" disabled={pending} onClick={() => setOpen(false)}>Đóng</Button>
          </div>
        </form>
      )}
    </div>
  );
}

/** The tutor keeps the points or changes them, always with an answer. */
export function DecideReview({ review, item, no, onDone, onDirty }: { review: ScoreReview; item: ResultItem; no: number; onDone: () => Promise<void>; onDirty: (no: number, dirty: boolean) => void }) {
  const [typed, setTyped] = useState(() => typedOf(item));
  const [answer, setAnswer] = useState("");
  const { run, pending, error } = useAction();
  const { points, criteria } = given(item, typed);
  const dirty = !!answer.trim() || !sameMarks(item, typed);
  useEffect(() => { onDirty(no, dirty); return () => onDirty(no, false); }, [no, dirty, onDirty]);
  const decide = (body: object) => run(async () => {
    try {
      await api(`/v1/assessments/score-reviews/${review.id}`, { method: "PUT", body: { version: item.gradeVersion, ...body, answer } });
    } finally {
      await onDone(); // also after a refusal: another tab may have answered or changed the points
    }
  });
  const silent = pending || !answer.trim();
  return (
    <div role="group" aria-label={`Trả lời yêu cầu ở câu ${no}`} className="grid gap-3 rounded-lg border border-primary/40 p-3">
      <Field label="Trả lời học sinh"><Textarea required maxLength={1000} value={answer} onChange={(e) => setAnswer(e.target.value)} /></Field>
      <PointsInput item={item} no={no} typed={typed} onChange={setTyped} />
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button variant="outline" disabled={silent} onClick={() => void decide({ decision: "KEEP" })}>Giữ điểm</Button>
        <Button disabled={silent || points === null || points === item.points || points < 0 || points > item.maxPoints} onClick={() => void decide({ decision: "CHANGE", points, criteria })}>Đổi điểm</Button>
      </div>
    </div>
  );
}
