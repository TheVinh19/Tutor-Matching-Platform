"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, StatusBadge, useAction } from "@/components/common";
import { PARTY_LABEL, TICKET_CATEGORY, TICKET_STATUS, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { TicketDetail } from "@/types/api";

const AUTHOR = { ...PARTY_LABEL, SUPPORT: "CSKH" } as const;

/**
 * One support ticket and its messages (P18). The author replies (a reply reopens a resolved ticket);
 * staff also resolve it, turn a session complaint into a booking case, or start an FAQ entry from it.
 */
export function TicketThread({ id, staff, onChange, onMakeFaq }: {
  id: string; staff?: boolean; onChange?: () => void; onMakeFaq?: (question: string, answer: string, ticketId: string) => void;
}) {
  const { data, error, reload } = useLoad<TicketDetail>(`/v1/care/tickets/${id}`);
  const [body, setBody] = useState("");
  const act = useAction();
  if (error) return <ErrorBox error={error} />;
  if (!data) return <p className="text-sm text-muted-foreground">Đang tải phiếu…</p>;
  const t = data.ticket;
  const post = (path: string, payload?: unknown) => act.run(async () => {
    await api(path, { method: "POST", body: payload });
    setBody("");
    await reload();
    onChange?.();
  });
  // care-service adds this note when a ticket becomes a case; it is not an answer worth reusing
  const lastStaffReply = [...data.messages].reverse()
    .find((m) => m.authorRole === "SUPPORT" && !m.body.startsWith("Đã chuyển thành vụ việc của buổi học"))?.body ?? "";

  return (
    <div className="grid gap-3 text-sm">
      <div className="grid gap-1">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-base font-medium">{t.subject}</span>
          <StatusBadge value={TICKET_STATUS[t.status]} />
        </div>
        <span className="text-xs text-muted-foreground">
          {TICKET_CATEGORY[t.category]} · gửi {fmtDateTime(t.createdAt)}
          {staff && ` · ${AUTHOR[t.authorRole]} #${shortId(t.authorId)}`}
          {t.source === "CHATBOT" && " · chuyển từ trợ lý AI"}
          {t.planId && ` · kỳ #${shortId(t.planId)}`}
          {t.sessionId && ` · buổi #${shortId(t.sessionId)}`}
        </span>
        {t.firstResponseAt && staff && <span className="text-xs text-muted-foreground">Phản hồi đầu tiên: {fmtDateTime(t.firstResponseAt)}</span>}
        {t.caseId && <p className="rounded-md bg-muted px-2 py-1.5">Đã chuyển thành vụ việc của buổi học; admin kết luận sau khi đối chiếu hai bên.</p>}
      </div>

      <ol className="grid gap-2">
        {data.messages.map((m) => (
          <li key={m.id} className={cn("grid gap-0.5 rounded-lg border p-2", m.authorRole === "SUPPORT" && "border-primary/30 bg-primary/5")}>
            <span className="text-xs text-muted-foreground">{AUTHOR[m.authorRole]} · {fmtDateTime(m.createdAt)}</span>
            <p className="whitespace-pre-line">{m.body}</p>
          </li>
        ))}
      </ol>

      <form className="grid gap-1.5" onSubmit={(e) => { e.preventDefault(); void post(`/v1/care/tickets/${id}/messages`, { body }); }}>
        <Textarea aria-label="Trả lời" required maxLength={4000} placeholder={staff ? "Trả lời người gửi" : "Thêm thông tin cho CSKH"} value={body} onChange={(e) => setBody(e.target.value)} />
        <ErrorBox error={act.error} />
        <div className="flex flex-wrap gap-2">
          <Button size="sm" type="submit" disabled={act.pending || !body.trim()}>Gửi</Button>
          {staff && t.status !== "RESOLVED" && (
            <Button size="sm" type="button" variant="outline" disabled={act.pending} onClick={() => post(`/v1/care/support/tickets/${id}/resolve`)}>Đã giải quyết</Button>
          )}
          {staff && t.sessionId && !t.caseId && (
            <Button size="sm" type="button" variant="outline" disabled={act.pending} onClick={() => post(`/v1/care/support/tickets/${id}/case`)}>Chuyển thành vụ việc</Button>
          )}
          {staff && onMakeFaq && (
            <Button size="sm" type="button" variant="ghost" onClick={() => onMakeFaq(t.subject, lastStaffReply, t.id)}>Tạo FAQ từ phiếu</Button>
          )}
        </div>
      </form>
    </div>
  );
}
