"use client";
import { useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Bot, MessageCircle, SquarePen } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, Skeleton, StatusBadge, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { MY_TICKET_STATUS, TICKET_CATEGORY } from "@/config/labels";
import { OPEN_ASSISTANT } from "@/features/ai/uses";
import { ticketNo } from "@/features/care/conversation";
import { FaqBrowser } from "@/features/care/faq-browser";
import { NewRequest, type Prefill } from "@/features/care/new-request";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { MyTicket, SupportStatus } from "@/types/api";

const PAGE = 20;

/**
 * /learner/support and /tutor/support: answers first, then staff. ?plan=&session= (from a lesson card) and ?previous= (from a closed
 * request) open the form with that filled in.
 */
export function SupportCenter({ role }: { role: "LEARNER" | "TUTOR" }) {
  const base = role === "LEARNER" ? "/learner" : "/tutor";
  const params = useSearchParams();
  const router = useRouter();
  const get = (name: string) => params.get(name) ?? undefined;
  const linked: Prefill = { planId: get("plan"), sessionId: get("session"), previousId: get("previous"), category: get("category") };
  const [form, setForm] = useState<"CHAT" | "WEB" | null>(linked.planId || linked.previousId ? "WEB" : null);
  const { data: status } = useLoad<SupportStatus>("/v1/care/support-status");
  const first = useLoad<MyTicket[]>("/v1/care/tickets/me");
  const [rest, setRest] = useState<MyTicket[]>([]);
  const [done, setDone] = useState(false);
  const older = useAction();
  const tickets = [...(first.data ?? []), ...rest];
  const more = !done && tickets.length > 0 && tickets.length % PAGE === 0;
  return (
    <>
      <PageTitle title="Hỗ trợ" description="Tìm câu trả lời có sẵn, hoặc nhắn cho nhân viên Lumi." />
      <div className="grid gap-6">
        <section aria-label="Câu hỏi thường gặp"><FaqBrowser quiet /></section>
        <section aria-label="Liên hệ" className="grid gap-2">
          <div className="flex flex-wrap gap-2">
            <Button size="lg" onClick={() => setForm("CHAT")}><MessageCircle aria-hidden /> Nhắn nhân viên</Button>
            <Button size="lg" variant="outline" onClick={() => setForm("WEB")}><SquarePen aria-hidden /> Gửi yêu cầu</Button>
            <Button size="lg" variant="outline" onClick={() => window.dispatchEvent(new Event(OPEN_ASSISTANT))}><Bot aria-hidden /> Hỏi trợ lý AI</Button>
          </div>
          {status && (
            <p className="text-sm text-muted-foreground">
              {status.inHours ? (status.online ? "Đang có nhân viên trực." : `Nhân viên trả lời trước ${fmtDateTime(status.replyBy)}.`)
                : `Ngoài giờ hỗ trợ. Bạn vẫn gửi được, nhân viên trả lời trước ${fmtDateTime(status.replyBy)}.`} Giờ hỗ trợ: 08:00–17:00, thứ 2 đến thứ 7.
            </p>
          )}
        </section>
        <Card>
          <CardHeader><CardTitle><h2>Yêu cầu của tôi</h2></CardTitle></CardHeader>
          <CardContent className="grid gap-2">
            <ErrorBox error={first.error ?? older.error} onRetry={first.error ? () => void first.reload() : undefined} />
            {!first.data && !first.error && <><span role="status" className="sr-only">Đang tải yêu cầu</span><Skeleton className="h-14" /><Skeleton className="h-14" /></>}
            {first.data?.length === 0 && <Empty>Bạn chưa gửi yêu cầu nào.</Empty>}
            <ul className="grid gap-1.5">
              {tickets.map((t) => (
                <li key={t.id}>
                  <Link href={`${base}/support/${t.id}`} className="grid gap-1 rounded-lg border p-3 text-sm outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring">
                    <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
                      <span className="min-w-0 flex-1 font-medium text-heading wrap-anywhere">{t.subject}</span>
                      {t.unread > 0 && <Badge>{t.unread} tin mới</Badge>}
                      <StatusBadge value={MY_TICKET_STATUS[t.status]} />
                    </span>
                    <span className="text-xs text-muted-foreground">{t.code} · {TICKET_CATEGORY[t.category]} · cập nhật {fmtDateTime(t.updatedAt)}</span>
                  </Link>
                </li>
              ))}
            </ul>
            {more && (
              <Button variant="outline" className="justify-self-center" disabled={older.pending} onClick={() => void older.run(async () => {
                const page = await api<MyTicket[]>(`/v1/care/tickets/me?before=${ticketNo(tickets[tickets.length - 1].code)}`);
                setRest((all) => [...all, ...page]);
                setDone(page.length < PAGE);
              })}>Xem thêm</Button>
            )}
          </CardContent>
        </Card>
      </div>
      <Modal title={form === "CHAT" ? "Nhắn nhân viên" : linked.previousId ? "Gửi yêu cầu tiếp nối" : "Gửi yêu cầu"} open={form !== null} onClose={() => setForm(null)}>
        <NewRequest role={role} chat={form === "CHAT"} prefill={linked} onCreated={(id) => router.push(`${base}/support/${id}`)} />
      </Modal>
    </>
  );
}
