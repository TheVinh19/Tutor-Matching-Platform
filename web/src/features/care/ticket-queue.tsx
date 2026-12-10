"use client";
import { useState } from "react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, NativeSelect, PageTitle, StatusBadge } from "@/components/common";
import { PARTY_LABEL, TICKET_CATEGORY, TICKET_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDateTime } from "@/lib/api";
import { FaqForm, NEW_FAQ, type FaqDraft } from "@/features/care/faq-manager";
import { TicketThread } from "@/features/care/ticket-thread";
import type { Ticket, TicketStatus } from "@/types/api";
import { appNow } from "@/lib/app-time";

const HOUR = 3_600_000;

/** /support/tickets: the ticket queue, oldest first; tickets waiting over 48h count toward care tier 3 (P18). */
export function TicketQueue() {
  const [status, setStatus] = useState<TicketStatus | "">("NEW");
  const [selected, setSelected] = useState<string | null>(null);
  const [faq, setFaq] = useState<FaqDraft | null>(null);
  const { data, error, reload } = useLoad<Ticket[]>(`/v1/care/support/tickets${status ? `?status=${status}` : ""}`);
  return (
    <>
      <PageTitle title="Phiếu hỗ trợ" description="Trả lời trong phiếu; khiếu nại về buổi học thì chuyển thành vụ việc để admin kết luận.">
        <NativeSelect aria-label="Lọc trạng thái" className="w-44" value={status} onChange={(e) => setStatus(e.target.value as TicketStatus | "")}>
          <option value="">Tất cả</option>
          {(Object.keys(TICKET_STATUS) as TicketStatus[]).map((s) => <option key={s} value={s}>{TICKET_STATUS[s][0]}</option>)}
        </NativeSelect>
      </PageTitle>
      <ErrorBox error={error} />
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.3fr)]">
        <Card className="self-start">
          <CardContent className="pt-6">
            {data?.length === 0 ? <Empty>Không có phiếu.</Empty> : (
              <ul className="grid gap-1.5">
                {data?.map((t) => {
                  const overdue = t.status !== "RESOLVED" && appNow() - new Date(t.createdAt).getTime() > 48 * HOUR;
                  return (
                    <li key={t.id}>
                      <button type="button" onClick={() => { setSelected(t.id); setFaq(null); }}
                        className={`grid w-full gap-1 rounded-md border p-2 text-left text-sm hover:bg-accent ${selected === t.id ? "border-primary" : ""}`}>
                        <span className="flex items-center justify-between gap-2 font-medium"><span className="line-clamp-1">{t.subject}</span> <StatusBadge value={TICKET_STATUS[t.status]} /></span>
                        <span className="text-xs text-muted-foreground">
                          {TICKET_CATEGORY[t.category]} · {PARTY_LABEL[t.authorRole]} · {fmtDateTime(t.createdAt)}
                          {!t.firstResponseAt && " · chưa phản hồi"}
                          {overdue && <span className="font-medium text-destructive"> · quá 48 giờ</span>}
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </CardContent>
        </Card>
        <div className="grid content-start gap-4">
          <Card>
            <CardContent className="pt-6">
              {selected
                ? <TicketThread key={selected} id={selected} staff onChange={reload}
                    onMakeFaq={(question, answer, ticketId) => setFaq({ ...NEW_FAQ, question, answer, sourceTicketId: ticketId })} />
                : <p className="text-sm text-muted-foreground">Chọn một phiếu để trả lời.</p>}
            </CardContent>
          </Card>
          {faq && (
            <Card>
              <CardHeader><CardTitle>Tạo FAQ từ phiếu</CardTitle></CardHeader>
              <CardContent>
                <p className="mb-3 text-xs text-muted-foreground">Viết lại câu hỏi và câu trả lời cho dùng chung, bỏ thông tin riêng của người gửi.</p>
                <FaqForm key={faq.sourceTicketId} draft={faq} onCancel={() => setFaq(null)} onSaved={() => setFaq(null)} />
              </CardContent>
            </Card>
          )}
        </div>
      </div>
    </>
  );
}
