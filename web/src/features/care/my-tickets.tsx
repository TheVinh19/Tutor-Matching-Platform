"use client";
import { useState } from "react";
import { useSearchParams } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, NativeSelect, PageTitle, StatusBadge, useAction } from "@/components/common";
import { STARTED_PLAN, TICKET_CATEGORY, TICKET_STATUS, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { TicketThread } from "@/features/care/ticket-thread";
import type { Plan, Ticket, TicketCategory, TicketDetail } from "@/types/api";

/** /learner/support and /tutor/support: my tickets (P18). ?plan=&session= (from a session card) opens a prefilled form. */
export function MyTickets() {
  const params = useSearchParams();
  const sessionId = params.get("session");
  const [creating, setCreating] = useState(!!params.get("plan"));
  const [selected, setSelected] = useState<string | null>(null);
  const { data, error, reload } = useLoad<Ticket[]>("/v1/care/tickets/me");
  return (
    <>
      <PageTitle title="Hỗ trợ" description="Gửi phản hồi hoặc yêu cầu hỗ trợ; CSKH trả lời ngay trong phiếu. Khiếu nại về buổi học được CSKH chuyển thành vụ việc.">
        {!creating && <Button onClick={() => { setCreating(true); setSelected(null); }}>Gửi phiếu mới</Button>}
      </PageTitle>
      <ErrorBox error={error} />
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.3fr)]">
        <Card className="self-start">
          <CardContent className="pt-6">
            {data?.length === 0 ? <Empty>Chưa có phiếu nào.</Empty> : (
              <ul className="grid gap-1.5">
                {data?.map((t) => (
                  <li key={t.id}>
                    <button type="button" onClick={() => { setSelected(t.id); setCreating(false); }}
                      className={`grid w-full gap-1 rounded-md border p-2 text-left text-sm hover:bg-accent ${selected === t.id ? "border-primary" : ""}`}>
                      <span className="flex items-center justify-between gap-2 font-medium"><span className="line-clamp-1">{t.subject}</span> <StatusBadge value={TICKET_STATUS[t.status]} /></span>
                      <span className="text-xs text-muted-foreground">{TICKET_CATEGORY[t.category]} · cập nhật {fmtDateTime(t.updatedAt)}</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </CardContent>
        </Card>
        <Card className="self-start">
          <CardContent className="pt-6">
            {creating ? (
              <NewTicket planId={params.get("plan")} sessionId={sessionId} onCancel={() => setCreating(false)}
                onCreated={(id) => { setCreating(false); setSelected(id); void reload(); }} />
            ) : selected ? (
              <TicketThread key={selected} id={selected} onChange={reload} />
            ) : <p className="text-sm text-muted-foreground">Chọn một phiếu để xem trao đổi.</p>}
          </CardContent>
        </Card>
      </div>
    </>
  );
}

function NewTicket({ planId, sessionId, onCreated, onCancel }: {
  planId: string | null; sessionId: string | null; onCreated: (id: string) => void; onCancel: () => void;
}) {
  const { data: plans } = useLoad<Plan[]>("/v1/bookings/plans/me");
  const { subject: subjectName, level } = useCatalog();
  const [category, setCategory] = useState<TicketCategory>(sessionId ? "SCHEDULE" : "OTHER");
  const [subject, setSubject] = useState("");
  const [body, setBody] = useState("");
  const [plan, setPlan] = useState(planId ?? "");
  const act = useAction();
  return (
    <form className="grid gap-3 text-sm" onSubmit={(e) => {
      e.preventDefault();
      void act.run(async () => {
        const d = await api<TicketDetail>("/v1/care/tickets", {
          method: "POST", body: { category, subject, body, planId: plan || null, sessionId: plan && plan === planId ? sessionId : null },
        });
        onCreated(d.ticket.id);
      });
    }}>
      <CardHeader className="p-0"><CardTitle>Gửi phiếu hỗ trợ</CardTitle></CardHeader>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="grid gap-1">
          <Label htmlFor="t-cat">Nhóm vấn đề</Label>
          <NativeSelect id="t-cat" value={category} onChange={(e) => setCategory(e.target.value as TicketCategory)}>
            {(Object.keys(TICKET_CATEGORY) as TicketCategory[]).map((c) => <option key={c} value={c}>{TICKET_CATEGORY[c]}</option>)}
          </NativeSelect>
        </div>
        <div className="grid gap-1">
          <Label htmlFor="t-plan">Kỳ học liên quan (tùy chọn)</Label>
          <NativeSelect id="t-plan" value={plan} onChange={(e) => setPlan(e.target.value)}>
            <option value="">Không gắn kỳ học</option>
            {plans?.filter((p) => STARTED_PLAN.includes(p.status) || p.id === planId).map((p) => (
              <option key={p.id} value={p.id}>{subjectName(p.subjectCode)} {level(p.levelCode)}</option>
            ))}
          </NativeSelect>
        </div>
      </div>
      {sessionId && plan === planId && <p className="text-xs text-muted-foreground">Gắn với buổi học #{shortId(sessionId)}.</p>}
      <div className="grid gap-1">
        <Label htmlFor="t-subject">Tiêu đề</Label>
        <Input id="t-subject" required maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} />
      </div>
      <div className="grid gap-1">
        <Label htmlFor="t-body">Nội dung</Label>
        <Textarea id="t-body" required maxLength={4000} className="min-h-32" placeholder="Mô tả vấn đề, thời điểm xảy ra và bạn mong được hỗ trợ gì"
          value={body} onChange={(e) => setBody(e.target.value)} />
      </div>
      <ErrorBox error={act.error} />
      <div className="flex gap-2">
        <Button type="submit" disabled={act.pending}>Gửi phiếu</Button>
        <Button type="button" variant="ghost" onClick={onCancel}>Hủy</Button>
      </div>
    </form>
  );
}
