"use client";
import Link from "next/link";
import { useState } from "react";
import { Empty, ErrorBox, ReasonAction, Skeleton, StatusBadge } from "@/components/common";
import { CHANNEL_LABEL, CHECK_REASON, SESSION_STATUS, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtClock, fmtDateTime } from "@/lib/api";
import { longDayText } from "@/lib/week";
import type { SessionCheck } from "@/types/api";

/** Sessions the system may not accept by itself (P04, P11): the admin accepts them or opens a case. Their money is locked meanwhile. */
export function SessionChecks({ onCase }: { onCase: () => void }) {
  const { data, error, reload } = useLoad<SessionCheck[]>("/v1/bookings/admin/checks");
  const [done, setDone] = useState<string | null>(null);
  const close = async (c: SessionCheck, decision: "ACCEPT" | "CASE", note: string) => {
    await api(`/v1/bookings/admin/checks/${c.sessionId}/close`, { method: "POST", body: { decision, note } });
    if (decision === "CASE") return onCase();
    setDone(`Đã giữ kết quả buổi ${longDayText(c.startAt)}.`);
    await reload();
  };
  return (
    <div className="grid gap-3">
      <p className="text-sm text-muted-foreground">Hệ thống không tự nghiệm thu các buổi này. Tiền của buổi được giữ tới khi bạn xem xong. Nếu lỗi gửi thông báo, có thể gửi lại ở trang <Link className="text-primary underline" href="/admin/notifications">Gửi thông báo</Link>: gửi được thì buổi tự chạy tiếp.</p>
      <ErrorBox error={error} onRetry={reload} />
      {done && <p role="status" className="text-sm text-success">{done}</p>}
      {!data && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-32 rounded-xl" /></div>}
      {data?.length === 0 && <Empty>Không có buổi nào cần xác minh.</Empty>}
      {!!data?.length && (
        <ul className="divide-y overflow-hidden rounded-xl border bg-card">
          {data.map((c) => (
            <li key={c.sessionId} className="grid gap-2 px-4 py-3 text-sm">
              <p className="flex flex-wrap items-center gap-2 font-medium">{longDayText(c.startAt)}, {fmtClock(c.startAt)} – {fmtClock(c.endAt)} <StatusBadge value={SESSION_STATUS[c.status]} /></p>
              <ul className="grid list-disc gap-0.5 pl-5">{c.reasons.map((r) => <li key={r}>{CHECK_REASON[r]}</li>)}</ul>
              <p className="text-muted-foreground">
                Gia sư #{shortId(c.tutorId)} · Học viên #{shortId(c.learnerId)} · {c.startedAt ? `bắt đầu ${fmtClock(c.startedAt)}` : "chưa bấm bắt đầu"}{c.completedAt && `, kết thúc ${fmtClock(c.completedAt)}`} · chờ từ {fmtDateTime(c.openedAt)}
              </p>
              {c.absentNote && (
                <p className="text-muted-foreground">Báo vắng: {c.absentNote}. {c.contactChannel && c.contactChannel !== "UNKNOWN" && c.contactedAt
                  ? `Liên hệ qua ${CHANNEL_LABEL[c.contactChannel].toLowerCase()} lúc ${fmtDateTime(c.contactedAt)}.` : "Không có nhật ký liên hệ."}</p>
              )}
              <div className="flex flex-wrap items-start gap-2">
                <ReasonAction label={c.status === "COMPLETED_PENDING_CONFIRM" ? "Nghiệm thu buổi" : c.status === "LEARNER_ABSENT_PENDING" ? "Xác nhận vắng" : "Giữ kết quả"} placeholder="Bạn đã xác minh thế nào?" onSubmit={(note) => close(c, "ACCEPT", note)} />
                <ReasonAction label="Mở vụ việc" placeholder="Điều cần làm rõ với hai bên" onSubmit={(note) => close(c, "CASE", note)} />
              </div>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
