"use client";
import { Badge } from "@/components/ui/badge";
import { StatusBadge } from "@/components/common";
import { PARTY_LABEL, TICKET_CATEGORY, TICKET_PRIORITY, TICKET_STATUS } from "@/config/labels";
import { dueText } from "@/features/care/conversation";
import { appNow } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import type { TicketLine } from "@/types/api";

/** One request in a list of staff or of an admin. */
export function TicketLineView({ line: t }: { line: TicketLine }) {
  const late = !!t.replyDueAt && new Date(t.replyDueAt).getTime() < appNow();
  return (
    <span className="grid gap-1 text-left text-sm">
      <span className="flex items-start gap-2">
        <span className="min-w-0 flex-1 font-medium text-heading wrap-anywhere">{t.subject}</span>
        {t.unread > 0 && <Badge aria-label={`${t.unread} tin chưa đọc`}>{t.unread}</Badge>}
      </span>
      <span className="text-xs text-muted-foreground">{t.code} · {t.authorName ?? PARTY_LABEL[t.authorRole]}{t.authorOnline && <span className="text-success"> · đang trực tuyến</span>}</span>
      <span className="text-xs text-muted-foreground">{TICKET_CATEGORY[t.category]}{t.assigneeName && ` · ${t.assigneeName}`}</span>
      <span className="flex flex-wrap items-center gap-1.5">
        <StatusBadge value={TICKET_STATUS[t.status]} />
        {t.priority !== "NORMAL" && <StatusBadge value={TICKET_PRIORITY[t.priority]} />}
        {t.replyDueAt && <span className={cn("text-xs", late ? "font-semibold text-destructive" : "text-muted-foreground")}>{dueText(t.replyDueAt, appNow())}</span>}
      </span>
    </span>
  );
}
