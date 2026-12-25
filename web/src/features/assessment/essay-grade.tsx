"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, useAction } from "@/components/common";
import { api, fmtScore } from "@/lib/api";
import type { ExamResult, ResultItem } from "@/types/api";

/** Points and comment of the tutor for one essay; both can be corrected later. */
export function EssayGrade({ examId, item, onGraded }: { examId: string; item: ResultItem; onGraded: (r: ExamResult) => void }) {
  const [points, setPoints] = useState(item.points?.toString() ?? "");
  const [comment, setComment] = useState(item.comment ?? "");
  const [saved, setSaved] = useState(false);
  const { run, pending, error } = useAction();
  const same = points !== "" && Number(points) === item.points && comment.trim() === (item.comment ?? "");
  return (
    <form className="grid gap-3 rounded-lg border border-primary/40 p-3" onSubmit={async (e) => {
      e.preventDefault();
      setSaved(await run(async () => onGraded(await api<ExamResult>(`/v1/assessments/exams/${examId}/questions/${item.position}/grade`, { method: "PUT", body: { points: Number(points), comment } }))));
    }}>
      <Field label={`Điểm bài viết câu ${item.position} (0 đến ${fmtScore(item.maxPoints)})`}>
        <Input type="number" required min={0} max={item.maxPoints ?? 10} step="0.01" className="w-32" value={points} onChange={(e) => { setPoints(e.target.value); setSaved(false); }} />
      </Field>
      <Field label="Nhận xét bài viết" optional>
        <Textarea maxLength={2000} value={comment} onChange={(e) => { setComment(e.target.value); setSaved(false); }} />
      </Field>
      <ErrorBox error={error} />
      <div className="flex flex-wrap items-center gap-3">
        <Button type="submit" disabled={pending || same}>{pending ? "Đang lưu…" : item.points === null ? "Lưu điểm" : "Sửa điểm"}</Button>
        <span role="status" className="text-muted-foreground">{saved ? "Đã lưu điểm." : ""}</span>
      </div>
    </form>
  );
}
