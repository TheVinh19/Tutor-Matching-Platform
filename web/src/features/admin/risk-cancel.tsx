"use client";
import { useState } from "react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Empty, ErrorBox, ReasonAction, StatusBadge } from "@/components/common";
import { SESSION_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtMoney } from "@/lib/api";
import type { Session } from "@/types/api";

/** P06: cancels untaught sessions of a tutor at risk; the learners get all of it back. Opened on request, most tutors never need it. */
export function RiskCancel({ tutorId }: { tutorId: string }) {
  const [open, setOpen] = useState(false);
  const { data, error, reload } = useLoad<Session[]>(open ? `/v1/bookings/admin/tutors/${tutorId}/sessions` : null);
  const [picked, setPicked] = useState<string[]>([]);
  return (
    <Card>
      <CardHeader><CardTitle>Hủy buổi vì rủi ro gia sư</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Hủy các buổi chưa dạy, kể cả kỳ gia hạn đã trả tiền. Học viên được hoàn toàn bộ tiền các buổi này.</p>
        {!open && <Button size="sm" variant="outline" className="w-fit" onClick={() => setOpen(true)}>Xem buổi chưa dạy</Button>}
        <ErrorBox error={error} onRetry={reload} />
        {data?.length === 0 && <Empty>Gia sư không còn buổi nào chưa dạy.</Empty>}
        {!!data?.length && (
          <>
            <label className="flex items-center gap-2 font-medium">
              <input type="checkbox" checked={picked.length === data.length} onChange={(e) => setPicked(e.target.checked ? data.map((s) => s.id) : [])} />
              Chọn tất cả ({data.length})
            </label>
            <ul className="grid max-h-72 gap-1 overflow-y-auto">
              {data.map((s) => (
                <li key={s.id}>
                  <label className="flex flex-wrap items-center gap-2 rounded-md border p-2">
                    <input type="checkbox" checked={picked.includes(s.id)} onChange={(e) => setPicked(e.target.checked ? [...picked, s.id] : picked.filter((x) => x !== s.id))} />
                    <span className="flex-1">{fmtDateTime(s.startAt)}{s.price !== null && ` · ${fmtMoney(s.price)}`}</span>
                    <StatusBadge value={SESSION_STATUS[s.status]} />
                  </label>
                </li>
              ))}
            </ul>
            {picked.length > 0 && (
              <ReasonAction label={`Hủy ${picked.length} buổi và hoàn tiền`} variant="destructive" placeholder="Lý do (học viên và gia sư đều thấy)"
                onSubmit={async (reason) => {
                  await api(`/v1/bookings/admin/tutors/${tutorId}/cancel-sessions`, { method: "POST", body: { sessionIds: picked, reason } });
                  setPicked([]);
                  await reload();
                }} />
            )}
          </>
        )}
      </CardContent>
    </Card>
  );
}
