"use client";
import { useId } from "react";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { RichText } from "@/components/rich-text";
import { cn } from "@/lib/utils";
import { LETTERS, readNumber, said, stated, toggled } from "./answer-code";
import type { QuestionType, TextFormat } from "@/types/api";

/** The server takes no longer essay, and no longer short answer. */
const MAX_ESSAY = 20_000, MAX_SHORT = 200;

export type Answerable = { type: QuestionType; options: string[]; format?: TextFormat; /** A number is asked for. */ numeric?: boolean };

const STEP: Record<string, number> = { ArrowDown: 1, ArrowRight: 1, ArrowUp: -1, ArrowLeft: -1 };
/** A radiogroup of buttons works with the keyboard as native radios do: one stop for Tab, the arrows choose the one before or after. */
function arrows(e: React.KeyboardEvent<HTMLElement>) {
  const all = [...e.currentTarget.querySelectorAll<HTMLButtonElement>("[role=radio]")], at = all.indexOf(e.target as HTMLButtonElement);
  if (!STEP[e.key] || at < 0) return;
  e.preventDefault();
  const next = all[(at + STEP[e.key] + all.length) % all.length];
  next.focus();
  next.click();
}

/**
 * Where the learner answers a question, whatever its type; value is written as in answer-code.ts, of an essay it is the text.
 * onPick: writing is true for a piece of a text, more will follow.
 */
export function AnswerInput({ question: { type, options, format, numeric }, label, value, disabled, readOnly, onPick }: {
  question: Answerable; label: string; value: string | null; disabled?: boolean; readOnly?: boolean; onPick: (value: string | null, writing?: boolean) => void;
}) {
  const id = useId();
  const frozen = disabled || readOnly, bare = options.every((o) => !o); // only letters: the text is on a page beside them
  if (type === "ESSAY") {
    const length = value?.length ?? 0;
    return (
      <div className="grid gap-1">
        <Textarea aria-label={`Bài viết ${label}`} aria-describedby={`${id}-count`} className="min-h-64" maxLength={MAX_ESSAY} disabled={disabled} readOnly={readOnly} value={value ?? ""}
          onChange={(e) => onPick(e.target.value || null, true)} />
        <p id={`${id}-count`} className={cn("text-xs", length >= MAX_ESSAY ? "text-destructive" : "text-muted-foreground")}>
          {length >= MAX_ESSAY ? "Đã tới độ dài tối đa của bài viết." : `${value?.trim() ? value.trim().split(/\s+/).length : 0} từ`}
        </p>
      </div>
    );
  }
  if (type === "SHORT_ANSWER") {
    const read = numeric && value?.trim() ? readNumber(value) : undefined;
    return (
      <div className="grid gap-1">
        <Input aria-label={`Câu trả lời ${label}`} aria-describedby={`${id}-read`} className="max-w-sm" autoComplete="off" maxLength={MAX_SHORT} disabled={disabled} readOnly={readOnly}
          placeholder={numeric ? "Nhập một số" : "Nhập câu trả lời"} value={value ?? ""} onChange={(e) => onPick(e.target.value || null, true)} />
        <p id={`${id}-read`} className={cn("min-h-4 text-xs", read === null ? "text-warning" : "text-muted-foreground")}>
          {read === undefined ? "" : read === null ? "Chưa đọc được thành số. Dấu phẩy hoặc chấm là dấu thập phân, không dùng để ngăn hàng nghìn." : `Hệ thống hiểu là ${read}`}
        </p>
      </div>
    );
  }
  if (type === "TRUE_FALSE") {
    return (
      <ul className={cn("grid gap-1.5", bare && "w-fit")}>
        {options.map((option, i) => {
          const letter = LETTERS[i], now = said(value, letter);
          return (
            <li key={letter} className="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-md border px-3 py-2">
              <span className={cn("flex min-w-0 gap-1.5", !bare && "flex-1 basis-52")}><span className="font-medium">{letter}.</span> <RichText text={option} format={format} className="min-w-0" /></span>
              <span role="radiogroup" aria-label={`${label}, ý ${letter}`} onKeyDown={arrows} className="flex gap-1">
                {[true, false].map((yes) => (
                  <button key={String(yes)} type="button" role="radio" aria-checked={now === yes} tabIndex={now === undefined ? yes ? 0 : -1 : now === yes ? 0 : -1} disabled={frozen} onClick={() => onPick(stated(value, letter, yes))}
                    className={cn("min-h-9 rounded-md border px-3 hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none", now === yes && "border-primary bg-primary/10 font-medium")}>
                    {yes ? "Đúng" : "Sai"}
                  </button>
                ))}
              </span>
            </li>
          );
        })}
      </ul>
    );
  }
  const several = type === "MULTI_SELECT";
  return (
    <div role={several ? "group" : "radiogroup"} aria-label={label} onKeyDown={several ? undefined : arrows} className={bare ? "flex flex-wrap gap-1.5" : "grid gap-1.5"}>
      {several && <p className="w-full text-xs text-muted-foreground">Chọn mọi phương án đúng.</p>}
      {options.map((option, i) => {
        const letter = LETTERS[i], on = !!value?.includes(letter);
        return (
          <button key={letter} type="button" role={several ? "checkbox" : "radio"} aria-checked={on} tabIndex={several || on || (!value && i === 0) ? 0 : -1} disabled={frozen} onClick={() => onPick(several ? toggled(value, letter) : letter)}
            className={cn("flex min-w-0 gap-1.5 rounded-md border px-3 py-2 text-left hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none", bare && "min-h-10 min-w-11 items-center justify-center", on && "border-primary bg-primary/10", bare && on && "ring-1 ring-primary")}>
            {several && <span aria-hidden className={cn("mt-0.5 flex size-4 shrink-0 items-center justify-center rounded border text-xs leading-none", on && "border-primary bg-primary text-primary-foreground")}>{on && "✓"}</span>}
            <span className="font-medium">{letter}{!bare && "."}</span> {!bare && <RichText text={option} format={format} className="min-w-0" />}
          </button>
        );
      })}
    </div>
  );
}
