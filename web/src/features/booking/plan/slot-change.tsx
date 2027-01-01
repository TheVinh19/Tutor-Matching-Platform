"use client";
import Link from "next/link";
import { Fragment, useState } from "react";
import { ErrorBox, ReasonAction, useAction } from "@/components/common";
import { addDays, block, inside, isoToday, norm, SESSION, TimeGrid, toMin, type Block } from "@/components/time-grid";
import { Button, buttonVariants } from "@/components/ui/button";
import { Modal } from "@/components/modal";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { placeName, type Place } from "@/features/places/place";
import { PlaceDialog } from "@/features/places/place-dialog";
import { DAY_LABEL, MODE_LABEL } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDate, fmtDateTime, fmtMoney, fmtTime } from "@/lib/api";
import { cellOf } from "@/lib/week";
import type { Plan, PlanDetail, Session, SlotChange, WeekWindow } from "@/types/api";
import { weeklySlots } from "./schedule";
import type { Role } from "./session-state";
import { TravelNote, useTravel } from "./travel";

export const slotLabel = (day: number, time: string) => `${DAY_LABEL[day]} ${fmtTime(time)}`;
/** "Thứ 4 11:00 → Thứ 5 14:00, học trực tiếp" */
export const changeText = (c: SlotChange) =>
  `${slotLabel(c.fromDay, c.fromTime)} → ${slotLabel(c.toDay, c.toTime)}${c.toMode ? `, học ${MODE_LABEL[c.toMode].toLowerCase()}` : ""}`;
type StudyMode = "ONLINE" | "OFFLINE";

/** "học viên đóng thêm 150.000đ" / "học viên được hoàn 150.000đ" / null when the price stays. */
function priceText(amount: number) {
  return amount > 0 ? `học viên đóng thêm ${fmtMoney(amount)}` : amount < 0 ? `học viên được hoàn ${fmtMoney(-amount)}` : null;
}

/** What changes, side by side. fee is left out while only the server knows it. */
function ChangeFacts({ from, to, since, fee }: { from: string; to: string; since: string; fee?: string }) {
  return (
    <dl className="grid grid-cols-[6.5rem_minmax(0,1fr)] gap-x-3 gap-y-1.5 rounded-lg bg-muted p-3 text-sm">
      {[["Lịch cũ", from], ["Lịch mới", to], ["Áp dụng từ", since], ["Học phí", fee]].map(([label, value]) => value && (
        <Fragment key={label}><dt className="text-muted-foreground">{label}</dt><dd className={label === "Lịch mới" ? "font-semibold text-heading" : "text-heading"}>{value}</dd></Fragment>
      ))}
    </dl>
  );
}

