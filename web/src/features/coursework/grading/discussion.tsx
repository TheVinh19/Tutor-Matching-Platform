"use client";
import { useEffect, useEffectEvent, useState } from "react";
import { Empty, ErrorBox, Loading, useAction } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import type { Role } from "@/features/booking/plan/session-state";
import { useLoad } from "@/hooks/use-load";
import { useOnReturn } from "@/hooks/use-on-return";
import { api, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { HomeworkComment } from "@/types/api";

/** What both sides write about one homework. Opening it marks it as read. mine: the account of this side. */
export function Discussion({ id, role, mine, submissionNo, onRead }: { id: string; role: Role; mine: string; submissionNo?: number; onRead?: () => void }) {
  const path = `/v1/coursework/homework/${id}/comments`;
  const list = useLoad<HomeworkComment[]>(path);
  const [text, setText] = useState("");
  const [clientId, setClientId] = useState(() => crypto.randomUUID()); // the same until the message has arrived
  const { pending, error, run } = useAction();
  useOnReturn(() => void list.reload());
  const last = list.data?.at(-1)?.id;
  const read = useEffectEvent(() => { void api(`${path}/read`, { method: "POST" }).then(onRead, () => {}); });
  useEffect(() => { if (last) read(); }, [last]);
  const send = () => run(async () => {
    await api(path, { method: "POST", body: { clientId, submissionNo, body: text.trim() } });
    setText("");
    setClientId(crypto.randomUUID());
    await list.reload();
  });
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {list.error ? <ErrorBox error={list.error} onRetry={list.reload} /> : !list.data ? <Loading className="h-24" /> : !list.data.length ? <Empty>Chưa có trao đổi nào về bài này.</Empty> : (
        <ol className="grid gap-3">
          {list.data.map((c) => {
            const own = c.authorId === mine;
            return (
              <li key={c.id} className={cn("grid max-w-[85%] gap-1 rounded-xl px-3 py-2", own ? "justify-self-end bg-accent" : "justify-self-start bg-muted")}>
                <p className="text-xs text-muted-foreground">{own ? "Bạn" : role === "TUTOR" ? "Học sinh" : "Gia sư"} · {fmtDateTime(c.createdAt)}{c.submissionNo !== null && ` · lần nộp ${c.submissionNo}`}</p>
                <p className="whitespace-pre-line wrap-anywhere">{c.body}</p>
              </li>
            );
          })}
        </ol>
      )}
      <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); if (text.trim()) void send(); }}>
        <Textarea aria-label="Viết trao đổi" placeholder={role === "TUTOR" ? "Viết cho học sinh về bài này" : "Hỏi gia sư về bài này"} maxLength={2000} value={text} onChange={(e) => setText(e.target.value)} />
        <ErrorBox error={error} />
        <Button type="submit" size="sm" className="w-fit" disabled={pending || !text.trim()}>{pending ? "Đang gửi…" : "Gửi"}</Button>
      </form>
    </div>
  );
}
