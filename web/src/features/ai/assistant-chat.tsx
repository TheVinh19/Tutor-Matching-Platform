"use client";
import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Dialog } from "@base-ui/react/dialog";
import { MessageCircleQuestionMark, Send, SquarePen, X } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, useAction } from "@/components/common";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { turnsToSend, type Sendable } from "@/features/ai/handover";
import { hidesAssistant, OPEN_ASSISTANT } from "@/features/ai/uses";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { ChatReply, ChatTurn } from "@/types/api";

const STARTERS = {
  LEARNER: ["Khi nào tôi được hoàn tiền?", "Hủy buổi học sát giờ thì sao?", "Tự luyện ở đâu?"],
  TUTOR: ["Khi nào tôi nhận tiền dạy?", "Soạn đề kiểm tra bằng AI thế nào?", "Làm sao để lên hạng?"],
} as const;
type Role = keyof typeof STARTERS;
/** A question on its way has no answer yet. */
type Line = Pick<ChatTurn, "question" | "sources" | "helpful" | "ticketId"> & Partial<Pick<ChatTurn, "id" | "answer" | "scope" | "createdAt">> & Partial<Pick<ChatReply, "related" | "note">>;

/** The floating button and the chat about rules and how to use Lumi. It does not block the page behind it and stays while pages change. */
export function AssistantChat({ role }: { role: Role }) {
  const [open, setOpen] = useState(false);
  useEffect(() => {
    const show = () => setOpen(true);
    window.addEventListener(OPEN_ASSISTANT, show);
    return () => window.removeEventListener(OPEN_ASSISTANT, show);
  }, []);
  if (hidesAssistant(usePathname())) return null;
  return (
    <Dialog.Root open={open} onOpenChange={setOpen} modal={false} disablePointerDismissal>
      <Dialog.Trigger className="fixed right-4 bottom-4 z-30 flex h-12 items-center gap-2 rounded-full bg-primary px-4 text-sm font-semibold text-primary-foreground shadow-[0_8px_24px_rgb(29_59_83/0.25)] outline-none hover:bg-primary/90 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 data-popup-open:hidden">
        <MessageCircleQuestionMark className="size-5" aria-hidden /> Hỏi Lumi
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Popup className="fixed inset-0 z-30 flex flex-col bg-white outline-none sm:inset-auto sm:right-4 sm:bottom-4 sm:h-[min(36rem,calc(100dvh-6rem))] sm:w-96 sm:rounded-2xl sm:border sm:shadow-[0_12px_40px_rgb(29_59_83/0.25)]">
          <Chat role={role} onLeave={() => setOpen(false)} />
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function Chat({ role, onLeave }: { role: Role; onLeave: () => void }) {
  const history = useLoad<ChatTurn[]>("/v1/ai/chat/history");
  const status = useAiStatus();
  const [fresh, setFresh] = useState(false);
  const [asked, setAsked] = useState<Line[]>([]);
  const [conversation, setConversation] = useState<string | null>(null);
  const [question, setQuestion] = useState("");
  const [consent, setConsent] = useState(false);
  /** The request each question went into since the page was opened. */
  const [sent, setSent] = useState<Record<string, string>>({});
  const { run, pending, error } = useAction();
  const end = useRef<HTMLDivElement>(null);
  // The latest conversation goes on until a new one is started.
  const last = fresh ? undefined : history.data?.[0]?.conversationId;
  const before: Line[] = last ? history.data!.filter((t) => t.conversationId === last).reverse() : [];
  const lines = [...before, ...asked];
  const answered = lines.filter((l): l is Line & Sendable => !!l.id);
  useEffect(() => { end.current?.scrollIntoView({ block: "end" }); }, [lines.length, pending]);

  const ask = (text: string) => run(async () => {
    const line: Line = { question: text, sources: [], helpful: null, ticketId: null };
    setAsked((all) => [...all, line]);
    setQuestion("");
    try {
      const { turnId, ...r } = await api<ChatReply>("/v1/ai/chat", { method: "POST", body: { question: text, conversationId: conversation ?? last ?? null } });
      setConversation(r.conversationId);
      setAsked((all) => all.map((l) => (l === line ? { ...line, ...r, id: turnId } : l)));
    } catch (e) {
      setAsked((all) => all.filter((l) => l !== line));
      setQuestion(text);
      throw e;
    }
  });
  return (
    <>
      <div className="flex items-center gap-2 border-b px-4 py-3">
        <Dialog.Title className="font-semibold text-heading">Hỏi Lumi</Dialog.Title>
        {status.data?.simulated && <Badge variant="info">Mô phỏng</Badge>}
        <Button variant="ghost" size="icon" className="ml-auto" aria-label="Cuộc trò chuyện mới" disabled={pending || lines.length === 0}
          onClick={() => { setFresh(true); setAsked([]); setConversation(null); }}><SquarePen aria-hidden /></Button>
        <Dialog.Close render={<Button variant="ghost" size="icon" aria-label="Đóng" />}><X aria-hidden /></Dialog.Close>
      </div>
      <div className="grid min-h-0 flex-1 grid-cols-[minmax(0,1fr)] content-start gap-4 overflow-y-auto p-4 text-sm" aria-live="polite">
        <p className="text-muted-foreground">Hỏi về quy định và cách dùng Lumi. Trợ lý không tra dữ liệu riêng của bạn và không giải bài tập.</p>
        <ErrorBox error={history.error} onRetry={() => void history.reload()} />
        {history.data && lines.length === 0 && (
          <div className="flex flex-wrap gap-2">{STARTERS[role].map((s) => <Button key={s} size="sm" variant="outline" className="h-auto min-h-8 py-1.5 text-left whitespace-normal" onClick={() => void ask(s)}>{s}</Button>)}</div>
        )}
        {lines.map((l, i) => (
          <Turn key={l.id ?? `new-${i}`} line={l} answered={answered} ticket={l.ticketId ?? sent[l.id ?? ""] ?? null} role={role} busy={pending} onAsk={(text) => void ask(text)}
            onLeave={onLeave} onTerms={() => setConsent(true)} onSent={(ticket, ids) => setSent((all) => ({ ...Object.fromEntries(ids.map((id) => [id, ticket])), ...all }))} />
        ))}
        <ErrorBox error={error} />
        <div ref={end} />
      </div>
      <form className="flex gap-2 border-t p-3" onSubmit={(e) => { e.preventDefault(); void ask(question.trim()); }}>
        <Input aria-label="Câu hỏi" autoFocus required maxLength={1000} placeholder="Nhập câu hỏi" className="min-w-0 flex-1" value={question} onChange={(e) => setQuestion(e.target.value)} />
        <Button type="submit" size="icon" aria-label="Gửi" disabled={pending || !history.data || !question.trim()}><Send aria-hidden /></Button>
      </form>
      <AiConsentDialog role={role} open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void status.reload(); }} />
    </>
  );
}

