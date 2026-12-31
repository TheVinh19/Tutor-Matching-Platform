"use client";
import { useState } from "react";
import Link from "next/link";
import { Button, buttonVariants } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, ReasonAction, StatusBadge, useAction } from "@/components/common";
import { MY_TICKET_STATUS, TICKET_CATEGORY } from "@/config/labels";
import { Composer, Conversation } from "@/features/care/conversation-view";
import { useThread } from "@/features/care/use-thread";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { MyThread, TicketRating } from "@/types/api";

const always = () => true;
const NAME = { LEARNER: "Bạn", TUTOR: "Bạn", SUPPORT: "Nhân viên Lumi", SYSTEM: "Lumi", BOT: "Trợ lý AI" } as const;

/** /learner/support/[id] and /tutor/support/[id]: one request as its author sees it. Staff have no name here. */
export function SupportThread({ id, role }: { id: string; role: "LEARNER" | "TUTOR" }) {
  const base = role === "LEARNER" ? "/learner" : "/tutor";
  const thread = useThread<MyThread>(id, { reads: always });
  const [text, setText] = useState("");
  const act = useAction();
  const { view, error, poll } = thread;
  const back = <Link href={`${base}/support`} className="max-md:tap w-fit text-sm text-muted-foreground hover:text-primary">← Hỗ trợ</Link>;
  if (!view) return <div className="grid gap-4">{back}{error ? <ErrorBox error={error} onRetry={() => void poll()} /> : <p role="status" className="text-sm text-muted-foreground">Đang tải hội thoại…</p>}</div>;
  const t = view.ticket;
  const step = (path: string, body?: unknown, method = "POST") => act.run(async () => {
    try {
      await api(`/v1/care/tickets/${id}/${path}`, { method, body });
    } finally {
      await poll();
    }
  });
  const open = t.status !== "RESOLVED" && t.status !== "CLOSED";
  return (
    <div className="grid gap-4">
      {back}
      <div className="grid gap-1">
        <div className="flex flex-wrap items-center gap-2">
          <h1 className="min-w-0 text-xl font-bold text-heading wrap-anywhere">{t.subject}</h1>
          <StatusBadge value={MY_TICKET_STATUS[t.status]} />
        </div>
        <p className="flex flex-wrap gap-x-3 text-sm text-muted-foreground">
          <span>{t.code} · {TICKET_CATEGORY[t.category]} · gửi {fmtDateTime(t.createdAt)}</span>
          {t.planId && <Link href={`${base}/plans/${t.planId}`} className="text-primary hover:underline">Xem kế hoạch học</Link>}
          {t.caseId && <Link href={`${base}/cases/${t.caseId}`} className="text-primary hover:underline">Xem vụ việc</Link>}
          {t.previousId && <Link href={`${base}/support/${t.previousId}`} className="text-primary hover:underline">Xem yêu cầu trước</Link>}
        </p>
        {open && <p role="status" className="text-sm text-muted-foreground"><Progress view={view} /></p>}
      </div>
      {error && <p role="alert" className="rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">{error instanceof ApiError && error.status > 0 && error.status < 500 ? error.message : "Mất kết nối, đang thử lại. Nội dung bạn gõ vẫn còn."}</p>}
      <div className="flex flex-col rounded-xl border bg-white">
        <Conversation className="h-[55dvh] min-h-72" messages={thread.messages} pending={thread.pending} mine={(r) => r === role} name={(r) => NAME[r]} more={thread.more} onOlder={thread.loadOlder}
          onRetry={thread.retry} onDrop={(p) => { thread.drop(p); if (!p.file) setText((now) => (now ? `${p.body}\n${now}` : p.body)); }} />
        {(view.caseDraft !== null || view.caseConfirming) && (
          <div className="m-3 grid gap-2 rounded-lg border border-primary/40 bg-accent/40 p-3 text-sm">
            <p className="font-semibold text-heading">Đề nghị mở vụ việc</p>
            {view.caseDraft && <p>Nội dung {role === "LEARNER" ? "gia sư" : "học sinh"} sẽ đọc được: <span className="block whitespace-pre-line wrap-anywhere">“{view.caseDraft}”</span></p>}
            <p className="text-muted-foreground">Tiền của buổi học tạm dừng đến khi có kết luận.</p>
            {view.caseConfirming ? <p role="status">Đang mở vụ việc…</p> : (
              <div className="flex flex-wrap gap-2">
                <Button disabled={act.pending} onClick={() => void step("case/confirm", { version: t.version })}>Đồng ý mở vụ việc</Button>
                <Button variant="outline" disabled={act.pending} onClick={() => void step("case/decline", { version: t.version })}>Không mở</Button>
              </div>
            )}
          </div>
        )}
        {open ? (
          <Composer text={text} onText={setText} label="Tin nhắn" placeholder="Nhập tin nhắn…" onFiles={thread.sendFiles} onSend={() => { thread.send(text.trim()); setText(""); }} />
        ) : (
          <div className="grid gap-4 border-t p-4 text-sm">
            {t.status === "RESOLVED" ? (
              <div className="grid gap-2">
                <p className="font-medium text-heading">Vấn đề của bạn đã xong chưa?</p>
                <div className="flex flex-wrap gap-2">
                  <Button disabled={act.pending} onClick={() => void step("close")}>Đã xong</Button>
                  <ReasonAction label="Vấn đề chưa xong" placeholder="Bạn còn vướng ở đâu?" maxLength={2000} onSubmit={async (reason) => { await api(`/v1/care/tickets/${id}/reopen`, { method: "POST", body: { reason } }); await poll(); }} />
                </div>
              </div>
            ) : (
              <div className="grid gap-2">
                <p className="text-muted-foreground">Yêu cầu đã đóng. Nếu cần hỗ trợ thêm về việc này, bạn gửi yêu cầu tiếp nối.</p>
                <Link href={`${base}/support?${new URLSearchParams({ previous: t.id, category: t.category, ...(t.planId && { plan: t.planId }), ...(t.sessionId && { session: t.sessionId }) })}`}
                  className={cn(buttonVariants({ variant: "outline" }), "w-fit")}>Gửi yêu cầu tiếp nối</Link>
              </div>
            )}
            <RatingForm id={id} rating={view.rating} onSaved={poll} />
          </div>
        )}
      </div>
      <ErrorBox error={act.error} />
    </div>
  );
}

