"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Badge } from "@/components/ui/badge";
import { Empty, ErrorBox, NativeSelect, PageTitle, ReasonAction, TabBar, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { LOOKUP_SECTION, STRIKE_LABEL, TICKET_CATEGORY, TICKET_STATUS, shortId } from "@/config/labels";
import { fmtBytes } from "@/features/care/conversation";
import { FaqForm, FaqList, type FaqDraft } from "@/features/care/faq-manager";
import { TicketList } from "@/features/care/support-desk";
import { ANY_DAYS, Chatbot, DayRange, daysQuery, Figures, hours, percent, StaffTable, stars } from "@/features/care/support-reports";
import { TicketPanel } from "@/features/care/ticket-panel";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { AccessLogLine, AdminAccount, Faq, FaqStatus, RatingLine, StaffMember, StrikeProposal, SupportStats, TicketCategory, TicketLine, TicketStatus } from "@/types/api";

const TABS = [["WAITING", "Chờ Admin"], ["ALL", "Tất cả yêu cầu"], ["STATS", "Số liệu"], ["STAFF", "Nhân viên"], ["FAQ", "Kho kiến thức"], ["RATINGS", "Phản ánh"], ["LOG", "Nhật ký tra cứu"]] as const;

/** /admin/support: what customer care hands over, how it does, and who looked at what. The admin never writes to a user here (P18). */
export function SupportAdmin({ me }: { me: string }) {
  const [tab, setTab] = useState<(typeof TABS)[number][0]>("WAITING");
  const [ticket, setTicket] = useState<string | null>(null);
  const open = (id: string) => { setTab("ALL"); setTicket(id); };
  return (
    <>
      <PageTitle title="Chăm sóc khách hàng" description="Nhân viên tiếp nhận và trả lời; bạn quyết định các việc được chuyển lên." />
      <TabBar tabs={TABS} value={tab} onChange={(t) => { setTab(t); setTicket(null); }} />
      {(tab === "WAITING" || tab === "ALL") && <Tickets key={tab} view={tab === "WAITING" ? "ADMIN" : "ALL"} me={me} selected={ticket} onOpen={setTicket} />}
      {tab === "STATS" && <Stats />}
      {tab === "STAFF" && (
        <div className="grid items-start gap-4 lg:grid-cols-2">
          <Staff />
          <div className="lg:col-span-2"><StrikeProposals /></div>
        </div>
      )}
      {tab === "FAQ" && <Faqs />}
      {tab === "RATINGS" && <Ratings onOpen={open} />}
      {tab === "LOG" && <AccessLog onOpen={open} />}
    </>
  );
}

function Tickets({ view, me, selected, onOpen }: { view: "ADMIN" | "ALL"; me: string; selected: string | null; onOpen: (id: string | null) => void }) {
  const query = `view=${view}`;
  const { data, error, reload } = useLoad<TicketLine[]>(`/v1/care/support/tickets?${query}`);
  if (selected) {
    return (
      <>
        <Button size="sm" variant="outline" className="mb-3" onClick={() => { onOpen(null); void reload(); }}>← Danh sách</Button>
        <TicketPanel key={selected} admin id={selected} me={me} onOpen={onOpen} onChanged={() => void reload()} />
      </>
    );
  }
  return (
    <div className="grid gap-3">
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data?.length === 0 && <Empty>{view === "ADMIN" ? "Không có yêu cầu nào chờ bạn." : "Chưa có yêu cầu nào."}</Empty>}
      <TicketList first={data ?? []} query={query} paged={view === "ALL"} selected={null} onOpen={onOpen} />
    </div>
  );
}

