"use client";
import { useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, ReasonAction, StatusBadge, TabBar, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { CASE_STATUS, PARTY_LABEL, TICKET_CATEGORY, TICKET_PRIORITY, TICKET_STATUS } from "@/config/labels";
import { CATEGORY_GROUPS, lookupSections, PRIORITIES, REPLY_TEMPLATES } from "@/config/support";
import { AiSummary, ReplyDraft, Simulated, useSupportAi } from "@/features/care/ai-help";
import { addText, dueText, matches } from "@/features/care/conversation";
import { Composer, Conversation, type Note } from "@/features/care/conversation-view";
import { CategorySelect, FaqForm, NEW_FAQ, type FaqDraft } from "@/features/care/faq-manager";
import { Lookup } from "@/features/care/lookup";
import { TicketLineView } from "@/features/care/ticket-line";
import { useThread } from "@/features/care/use-thread";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import type { AiFaqDraft, AiFeature, AiTriage, PublicFaq, StaffMember, StaffThread, StaffTicket, TicketCategory, TicketEvent, TicketLine, TicketPriority } from "@/types/api";

const EVENT: Record<string, string> = {
  CLAIMED: "Nhận yêu cầu", TAKEN_OVER: "Nhận thay", TRANSFERRED: "Chuyển người", RELEASED: "Trả về hàng chờ", NOTE: "Ghi chú", CLASSIFIED: "Phân loại lại", PRIORITY: "Đổi mức ưu tiên",
  ESCALATED: "Chuyển Admin", ADMIN_ANSWERED: "Admin trả lời", CASE_DRAFTED: "Đề nghị mở vụ việc", CASE_DECLINED: "Người dùng không mở vụ việc", CASE_CONFIRMED: "Đã mở vụ việc",
  CASE_REFUSED: "Không mở được vụ việc", CASE_DECIDED: "Vụ việc có kết luận", CASE_APPEALED: "Vụ việc bị kháng nghị", RESOLVED: "Đã giải quyết", REOPENED: "Mở lại", CLOSED: "Đóng yêu cầu",
};
/** Steps whose text staff need while they read the conversation; the others are in the history. */
const IN_CONVERSATION = ["NOTE", "ESCALATED", "ADMIN_ANSWERED", "TRANSFERRED", "RELEASED"];
const CODES: Record<string, string> = { ...TICKET_CATEGORY, ...Object.fromEntries(PRIORITIES.map((p) => [p, TICKET_PRIORITY[p][0]])) };
const eventNote = (e: TicketEvent) => (e.action === "CLASSIFIED" || e.action === "PRIORITY") && e.note?.includes(" → ") ? e.note.split(" → ").map((c) => CODES[c] ?? c).join(" → ") : e.note;

/**
 * One request for staff (me: their account) or an admin: the conversation, and beside it who wrote, look-ups and steps. An admin never
 * writes to the author. Text being typed stays when the server refuses, because somebody else changed the request.
 */
export function TicketPanel({ id, me, admin = false, onOpen, onChanged }: { id: string; me: string; admin?: boolean; onOpen: (id: string) => void; onChanged: () => void }) {
  const thread = useThread<StaffThread>(id, { staff: true, reads: (v) => v.ticket.summary.assigneeId === me });
  const [reply, setReply] = useState("");
  const [note, setNote] = useState("");
  const [tab, setTab] = useState<"REPLY" | "NOTE">(admin ? "NOTE" : "REPLY");
  const [info, setInfo] = useState(false);
  const [picking, setPicking] = useState(false);
  const [drafting, setDrafting] = useState(false);
  const act = useAction();
  const ai = useSupportAi(!admin);
  const { view, error, poll } = thread;
  if (!view) return error ? <ErrorBox error={error} onRetry={() => void poll()} /> : <p role="status" className="p-3 text-sm text-muted-foreground">Đang tải hội thoại…</p>;
  const { ticket, events } = view;
  const t = ticket.summary;
  // Handed to somebody else: what is on the screen is the last state this person could read.
  const lost = error instanceof ApiError && error.status === 403;
  const mine = t.assigneeId === me && !lost;
  const open = t.status !== "RESOLVED" && t.status !== "CLOSED";
  const change = async (path: string, body?: unknown, method = "POST") => {
    try {
      await api(`/v1/care/${path}`, { method, body });
    } finally {
      await poll();
      onChanged();
    }
  };
  const step = (path: string, body?: unknown, method?: string) => act.run(() => change(`support/tickets/${id}${path}`, body, method));
  const who = (e: TicketEvent) => e.actorName ?? (!e.actorId ? "Hệ thống" : e.actorId === ticket.authorId ? "Người gửi" : "Admin");
  const notes: Note[] = events.filter((e) => IN_CONVERSATION.includes(e.action) && e.note)
    .map((e) => ({ id: e.id, at: e.createdAt, who: `${who(e)} · ${EVENT[e.action]}`, text: e.note! }));
  const name = (role: string) => role === "SUPPORT" ? "Nhân viên" : role === "SYSTEM" ? "Hệ thống" : role === "BOT" ? "Trợ lý AI" : t.authorName ?? PARTY_LABEL[t.authorRole];
  const late = !!t.replyDueAt && new Date(t.replyDueAt).getTime() < appNow();
  const sendReply = (wait: boolean) => { thread.send(reply.trim(), wait); setReply(""); };
  const canWrite = (mine && open) || admin;

  return (
    <div className="grid min-h-0 gap-3 xl:grid-cols-[minmax(0,1fr)_20rem]">
      <section aria-label="Hội thoại" className={cn("min-h-0 flex-col rounded-xl border bg-white", info ? "hidden xl:flex" : "flex")}>
        <div className="grid gap-1.5 border-b p-3">
          <div className="flex flex-wrap items-center gap-1.5">
            <h2 className="min-w-0 flex-1 font-semibold text-heading wrap-anywhere">{t.code} · {t.subject}</h2>
            <Button size="sm" variant="outline" className="xl:hidden" onClick={() => setInfo(true)}>Thông tin</Button>
          </div>
          <div className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
            <StatusBadge value={TICKET_STATUS[t.status]} />
            <StatusBadge value={TICKET_PRIORITY[t.priority]} />
            <span>{TICKET_CATEGORY[t.category]}</span>
            {t.replyDueAt && <span className={cn(late && "font-semibold text-destructive")}>· {dueText(t.replyDueAt, appNow())} để trả lời</span>}
            {!lost && t.assigneeName && <span>· {mine ? "bạn phụ trách" : `${t.assigneeName} phụ trách`}</span>}
          </div>
        </div>
        {error && <p role="alert" className="bg-warning-soft px-3 py-2 text-sm text-warning">{lost ? error.message : "Mất kết nối, đang thử lại. Nội dung bạn gõ vẫn còn."}</p>}
        <Conversation className={drafting && tab === "REPLY" ? "h-64" : "h-[50dvh] min-h-64 lg:h-[calc(100dvh-26rem)]"} messages={thread.messages} pending={thread.pending} notes={notes} mine={(r) => r === "SUPPORT"} name={name}
          more={thread.more} onOlder={thread.loadOlder} onRetry={thread.retry} onDrop={(p) => { thread.drop(p); if (!p.file) { setTab("REPLY"); setReply((now) => (now ? `${p.body}\n${now}` : p.body)); } }} />
        {act.error && <div className="px-3 pb-3"><ErrorBox error={act.error} /></div>}
        {!admin && !lost && !t.assigneeId && open && <div className="border-t p-3"><Button disabled={act.pending} onClick={() => void step("/claim")}>Nhận yêu cầu</Button></div>}
        {!admin && !lost && !mine && t.canTakeOver && (
          <div className="grid gap-2 border-t p-3 text-sm">
            <p>{t.assigneeName ?? "Người phụ trách"} đã mất kết nối và còn nợ câu trả lời.</p>
            <Button className="w-fit" disabled={act.pending} onClick={() => void step("/takeover", { version: t.version })}>Nhận thay</Button>
          </div>
        )}
        {canWrite && (
          <div>
            {!admin && <div className="px-3 [&>div]:mb-2"><TabBar tabs={[["REPLY", "Trả lời"], ["NOTE", "Ghi chú nội bộ"]]} value={tab} onChange={setTab} /></div>}
            {tab === "REPLY" && drafting && <ReplyDraft ticketId={id} text={reply} onText={setReply} onClose={() => setDrafting(false)} />}
            {tab === "REPLY" ? (
              <Composer text={reply} onText={setReply} label="Trả lời người dùng" placeholder="Người dùng đọc được nội dung này" onFiles={thread.sendFiles} onSend={() => sendReply(false)}>
                <Button type="button" variant="outline" className="h-9" onClick={() => setPicking(true)}>Mẫu và FAQ</Button>
                {ai("SUPPORT_REPLY") && <Button type="button" variant="outline" className="h-9" aria-expanded={drafting} onClick={() => setDrafting(!drafting)}>AI soạn</Button>}
                {(t.status === "IN_PROGRESS" || t.status === "WAITING_USER") && (
                  <Button type="button" variant="outline" className="h-9" disabled={!reply.trim()} onClick={() => sendReply(true)}>Gửi và chờ phản hồi</Button>
                )}
              </Composer>
            ) : (
              <Composer note text={note} onText={setNote} label="Ghi chú nội bộ" placeholder="Chỉ nhân viên thấy" submit="Lưu ghi chú" maxLength={2000} busy={act.pending}
                onSend={async () => { if (await step("/notes", { note: note.trim() })) setNote(""); }} />
            )}
          </div>
        )}
      </section>

      <aside aria-label="Thông tin và thao tác" className={cn("content-start gap-3 overflow-y-auto rounded-xl border bg-white p-3 text-sm xl:max-h-[calc(100dvh-8rem)]", info ? "grid" : "hidden xl:grid")}>
        <Button size="sm" variant="outline" className="w-fit xl:hidden" onClick={() => setInfo(false)}>← Hội thoại</Button>
        <div>
          <p className="font-semibold text-heading">{t.authorName ?? "Chưa có tên"}</p>
          <p className="text-muted-foreground">{PARTY_LABEL[t.authorRole]} · {t.authorOnline ? <span className="text-success">đang trực tuyến</span> : "không trực tuyến"}</p>
          {ticket.previousId && <Button size="sm" variant="link" className="px-0" onClick={() => onOpen(ticket.previousId!)}>Yêu cầu trước đó</Button>}
          {ticket.reopenCount > 0 && <p className="text-muted-foreground">Đã mở lại {ticket.reopenCount} lần</p>}
          {ticket.caseId && (
            <p className="mt-1 flex flex-wrap items-center gap-1.5">Vụ việc {ticket.caseStatus && <StatusBadge value={CASE_STATUS[ticket.caseStatus]} />}
              <Link href={`/${admin ? "admin" : "support"}/cases?case=${ticket.caseId}`} className="text-primary hover:underline">Mở</Link></p>
          )}
          {ticket.caseDraft && <p className="mt-1 rounded-lg bg-info-soft px-2.5 py-2 text-info">{ticket.caseConfirming ? "Người dùng đã đồng ý, đang mở vụ việc." : "Đang chờ người dùng đồng ý mở vụ việc."}</p>}
        </div>
        {((mine && open) || admin) && (
          <Steps ticket={ticket} admin={admin} ai={ai} pending={act.pending} onStep={step}
            onReason={(path, body) => change(path === "answer" ? `admin/tickets/${id}/answer` : `support/tickets/${id}/${path}`, { version: t.version, ...body })}
            lastMessageId={thread.messages[thread.messages.length - 1]?.id ?? 0} />
        )}
        {mine && ai("SUPPORT_SUMMARY") && <div className="border-t pt-3"><AiSummary ticketId={id} purpose="READ" /></div>}
        {((mine && open) || admin) && (
          <div>
            {lookupSections(t.category, t.authorRole, admin).map((s) => (
              <Lookup key={s} ticketId={id} section={s} planId={ticket.planId} sessionId={ticket.sessionId}
                onLink={mine && !ticket.caseDraft && !ticket.caseId ? (planId, sessionId) => void step("", { version: t.version, planId, sessionId }, "PATCH") : undefined} />
            ))}
          </div>
        )}
        <Others key={ticket.authorId} authorId={ticket.authorId} current={id} onOpen={onOpen} />
        <details className="border-t py-1">
          <summary className="cursor-pointer rounded-md py-2 font-medium text-heading outline-none focus-visible:ring-2 focus-visible:ring-ring">Lịch sử xử lý</summary>
          <ul className="grid gap-1.5 pb-2 text-xs">
            {events.map((e) => <li key={e.id}><span className="text-muted-foreground">{fmtDateTime(e.createdAt)} · {who(e)}</span> · {EVENT[e.action] ?? e.action}{e.note && <span className="text-muted-foreground wrap-anywhere">: {eventNote(e)}</span>}</li>)}
          </ul>
        </details>
        {!admin && (mine || !open) && <MakeFaq ticket={ticket} ai={mine && !open && ai("SUPPORT_FAQ")} />}
      </aside>
      <Modal title="Mẫu và câu hỏi thường gặp" open={picking} onClose={() => setPicking(false)}>
        <Picker onPick={(text) => { setReply((now) => addText(now, text)); setPicking(false); }} />
      </Modal>
    </div>
  );
}

/** What may be done now. care-service checks the same rules; onReason rejects so that the box with the text stays open. */
function Steps({ ticket, admin, ai, pending, lastMessageId, onStep, onReason }: {
  ticket: StaffTicket; admin: boolean; ai: (feature: AiFeature) => boolean; pending: boolean; lastMessageId: number; onStep: (path: string, body?: unknown, method?: string) => Promise<boolean>;
  onReason: (path: string, body: Record<string, string>) => Promise<unknown>;
}) {
  const t = ticket.summary;
  const [modal, setModal] = useState<"TRANSFER" | "CLASSIFY" | "RESOLVE" | null>(null);
  const [sure, setSure] = useState<{ category: TicketCategory; lastMessageId: number } | null>(null);
  const working = t.status === "IN_PROGRESS" && !ticket.caseConfirming;
  const caseOpen = !!ticket.caseId && ticket.caseStatus !== "DECIDED";
  const known = CATEGORY_GROUPS.some((g) => g.items.includes(t.category));
  const openRequest = t.status !== "RESOLVED" && t.status !== "CLOSED";
  if (!openRequest) return null;
  return (
    <div className="flex flex-wrap gap-2 border-t pt-3">
      {admin && t.status === "WAITING_ADMIN" && t.adminWait === "ANSWER" && (
        <ReasonAction label="Trả lời nhân viên" placeholder="Hướng xử lý cho nhân viên; người dùng không đọc được" maxLength={2000} onSubmit={(note) => onReason("answer", { note })} />
      )}
      {!admin && working && !caseOpen && <Button size="sm" onClick={() => { setSure({ category: known ? t.category : "OTHER", lastMessageId }); setModal("RESOLVE"); }}>Đã giải quyết</Button>}
      <Button size="sm" variant="outline" onClick={() => setModal("TRANSFER")}>{t.assigneeId ? "Chuyển người" : "Giao cho nhân viên"}</Button>
      <Button size="sm" variant="outline" onClick={() => setModal("CLASSIFY")}>{admin ? "Mức ưu tiên" : "Phân loại"}</Button>
      {!admin && working && <ReasonAction label="Chuyển Admin" placeholder="Tóm tắt vấn đề và điều cần Admin quyết định" maxLength={2000} onSubmit={(summary) => onReason("escalate", { summary })}
        help={ai("SUPPORT_SUMMARY") ? (write) => <AiSummary ticketId={t.id} purpose="ADMIN" onText={(text) => write((now) => addText(now, text))} /> : undefined} />}
      {!admin && working && !ticket.caseId && (ticket.sessionId
        ? <ReasonAction label="Đề nghị mở vụ việc" placeholder={`Nội dung khiếu nại. ${t.authorRole === "LEARNER" ? "Gia sư" : "Học sinh"} sẽ đọc được, sau khi người gửi đồng ý`} maxLength={2000} onSubmit={(reason) => onReason("case-draft", { reason })} />
        : <p className="w-full text-xs text-muted-foreground">Gắn một buổi học trước khi đề nghị mở vụ việc.</p>)}

      <Modal title={t.assigneeId ? "Chuyển yêu cầu" : "Giao yêu cầu"} open={modal === "TRANSFER"} onClose={() => setModal(null)}>
        <TransferForm ticket={ticket} summary={ai("SUPPORT_SUMMARY")} mayRelease={working && !caseOpen} onSubmit={(body) => onReason("transfer", body)} onDone={() => setModal(null)} />
      </Modal>
      <Modal title={admin ? "Mức ưu tiên" : "Phân loại"} open={modal === "CLASSIFY"} onClose={() => setModal(null)}>
        <ClassifyForm line={t} admin={admin} ai={ai("SUPPORT_TRIAGE")} pending={pending} onSubmit={async (body) => { if (await onStep("", { version: t.version, ...body }, "PATCH")) setModal(null); }} />
      </Modal>
      <Modal title="Kết thúc yêu cầu" open={modal === "RESOLVE" && sure !== null} onClose={() => setModal(null)}>
        {sure && (
          <form className="grid gap-4" onSubmit={async (e) => { e.preventDefault(); await onStep("/resolve", { version: t.version, ...sure }); setModal(null); }}>
            <Field label="Nhóm vấn đề"><CategorySelect value={sure.category} onChange={(e) => setSure({ ...sure, category: e.target.value as TicketCategory })} /></Field>
            <p className="text-sm text-muted-foreground">Người dùng được báo và có 7 ngày để mở lại. Nếu họ vừa nhắn thêm, yêu cầu chưa kết thúc.</p>
            <Button type="submit" className="w-fit" disabled={pending}>Đã giải quyết</Button>
          </form>
        )}
      </Modal>
    </div>
  );
}

function TransferForm({ ticket, summary, mayRelease, onSubmit, onDone }: { ticket: StaffTicket; summary: boolean; mayRelease: boolean; onSubmit: (body: Record<string, string>) => Promise<unknown>; onDone: () => void }) {
  const { data, error } = useLoad<StaffMember[]>("/v1/care/support/staff");
  const [to, setTo] = useState("");
  const [note, setNote] = useState("");
  const act = useAction();
  const others = data?.filter((s) => s.active && s.accountId !== ticket.summary.assigneeId) ?? [];
  return (
    <form className="grid gap-4" onSubmit={async (e) => {
      e.preventDefault();
      if (await act.run(() => onSubmit({ note, ...(to !== "QUEUE" && { toStaffId: to }) }))) onDone();
    }}>
      <Field label="Chuyển cho">
        <NativeSelect required value={to} onChange={(e) => setTo(e.target.value)}>
          <option value="">Chọn</option>
          {mayRelease && <option value="QUEUE">Trả về hàng chờ</option>}
          {others.map((s) => <option key={s.accountId} value={s.accountId}>{s.name}{s.online ? " (đang trực)" : ""}</option>)}
        </NativeSelect>
      </Field>
      <Field label="Ghi chú bàn giao"><Textarea required maxLength={2000} placeholder="Đã làm gì, còn gì cần làm" value={note} onChange={(e) => setNote(e.target.value)} /></Field>
      {summary && <AiSummary ticketId={ticket.summary.id} purpose="HANDOVER" onText={(text) => setNote((now) => addText(now, text))} />}
      <ErrorBox error={error ?? act.error} />
      <Button type="submit" className="w-fit" disabled={act.pending || !note.trim()}>Chuyển</Button>
    </form>
  );
}

function ClassifyForm({ line, admin, ai, pending, onSubmit }: { line: TicketLine; admin: boolean; ai: boolean; pending: boolean; onSubmit: (body: Record<string, string>) => Promise<void> }) {
  const [subject, setSubject] = useState(line.subject);
  const [category, setCategory] = useState<TicketCategory>(line.category);
  const [priority, setPriority] = useState<TicketPriority>(line.priority);
  const [advice, setAdvice] = useState<AiTriage | null>(null);
  const act = useAction();
  const known = CATEGORY_GROUPS.some((g) => g.items.includes(line.category));
  // Only what was changed: care-service raises the priority itself with some categories, unless one is chosen here.
  const changed = { ...(subject.trim() !== line.subject && { subject: subject.trim() }), ...(category !== line.category && { category }), ...(priority !== line.priority && { priority }) };
  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); void onSubmit(changed); }}>
      {ai && (
        <div className="grid gap-2 text-sm">
          <Button type="button" size="sm" variant="outline" className="w-fit" disabled={act.pending} onClick={() => void act.run(async () => {
            const a = await api<AiTriage>("/v1/ai/support/triage", { method: "POST", body: { ticketId: line.id } });
            setAdvice(a);
            if (a.category) setCategory(a.category);
            setPriority(a.priority);
          })}>{act.pending ? "Đang đọc hội thoại…" : "AI gợi ý"}</Button>
          {advice && (
            <p role="status" className="flex flex-wrap items-center gap-1.5">
              {advice.simulated && <Simulated />} AI đề nghị: {advice.category && `${TICKET_CATEGORY[advice.category]}, `}mức {TICKET_PRIORITY[advice.priority][0].toLowerCase()}. Chưa lưu, bạn kiểm tra rồi bấm Lưu.
            </p>
          )}
          <ErrorBox error={act.error} />
        </div>
      )}
      {!admin && (
        <>
          <Field label="Tiêu đề"><Input required maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} /></Field>
          <Field label="Nhóm vấn đề">
            {known ? <CategorySelect value={category} onChange={(e) => setCategory(e.target.value as TicketCategory)} /> : (
              <NativeSelect value={category} onChange={(e) => setCategory(e.target.value as TicketCategory)}>
                <option value={line.category}>{TICKET_CATEGORY[line.category]}</option>
                {CATEGORY_GROUPS.flatMap((g) => g.items).map((c) => <option key={c} value={c}>{TICKET_CATEGORY[c]}</option>)}
              </NativeSelect>
            )}
          </Field>
        </>
      )}
      <Field label="Mức ưu tiên">
        <NativeSelect value={priority} onChange={(e) => setPriority(e.target.value as TicketPriority)}>{PRIORITIES.map((p) => <option key={p} value={p}>{TICKET_PRIORITY[p][0]}</option>)}</NativeSelect>
      </Field>
      <Button type="submit" className="w-fit" disabled={pending || Object.keys(changed).length === 0 || !subject.trim()}>Lưu</Button>
    </form>
  );
}