function Turn({ line, answered, ticket, role, busy, onAsk, onLeave, onTerms, onSent }: {
  line: Line; answered: Sendable[]; ticket: string | null; role: Role; busy: boolean; onAsk: (text: string) => void; onLeave: () => void; onTerms: () => void;
  onSent: (ticket: string, ids: string[]) => void;
}) {
  const [helpful, setHelpful] = useState(line.helpful);
  const [asking, setAsking] = useState(false);
  /** Sent before from another device: what was written here did not go along. */
  const [known, setKnown] = useState(false);
  const { run, pending, error } = useAction();
  const { id, scope, note, sources, related } = line;
  const rate = (value: boolean) => run(async () => { await api(`/v1/ai/chat/turns/${id}/feedback`, { method: "POST", body: { helpful: value } }); setHelpful(value); });
  const at = answered.find((t) => t.id === id);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2">
      <p className="ml-8 justify-self-end rounded-2xl rounded-br-sm bg-accent px-3 py-2 whitespace-pre-line wrap-anywhere">{line.question}</p>
      {!id ? <p className="text-muted-foreground">Đang tìm trong quy định…</p> : (
        <div className="mr-4 grid grid-cols-[minmax(0,1fr)] gap-2">
          <p className="rounded-2xl rounded-bl-sm bg-muted px-3 py-2 whitespace-pre-line wrap-anywhere">{line.answer}</p>
          {sources.length > 0 && <p className="text-xs text-muted-foreground">Nguồn: {sources.map((s) => s.title).join(" · ")}</p>}
          {note && (
            <p className="text-xs text-muted-foreground">
              {note.message} {scope === "ANSWERED" && "Đây là nguyên văn quy định."}{" "}
              {note.code === "AI_CONSENT_REQUIRED" && <button type="button" className="text-primary underline" onClick={onTerms}>Đọc điều khoản AI</button>}
            </p>
          )}
          {related && related.length > 0 && (
            <div className="flex flex-wrap gap-1.5">{related.map((r) => <Button key={r} size="sm" variant="outline" className="h-auto min-h-8 py-1.5 text-left whitespace-normal" disabled={busy} onClick={() => onAsk(r)}>{r}</Button>)}</div>
          )}
          {scope !== "OUT_OF_SCOPE" && (
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              {scope === "ANSWERED" && helpful === null && (
                <>
                  <Button size="sm" variant="ghost" disabled={pending} onClick={() => void rate(true)}>Hữu ích</Button>
                  <Button size="sm" variant="ghost" disabled={pending} onClick={() => void rate(false)}>Chưa đúng ý</Button>
                </>
              )}
              {helpful === true && <span className="text-muted-foreground">Cảm ơn bạn đã phản hồi.</span>}
              {ticket ? <span role="status">{known ? "Câu này đã được gửi từ trước. Cần thêm gì, bạn nhắn trong yêu cầu." : "Đã gửi cho nhân viên."} <Link href={`/${role.toLowerCase()}/support/${ticket}`} onClick={onLeave} className="text-primary underline">Xem yêu cầu</Link></span>
                : <Button size="sm" variant={scope === "ANSWERED" && helpful !== false ? "ghost" : "default"} aria-expanded={asking} onClick={() => setAsking(!asking)}>Gặp nhân viên</Button>}
            </div>
          )}
          {at && asking && !ticket && <AskStaff at={at} turns={answered} onSent={(id, turnIds, created) => { setKnown(!created); onSent(id, turnIds); }} onCancel={() => setAsking(false)} />}
          <ErrorBox error={error} />
        </div>
      )}
    </div>
  );
}