function Stats() {
  const [days, setDays] = useState(ANY_DAYS);
  const { data: s, error, loading, reload } = useLoad<SupportStats>(`/v1/care/admin/stats?${daysQuery(days)}`);
  const used = s ? s.storageUsedBytes / s.storageMaxBytes : 0;
  return (
    <div className="grid gap-4">
      <div className="flex flex-wrap items-end gap-3">
        <DayRange days={days} onDays={setDays} />
        {s && !error && <p className="pb-2 text-sm text-muted-foreground">Yêu cầu tạo từ {fmtDate(s.from)} đến {fmtDate(s.to)}</p>}
      </div>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {s && !error && (
        <div aria-busy={loading} className={cn("grid gap-4", loading && "opacity-60")}>
          {used >= 0.8 && <p role="alert" className="rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">Tệp đính kèm đã dùng {percent(used)} dung lượng ({fmtBytes(s.storageUsedBytes)} trên {fmtBytes(s.storageMaxBytes)}). Khi đầy, người dùng không gửi được tệp mới.</p>}
          <Figures items={[["Tổng yêu cầu", s.total], ["Phản hồi đầu (giờ hỗ trợ)", hours(s.avgFirstResponseHours)], ["Tỷ lệ quá hạn", percent(s.lateRate)], ["Thời gian giải quyết", hours(s.avgResolveHours)],
            ["Tỷ lệ mở lại", percent(s.reopenRate)], ["Chuyển Admin", s.toAdmin], ["Điểm hài lòng", stars(s.avgStars, s.ratings)], ["Dung lượng tệp", `${fmtBytes(s.storageUsedBytes)} (${percent(used)})`]]} />
          <div className="grid items-start gap-4 lg:grid-cols-2">
            <CountTable title="Theo trạng thái" rows={(Object.keys(TICKET_STATUS) as TicketStatus[]).map((k) => [TICKET_STATUS[k][0], s.byStatus[k] ?? 0])} />
            <CountTable title="Theo nhóm vấn đề" rows={(Object.keys(TICKET_CATEGORY) as TicketCategory[]).filter((k) => s.byCategory[k]).map((k) => [TICKET_CATEGORY[k], s.byCategory[k] ?? 0])} />
          </div>
        </div>
      )}
      <StaffTable days={days} />
      <Chatbot days={days} />
    </div>
  );
}

function CountTable({ title, rows }: { title: string; rows: [string, number][] }) {
  return (
    <table className="w-full rounded-xl border bg-white text-sm">
      <caption className="pb-2 text-left font-semibold text-heading">{title}</caption>
      <tbody>{rows.map(([label, n]) => <tr key={label} className="border-t"><th scope="row" className="px-3 py-2 text-left font-normal">{label}</th><td className="px-3 py-2 text-right tabular-nums">{n}</td></tr>)}</tbody>
    </table>
  );
}

/** The accounts are identity's; who works, and since when not, is care's. */
function Staff() {
  const accounts = useLoad<AdminAccount[]>("/v1/identity/admin/accounts");
  const seen = useLoad<StaffMember[]>("/v1/care/support/staff");
  const [closing, setClosing] = useState<AdminAccount | null>(null);
  const act = useAction();
  const staff = accounts.data?.filter((a) => a.role === "SUPPORT");
  const name = (a: AdminAccount) => a.username ?? a.email;
  const setStatus = (a: AdminAccount, status: AdminAccount["status"]) => act.run(async () => {
    await api(`/v1/identity/admin/accounts/${a.id}/status`, { method: "PUT", body: { status } });
    await accounts.reload();
  });
  const state = (a: AdminAccount) => {
    const s = seen.data?.find((x) => x.accountId === a.id);
    if (a.status === "RESTRICTED") return <Badge variant="destructive">Đã khóa</Badge>;
    if (s?.online) return <Badge variant="success">Đang trực</Badge>;
    return <span className="text-xs text-muted-foreground">{s ? `Hoạt động ${fmtDateTime(s.lastSeenAt)}` : seen.data && "Chưa vào trang CSKH"}</span>;
  };
  return (
    <>
      <Card><CardHeader><CardTitle>Tạo tài khoản CSKH</CardTitle></CardHeader><CardContent><CreateSupportAccount onCreated={accounts.reload} /></CardContent></Card>
      <Card>
        <CardHeader><CardTitle>Nhân viên CSKH</CardTitle></CardHeader>
        <CardContent className="grid gap-2 text-sm">
          <ErrorBox error={accounts.error ?? seen.error ?? (closing ? null : act.error)} />
          {staff?.length === 0 && <p className="text-muted-foreground">Chưa có tài khoản nhân viên nào.</p>}
          {staff?.map((a) => (
            <div key={a.id} className="flex flex-wrap items-center justify-between gap-2">
              <span className="wrap-anywhere">{name(a)}</span>
              <span className="ml-auto flex items-center gap-2">
                {state(a)}
                {a.status === "ACTIVE" ? <Button size="sm" variant="destructive" aria-label={`Khóa ${name(a)}`} onClick={() => setClosing(a)}>Khóa</Button>
                  : <Button size="sm" variant="outline" aria-label={`Mở lại ${name(a)}`} disabled={act.pending} onClick={() => void setStatus(a, "ACTIVE")}>Mở lại</Button>}
              </span>
            </div>
          ))}
        </CardContent>
      </Card>
      <Modal title="Khóa tài khoản nhân viên" open={closing !== null} onClose={() => setClosing(null)}>
        {closing && (
          <div className="grid gap-3 text-sm">
            <p><strong className="wrap-anywhere">{name(closing)}</strong> không đăng nhập được nữa. Nếu đang mở Lumi, người này bị đăng xuất trong khoảng nửa phút.</p>
            <p>Yêu cầu người này đang giữ không tự chuyển. Bạn mở tab Tất cả yêu cầu để chuyển cho người khác.</p>
            <ErrorBox error={act.error} />
            <div className="flex flex-wrap gap-2">
              <Button variant="destructive" disabled={act.pending} onClick={async () => { if (await setStatus(closing, "RESTRICTED")) setClosing(null); }}>Khóa tài khoản</Button>
              <Button variant="outline" onClick={() => setClosing(null)}>Hủy</Button>
            </div>
          </div>
        )}
      </Modal>
    </>
  );
}

