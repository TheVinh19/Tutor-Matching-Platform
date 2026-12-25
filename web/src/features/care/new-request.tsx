"use client";
import { useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { SESSION_STATUS, TICKET_CATEGORY } from "@/config/labels";
import { categoryGroups, linksOf } from "@/config/support";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDate, fmtDateTime, fmtMoney } from "@/lib/api";
import type { Charge, MyTicket, Plan, PlanDetail, TicketCategory } from "@/types/api";

export type Prefill = { planId?: string; sessionId?: string; previousId?: string; category?: string };

/**
 * chat: one box, for a question to staff now. Otherwise the form with a category and what the request is about. Both open a request.
 * Files are added in the conversation afterwards.
 */
export function NewRequest({ role, chat, prefill, onCreated }: { role: "LEARNER" | "TUTOR"; chat?: boolean; prefill: Prefill; onCreated: (id: string) => void }) {
  const groups = categoryGroups(role);
  const known = groups.flatMap((g) => g.items).find((c) => c === prefill.category);
  const [category, setCategory] = useState<TicketCategory>(known ?? (prefill.sessionId ? "SCHEDULE" : prefill.planId ? "STUDY_PLAN" : "OTHER"));
  const [subject, setSubject] = useState("");
  const [body, setBody] = useState("");
  const [plan, setPlan] = useState(prefill.planId ?? "");
  const [session, setSession] = useState(prefill.sessionId ?? "");
  const [withCharge, setWithCharge] = useState(true);
  const links = chat ? [] : linksOf(category);
  const { data: plans } = useLoad<Plan[]>(chat ? null : "/v1/bookings/plans/me");
  const { data: detail } = useLoad<PlanDetail>(links.includes("SESSION") && plan ? `/v1/bookings/plans/${plan}` : null);
  // Only the learner pays, so only they have an invoice to name. No invoice yet is not an error here.
  const { data: loadedCharge } = useLoad<Charge>(role === "LEARNER" && links.includes("CHARGE") && plan ? `/v1/payments/plans/${plan}/charge` : null);
  const charge = loadedCharge?.planId === plan ? loadedCharge : null;
  const sessions = detail?.plan.id === plan ? detail.sessions.filter((s) => s.status !== "HELD" && s.status !== "RELEASED") : [];
  const { subject: subjectName, level } = useCatalog();
  const act = useAction();
  const sent = useRef({ content: "", clientId: "" });

  const create = (force: boolean) => act.run(async () => {
    const content = {
      source: chat ? "CHAT" : "WEB", category, subject: chat ? null : subject, body, previousId: prefill.previousId ?? null,
      planId: (links.includes("PLAN") && plan) || null, sessionId: (links.includes("SESSION") && plan && session) || null,
      chargeId: (links.includes("CHARGE") && withCharge && charge?.id) || null,
    };
    // The same clientId for the same content: pressing again after a lost answer finds the request that was made.
    const text = JSON.stringify(content);
    if (sent.current.content !== text) sent.current = { content: text, clientId: crypto.randomUUID() };
    onCreated((await api<MyTicket>("/v1/care/tickets", { method: "POST", body: { ...content, clientId: sent.current.clientId, force } })).id);
  });
  const similar = act.error instanceof ApiError && act.error.code === "SIMILAR_OPEN" ? act.error.details as { id: string; code: string } : null;

  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); void create(false); }}>
      {chat ? <p className="text-sm text-muted-foreground">Nhân viên trả lời ngay trong hội thoại. Bạn có thể rời trang, nội dung vẫn được giữ.</p> : (
        <>
          <Field label="Vấn đề">
            <NativeSelect value={category} onChange={(e) => setCategory(e.target.value as TicketCategory)}>
              {groups.map((g) => <optgroup key={g.title} label={g.title}>{g.items.map((c) => <option key={c} value={c}>{TICKET_CATEGORY[c]}</option>)}</optgroup>)}
            </NativeSelect>
          </Field>
          {links.includes("PLAN") && (
            <Field label="Kế hoạch học" optional>
              <NativeSelect value={plan} onChange={(e) => { setPlan(e.target.value); setSession(""); }}>
                <option value="">Không chọn</option>
                {plans?.map((p) => <option key={p.id} value={p.id}>{subjectName(p.subjectCode)} {level(p.levelCode)} · tạo {fmtDate(p.createdAt)}</option>)}
              </NativeSelect>
            </Field>
          )}
          {links.includes("SESSION") && plan && (
            <Field label="Buổi học" optional hint="Cần chọn buổi học nếu bạn muốn khiếu nại về buổi đó.">
              <NativeSelect value={session} onChange={(e) => setSession(e.target.value)}>
                <option value="">Không chọn</option>
                {sessions.map((s) => <option key={s.id} value={s.id}>{fmtDateTime(s.startAt)} · {SESSION_STATUS[s.status][0]}</option>)}
              </NativeSelect>
            </Field>
          )}
          {links.includes("CHARGE") && charge && (
            <label className="flex min-h-9 items-center gap-2 text-sm">
              <input type="checkbox" checked={withCharge} onChange={(e) => setWithCharge(e.target.checked)} /> Gắn hóa đơn {charge.code} ({fmtMoney(charge.amount)})
            </label>
          )}
          <Field label="Tiêu đề"><Input required maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} /></Field>
        </>
      )}
      <Field label="Nội dung" hint="Bạn thêm được ảnh và PDF trong hội thoại sau khi gửi. Không gửi mật khẩu hoặc mã xác nhận.">
        <Textarea required maxLength={4000} className="min-h-28" placeholder="Mô tả vấn đề, thời điểm xảy ra và điều bạn cần" value={body} onChange={(e) => setBody(e.target.value)} />
      </Field>
      {similar ? (
        <div role="alert" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3 text-sm">
          <p>Bạn đang có yêu cầu {similar.code} về cùng vấn đề. Nhắn tiếp trong đó giúp nhân viên nắm đủ thông tin.</p>
          <div className="flex flex-wrap gap-2">
            <Button type="button" onClick={() => onCreated(similar.id)}>Mở {similar.code}</Button>
            <Button type="button" variant="outline" disabled={act.pending} onClick={() => void create(true)}>Vẫn gửi yêu cầu mới</Button>
          </div>
        </div>
      ) : (
        <>
          <ErrorBox error={act.error} />
          <Button type="submit" className="w-fit" disabled={act.pending || !body.trim()}>{act.pending ? "Đang gửi…" : chat ? "Bắt đầu" : "Gửi yêu cầu"}</Button>
        </>
      )}
    </form>
  );
}
