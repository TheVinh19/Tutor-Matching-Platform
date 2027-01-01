"use client";
import { ErrorBox, ReasonAction } from "@/components/common";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { TutorBlock as Block } from "@/types/api";

/** P11: stops a tutor at risk from taking new periods, before any case is decided. */
export function TutorBlock({ tutorId }: { tutorId: string }) {
  const url = `/v1/bookings/admin/tutors/${tutorId}/blocks`;
  const { data, error, reload } = useLoad<Block[]>(url);
  const open = data?.find((b) => !b.liftedAt);
  const send = (path: string) => async (reason: string) => { await api(path, { method: "POST", body: { reason } }); await reload(); };
  return (
    <Card>
      <CardHeader><CardTitle>Tạm chặn đơn mới</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Gia sư không nhận được yêu cầu mới và không gửi được kế hoạch. Kế hoạch đã gửi vẫn thanh toán được, các kỳ đang học và tiền không đổi.</p>
        <ErrorBox error={error} onRetry={reload} />
        {open && <p className="font-medium text-destructive">Đang chặn từ {fmtDateTime(open.blockedAt)}: {open.reason}</p>}
        {data && (open
          ? <ReasonAction key="lift" label="Gỡ chặn" placeholder="Vì sao gỡ chặn?" onSubmit={send(`${url}/lift`)} />
          : <ReasonAction key="block" label="Tạm chặn đơn mới" variant="destructive" placeholder="Rủi ro gì, đã liên hệ gia sư thế nào?" onSubmit={send(url)} />)}
        {data?.some((b) => b.liftedAt) && (
          <ul className="grid gap-0.5 text-xs text-muted-foreground">
            {data.filter((b) => b.liftedAt).map((b) => <li key={b.id}>{fmtDateTime(b.blockedAt)} – {fmtDateTime(b.liftedAt)} · {b.reason} · gỡ vì: {b.liftReason}</li>)}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}
