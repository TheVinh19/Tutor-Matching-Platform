"use client";
import { useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, NativeSelect, PageTitle, ReasonAction, StatusBadge, useAction } from "@/components/common";
import { CHANNEL_LABEL, TICKET_CATEGORY, TIER_LABEL, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { CareLearner, CareStats, CareTask, CategoryStats, Channel, TierRow } from "@/types/api";

const TIER_HINT: Record<number, string> = {
  1: "Học đều: chỉ nhắc tự động.",
  2: "Theo dõi: hệ thống gửi tin hỏi thăm kèm liên kết trợ lý AI.",
  3: "Cần liên hệ: CSKH gọi điện và ghi nội dung.",
  4: "Can thiệp: CSKH phụ trách riêng, đề xuất đổi gia sư/lịch, đẩy vụ việc lên admin.",
};

/** /support: learners per tier, open tasks, contacts, ticket response times, today's call list (P18). */
export function SupportHome() {
  const { data: stats, error } = useLoad<CareStats>("/v1/care/support/care/stats");
  const { data: tickets } = useLoad<CategoryStats[]>("/v1/care/support/tickets/stats");
  return (
    <>
      <PageTitle title="Tổng quan CSKH" description="Hệ thống xếp tầng chăm sóc lúc 06:00 mỗi ngày từ lịch học, điểm kiểm tra và phiếu hỗ trợ." />
      <ErrorBox error={error} />
      <div className="mb-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        {[1, 2, 3, 4].map((t) => (
          <Link key={t} href={`/support/care?tier=${t}`} className="grid gap-1 rounded-lg border p-3 hover:border-primary/50">
            <StatusBadge value={TIER_LABEL[t]} />
            <span className="text-2xl font-semibold tabular-nums">{stats?.tiers.find((x) => x.tier === t)?.learners ?? 0}</span>
            <span className="text-xs text-muted-foreground">{TIER_HINT[t]}</span>
          </Link>
        ))}
      </div>
      <div className="grid gap-4 lg:grid-cols-2">
        <Card className="self-start">
          <CardHeader><CardTitle>Việc cần làm ({stats?.openTasks ?? 0})</CardTitle></CardHeader>
          <CardContent><TaskList /></CardContent>
        </Card>
        <Card className="self-start">
          <CardHeader><CardTitle>Phản hồi phiếu theo nhóm</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm">
            {stats && <p className="text-muted-foreground">30 ngày qua: {stats.contacts30d} lần liên hệ, {stats.reached30d} lần liên lạc được.</p>}
            {tickets?.length === 0 && <p className="text-muted-foreground">Chưa có phiếu.</p>}
            {!!tickets?.length && (
              <table className="w-full text-left">
                <thead className="text-xs text-muted-foreground"><tr><th className="font-normal">Nhóm</th><th className="font-normal">Phiếu</th><th className="font-normal">Đã giải quyết</th><th className="font-normal">Phản hồi đầu (giờ)</th><th className="font-normal">Giải quyết (giờ)</th></tr></thead>
                <tbody className="tabular-nums">
                  {tickets.map((c) => (
                    <tr key={c.category} className="border-t">
                      <td className="py-1">{TICKET_CATEGORY[c.category]}</td><td>{c.tickets}</td><td>{c.resolved}</td>
                      <td>{c.avgFirstResponseHours == null ? "—" : c.avgFirstResponseHours.toFixed(1)}</td>
                      <td>{c.avgResolveHours == null ? "—" : c.avgResolveHours.toFixed(1)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </CardContent>
        </Card>
      </div>
    </>
  );
}

function TaskList() {
  const { data, error } = useLoad<CareTask[]>("/v1/care/support/care/tasks");
  if (error) return <ErrorBox error={error} />;
  if (data?.length === 0) return <p className="text-sm text-muted-foreground">Không còn việc nào.</p>;
  return (
    <ul className="grid gap-1.5 text-sm">
      {data?.map((t) => (
        <li key={t.id}>
          <Link href={`/support/care?learner=${t.learnerId}`} className="grid gap-0.5 rounded-md border p-2 hover:bg-accent">
            <span className="flex items-center justify-between gap-2"><span className="font-medium">Học sinh #{shortId(t.learnerId)}</span><StatusBadge value={TIER_LABEL[t.tier]} /></span>
            <span className="text-xs text-muted-foreground">{t.reason} · tạo {fmtDateTime(t.createdAt)}</span>
          </Link>
        </li>
      ))}
    </ul>
  );
}

/** /support/care: learners by tier; one learner's tier history, call tasks, contact log and a logged phone lookup. */
export function CareBoard() {
  const params = useSearchParams();
  const [tier, setTier] = useState(params.get("tier") ?? "");
  const [selected, setSelected] = useState<string | null>(params.get("learner"));
  const { data, error, reload } = useLoad<TierRow[]>(`/v1/care/support/care/tiers${tier ? `?tier=${tier}` : ""}`);
  const act = useAction();
  const [ran, setRan] = useState<string | null>(null);
  return (
    <>
      <PageTitle title="Chăm sóc theo 4 tầng" description="CSKH chỉ xem liên hệ của học sinh đang cần chăm sóc; mỗi lần xem số và mỗi lần liên hệ đều được ghi nhật ký.">
        <div className="flex flex-wrap items-center gap-2">
          <NativeSelect aria-label="Lọc tầng" className="w-48" value={tier} onChange={(e) => setTier(e.target.value)}>
            <option value="">Mọi tầng</option>
            {[4, 3, 2, 1].map((t) => <option key={t} value={t}>{TIER_LABEL[t][0]}</option>)}
          </NativeSelect>
          <Button variant="outline" disabled={act.pending} onClick={() => act.run(async () => {
            const r = await api<{ learners: number; tasksCreated: number }>("/v1/care/support/care/recompute", { method: "POST" });
            setRan(`Đã xếp lại ${r.learners} học sinh, tạo ${r.tasksCreated} việc mới.`);
            await reload();
          })}>Xếp tầng lại</Button>
        </div>
      </PageTitle>
      <ErrorBox error={error ?? act.error} />
      {ran && <p className="mb-3 text-sm text-primary">{ran}</p>}
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.3fr)]">
        <Card className="self-start">
          <CardContent className="pt-6">
            {data?.length === 0 ? <Empty>Chưa có học sinh ở tầng này.</Empty> : (
              <ul className="grid gap-1.5">
                {data?.map((r) => (
                  <li key={r.learnerId}>
                    <button type="button" onClick={() => setSelected(r.learnerId)}
                      className={`grid w-full gap-1 rounded-md border p-2 text-left text-sm hover:bg-accent ${selected === r.learnerId ? "border-primary" : ""}`}>
                      <span className="flex items-center justify-between gap-2 font-medium">Học sinh #{shortId(r.learnerId)} <StatusBadge value={TIER_LABEL[r.tier]} /></span>
                      <span className="line-clamp-2 text-xs text-muted-foreground">{r.reasons || "Không có dấu hiệu bất thường"}</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </CardContent>
        </Card>
        <Card className="self-start">
          <CardContent className="pt-6">
            {selected ? <LearnerCare key={selected} learnerId={selected} /> : <p className="text-sm text-muted-foreground">Chọn một học sinh.</p>}
          </CardContent>
        </Card>
      </div>
    </>
  );
}

function LearnerCare({ learnerId }: { learnerId: string }) {
  const { data, error, reload } = useLoad<CareLearner>(`/v1/care/support/care/learners/${learnerId}`);
  const [channel, setChannel] = useState<Channel>("PHONE");
  const [reached, setReached] = useState(true);
  const [note, setNote] = useState("");
  const [phone, setPhone] = useState<string | null>(null);
  const act = useAction();
  if (error) return <ErrorBox error={error} />;
  if (!data) return <p className="text-sm text-muted-foreground">Đang tải…</p>;
  const post = (path: string, body: unknown) => act.run(async () => { await api(path, { method: "POST", body }); setNote(""); await reload(); });

  return (
    <div className="grid gap-4 text-sm">
      <div className="grid gap-1">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle>Học sinh #{shortId(learnerId)}</CardTitle>
          {data.current && <StatusBadge value={TIER_LABEL[data.current.tier]} />}
        </div>
        {data.current && <p className="text-muted-foreground">{data.current.reasons || "Không có dấu hiệu bất thường"} · xếp lúc {fmtDateTime(data.current.computedAt)}</p>}
        <div className="flex flex-wrap items-center gap-2">
          {phone ? <span>SĐT: <span className="font-medium">{phone}</span></span> : (
            <Button size="sm" variant="outline" disabled={act.pending} onClick={() => act.run(async () => {
              const r = await api<{ phone: string | null }>(`/v1/care/support/care/learners/${learnerId}/phone`);
              setPhone(r.phone ?? "chưa có số");
            })}>Xem số điện thoại</Button>
          )}
          <span className="text-xs text-muted-foreground">Lần xem được ghi nhật ký.</span>
        </div>
      </div>

      <section className="grid gap-1.5">
        <span className="font-medium">Việc cần làm</span>
        {data.tasks.length === 0 && <p className="text-muted-foreground">Không có việc.</p>}
        {data.tasks.map((t) => (
          <div key={t.id} className="grid gap-1 rounded-md border p-2">
            <span className="flex items-center justify-between gap-2">{t.reason} <span className="text-xs text-muted-foreground">{t.status === "OPEN" ? "Đang mở" : `Xong ${fmtDateTime(t.doneAt)}`}</span></span>
            {t.doneNote && <span className="text-xs text-muted-foreground">Ghi chú: {t.doneNote}</span>}
            {t.status === "OPEN" && (
              <ReasonAction label="Đánh dấu xong" placeholder="Kết quả: đã gọi, nội dung trao đổi, bước tiếp theo"
                onSubmit={(r) => post(`/v1/care/support/care/tasks/${t.id}/done`, { note: r })} />
            )}
          </div>
        ))}
      </section>

      <section className="grid gap-1.5">
        <span className="font-medium">Ghi liên hệ</span>
        <form className="grid gap-1.5" onSubmit={(e) => { e.preventDefault(); void post(`/v1/care/support/care/learners/${learnerId}/contacts`, { channel, reached, note }); }}>
          <div className="flex flex-wrap items-center gap-2">
            <NativeSelect aria-label="Kênh" className="w-32" value={channel} onChange={(e) => setChannel(e.target.value as Channel)}>
              {(Object.keys(CHANNEL_LABEL) as Channel[]).map((k) => <option key={k} value={k}>{CHANNEL_LABEL[k]}</option>)}
            </NativeSelect>
            <label className="flex items-center gap-1.5"><input type="checkbox" checked={reached} onChange={(e) => setReached(e.target.checked)} /> Liên lạc được</label>
          </div>
          <Textarea aria-label="Nội dung liên hệ" required maxLength={2000} placeholder="Nội dung trao đổi, đề xuất đổi gia sư hoặc đổi lịch nếu có" value={note} onChange={(e) => setNote(e.target.value)} />
          <ErrorBox error={act.error} />
          <Button size="sm" type="submit" className="w-fit" disabled={act.pending || !note.trim()}>Lưu liên hệ</Button>
        </form>
        <ul className="grid gap-0.5 text-xs text-muted-foreground">
          {data.contacts.map((c) => <li key={c.id}>{fmtDateTime(c.createdAt)} · {CHANNEL_LABEL[c.channel]} · {c.reached ? "liên lạc được" : "không liên lạc được"} · {c.note}</li>)}
        </ul>
      </section>

      <section className="grid gap-1">
        <span className="font-medium">Lịch sử tầng</span>
        <ul className="grid gap-0.5 text-xs text-muted-foreground">
          {data.history.map((h, i) => <li key={i}>{fmtDateTime(h.createdAt)} · {TIER_LABEL[h.tier]?.[0] ?? `Tầng ${h.tier}`}{h.reasons && ` · ${h.reasons}`}</li>)}
        </ul>
      </section>
    </div>
  );
}
