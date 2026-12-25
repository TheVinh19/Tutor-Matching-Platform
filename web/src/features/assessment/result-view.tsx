"use client";
import { Check, X } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { MathText } from "@/components/math-text";
import { EXAM_KIND } from "@/config/labels";
import { fmtDateTime, fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { ExamResult } from "@/types/api";

const LETTERS = ["A", "B", "C", "D"] as const;

/** One bar 0–100%; used for topic scores and the progress chart (no chart library). */
export function PercentBar({ value, muted }: { value: number | null; muted?: boolean }) {
  const v = value ?? 0;
  return (
    <div className="h-2 w-full overflow-hidden rounded-full bg-muted" role="img" aria-label={value == null ? "Chưa có" : `${v}%`}>
      <div className={cn("h-full rounded-full", muted ? "bg-muted-foreground/40" : "bg-primary")} style={{ width: `${Math.min(100, Math.max(0, v))}%` }} />
    </div>
  );
}

/**
 * Graded attempt (P16): score, per-topic scores, the tutor's comment, then every question with the chosen and the correct answer and the
 * explanation, unless the tutor keeps the answers closed. children go between the scores and the questions.
 */
export function ResultView({ result: r, tutor, children }: { result: ExamResult; tutor?: boolean; children?: React.ReactNode }) {
  const a = r.attempt;
  return (
    <div className="grid gap-4">
      <Card>
        <CardHeader><CardTitle>{EXAM_KIND[r.exam.kind]} · {r.exam.title}</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <div className="flex flex-wrap items-baseline gap-x-4 gap-y-1">
            <span className="text-3xl font-semibold text-primary">{fmtScore(a.score)}<span className="text-base font-normal text-muted-foreground">/10 điểm</span></span>
            <span>{a.correctCount}/{a.total} câu đúng · {fmtScore(r.percent)}%</span>
            <span className="text-muted-foreground">Nộp lúc {fmtDateTime(a.submittedAt)}</span>
            {a.late && <Badge variant="destructive">Nộp muộn</Badge>}
            {a.submitKind === "AUTO" && <Badge variant="outline">Tự nộp khi hết giờ</Badge>}
          </div>
          <div className="grid gap-2">
            <span className="font-medium">Theo chủ đề</span>
            {r.byTopic.map((t) => (
              <div key={t.topic} className="grid grid-cols-[minmax(0,10rem)_1fr_auto] items-center gap-3">
                <span className="truncate" title={t.topic}>{t.topic}</span>
                <PercentBar value={t.percent} />
                <span className="w-24 text-right tabular-nums text-muted-foreground">{t.correct}/{t.total} · {fmtScore(t.percent)}%</span>
              </div>
            ))}
          </div>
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
          Gia sư chưa mở đáp án và lời giải của bài này. Bạn xem được điểm và điểm theo chủ đề ở trên.
        </p>
      )}
      <ol className="grid gap-3">
        {r.items.map((item) => (
          <li key={item.position} className="grid gap-2 rounded-lg border bg-white p-3 text-sm">
            <div className="flex items-start justify-between gap-2">
              <div className="grid min-w-0 gap-1"><span className="font-medium">Câu {item.position}</span><MathText text={item.content} /></div>
              {item.correct ? <Check className="size-5 shrink-0 text-success" aria-label="Đúng" /> : <X className="size-5 shrink-0 text-destructive" aria-label="Sai" />}
            </div>
            <ul className="grid gap-1">
              {item.options.map((o, i) => {
                const letter = LETTERS[i];
                const right = letter === item.correctOption;
                const chosen = letter === item.chosen;
                return (
                  <li key={letter} className={cn("rounded-md border px-2 py-1",
                    right && "border-success bg-success-soft", chosen && !right && "border-destructive bg-destructive/5")}>
                    <div className="flex gap-1.5"><span className="font-medium">{letter}.</span> <MathText text={o} className="min-w-0" /></div>
                    {(chosen || right) && (
                      <span className="text-xs text-muted-foreground">
                        {[chosen && (tutor ? "Học sinh chọn" : "Bạn chọn"), right && "Đáp án đúng"].filter(Boolean).join(" · ")}
                      </span>
                    )}
                  </li>
                );
              })}
            </ul>
            {!item.chosen && <p className="text-xs text-muted-foreground">Không trả lời.</p>}
            {item.explanation && <div className="rounded-md bg-muted px-2 py-1.5 text-muted-foreground">Giải thích: <MathText text={item.explanation} /></div>}
            <span className="text-xs text-muted-foreground">Chủ đề: {item.topic}</span>
          </li>
        ))}
      </ol>
    </div>
  );
}