/** The open request to move a weekly slot, or the one waiting for its extra payment, with what this side can do about it. */
export function OpenSlotChange({ change, plan, role, onDone }: { change: SlotChange; plan: Plan; role: Role; onDone: () => void }) {
  const { pending, error, run } = useAction();
  const act = (path: string, body?: unknown) => run(async () => { await api(`/v1/bookings/slot-changes/${change.id}/${path}`, { method: "POST", body }); onDone(); });
  const mine = askedByMe(change, plan, role);
  const price = priceText(change.amount);
  const [agreeing, setAgreeing] = useState(false);
  const travel = useTravel(role === "TUTOR" && !mine && change.status === "PENDING" ? `/v1/bookings/plans/${plan.id}/travel` : null, "{}");
  const facts = (
    <ChangeFacts from={slotLabel(change.fromDay, change.fromTime)} to={`${slotLabel(change.toDay, change.toTime)}${change.toMode ? `, học ${MODE_LABEL[change.toMode].toLowerCase()}` : ""}`}
      since={fmtDate(change.effectiveFrom)} fee={price ? price[0].toUpperCase() + price.slice(1) : "Không đổi"} />
  );
  if (change.status === "AWAITING_PAYMENT") {
    return (
      <div className="grid gap-2 text-sm">
        <p className="font-medium">Đổi giờ học: chờ đóng thêm {fmtMoney(change.amount)}</p>
        <p className="text-muted-foreground">Hai bên đã đồng ý. Lịch cũ giữ nguyên đến khi học viên đóng phần chênh, hạn {fmtDateTime(change.expiresAt)}.</p>
        <ErrorBox error={error} />
        {role === "LEARNER" && (
          <div className="flex flex-wrap gap-2">
            <Link href={`/learner/plans/${plan.id}/slot-changes/${change.id}`} className={buttonVariants({ size: "sm" })}>Đóng thêm {fmtMoney(change.amount)}</Link>
            <Button size="sm" variant="outline" disabled={pending} onClick={() => act("cancel")}>Không đổi nữa</Button>
          </div>
        )}
      </div>
    );
  }
  return (
    <div className="grid gap-2 text-sm">
      <p className="font-medium">
        {mine ? "Bạn đề nghị" : role === "LEARNER" ? "Gia sư đề nghị" : "Học viên đề nghị"} đổi giờ học
      </p>
      {facts}
      <p className="text-muted-foreground">Hạn trả lời: {fmtDateTime(change.expiresAt)}. Quá hạn giữ lịch cũ.</p>
      <TravelNote legs={travel} />
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        {mine ? <Button size="sm" variant="outline" disabled={pending} onClick={() => act("cancel")}>Hủy đề nghị</Button> : (
          <>
            <Button size="sm" disabled={pending} onClick={() => setAgreeing(true)}>Đồng ý đổi</Button>
            <ReasonAction label="Từ chối" variant="destructive" placeholder="Lý do từ chối" onSubmit={(reason) => act("decline", { reason })} />
          </>
        )}
      </div>
      <Modal title="Đồng ý đổi giờ học?" open={agreeing} onClose={() => setAgreeing(false)}>
        <div className="grid gap-3 text-sm">
          {facts}
          <p>{change.amount > 0 ? "Lịch cũ giữ nguyên cho tới khi học viên đóng phần chênh. Sau đó, mọi buổi còn lại của ca này từ ngày áp dụng chuyển sang lịch mới."
            : "Mọi buổi còn lại của ca này từ ngày áp dụng chuyển sang lịch mới ngay."}</p>
          <TravelNote legs={travel} />
          <ErrorBox error={error} />
          <div className="flex flex-wrap gap-2">
            <Button disabled={pending} onClick={async () => { if (await act("accept")) setAgreeing(false); }}>{pending ? "Đang gửi…" : "Đồng ý đổi"}</Button>
            <Button variant="ghost" onClick={() => setAgreeing(false)}>Để sau</Button>
          </div>
        </div>
      </Modal>
    </div>
  );
}

export const askedByMe = (change: SlotChange, plan: Plan, role: Role) => (change.requestedBy === plan.learnerId ? "LEARNER" : "TUTOR") === role;

/**
 * DOI05: move one weekly slot for every remaining session from a date on, also to the other study mode. Either side asks, the other
 * accepts or declines; unanswered requests expire after 24h (or at the first affected session) and the old schedule stays. A dearer
 * mode is paid by the learner before the sessions move (G06). session: the one whose weekly slot is chosen first.
 */
