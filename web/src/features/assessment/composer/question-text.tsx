import { MathText } from "@/components/math-text";
import { QuestionView } from "@/features/assessment/questions/question-view";
import type { DraftQuestion, Question } from "@/types/api";

/** Closed until the tutor wants to read it. */
export function Explanation({ text }: { text: string }) {
  return (
    <details onClick={(e) => e.stopPropagation()}>
      <summary className="w-fit cursor-pointer text-muted-foreground hover:text-foreground">Lời giải</summary>
      <MathText text={text} className="mt-1 rounded-lg bg-muted px-3 py-2" />
    </details>
  );
}

/** A question of a draft or of the bank. answers, for tutors and admins: with what is right and the explanation. */
export function QuestionText({ q, answers }: { q: Pick<DraftQuestion | Question, "type" | "content" | "body" | "explanation">; answers?: boolean }) {
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2 text-sm">
      <QuestionView question={{ type: q.type, format: q.body.format, content: q.content, options: q.body.options.map((o) => o.text) }} label="câu hỏi" solution={answers ? q.body : undefined} />
      {answers && q.explanation && <Explanation text={q.explanation} />}
    </div>
  );
}