/** Codes, subjects and states only; whether one opens is up to care-service. */
function Others({ authorId, current, onOpen }: { authorId: string; current: string; onOpen: (id: string) => void }) {
  const [opened, setOpened] = useState(false);
  const { data, error } = useLoad<TicketLine[]>(opened ? `/v1/care/support/tickets?view=ALL&authorId=${authorId}` : null);
  const others = data?.filter((t) => t.id !== current);
  return (
    <details className="border-t py-1" onToggle={(e) => { if (e.currentTarget.open) setOpened(true); }}>
      <summary className="cursor-pointer rounded-md py-2 font-medium text-heading outline-none focus-visible:ring-2 focus-visible:ring-ring">Yêu cầu khác của người này{others && ` (${others.length})`}</summary>
      <ErrorBox error={error} />
      {others?.length === 0 && <p className="pb-2 text-muted-foreground">Không có yêu cầu nào khác.</p>}
      <div className="grid gap-1.5 pb-2">
        {others?.map((t) => <button key={t.id} type="button" className="rounded-lg border p-2 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring" onClick={() => onOpen(t.id)}><TicketLineView line={t} /></button>)}
      </div>
    </details>
  );
}

/** Starts empty, or from a text by AI: the conversation may hold names and amounts of one person, so nothing of it is copied. */
function MakeFaq({ ticket, ai }: { ticket: StaffTicket; ai: boolean }) {
  const [form, setForm] = useState<{ draft: FaqDraft; ai: AiFaqDraft | null } | null>(null);
  const [saved, setSaved] = useState(false);
  const act = useAction();
  const t = ticket.summary;
  const empty: FaqDraft = { ...NEW_FAQ, category: CATEGORY_GROUPS.some((g) => g.items.includes(t.category)) ? t.category : "OTHER", sourceTicketId: t.id };
  return (
    <div className="grid gap-2 border-t pt-3">
      {saved ? <p role="status" className="text-success">Đã lưu vào Kho kiến thức.</p> : (
        <div className="flex flex-wrap gap-2">
          <Button size="sm" variant="outline" onClick={() => setForm({ draft: empty, ai: null })}>Tạo FAQ từ yêu cầu</Button>
          {ai && <Button size="sm" variant="outline" disabled={act.pending} onClick={() => void act.run(async () => {
            const a = await api<AiFaqDraft>("/v1/ai/support/faq", { method: "POST", body: { ticketId: t.id } });
            setForm({ draft: { ...empty, question: a.question, answer: a.answer, tags: a.tags }, ai: a });
          })}>{act.pending ? "Đang soạn…" : "AI soạn nháp FAQ"}</Button>}
        </div>
      )}
      <ErrorBox error={act.error} />
      <Modal wide title="Câu hỏi mới từ yêu cầu" open={form !== null} onClose={() => setForm(null)}>
        {form?.ai && <p className="mb-4 flex flex-wrap items-center gap-1.5 text-sm text-muted-foreground">{form.ai.simulated && <Simulated />} AI soạn. Bạn sửa, lưu bản nháp, rồi xuất bản ở Kho kiến thức.</p>}
        {form && <FaqForm draft={form.draft} draftOnly={!!form.ai} onSaved={() => { setForm(null); setSaved(true); }} />}
      </Modal>
    </div>
  );
}

function Picker({ onPick }: { onPick: (text: string) => void }) {
  const { data, error } = useLoad<PublicFaq[]>("/v1/care/faqs");
  const [query, setQuery] = useState("");
  const faqs = data?.map((f) => ({ title: f.question, body: f.answer, tags: f.tags })) ?? [];
  const found = [...REPLY_TEMPLATES.map((r) => ({ ...r, tags: "mẫu" })), ...faqs].filter((r) => matches(query.trim(), r.title, r.body, r.tags));
  return (
    <div className="grid gap-3 text-sm">
      <Input type="search" autoFocus aria-label="Tìm mẫu hoặc câu hỏi" placeholder="Tìm mẫu hoặc câu hỏi" value={query} onChange={(e) => setQuery(e.target.value)} />
      <ErrorBox error={error} />
      {found.length === 0 && <p className="text-muted-foreground">Không tìm thấy.</p>}
      {found.map((r) => (
        <button key={r.title} type="button" className="grid gap-0.5 rounded-lg border p-2.5 text-left outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring" onClick={() => onPick(r.body)}>
          <span className="font-medium text-heading">{r.title}</span><span className="line-clamp-2 text-muted-foreground">{r.body}</span>
        </button>
      ))}
    </div>
  );
}
