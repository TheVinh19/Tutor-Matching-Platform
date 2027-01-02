"use client";
import { memo, useState } from "react";
import { Check, Sparkles, TriangleAlert } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { RichText } from "@/components/rich-text";
import { Formula, MATH_TEXT } from "@/components/math-text";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { mathParts } from "@/lib/math";
import { cn } from "@/lib/utils";
import { isClassic } from "./body";
import { compare } from "./diff";
import { OptionList } from "@/features/assessment/questions/question-view";
import { Explanation } from "./question-text";
import { doing } from "./scope";
import type { Assistant } from "./assistant";
import type { AiField, AiProposal, DraftQuestion, TextFormat } from "@/types/api";

/** What only the text of today has, and what only the proposal has. */
type Side = "del" | "ins";
const MARK: Record<Side, string> = {
  del: "rounded-sm bg-destructive/10 line-through decoration-destructive/70",
  ins: "rounded-sm bg-info-soft underline decoration-info/70 underline-offset-2",
};

function Mark({ side: Tag, block, children }: { side: Side; block?: boolean; children: React.ReactNode }) {
  return <Tag className={cn(MARK[Tag], block && "block min-w-0")}><span className="sr-only">{Tag === "del" ? "Bỏ: " : "Mới: "}</span>{children}</Tag>;
}

/** One of two texts. Words the other one does not have are marked, unless the two have too little in common. */
const Words = memo(function Words({ side, text, other, format }: { side: Side; text: string; other: string; format: TextFormat }) {
  const pieces = format === "RICH" ? null : side === "del" ? compare(mathParts(text), mathParts(other))?.before : compare(mathParts(other), mathParts(text))?.after;
  if (!pieces) return <RichText text={text} format={format} />;
  return (
    <span className={MATH_TEXT}>
      {pieces.map((p, i) => {
        const shown = p.math ? <Formula source={p.text} /> : p.text;
        return p.changed ? <Mark key={i} side={side}>{shown}</Mark> : <span key={i}>{shown}</span>;
      })}
    </span>
  );
});

const PROPERTY = { CONTENT: "content", OPTIONS: "options", CORRECT: "correct", EXPLANATION: "explanation", TOPIC: "topicId", DIFFICULTY: "difficulty" } as const;
const FIELDS = Object.keys(PROPERTY) as AiField[];

/**
 * A question and what AI proposes for it, side by side; what stays the same is shown once. If the question has changed since AI was asked, AI's
 * version would replace all of it, so everything that differs is shown and taking it needs a second yes.
 */
