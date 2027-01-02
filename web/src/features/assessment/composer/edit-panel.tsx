"use client";
import { Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { AiClosed } from "@/features/ai/ai-closed";
import { blocked, isHeld } from "@/features/ai/uses";
import { fmtDateTime } from "@/lib/api";
import { isClassic } from "./body";
import { doing, inWords, runs, scopeOf } from "./scope";
import type { Assistant } from "./assistant";
import type { AiAction, AiFeature, AiProposal, AiStatus, AiTask, DraftQuestion } from "@/types/api";

/** What the tutor is asked to confirm before AI starts. ids is empty when no question was named. */
export type Ask = { action: AiAction; ids: string[]; instruction: string; operationId?: string };

const QUICK: { label: string; action: AiAction; wish?: string }[] = [
  { label: "Thay câu", action: "REPLACE" },
  { label: "Đáp án nhiễu", action: "DISTRACTORS" },
  { label: "Lời giải", action: "EXPLANATION" },
  { label: "Khó hơn", action: "ADJUST", wish: "Làm khó hơn một mức" },
  { label: "Dễ hơn", action: "ADJUST", wish: "Làm dễ hơn một mức" },
  { label: "Chủ đề, độ khó", action: "METADATA" },
  { label: "Kiểm tra đề", action: "REVIEW" },
];
/** What the action leaves alone in the questions it is about. */
const KEEPS: Partial<Record<AiAction, string>> = {
  ADJUST: "Chủ đề giữ nguyên.",
  DISTRACTORS: "Nội dung, đáp án đúng và lời giải giữ nguyên.",
  EXPLANATION: "Nội dung, phương án và đáp án giữ nguyên.",
  METADATA: "Nội dung, phương án và lời giải giữ nguyên.",
};
const featureOf = (action: AiAction): AiFeature => (action === "REVIEW" ? "REVIEW" : "EDIT");

/** AI on questions the draft already has. What is done and to which questions is settled first, by a button or by a sentence AI reads. */
export function EditSection({ ai, status, questions: all, chosen }: { ai: Assistant; status: AiStatus; questions: DraftQuestion[]; chosen: string[] }) {
  const questions = all.filter(isClassic);
  const { edit: { message, ask }, setEdit, start } = ai;
  if (ask) {
    const held = isHeld(status, ask.operationId);
    if (blocked(status, featureOf(ask.action), held)) {
      return (
        <section aria-label="Sửa câu trong đề" className="grid gap-3">
          <AiClosed status={status} feature={featureOf(ask.action)} held={held}>Bạn vẫn sửa tay như thường.</AiClosed>
          <Button variant="outline" className="w-fit" onClick={() => setEdit({ message, ask: null })}>Quay lại</Button>
        </section>
      );
    }
    return (
      <Confirm ask={ask} questions={questions} max={status.features.find((f) => f.feature === featureOf(ask.action))?.maxItems ?? 50} running={ai.running !== null}
        onBack={() => setEdit({ message, ask: null })}
        onStart={async (questionIds) => {
          await start({ action: ask.action, questionIds, instruction: ask.instruction || undefined, operationId: ask.operationId });
          setEdit({ message: "", ask: null });
        }} />
    );
  }
  const scope = scopeOf(questions, chosen, message);
  const ids = scope.questions.map((q) => q.id);
  const others = scopeOf(all, chosen, message).questions.filter((q) => !isClassic(q)); // meant too, but not for AI
  const none = others.length > 0 && ids.length === 0;
  const kept = questions.length - scope.free.length;
  return (
    <section aria-label="Sửa câu trong đề" className="grid gap-3">
      <h3 className="font-medium text-heading">Sửa câu trong đề</h3>
      <div className="grid gap-1">
        {scope.by === "NONE" && !none && <p className="text-muted-foreground">Chọn câu trong đề hoặc ghi số câu vào yêu cầu. Không chọn thì AI hỏi lại trước khi làm cho mọi câu chưa khóa.</p>}
        {scope.free.length > 0 && (
          <p className="flex flex-wrap items-center gap-1">
            Phạm vi: câu {runs(scope.free).map((r) => <Badge key={r} variant="info">{r}</Badge>)} {kept > 0 && <span className="text-muted-foreground">Giữ nguyên {kept} câu.</span>}
          </p>
        )}
        {scope.locked.length > 0 && <p className="text-warning">AI không sửa {inWords(scope.locked)} vì đang khóa.</p>}
        {others.length > 0 && <p className="text-warning">AI không làm việc với {inWords(others)}: AI chỉ nhận câu một đáp án với bốn phương án bằng chữ, không có định dạng, bảng hay ảnh.</p>}
      </div>
      <div className="flex flex-wrap gap-2">
        {QUICK.filter((b) => !blocked(status, featureOf(b.action))).map((b) => (
          <Button key={b.label} variant="outline" disabled={none}
            onClick={() => setEdit({ message, ask: { action: b.action, ids, instruction: [b.wish, message.trim()].filter(Boolean).join(". ") } })}>{b.label}</Button>
        ))}
      </div>
      <AiClosed status={status} feature="EDIT">Bạn vẫn sửa tay như thường.</AiClosed>
      {!blocked(status, "EDIT") && <Sentence ai={ai} ids={ids} none={none} />}
    </section>
  );
}

/** ids: the questions chosen or named already; AI looks for others in the sentence only when there are none. */
function Sentence({ ai: { edit: { message }, setEdit, intent, addInstead }, ids, none }: { ai: Assistant; ids: string[]; /** Only questions AI does not work with are meant. */ none: boolean }) {
  const { run, pending, error } = useAction();
  return (
    <form className="grid gap-2" onSubmit={(e) => {
      e.preventDefault();
      void run(async () => {
        const sentence = message.trim();
        const understood = await intent(sentence, ids);
        const ask = { action: understood.action, ids: understood.questionIds, instruction: sentence, operationId: understood.operationId ?? undefined };
        if (understood.action === "GENERATE") addInstead(sentence);
        else setEdit((now) => (now.ask ? now : { message, ask })); // a button pressed meanwhile wins
      });
    }}>
      <label className="grid gap-1.5">
        <span className="font-medium">Hoặc viết yêu cầu</span>
        <Textarea required maxLength={900} disabled={pending} placeholder="VD: Viết lại lời giải câu 5 cho dễ hiểu hơn" value={message}
          onChange={(e) => setEdit({ message: e.target.value, ask: null })} />
      </label>
      <p className="text-xs text-muted-foreground">Bấm một nút ở trên thì yêu cầu này cũng được gửi kèm.</p>
      <ErrorBox error={error} />
      <Button type="submit" variant="outline" className="w-fit" disabled={pending || none}>{pending ? "Đang đọc…" : "Gửi yêu cầu"}</Button>
    </form>
  );
}

function Confirm({ ask, questions, max, running, onStart, onBack }: {
  ask: Ask; questions: DraftQuestion[]; max: number; running: boolean; onStart: (ids: string[]) => Promise<void>; onBack: () => void;
}) {
  const { run, pending, error } = useAction();
  const review = ask.action === "REVIEW";
  const meant = ask.ids.length > 0 ? questions.filter((q) => ask.ids.includes(q.id)) : questions;
  const locked = review ? [] : meant.filter((q) => q.locked);
  const free = meant.filter((q) => !locked.includes(q));
  const problem = free.length === 0 ? "Không còn câu nào AI được sửa. Mở khóa hoặc chọn câu khác."
    : free.length > max ? `Mỗi lần AI ${review ? "đọc" : "sửa"} được tối đa ${max} câu, bạn đang chọn ${free.length} câu.`
      : null;
  return (
    <section aria-label="Xác nhận yêu cầu" className="grid gap-2 rounded-lg border border-primary/40 bg-accent p-3">
      {ask.ids.length === 0 && free.length > 0 && <p>Bạn chưa chọn câu nào. Áp dụng cho {free.length} câu {review ? "trong đề" : "chưa khóa"}?</p>}
      {free.length > 0 && <p className="font-medium text-heading">Sẽ {doing(ask.action, inWords(free))}.</p>}
      <p>{KEEPS[ask.action]} {review ? "Đề không thay đổi." : "AI chỉ đề xuất, bạn xem trước và sau rồi mới chấp nhận."}</p>
      {locked.length > 0 && <p className="text-warning">Bỏ qua {inWords(locked)} vì đang khóa.</p>}
      {ask.instruction && <p className="wrap-anywhere text-muted-foreground">Yêu cầu: {ask.instruction}</p>}
      {problem && <p role="alert" className="text-destructive">{problem}</p>}
      {running && <p className="text-muted-foreground">Chờ AI làm xong việc trước.</p>}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        {!problem && <Button autoFocus disabled={pending || running} onClick={() => void run(() => onStart(free.map((q) => q.id)))}><Sparkles aria-hidden /> Nhờ AI làm</Button>}
        <Button variant="outline" autoFocus={problem !== null} disabled={pending} onClick={onBack}>Quay lại</Button>
      </div>
    </section>
  );
}

/** Changes that wait for an answer, one block for each time AI was asked. Each is compared and answered at its question. */
export function Waiting({ proposals, questions, onDecide, onShow }: {
  proposals: AiProposal[]; questions: DraftQuestion[]; onDecide: Assistant["decide"]; onShow: (id: string) => void;
}) {
  const { run, pending, error } = useAction();
  return (
    <>
      {[...Map.groupBy(proposals, (p) => p.taskId)].map(([task, all]) => {
        const about = questions.filter((q) => all.some((p) => p.questionId === q.id));
        const ready = all.filter((p) => p.status === "PENDING" && about.some((q) => q.id === p.questionId && !q.locked));
        return about.length > 0 && (
          <section key={task} aria-label={`${about.length} đề xuất chờ duyệt`} className="grid gap-2 rounded-lg border border-primary/40 bg-accent p-3">
            <p><span className="font-medium text-heading">{about.length} đề xuất</span> {doing(all[0].action, inWords(about))}.</p>
            {ready.length > 1 && <p className="text-xs">Chấp nhận cả loạt thì bạn vẫn phải đánh dấu đã xem từng câu.</p>}
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" onClick={() => onShow(about[0].id)}>Xem câu {about[0].position}</Button>
              {ready.length > 1 && <Button variant="outline" disabled={pending} onClick={() => void run(() => onDecide(task, ready.map((p) => p.id), []))}>Chấp nhận cả {ready.length}</Button>}
              {all.length > 1 && <Button variant="outline" disabled={pending} onClick={() => void run(() => onDecide(task, [], all.map((p) => p.id)))}>Từ chối cả {all.length}</Button>}
            </div>
          </section>
        );
      })}
      <ErrorBox error={error} />
    </>
  );
}

/** What AI said about the questions the last time it read the draft. */
export function Remarks({ review, questions, onShow }: { review: AiTask; questions: DraftQuestion[]; onShow: (id: string) => void }) {
  const remarks = questions.flatMap((q) => (review.result.remarks ?? []).filter((r) => r.questionId === q.id).map((r) => ({ q, text: r.text })));
  return (
    <details open className="rounded-lg border p-3">
      <summary className="cursor-pointer font-medium text-heading">Nhận xét của AI ({remarks.length})</summary>
      <p className="mt-1 text-xs text-muted-foreground">
        Đọc đề lúc {fmtDateTime(review.createdAt)}. {remarks.length > 0 ? "AI có thể nhận xét sai, kiểm tra lại trước khi sửa." : "AI không thấy vấn đề nào. Bạn vẫn nên đọc lại từng câu."}
      </p>
      <ul className="mt-2 grid gap-2">
        {remarks.map(({ q, text }, i) => (
          <li key={i}>
            <button type="button" className="min-h-9 font-medium text-primary hover:underline" onClick={() => onShow(q.id)}>Câu {q.position}</button>
            <MathText text={text} />
          </li>
        ))}
      </ul>
    </details>
  );
}