function Progress({ view: { ticket, staffOnline, waitingAhead } }: { view: MyThread }) {
  if (waitingAhead !== null) {
    return <>{waitingAhead > 0 ? `Có ${waitingAhead} người đang chờ trước bạn.` : "Bạn là người tiếp theo."} {!staffOnline && ticket.replyDueAt && `Nhân viên trả lời trước ${fmtDateTime(ticket.replyDueAt)}. `}Bạn có thể rời trang, hội thoại vẫn được giữ.</>;
  }
  if (ticket.status === "WAITING_ADMIN") return <>Quản trị viên đang xem yêu cầu. Kết quả được báo tại đây.</>;
  if (staffOnline) return <>Nhân viên đang trực tuyến.</>;
  return <>Nhân viên tạm rời máy.{ticket.replyDueAt && ` Bạn nhận trả lời trước ${fmtDateTime(ticket.replyDueAt)}.`}</>;
}

/** About the support only; it does not touch the tutor's reviews. care-service takes it for 7 days after the request was resolved. */
function RatingForm({ id, rating, onSaved }: { id: string; rating: TicketRating | null; onSaved: () => Promise<void> }) {
  const [r, setR] = useState<TicketRating>(rating ?? { stars: 0, comment: "", badAttitude: false, unresolved: false });
  const [saved, setSaved] = useState(false);
  const act = useAction();
  const change = (part: Partial<TicketRating>) => { setR({ ...r, ...part }); setSaved(false); };
  return (
    <form className="grid gap-3 border-t pt-4" onSubmit={async (e) => {
      e.preventDefault();
      if (await act.run(() => api(`/v1/care/tickets/${id}/rating`, { method: "PUT", body: r }))) { setSaved(true); void onSaved(); }
    }}>
      <fieldset className="grid gap-1.5">
        <legend className="mb-1.5 font-medium text-heading">Bạn đánh giá phần hỗ trợ thế nào?</legend>
        <div className="flex flex-wrap gap-1.5">
          {[1, 2, 3, 4, 5].map((n) => (
            <label key={n} className={cn("flex min-h-9 cursor-pointer items-center rounded-lg border px-3 has-focus-visible:ring-2 has-focus-visible:ring-ring", r.stars === n && "border-primary bg-accent font-semibold text-primary")}>
              <input type="radio" name="stars" required className="sr-only" checked={r.stars === n} onChange={() => change({ stars: n })} />{n} sao
            </label>
          ))}
        </div>
      </fieldset>
      <Textarea aria-label="Nhận xét (tùy chọn)" placeholder="Nhận xét (tùy chọn)" maxLength={1000} value={r.comment} onChange={(e) => change({ comment: e.target.value })} />
      <label className="flex min-h-9 items-center gap-2"><input type="checkbox" checked={r.unresolved} onChange={(e) => change({ unresolved: e.target.checked })} /> Vấn đề của tôi chưa được giải quyết</label>
      <label className="flex min-h-9 items-center gap-2"><input type="checkbox" checked={r.badAttitude} onChange={(e) => change({ badAttitude: e.target.checked })} /> Nhân viên có thái độ không phù hợp (chỉ Quản trị viên đọc)</label>
      <ErrorBox error={act.error} />
      <div className="flex items-center gap-3">
        <Button type="submit" variant="outline" disabled={act.pending || r.stars === 0}>{rating ? "Cập nhật đánh giá" : "Gửi đánh giá"}</Button>
        {saved && <span role="status" className="text-success">Đã lưu đánh giá.</span>}
      </div>
    </form>
  );
}
