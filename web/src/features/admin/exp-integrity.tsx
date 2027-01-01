"use client";
import { useState } from "react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, ReasonAction, StatusBadge } from "@/components/common";
import { FRAUD_KIND, FRAUD_STATUS, PLAN_STATUS, shortId } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import type { FraudFlag, PaidPlan } from "@/types/api";

/** P13: signs of cheating with EXP to look into, and the periods made for testing. Neither touches money. onChange: the EXP and the numbers moved. */
export function ExpIntegrity({ tutorId, onChange }: { tutorId: string; onChange: () => Promise<void> }) {
  const flags = useLoad<FraudFlag[]>(`/v1/tutors/admin/ranks/${tutorId}/fraud-flags`);
  const plans = useLoad<PaidPlan[]>(`/v1/bookings/admin/tutors/${tutorId}/plans`);
  const [picked, setPicked] = useState<string[]>([]);
  const { subject, level } = useCatalog();
  const nameOf = (p: PaidPlan) => `${subject(p.subjectCode)} ${level(p.levelCode)} · học viên #${shortId(p.learnerId)} · từ ${fmtDate(p.confirmedAt)}${p.renewedFrom ? " · gia hạn" : ""}`;
  const send = async (path: string, body: object) => {
    await api(path, { method: "POST", body });
    await onChange(); // syncs with booking, so the flags after it are the current ones
    await Promise.all([flags.reload(), plans.reload()]);
  };
  return (
    <>
      <Card>
        <CardHeader><CardTitle>Dấu hiệu bất thường</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <p className="text-muted-foreground">Dấu hiệu chỉ để xác minh, chưa phải kết luận. Trong lúc xác minh, EXP của các kỳ liên quan đứng yên và gia sư chưa lên Hạng được. Tiền không bị giữ.</p>
          <ErrorBox error={flags.error} onRetry={flags.reload} />
          {flags.data?.length === 0 && <p>Không có dấu hiệu nào.</p>}
          {flags.data?.map((f) => (
            <article key={f.id} aria-label={FRAUD_KIND[f.kind]} className="grid gap-2 rounded-md border p-3">
              <div className="flex flex-wrap items-center justify-between gap-2"><span className="font-medium">{FRAUD_KIND[f.kind]}</span><StatusBadge value={FRAUD_STATUS[f.status]} /></div>
              <p>{f.basis} <span className="text-muted-foreground">· {fmtDateTime(f.createdAt)}, {f.raisedBy ? "admin ghi" : "hệ thống phát hiện"}</span></p>
              <ul className="list-disc pl-5 text-muted-foreground">
                {f.planIds.map((id) => { const p = plans.data?.find((x) => x.id === id); return <li key={id}>{p ? nameOf(p) : `Kỳ #${shortId(id)}`}</li>; })}
              </ul>
              {f.decisions.map((d) => <p key={d.createdAt} className="text-xs text-muted-foreground">{fmtDateTime(d.createdAt)} · {FRAUD_STATUS[d.outcome][0]}: {d.reason}</p>)}
              <div className="flex flex-wrap gap-2">
                {f.status !== "CONFIRMED" && <ReasonAction label="Xác nhận gian lận, thu hồi EXP" variant="destructive" placeholder="Căn cứ: đã liên hệ hai bên thế nào, thấy gì?"
                  onSubmit={(reason) => send(`/v1/tutors/admin/ranks/fraud-flags/${f.id}/decide`, { outcome: "CONFIRMED", reason })} />}
                {f.status !== "DISMISSED" && <ReasonAction label="Gỡ dấu hiệu, cộng đủ EXP" placeholder="Vì sao không phải gian lận?"
                  onSubmit={(reason) => send(`/v1/tutors/admin/ranks/fraud-flags/${f.id}/decide`, { outcome: "DISMISSED", reason })} />}
              </div>
            </article>
          ))}
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Các kỳ đã thanh toán</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <p className="text-muted-foreground">Kỳ thử không tính vào EXP, Hạng, số liệu công khai và nhận xét. Lịch học và tiền của kỳ vẫn chạy bình thường.</p>
          <ErrorBox error={plans.error} onRetry={plans.reload} />
          {plans.data?.length === 0 && <Empty>Gia sư chưa có kỳ nào đã thanh toán.</Empty>}
          {!!plans.data?.length && (
            <ul className="grid max-h-96 gap-2 overflow-y-auto">
              {plans.data.map((p) => (
                <li key={p.id} className="grid gap-1.5 rounded-md border p-2">
                  <label className="flex flex-wrap items-center gap-2">
                    <input type="checkbox" checked={picked.includes(p.id)} onChange={(e) => setPicked(e.target.checked ? [...picked, p.id] : picked.filter((x) => x !== p.id))} />
                    <span className="flex-1">{nameOf(p)}</span>
                    {p.test && <StatusBadge value={["Kỳ thử", "warning"]} />}
                    <StatusBadge value={PLAN_STATUS[p.status]} />
                  </label>
                  {p.marks.map((m) => <span key={m.markedAt} className="text-xs text-muted-foreground">{fmtDateTime(m.markedAt)} · {m.test ? "đánh dấu kỳ thử" : "bỏ dấu kỳ thử"}: {m.reason}</span>)}
                  <ReasonAction key={String(p.test)} label={p.test ? "Bỏ dấu kỳ thử" : "Đánh dấu kỳ thử"} placeholder={p.test ? "Vì sao đây là kỳ thật?" : "Vì sao đây là kỳ thử?"}
                    onSubmit={(reason) => send(`/v1/bookings/admin/plans/${p.id}/test`, { test: !p.test, reason })} />
                </li>
              ))}
            </ul>
          )}
          {picked.length > 0 && (
            <ReasonAction label={`Ghi dấu hiệu bất thường cho ${picked.length} kỳ`} variant="destructive" placeholder="Căn cứ cần xác minh"
              onSubmit={async (reason) => { await send(`/v1/tutors/admin/ranks/${tutorId}/fraud-flags`, { reason, planIds: picked }); setPicked([]); }} />
          )}
        </CardContent>
      </Card>
    </>
  );
}
