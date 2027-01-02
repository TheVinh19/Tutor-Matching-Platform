import { Check } from "lucide-react";
import { RichText } from "@/components/rich-text";
import { fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import { LETTERS, readNumber, said, sayAccepted } from "./answer-code";
import { AnswerInput, type Answerable } from "./answer-input";
import type { AcceptedAnswer, QuestionBody, TextFormat } from "@/types/api";

/** What is right. correct is in the letters shown. */
export type Solution = { correct: string | null; accepted?: AcceptedAnswer[]; rubric?: QuestionBody["rubric"] };
/** paper: the question stands on a page of the exam, so it may have no text here. */
export type Shown = Answerable & { content: string; paper?: object | null };

/**
 * One question of any type: its text and below it, with onPick, where to answer; else what was answered (answer, null for nothing) and what is
 * right (solution), each only when given. by: who answered, such as "Bạn chọn".
 */
export function QuestionView({ question: q, label, answer, onPick, disabled, readOnly, solution, by = "Đã chọn" }: {
  question: Shown; /** "Câu 3", for a screen reader. */ label: string; answer?: string | null; onPick?: (value: string | null, writing?: boolean) => void; disabled?: boolean; readOnly?: boolean;
  solution?: Solution; by?: string;
}) {
  return (
    <div className="@container grid grid-cols-[minmax(0,1fr)] gap-2 text-sm">
      {q.content ? <RichText text={q.content} format={q.format} /> : !q.paper && <p className="text-muted-foreground italic">Chưa có nội dung</p>}
      {onPick ? <AnswerInput question={q} label={label} value={answer ?? null} disabled={disabled} readOnly={readOnly} onPick={onPick} /> : <Read q={q} answer={answer} solution={solution} by={by} />}
    </div>
  );
}

function Read({ q, answer, solution, by }: { q: Shown; answer?: string | null; solution?: Solution; by: string }) {
  switch (q.type) {
    case "TRUE_FALSE": return <Statements options={q.options} format={q.format} answer={answer} correct={solution?.correct} by={by} />;
    case "SHORT_ANSWER": return <Short numeric={q.numeric} answer={answer} accepted={solution?.accepted} by={by} />;
    case "ESSAY": return solution?.rubric?.length ? <Rubric rubric={solution.rubric} /> : null;
    default: return answer === undefined ? <OptionList options={q.options} format={q.format} correct={solution?.correct} /> : <AnsweredOptions options={q.options} format={q.format} chosen={answer} correct={solution?.correct ?? null} by={by} />;
  }
}

/** The options, in two columns where there is room. correct: the ones to mark as right. show draws an option some other way than as it is. */
export function OptionList({ options, format, correct, show }: { options: string[]; format?: TextFormat; correct?: string | null; show?: (option: string, index: number) => React.ReactNode }) {
  return (
    <ol className="grid gap-1 @md:grid-cols-2">
      {options.map((o, i) => {
        const right = !!correct?.includes(LETTERS[i]);
        return (
          <li key={i} className={cn("flex min-w-0 items-start gap-1.5 rounded-lg px-2 py-1", right && "bg-success-soft text-success")}>
            <span className="font-medium">{LETTERS[i]}.</span>
            {o ? show?.(o, i) ?? <RichText text={o} format={format} className="min-w-0" /> : options.some(Boolean) && <span className="text-muted-foreground italic">Trống</span>}
            {right && <Check className="mt-0.5 size-4 shrink-0" aria-label="Đáp án đúng" />}
          </li>
        );
      })}
    </ol>
  );
}

/** The options after an answer: the one chosen and the right one. */
export function AnsweredOptions({ options, format, chosen, correct, by }: { options: string[]; format?: TextFormat; chosen: string | null; correct: string | null; by: string }) {
  return (
    <ul className={cn("grid gap-1", options.every((o) => !o) && "grid-cols-2 @sm:grid-cols-4")}>
      {options.map((o, i) => {
        const letter = LETTERS[i], right = !!correct?.includes(letter), mine = !!chosen?.includes(letter);
        return (
          <li key={letter} className={cn("rounded-md border px-2 py-1", right && "border-success bg-success-soft", correct && mine && !right && "border-destructive bg-destructive/5")}>
            <div className="flex gap-1.5"><span className="font-medium">{letter}.</span> <RichText text={o} format={format} className="min-w-0" /></div>
            {(mine || right) && <span className="text-xs text-muted-foreground">{[mine && by, right && "Đáp án đúng"].filter(Boolean).join(" · ")}</span>}
          </li>
        );
      })}
    </ul>
  );
}

const truth = (yes: boolean | undefined) => (yes === undefined ? "chưa chọn" : yes ? "Đúng" : "Sai");
function Statements({ options, format, answer, correct, by }: { options: string[]; format?: TextFormat; answer?: string | null; correct?: string | null; by: string }) {
  return (
    <ul className="grid gap-1">
      {options.map((o, i) => {
        const letter = LETTERS[i], right = said(correct ?? null, letter), mine = said(answer ?? null, letter);
        const marked = answer !== undefined && right !== undefined;
        return (
          <li key={letter} className={cn("flex flex-wrap items-start justify-between gap-x-3 gap-y-1 rounded-md border px-2 py-1", marked && (mine === right ? "border-success bg-success-soft" : "border-destructive bg-destructive/5"))}>
            <span className="flex min-w-0 flex-1 basis-52 gap-1.5"><span className="font-medium">{letter}.</span> {o ? <RichText text={o} format={format} className="min-w-0" /> : options.some(Boolean) && <span className="text-muted-foreground italic">Trống</span>}</span>
            <span className="text-xs leading-5 text-muted-foreground">
              {[answer !== undefined && `${by}: ${truth(mine)}`, right !== undefined && (answer === undefined ? truth(right) : `Đáp án: ${truth(right)}`)].filter(Boolean).join(" · ")}
            </span>
          </li>
        );
      })}
    </ul>
  );
}

function Short({ numeric, answer, accepted, by }: { numeric?: boolean; answer?: string | null; accepted?: AcceptedAnswer[]; by: string }) {
  const read = answer && (numeric ?? accepted?.some((a) => a.kind === "NUMBER")) ? readNumber(answer) : null;
  return (
    <div className="grid gap-1">
      {answer && <p className="wrap-anywhere">{by}: <span className="font-medium">{answer}</span>{read !== null && read !== answer.trim() && <span className="text-muted-foreground"> (hiểu là {read})</span>}</p>}
      {accepted && accepted.length > 0 && <p className="w-fit rounded-md bg-success-soft px-2 py-1 wrap-anywhere text-success">Đáp án: {accepted.map(sayAccepted).join(" hoặc ")}</p>}
    </div>
  );
}

function Rubric({ rubric }: { rubric: QuestionBody["rubric"] }) {
  return (
    <ul className="grid w-fit gap-1 rounded-md bg-muted px-3 py-2">
      {rubric.map((c) => <li key={c.id} className="flex justify-between gap-4"><span className="wrap-anywhere">{c.name}</span><span className="tabular-nums">{fmtScore(c.points)}đ</span></li>)}
    </ul>
  );
}