function Faqs() {
  const { data, error, reload } = useLoad<Faq[]>("/v1/care/support/faqs");
  const [status, setStatus] = useState<FaqStatus>("DRAFT");
  const [editing, setEditing] = useState<FaqDraft | null>(null);
  return (
    <div className="grid gap-3">
      <TabBar tabs={[["DRAFT", "Chờ duyệt"], ["PUBLISHED", "Đã xuất bản"], ["HIDDEN", "Đã ẩn"]]} value={status} onChange={setStatus} />
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data && <FaqList admin faqs={data.filter((f) => f.status === status)} onEdit={setEditing} />}
      <Modal wide title="Duyệt câu hỏi" open={editing !== null} onClose={() => setEditing(null)}>
        {editing && <FaqForm admin draft={editing} onSaved={() => { setEditing(null); void reload(); }} />}
      </Modal>
    </div>
  );
}

function Ratings({ onOpen }: { onOpen: (id: string) => void }) {
  const { data, error } = useLoad<RatingLine[]>("/v1/care/admin/ratings");
  return (
    <div className="grid gap-2">
      <p className="text-sm text-muted-foreground">Đánh giá có báo cáo thái độ hoặc báo vấn đề chưa xong. Nhân viên không đọc được.</p>
      <ErrorBox error={error} />
      {data?.length === 0 && <Empty>Không có phản ánh nào.</Empty>}
      {data?.map((r) => (
        <div key={r.ticketId} className="grid gap-1.5 rounded-lg border bg-white p-3 text-sm">
          <div className="flex flex-wrap items-center gap-1.5"><span className="font-medium text-heading">{r.code} · {r.subject}</span> {r.badAttitude && <Badge variant="destructive">Thái độ</Badge>}{r.unresolved && <Badge variant="warning">Chưa giải quyết</Badge>}</div>
          {r.comment && <p className="whitespace-pre-line wrap-anywhere">{r.comment}</p>}
          <span className="text-xs text-muted-foreground">{r.stars} sao · {r.staffName ?? "chưa có người phụ trách"} · {fmtDateTime(r.updatedAt)}</span>
          <Button size="sm" variant="outline" className="w-fit" onClick={() => onOpen(r.ticketId)}>Mở yêu cầu</Button>
        </div>
      ))}
    </div>
  );
}

const LOG_PAGE = 100;

