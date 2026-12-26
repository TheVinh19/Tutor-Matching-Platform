"use client";
import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, useAction } from "@/components/common";
import { hasHidden, putDraft } from "@/features/care/conversation";
import { blocked } from "@/features/ai/uses";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { AiFeature, AiReplyDraft, AiStatus } from "@/types/api";

/** Which AI features to offer staff. While AI is off or out of reach its buttons are not there, and the rest of the page does not notice. */
export function useSupportAi(staff: boolean) {
  const { data } = useLoad<AiStatus>(staff ? "/v1/ai/status" : null);
  // No uses left: the button stays, and pressing it says why.
  return (feature: AiFeature) => !!data && [null, "NO_USES"].includes(blocked(data, feature));
}

export const Simulated = () => <Badge variant="info">Mô phỏng</Badge>;

/** Writes or rewrites an answer. It only ever reaches the box; sending stays with the person. text: what is in the box now. */
export function ReplyDraft({ ticketId, text, onText, onClose }: { ticketId: string; text: string; onText: (text: string) => void; onClose: () => void }) {
  const [draft, setDraft] = useState<(AiReplyDraft & { from: string }) | null>(null);
  const [instruction, setInstruction] = useState("");
  const { run, pending, error } = useAction();
  const before = draft?.text ?? text.trim();
  /** rewrite: starts from the draft shown, or else from the box. */
  const ask = (wanted: string, rewrite: boolean) => run(async () => {
    const answer = await api<AiReplyDraft>("/v1/ai/support/reply", { method: "POST", body: { ticketId, instruction: wanted, draft: rewrite && before ? before : null } });
    // A rewritten draft still rests on what the first one was written from.
    const sources = answer.sources.length > 0 || !rewrite ? answer.sources : draft?.sources ?? [];
    setDraft({ ...answer, sources, from: rewrite ? draft?.from ?? text : "" });
  });
  return (
    <section aria-label="AI soạn câu trả lời" className="grid max-h-96 gap-2 overflow-y-auto border-t bg-muted/50 p-3 text-sm">
      <form className="flex flex-wrap items-center gap-2" onSubmit={async (e) => { e.preventDefault(); if (await ask(instruction.trim(), true)) setInstruction(""); }}>
        <Button autoFocus type="button" size="sm" disabled={pending} onClick={() => void ask("Soạn câu trả lời cho người dùng", false)}>Soạn trả lời</Button>
        <Button type="button" size="sm" variant="outline" disabled={pending || !before} onClick={() => void ask("Viết lại lịch sự hơn", true)}>Lịch sự hơn</Button>
        <Button type="button" size="sm" variant="outline" disabled={pending || !before} onClick={() => void ask("Viết lại ngắn gọn hơn", true)}>Ngắn gọn hơn</Button>
        <Button type="button" size="sm" variant="ghost" className="ml-auto" onClick={onClose}>Đóng</Button>
        <Input className="min-w-48 flex-1" aria-label="Chỉ dẫn khác cho AI" placeholder="Chỉ dẫn khác, ví dụ: hỏi thêm mã buổi học" maxLength={500} value={instruction} onChange={(e) => setInstruction(e.target.value)} />
        <Button type="submit" size="sm" variant="outline" disabled={pending || !instruction.trim()}>Làm theo</Button>
      </form>
      {pending && <p role="status" className="text-muted-foreground">Đang soạn…</p>}
      <ErrorBox error={error} />
      {draft && (
        <div className="grid gap-2 rounded-lg border bg-white p-3">
          <p className="flex items-center gap-2 font-medium text-heading">Bản nháp {draft.simulated && <Simulated />}</p>
          <p className="whitespace-pre-line wrap-anywhere">{draft.text}</p>
          {hasHidden(draft.text) && <p className="text-warning">Email, số điện thoại, đường dẫn và mã được che trước khi đưa cho AI. Thay phần trong ngoặc vuông trước khi gửi.</p>}
          {draft.sources.map((s) => (
            <details key={s.ref}>
              <summary className="cursor-pointer rounded-md text-primary outline-none focus-visible:ring-2 focus-visible:ring-ring">{s.type === "FAQ" ? "FAQ" : "Quy định"}: {s.title}</summary>
              <p className="mt-1 whitespace-pre-line text-muted-foreground wrap-anywhere">{s.text}</p>
            </details>
          ))}
          {draft.sources.length === 0 && <p className="text-muted-foreground">Không dựa trên FAQ hay quy định nào. Kiểm tra lại trước khi gửi.</p>}
          <div className="flex flex-wrap gap-2">
            <Button type="button" size="sm" onClick={() => { onText(putDraft(text, draft)); setDraft(null); }}>Chèn vào ô trả lời</Button>
            <Button type="button" size="sm" variant="ghost" onClick={() => setDraft(null)}>Bỏ</Button>
          </div>
        </div>
      )}
    </section>
  );
}

/** onText: puts the summary in a form, where staff read it before they send it. Without it the summary is shown here. */
export function AiSummary({ ticketId, purpose, onText }: { ticketId: string; purpose: "READ" | "HANDOVER" | "ADMIN"; onText?: (text: string) => void }) {
  const [shown, setShown] = useState<{ text: string; simulated: boolean } | null>(null);
  const { run, pending, error } = useAction();
  return (
    <div className="grid gap-2 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <Button type="button" size="sm" variant="outline" className="w-fit" disabled={pending} onClick={() => void run(async () => {
          const s = await api<{ text: string; simulated: boolean }>("/v1/ai/support/summary", { method: "POST", body: { ticketId, purpose } });
          setShown(s);
          onText?.(s.text);
        })}>{pending ? "Đang tóm tắt…" : "AI tóm tắt"}</Button>
        {shown?.simulated && <Simulated />}
        {shown && onText && <span role="status" className="text-xs text-muted-foreground">Đã thêm, bạn đọc lại trước khi gửi.</span>}
      </div>
      <ErrorBox error={error} />
      {shown && !onText && <p role="status" className="rounded-lg bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{shown.text}</p>}
    </div>
  );
}
