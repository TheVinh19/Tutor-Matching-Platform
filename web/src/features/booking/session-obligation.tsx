"use client";
import { useState } from "react";
import Link from "next/link";
import { Button, buttonVariants } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, useAction } from "@/components/common";
import { RescheduleBox } from "@/features/booking/reschedule-box";
import { useCountdown } from "@/hooks/use-countdown";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDate, fmtDateTime, fmtMoney } from "@/lib/api";
import { fmtShift } from "@/lib/demo-time";
import type { Obligation, Session } from "@/types/api";

const half = (amount: number | null) => (amount === null ? "50% giá buổi" : `${fmtMoney(amount)} (50% giá buổi)`);

/** Learner calls a session off: what it means is shown first, and asked again when the backend says the terms changed meanwhile. */
export function CancelBox({ session: s, onDone, onClose }: { session: Session; onDone: () => void; onClose: () => void }) {
  const { data, error: loadError, reload } = useLoad<Obligation>(`/v1/bookings/sessions/${s.id}/obligation`);
  const { pending, error, run } = useAction();
  const [reason, setReason] = useState("");
  const terms = data?.cancel;
  if (loadError) return <ErrorBox error={loadError} onRetry={reload} />;
  if (!data) return <p className="text-sm text-muted-foreground">Đang tải điều kiện hủy…</p>;
  if (!terms) return <p className="text-sm text-muted-foreground">Buổi này không còn hủy được.</p>;
  const early = terms.kind === "LEARNER_EARLY";

  return (
    <form className="grid gap-2 rounded-md border p-3 text-sm" onSubmit={(e) => {
      e.preventDefault();
      void run(async () => {
        try {
          await api(`/v1/bookings/sessions/${s.id}/cancel`, { method: "POST", body: { reason: reason.trim(), expectedKind: terms.kind } });
        } catch (e) {
          if (e instanceof ApiError && e.code === "CANCEL_KIND_CHANGED") await reload();
          throw e;
        }
        onDone();
      });
    }}>
      {early ? (
        <div className="grid gap-1 rounded-md bg-warning-soft p-3 text-warning">
          <p className="font-semibold">Hủy sớm: buổi học sẽ được xếp bù, không hoàn tiền</p>
          <p>Bạn cần chọn lịch bù trước {fmtDateTime(terms.pickDeadline)}, buổi bù không muộn hơn {fmtDate(terms.makeupUntil)}. Quá hạn sẽ mất buổi.</p>
          <p>Buổi này còn {terms.freeCancelsLeft} lần hủy không phạt, tính cả lần này.</p>
        </div>
      ) : (
        <div className="grid gap-1 rounded-md bg-destructive/5 p-3 text-destructive">
          <p className="font-semibold">{terms.kind === "LEARNER_LATE" ? "Hủy sát giờ (dưới 12 giờ trước buổi học)" : "Buổi này đã hết lượt hủy không phạt"}: buổi học bị tạm khóa, không hoàn tiền</p>
          <p>Bạn có 7 ngày để đóng phạt {half(data.penaltyAmount)} rồi xếp lịch khác, hoặc bỏ buổi. Quá hạn sẽ mất buổi.</p>
        </div>
      )}
      <Textarea aria-label="Lý do hủy buổi" required maxLength={1000} placeholder="Lý do (gia sư sẽ được báo ngay)" value={reason} onChange={(e) => setReason(e.target.value)} />
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button size="sm" type="submit" variant="destructive" disabled={pending || !reason.trim()}>
          {pending ? "Đang gửi…" : early ? "Hủy và xếp bù" : "Hủy và chấp nhận đóng phạt"}
        </Button>
        <Button size="sm" type="button" variant="ghost" onClick={onClose}>Giữ buổi học</Button>
      </div>
    </form>
  );
}