export function Compare({ q, topic, p, busy, onDecide, onAgain, onOpen }: {
  /** topic: the name of the question's topic now. busy: AI is at work for this draft. */
  q: DraftQuestion; topic: string; p: AiProposal; busy: boolean; onDecide: Assistant["decide"]; onAgain: Assistant["again"]; onOpen: (id: string) => void;
}) {
  const { run, pending, error } = useAction();
  const [given, setGiven] = useState<number | null>(null); // the version of the question the tutor agrees to lose
  const stale = p.status === "STALE";
  const fits = isClassic(q); // else AI's version, which has four options and nothing more, would throw away what the question has become
  const differs = (f: AiField) => (stale || p.fields.includes(f)) && JSON.stringify(q[PROPERTY[f]]) !== JSON.stringify(p.after[PROPERTY[f]]);
  const content = differs("CONTENT");
  const options = differs("OPTIONS") || differs("CORRECT");
  const explanation = differs("EXPLANATION");
  const same = !FIELDS.some(differs);
  const accept = () => onDecide(p.taskId, [p.id], []);
  const overwrite = async () => {
    const [result] = await onDecide(p.taskId, [p.id], [], { [q.id]: q.version });
    if (result?.status === "STALE") throw new Error("Câu này vừa thay đổi thêm. Xem lại bản hiện tại rồi chọn");
  };

  const column = (side: Side) => {
    const [mine, other] = side === "del" ? [q, p.after] : [p.after, q];
    const format = side === "del" ? q.body.format : "PLAIN"; // all AI writes
    return (
      <div className={cn("@container grid min-w-0 content-start gap-2 rounded-lg border p-3", side === "ins" && "border-primary/50")}>
        <p className="text-xs font-medium text-muted-foreground">{side === "del" ? "Hiện tại" : "Đề xuất"}</p>
        {content && <Words side={side} format={format} text={mine.content} other={other.content} />}
        {options && (
          <OptionList options={mine.options} format={format} correct={mine.correct}
            show={(o, i) => (o === other.options[i] ? undefined : <Mark side={side} block><RichText text={o} format={format} /></Mark>)} />
        )}
        {explanation && (
          <div>
            <p className="text-xs text-muted-foreground">Lời giải</p>
            {mine.explanation ? <Words side={side} format={format} text={mine.explanation} other={other.explanation} /> : <p className="text-muted-foreground italic">Chưa có</p>}
          </div>
        )}
        {differs("TOPIC") && <p>Chủ đề: <Mark side={side}>{side === "del" ? topic : p.after.topic}</Mark></p>}
        {differs("DIFFICULTY") && <p>Độ khó: <Mark side={side}>{DIFFICULTY_LABEL[mine.difficulty]}</Mark></p>}
      </div>
    );
  };

  return (
    <div role="group" aria-label={`Đề xuất của AI cho câu ${q.position}`} className="@container grid gap-3 text-sm">
      <p>
        <span className="font-medium text-heading"><Sparkles className="mr-1 inline size-4 align-text-bottom" aria-hidden />AI đề xuất {doing(p.action, "câu này")}.</span>
        {p.instruction && <span className="text-muted-foreground wrap-anywhere"> Yêu cầu: {p.instruction}</span>}
      </p>
      {!content && <RichText text={q.content} format={q.body.format} />}
      {!content && !options && <OptionList options={q.options} format={q.body.format} correct={q.correct} />}
      {!same && <div className="grid gap-2 @lg:grid-cols-2">{column("del")}{column("ins")}</div>}
      {content && !options && <OptionList options={q.options} format={q.body.format} correct={q.correct} />}
      {!explanation && q.explanation && <Explanation text={q.explanation} format={q.body.format} />}
      {p.warning && !stale && <p className="flex items-start gap-1.5 text-warning"><TriangleAlert className="mt-0.5 size-4 shrink-0" aria-hidden /> {p.warning}</p>}
      {same ? <p>Câu này giờ đã giống bản AI đề xuất.</p>
        : stale && (
          <p className="rounded-lg bg-warning-soft px-3 py-2 text-warning">
            Câu này đã thay đổi sau khi bạn nhờ AI, nên đề xuất có thể không còn khớp.{" "}
            {fits ? "Dùng bản AI thì cả câu trở thành bản đề xuất." : "Giờ câu không còn là câu bốn phương án bằng chữ nên không dùng bản AI được."}
          </p>
        )}
      {q.locked && !same && <p className="text-muted-foreground">Câu đang khóa. Mở khóa rồi mới chấp nhận được.</p>}
      <ErrorBox error={error} />
      <div className="flex flex-wrap items-center gap-2">
        {!stale && !q.locked && <Button disabled={pending} onClick={() => void run(() => accept())}><Check aria-hidden /> Chấp nhận</Button>}
        <Button variant="outline" disabled={pending} onClick={() => void run(() => onDecide(p.taskId, [], [p.id]))}>{same ? "Bỏ đề xuất" : stale ? "Giữ bản của tôi" : "Từ chối"}</Button>
        {!stale && !q.locked && (
          <Button variant="ghost" disabled={pending} onClick={() => void run(async () => { if ((await accept())[0]?.status === "ACCEPTED") onOpen(q.id); })}>Chấp nhận rồi sửa tiếp</Button>
        )}
        {stale && !q.locked && !same && fits && (
          <>
            <Button variant="outline" disabled={pending || busy} onClick={() => void run(() => onAgain(p))}>Nhờ AI làm lại từ bản hiện tại</Button>
            <Button variant="outline" disabled={pending || given !== q.version} onClick={() => void run(overwrite)}>Dùng bản AI</Button>
            <label className="flex min-h-9 items-center gap-2">
              <input type="checkbox" className="size-4 shrink-0" checked={given === q.version} onChange={(e) => setGiven(e.target.checked ? q.version : null)} /> Đồng ý bỏ bản hiện tại của câu này
            </label>
          </>
        )}
      </div>
    </div>
  );
}