/** Shows what staff will receive, to change it first; no request exists before "Gửi cho nhân viên". */
function AskStaff({ at, turns, onSent, onCancel }: { at: Sendable; turns: Sendable[]; onSent: (ticket: string, ids: string[], created: boolean) => void; onCancel: () => void }) {
  const [opened] = useState(() => Date.now()); // the list does not change under somebody reading it
  const offered = turnsToSend(turns, at, opened);
  const [left, setLeft] = useState<string[]>([]);
  const [note, setNote] = useState(at.question);
  const { run, pending, error } = useAction();
  const form = useRef<HTMLFormElement>(null);
  useEffect(() => { form.current?.scrollIntoView({ block: "nearest" }); }, []);
  const send = () => run(async () => {
    const turnIds = offered.map((t) => t.id).filter((id) => !left.includes(id));
    const { ticketId, created } = await api<{ ticketId: string; created: boolean }>(`/v1/ai/chat/turns/${at.id}/escalate`, { method: "POST", body: { turnIds, note: note.trim() } });
    onSent(ticketId, created ? [at.id, ...turnIds] : [at.id], created);
  });
  return (
    <form ref={form} className="grid gap-3 rounded-lg border p-3" onSubmit={(e) => { e.preventDefault(); void send(); }}>
      <Field label="Mô tả vấn đề" hint="Nhân viên trả lời trong mục Hỗ trợ.">
        <Textarea required maxLength={4000} rows={3} value={note} onChange={(e) => setNote(e.target.value)} />
      </Field>
      <fieldset className="grid gap-2">
        <legend className="mb-1.5 font-medium">Gửi kèm phần hỏi đáp</legend>
        {offered.map((t) => (
          <label key={t.id} className="flex cursor-pointer items-start gap-2">
            <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={!left.includes(t.id)}
              onChange={(e) => setLeft(e.target.checked ? left.filter((id) => id !== t.id) : [...left, t.id])} />
            <span className="grid min-w-0 gap-0.5 wrap-anywhere">
              <span className="line-clamp-2">{t.question}</span>
              <span className="line-clamp-2 text-xs text-muted-foreground">Trợ lý: {t.answer}</span>
            </span>
          </label>
        ))}
      </fieldset>
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" size="sm" disabled={pending || !note.trim()}>{pending ? "Đang gửi…" : "Gửi cho nhân viên"}</Button>
        <Button type="button" size="sm" variant="ghost" onClick={onCancel}>Hủy</Button>
      </div>
    </form>
  );
}