function AccessLog({ onOpen }: { onOpen: (id: string) => void }) {
  const staff = useLoad<StaffMember[]>("/v1/care/support/staff");
  const [staffId, setStaffId] = useState("");
  const [before, setBefore] = useState<number[]>([]);
  const last = before[before.length - 1];
  const { data, error } = useLoad<AccessLogLine[]>(`/v1/care/admin/access-log?${new URLSearchParams({ ...(staffId && { staffId }), ...(last !== undefined && { before: `${last}` }) })}`);
  return (
    <div className="grid gap-3">
      <NativeSelect aria-label="Nhân viên" className="w-64" value={staffId} onChange={(e) => { setStaffId(e.target.value); setBefore([]); }}>
        <option value="">Mọi người</option>{staff.data?.map((s) => <option key={s.accountId} value={s.accountId}>{s.name}</option>)}
      </NativeSelect>
      <ErrorBox error={error ?? staff.error} />
      {data?.length === 0 ? <Empty>Không có lượt tra cứu nào.</Empty> : (
        <div className="overflow-x-auto rounded-xl border bg-white">
          <table className="w-full text-left text-sm">
            <thead className="text-xs text-muted-foreground"><tr>{["Lúc", "Người xem", "Yêu cầu", "Mục", "Kết quả"].map((h) => <th key={h} className="px-3 py-2 font-medium">{h}</th>)}</tr></thead>
            <tbody>{data?.map((l) => (
              <tr key={l.id} className="border-t">
                <td className="px-3 py-2 whitespace-nowrap">{fmtDateTime(l.createdAt)}</td>
                <td className="px-3 py-2">{l.staffRole === "ADMIN" ? "Admin" : l.staffName ?? shortId(l.staffId)}</td>
                <td className="px-3 py-2"><button type="button" className="min-h-9 text-primary hover:underline" onClick={() => onOpen(l.ticketId)}>{l.code}</button></td>
                <td className="px-3 py-2">{LOOKUP_SECTION[l.resource]}{l.target && <span className="block max-w-56 truncate font-mono text-xs text-muted-foreground" title={l.target}>{l.target}</span>}</td>
                <td className="px-3 py-2">{l.allowed ? <Badge variant="outline">Được xem</Badge> : <Badge variant="destructive">Bị từ chối</Badge>}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      <div className="flex gap-2">
        {before.length > 0 && <Button size="sm" variant="outline" onClick={() => setBefore(before.slice(0, -1))}>Mới hơn</Button>}
        {data?.length === LOG_PAGE && <Button size="sm" variant="outline" onClick={() => setBefore([...before, data[data.length - 1].id])}>Cũ hơn</Button>}
      </div>
    </div>
  );
}

function CreateSupportAccount({ onCreated }: { onCreated: () => Promise<void> }) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [created, setCreated] = useState<string | null>(null);
  const act = useAction();
  return (
    <form className="grid gap-3 text-sm" onSubmit={async (e) => {
      e.preventDefault();
      const ok = await act.run(() => api("/v1/identity/admin/accounts/support", { method: "POST", body: { username, password } }));
      if (ok) { setCreated(username); setUsername(""); setPassword(""); void onCreated(); }
    }}>
      <div className="grid gap-1">
        <Label htmlFor="sp-user">Tên đăng nhập</Label>
        <Input id="sp-user" required autoComplete="off" pattern="[A-Za-z0-9._]{3,50}" title="3-50 ký tự: chữ, số, dấu chấm hoặc gạch dưới"
          value={username} onChange={(e) => { setUsername(e.target.value); setCreated(null); }} />
      </div>
      <div className="grid gap-1">
        <Label htmlFor="sp-pass">Mật khẩu ban đầu (ít nhất 8 ký tự)</Label>
        <Input id="sp-pass" type="password" required minLength={8} maxLength={128} autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)} />
      </div>
      <ErrorBox error={act.error} />
      {created && <p className="text-primary">Đã tạo tài khoản CSKH “{created}”. Gửi mật khẩu cho nhân viên qua kênh riêng.</p>}
      <Button type="submit" className="w-fit" disabled={act.pending}>Tạo tài khoản</Button>
    </form>
  );
}

/** Learner strike proposals from support staff (P18): approving records the strike with the existing P14 rules. */
export function StrikeProposals() {
  const { data, error, reload } = useLoad<StrikeProposal[]>("/v1/bookings/admin/strike-proposals?status=PENDING");
  const act = useAction();
  if (!data?.length && !error) return null;
  const decide = (p: StrikeProposal, verb: "approve" | "reject", note?: string) =>
    act.run(async () => { await api(`/v1/bookings/admin/strike-proposals/${p.id}/${verb}`, { method: "POST", body: { note: note ?? null } }); await reload(); });
  return (
    <Card className="mt-4">
      <CardHeader><CardTitle>Đề xuất vi phạm từ CSKH ({data?.length ?? 0})</CardTitle></CardHeader>
      <CardContent className="grid gap-2 text-sm">
        <ErrorBox error={error ?? act.error} />
        {data?.map((p) => (
          <div key={p.id} className="grid gap-1.5 rounded-md border p-2">
            <span className="font-medium">{STRIKE_LABEL[p.kind]} · học sinh #{shortId(p.learnerId)}{p.sessionId && ` · buổi #${shortId(p.sessionId)}`}</span>
            <span className="text-muted-foreground">{p.reason}</span>
            <span className="text-xs text-muted-foreground">Gửi {fmtDateTime(p.createdAt)}</span>
            <div className="flex flex-wrap gap-2">
              <Button size="sm" disabled={act.pending} onClick={() => decide(p, "approve")}>Duyệt, ghi vi phạm</Button>
              <ReasonAction label="Từ chối" placeholder="Lý do từ chối" onSubmit={(r) => decide(p, "reject", r)} />
            </div>
          </div>
        ))}
      </CardContent>
    </Card>
  );
}
