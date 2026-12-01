"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, PageTitle, ReasonAction, StatusBadge, useAction } from "@/components/common";
import { STRIKE_LABEL, TICKET_CATEGORY, TIER_LABEL, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { CareStats, CategoryStats, StrikeProposal } from "@/types/api";

/** /admin/support: create customer care accounts (never self-registered, P18) and watch care and ticket figures. */
export function SupportAdmin() {
  const { data: care } = useLoad<CareStats>("/v1/care/support/care/stats");
  const { data: tickets } = useLoad<CategoryStats[]>("/v1/care/support/tickets/stats");
  return (
    <>
      <PageTitle title="Chăm sóc khách hàng" description="CSKH tiếp nhận, liên hệ và đề xuất; admin giữ quyết định về vụ việc, vi phạm, tiền và Hạng." />
      <div className="grid gap-4 lg:grid-cols-2">
        <Card className="self-start">
          <CardHeader><CardTitle>Tạo tài khoản CSKH</CardTitle></CardHeader>
          <CardContent><CreateSupportAccount /></CardContent>
        </Card>
        <Card className="self-start">
          <CardHeader><CardTitle>Số liệu</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm">
            <div className="flex flex-wrap gap-2">
              {[1, 2, 3, 4].map((t) => (
                <span key={t} className="flex items-center gap-1.5"><StatusBadge value={TIER_LABEL[t]} /> {care?.tiers.find((x) => x.tier === t)?.learners ?? 0}</span>
              ))}
            </div>
            {care && <p className="text-muted-foreground">{care.openTasks} việc đang mở · 30 ngày: {care.contacts30d} liên hệ, {care.reached30d} liên lạc được.</p>}
            <ul className="grid gap-0.5">
              {tickets?.map((c) => (
                <li key={c.category}>
                  {TICKET_CATEGORY[c.category]}: {c.tickets} phiếu, {c.resolved} đã giải quyết
                  {c.avgFirstResponseHours != null && ` · phản hồi đầu ${c.avgFirstResponseHours.toFixed(1)} giờ`}
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      </div>
    </>
  );
}

function CreateSupportAccount() {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [created, setCreated] = useState<string | null>(null);
  const act = useAction();
  return (
    <form className="grid gap-3 text-sm" onSubmit={async (e) => {
      e.preventDefault();
      const ok = await act.run(() => api("/v1/identity/admin/accounts/support", { method: "POST", body: { username, password } }));
      if (ok) { setCreated(username); setUsername(""); setPassword(""); }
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
