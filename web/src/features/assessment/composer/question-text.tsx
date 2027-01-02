import { Check } from "lucide-react";
import { MathText } from "@/components/math-text";
import { cn } from "@/lib/utils";
import type { Choice, DraftQuestion, Question } from "@/types/api";

export const LETTERS: Choice[] = ["A", "B", "C", "D"];

/** The four options. correct: the one to mark as right. show draws an option some other way than as it is. */
export function OptionList({ options, correct, show }: { options: string[]; correct?: Choice | null; show?: (option: string, index: number) => React.ReactNode }) {
  return (
    <ol className="grid gap-1 @md:grid-cols-2">
      {options.map((o, i) => {
        const right = LETTERS[i] === correct;
        return (
          <li key={i} className={cn("flex min-w-0 items-start gap-1.5 rounded-lg px-2 py-1", right && "bg-success-soft text-success")}>
            <span className="font-medium">{LETTERS[i]}.</span>
            {o ? show?.(o, i) ?? <MathText text={o} className="min-w-0" /> : <span className="text-muted-foreground italic">Trống</span>}
            {right && <Check className="mt-0.5 size-4 shrink-0" aria-label="Đáp án đúng" />}
          </li>
        );
      })}
    </ol>
  );
}

/** A question of the bank in the shape QuestionText draws. */
export const questionText = (q: Pick<Question, "content" | "body" | "explanation">) =>
  ({ content: q.content, options: q.body.options.map((o) => o.text), correct: q.body.correct as Choice | null, explanation: q.explanation });

/** Closed until the tutor wants to read it. */
export function Explanation({ text }: { text: string }) {
  return (
    <details onClick={(e) => e.stopPropagation()}>
      <summary className="w-fit cursor-pointer text-muted-foreground hover:text-foreground">Lời giải</summary>
      <MathText text={text} className="mt-1 rounded-lg bg-muted px-3 py-2" />
    </details>
  );
}

/** Question, options and, for the tutor, the right answer and the explanation. An essay has no options. */
export function QuestionText({ q, answers }: { q: Pick<DraftQuestion, "content" | "options" | "correct"> & { explanation: string | null }; answers?: boolean }) {
  return (
    <div className="@container grid gap-2 text-sm">
      {q.content ? <MathText text={q.content} /> : <p className="text-muted-foreground italic">Chưa có nội dung</p>}
      {q.options.length > 0 && <OptionList options={q.options} correct={answers ? q.correct : undefined} />}
      {answers && q.explanation && <Explanation text={q.explanation} />}
    </div>
  );
}
