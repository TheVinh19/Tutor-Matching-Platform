"use client";
import { useState } from "react";
import { Monitor, Smartphone } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Modal } from "@/components/modal";
import { QuestionView } from "@/features/assessment/questions/question-view";
import { Sections } from "@/features/assessment/questions/sections";
import { cn } from "@/lib/utils";
import { QuestionText } from "./question-text";
import type { Draft, DraftQuestion } from "@/types/api";

/** The exam as the learner will have it, on a phone or a wide screen. The answers show only when asked for. */
export function PreviewDialog({ open, onClose, draft, questions }: { open: boolean; onClose: () => void; draft: Draft; questions: DraftQuestion[] }) {
  return <Modal title={draft.title} open={open} onClose={onClose} wide full><Exam draft={draft} questions={questions} /></Modal>;
}

function Exam({ draft, questions }: { draft: Draft; questions: DraftQuestion[] }) {
  const [phone, setPhone] = useState(false), [answers, setAnswers] = useState(false);
  const [tried, setTried] = useState<Record<string, string | null>>({});
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <div role="group" aria-label="Khổ xem trước" className="flex gap-1 max-sm:hidden">
          <Button variant={phone ? "ghost" : "secondary"} aria-pressed={!phone} onClick={() => setPhone(false)}><Monitor aria-hidden /> Toàn rộng</Button>
          <Button variant={phone ? "secondary" : "ghost"} aria-pressed={phone} onClick={() => setPhone(true)}><Smartphone aria-hidden /> Điện thoại</Button>
        </div>
        <label className="flex min-h-9 items-center gap-2"><input type="checkbox" className="size-4" checked={answers} onChange={(e) => setAnswers(e.target.checked)} /> Xem đáp án</label>
      </div>
      <p className="text-muted-foreground">{answers ? "Đáp án và lời giải chỉ bạn thấy." : "Học sinh thấy đề như dưới đây. Bạn làm thử được, câu trả lời không lưu."} {questions.length} câu · {draft.durationMinutes} phút.</p>
      <div data-testid="preview" className={cn("grid w-full grid-cols-[minmax(0,1fr)] gap-4", phone && "mx-auto max-w-[375px] rounded-xl border-4 p-3")}>
        {draft.instructions && <p className="rounded-lg bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{draft.instructions}</p>}
        <Sections layout={draft.layout} items={questions} render={(q) => (
          <li key={q.id} className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-white p-3">
            <span className="font-medium">Câu {q.position}</span>
            {answers ? <QuestionText q={q} answers />
              : <QuestionView label={`câu ${q.position}`} answer={tried[q.id] ?? null} onPick={(value) => setTried((now) => ({ ...now, [q.id]: value }))}
                question={{ type: q.type, format: q.body.format, content: q.content, options: q.options, numeric: q.body.accepted.length > 0 && q.body.accepted.every((a) => a.kind === "NUMBER") }} />}
          </li>
        )} />
      </div>
    </div>
  );
}