export function SlotChangeForm({ detail, role, session, onDone, onClose }: { detail: PlanDetail; role: Role; session?: Session; onDone: () => void; onClose: () => void }) {
  const { plan, sessions } = detail;
  const [at, setAt] = useState<Place | null>(null);
  const [choosing, setChoosing] = useState(false);
  const [effectiveFrom, setEffectiveFrom] = useState(addDays(isoToday(), 1));
  const [target, setTarget] = useState<Block | null>(null);
  const [mode, setMode] = useState<StudyMode | null>(null);
  const [quoted, setQuoted] = useState<number | null>(null);
  const { pending, error, run } = useAction();
  const scheduled = sessions.filter((s) => s.status === "SCHEDULED");
  const current = weeklySlots(scheduled);
  const nowMode = (scheduled.at(-1)?.mode ?? plan.mode) as StudyMode;
  const [from, setFrom] = useState(() => {
    const cell = session && cellOf(session.startAt);
    return Math.max(0, current.findIndex((c) => c.dayOfWeek === cell?.dayOfWeek && c.startTime === cell.startTime));
  });
  const toMode = mode ?? nowMode;
  const weeks = plan.endDate ? Math.max(1, Math.ceil((new Date(plan.endDate).getTime() - new Date(effectiveFrom).getTime()) / (7 * 86_400_000)) + 1) : 4;
  const { data } = useLoad<WeekWindow[]>(effectiveFrom ? `/v1/bookings/availability/tutors/${plan.tutorId}/free?fromDate=${effectiveFrom}&weeks=${weeks}&mode=${toMode}` : null);
  const free = data?.map(norm) ?? [];
  const goal = target && free.some((z) => inside(z, target)) ? target : toMode !== nowMode ? current[from] : null;
  const travel = useTravel(role === "TUTOR" && goal && current[from] && effectiveFrom ? `/v1/bookings/plans/${plan.id}/travel` : null,
    JSON.stringify({ change: goal && { fromDay: current[from]?.dayOfWeek, fromTime: current[from]?.startTime, toDay: goal.dayOfWeek, toTime: goal.startTime, effectiveFrom, toMode: toMode === nowMode ? null : toMode } }));
  if (!current.length) return <p className="text-sm text-muted-foreground">Không còn buổi nào có thể đổi giờ.</p>;
  const old = current[Math.min(from, current.length - 1)];
  const place = (day: number, minute: number) => {
    const zone = free.find((z) => z.dayOfWeek === day && toMin(z.startTime) <= minute && minute < toMin(z.endTime));
    if (!zone) return null;
    const start = Math.max(toMin(zone.startTime), Math.min(minute, toMin(zone.endTime) - SESSION));
    return block(day, start, start + SESSION);
  };
  const valid = target && free.some((z) => inside(z, target)) ? target : null;
  const modeOnly = !valid && toMode !== nowMode; // same time, other mode
  // Only the learner can say where; a period that has a place keeps it.
  const placeless = toMode === "OFFLINE" && nowMode !== "OFFLINE" && !plan.placeId;
  const stuck = placeless && !at;
  const send = (expectedAmount: number | null) => run(async () => {
    const to = valid ?? old;
    try {
      await api(`/v1/bookings/plans/${plan.id}/slot-changes`, {
        method: "POST",
        body: { fromDay: old.dayOfWeek, fromTime: old.startTime, toDay: to.dayOfWeek, toTime: to.startTime, effectiveFrom,
          toMode: toMode === nowMode ? null : toMode, expectedAmount, place: placeless ? at : null },
      });
    } catch (e) {
      // The price follows the mode: show the difference, and send again only once the requester has seen it.
      if (e instanceof ApiError && e.code === "PRICE_CHANGED") {
        setQuoted((e.details as { amount: number }).amount);
        return;
      }
      throw e;
    }
    onDone();
  });

  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-3" onSubmit={(e) => {
      e.preventDefault();
      if ((valid || modeOnly) && !stuck) void send(null);
    }}>
      <div className="grid gap-1.5" role="group" aria-label="Ca muốn đổi">
        <span className="text-sm font-medium">Ca muốn đổi</span>
        <div className="flex flex-wrap gap-1.5">
          {current.map((c, i) => (
            <Button key={`${c.dayOfWeek}-${c.startTime}`} type="button" size="sm" variant={i === from ? "default" : "outline"} aria-pressed={i === from} onClick={() => setFrom(i)}>
              {slotLabel(c.dayOfWeek, c.startTime)}
            </Button>
          ))}
        </div>
      </div>
      <div className="grid gap-1.5" role="group" aria-label="Hình thức học">
        <span className="text-sm font-medium">Hình thức học</span>
        <div className="flex flex-wrap gap-1.5">
          {(["ONLINE", "OFFLINE"] as const).map((m) => (
            <Button key={m} type="button" size="sm" variant={m === toMode ? "default" : "outline"} aria-pressed={m === toMode}
              onClick={() => { setMode(m); setTarget(null); setQuoted(null); }}>
              {MODE_LABEL[m]}{m === nowMode && " (hiện tại)"}
            </Button>
          ))}
        </div>
      </div>
      {placeless && (role === "LEARNER" ? (
        <div className="grid gap-1.5 text-sm">
          <span className="font-medium">Địa điểm học</span>
          {at && <p className="wrap-anywhere">{placeName(at)}</p>}
          <Button variant="outline" className="w-fit" onClick={() => setChoosing(true)}>{at ? "Chọn nơi khác" : "Chọn địa điểm học"}</Button>
          <PlaceDialog title="Địa điểm học" open={choosing} onClose={() => setChoosing(false)} need="address" saved start={at} onPick={setAt} />
        </div>
      ) : <p className="text-sm text-warning">Kỳ học chưa có địa điểm. Hãy nhờ học viên gửi đề nghị học trực tiếp kèm địa điểm.</p>)}
      <div className="grid gap-1.5">
        <Label htmlFor="sc-from">Áp dụng từ ngày</Label>
        <Input id="sc-from" type="date" required min={addDays(isoToday(), 1)} max={plan.endDate ?? undefined} value={effectiveFrom}
          onChange={(e) => setEffectiveFrom(e.target.value)} />
      </div>
      <TimeGrid label="Chọn giờ mới trong khoảng trống của gia sư" zones={free} blocks={valid ? [valid] : []} place={place}
        onPlace={(b) => { setTarget(b); setQuoted(null); }} onBlockClick={() => setTarget(null)} blockHint="bấm để bỏ" />
      {(valid || modeOnly) && effectiveFrom && (
        <div className="grid gap-1.5">
          <ChangeFacts from={slotLabel(old.dayOfWeek, old.startTime)} since={fmtDate(effectiveFrom)}
            to={`${slotLabel((valid ?? old).dayOfWeek, (valid ?? old).startTime)}${toMode === nowMode ? "" : `, học ${MODE_LABEL[toMode].toLowerCase()}`}`} />
          {toMode !== nowMode && quoted === null && <p className="text-xs text-muted-foreground">Đổi hình thức có thể làm học phí thay đổi. Nếu có, Lumi báo số tiền trước khi gửi đề nghị.</p>}
        </div>
      )}
      {quoted !== null && (
        <div role="alertdialog" aria-labelledby="sc-price" className="grid gap-2 rounded-xl border border-primary/40 bg-accent p-3 text-sm">
          <p id="sc-price" className="font-semibold">Học phí thay đổi: {priceText(quoted)}.</p>
          <p>{quoted > 0 ? "Sau khi bên kia đồng ý, học viên đóng phần chênh thì lịch mới có hiệu lực." : "Phần chênh được hoàn lại khi bên kia đồng ý."}</p>
          <div className="flex gap-2">
            <Button type="button" disabled={pending} onClick={() => void send(quoted)}>Gửi đề nghị với mức này</Button>
            <Button type="button" variant="ghost" onClick={() => setQuoted(null)}>Thôi</Button>
          </div>
        </div>
      )}
      <TravelNote legs={travel} />
      <ErrorBox error={error} />
      <div className="flex gap-2">
        <Button type="submit" disabled={(!valid && !modeOnly) || stuck || pending || quoted !== null}>Gửi đề nghị</Button>
        <Button type="button" variant="ghost" onClick={onClose}>Đóng</Button>
      </div>
      <p className="text-xs text-muted-foreground">Bên kia cần đồng ý trong 24 giờ. Mọi buổi còn lại của ca này từ ngày áp dụng sẽ chuyển sang giờ mới.</p>
    </form>
  );
}