/** A session waiting for a makeup, or locked until the learner pays the penalty or gives it up. */
export function ObligationBox({ session: s, role, onChange }: { session: Session; role: "LEARNER" | "TUTOR"; onChange: () => void }) {
  const { data, error, reload } = useLoad<Obligation>(`/v1/bookings/sessions/${s.id}/obligation`);
  const i = data?.incident;
  const locked = s.status === "LOCKED";
  const deadline = locked ? i?.penaltyDeadline : i?.pickDeadline;
  const left = useCountdown(i?.pausedAt ? null : deadline);
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!i) return data ? null : <p className="text-sm text-muted-foreground">Đang tải hạn xử lý…</p>;
  if (i.pausedAt) return <p className="rounded-md bg-muted p-3 text-sm">Buổi đang có vụ việc chờ kết luận. Các hạn đóng phạt và xếp bù tạm dừng.</p>;
  const due = <><b>{fmtDateTime(deadline)}</b> (còn <span className="tabular-nums">{fmtShift(left)}</span>)</>;

  if (role === "TUTOR") {
    return locked
      ? <p className="text-sm text-muted-foreground">Chờ học viên đóng phạt để xếp bù hoặc bỏ buổi, hạn {due}. Nếu bỏ buổi, bạn được trả như buổi học viên vắng.</p>
      : (
        <div className="grid gap-2">
          <p className="text-sm text-muted-foreground">Buổi cần xếp bù trước {due}.</p>
          <RescheduleBox session={s} role={role} onDone={onChange} />
        </div>
      );
  }
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-md border border-warning/40 bg-warning-soft p-3 text-sm">
      {locked ? (
        <>
          <div className="grid gap-1">
            <p className="font-semibold">Đóng phạt {half(data.penaltyAmount)} để xếp lịch khác</p>
            <p>Hạn {due}. Quá hạn hoặc bỏ buổi thì mất buổi học, không hoàn tiền.</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Link href={`/learner/plans/${s.planId}/penalties/${i.id}`} className={buttonVariants({ size: "sm" })}>Đóng phạt để xếp lịch khác</Link>
            <Forfeit session={s} onDone={onChange} />
          </div>
        </>
      ) : (
        <>
          <div className="grid gap-1">
            <p className="font-semibold">Buổi học sẽ được xếp bù, không hoàn tiền</p>
            <p>Chọn lịch bù trước {due}. Buổi bù không muộn hơn {fmtDate(i.makeupUntil)}.</p>
          </div>
          <div className="rounded-md bg-card p-2"><RescheduleBox session={s} role={role} maxDate={i.makeupUntil} onDone={onChange} /></div>
          <Forfeit session={s} onDone={onChange} />
        </>
      )}
    </div>
  );
}

/** "Bỏ buổi học", asked twice: the money is gone for the learner. */
function Forfeit({ session: s, onDone }: { session: Session; onDone: () => void }) {
  const [asking, setAsking] = useState(false);
  const { pending, error, run } = useAction();
  if (!asking) return <Button size="sm" variant="outline" className="w-fit" onClick={() => setAsking(true)}>Bỏ buổi học</Button>;
  return (
    <div role="group" aria-label="Xác nhận bỏ buổi" className="grid w-full min-w-0 grid-cols-[minmax(0,1fr)] gap-2 rounded-md border border-destructive/30 bg-card p-3">
      <p><b>Bỏ hẳn buổi này?</b> Bạn không được hoàn {s.price === null ? "tiền buổi học" : fmtMoney(s.price)} và không xếp bù được nữa. Gia sư vẫn được trả tiền buổi.</p>
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button size="sm" variant="destructive" disabled={pending} onClick={() => run(async () => { await api(`/v1/bookings/sessions/${s.id}/forfeit`, { method: "POST" }); onDone(); })}>
          {pending ? "Đang gửi…" : "Bỏ buổi, không hoàn tiền"}
        </Button>
        <Button size="sm" variant="ghost" onClick={() => setAsking(false)}>Quay lại</Button>
      </div>
    </div>
  );
}
