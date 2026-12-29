"use client";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { LifeBuoy, Repeat } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, ReasonAction, Skeleton, StatusBadge, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { addDays, block, clashes, countSessions, describeBlocks, GAP, inside, isoToday, norm, SESSION, TimeGrid, toMin, type Block } from "@/components/time-grid";
import { CLOSED_PLAN, MODE_LABEL, PLAN_STATUS, STARTED_PLAN } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { cn } from "@/lib/utils";
import { NextSessionCard, PendingActions, PlanProgress } from "@/features/booking/plan/plan-overview";
import { weeklySlots } from "@/features/booking/plan/schedule";
import { ScheduleSummary } from "@/features/booking/plan/schedule-summary";
import { isDone, type Role } from "@/features/booking/plan/session-state";
import { SlotChangeForm } from "@/features/booking/plan/slot-change";
import { WeeklySessions, type Focus } from "@/features/booking/plan/weekly-sessions";
import { RenewButton } from "@/features/booking/request/renew-button";
import { useCatalog } from "@/features/tutors/catalog";
import { Gradebook } from "@/features/assessment/gradebook";
import { PayCard } from "@/features/payments/plan-payment";
import type { Me, PlanContact, PlanDetail, PublicTutor, Session, WeekWindow } from "@/types/api";

const REVIEW_DAYS = 14; // tutor-service closes the review then

/** One period: its schedule in short, then what matters in its state. ?session= opens that session. */
export function PlanView({ id, role }: { id: string; role: Role }) {
  const { data, error, reload } = useLoad<PlanDetail>(`/v1/bookings/plans/${id}`);
  const { data: tutor } = useLoad<PublicTutor>(data && role === "LEARNER" ? `/v1/tutors/${data.plan.tutorId}` : null);
  const { subject, level } = useCatalog();
  const action = useAction();
  const now = useNow();
  const asked = useSearchParams().get("session");
  const [focus, setFocus] = useState<Focus | null>(null);
  const [changing, setChanging] = useState<{ session?: Session } | null>(null);
  const changer = useRef<HTMLButtonElement>(null);
  useEffect(() => { if (asked) setFocus({ id: asked, at: 0 }); }, [asked]);
  const base = role === "TUTOR" ? "/tutor" : "/learner";

  if (!data) return error ? <ErrorBox error={error} onRetry={reload} /> : <PlanSkeleton />;
  const { plan, sessions } = data;
  const started = STARTED_PLAN.includes(plan.status);
  const closed = CLOSED_PLAN.includes(plan.status);
  const refused = plan.status === "REJECTED" || plan.status === "CANCELLED" || plan.status === "EXPIRED";
  const running = plan.status === "CONFIRMED" || plan.status === "HET_KY_CON_NGHIA_VU";
  const canChangeSlot = plan.status === "CONFIRMED" && !data.pendingSlotChange && sessions.some((s) => s.status === "SCHEDULED");
  const post = (path: string, body?: unknown) => action.run(async () => {
    await api(`/v1/bookings/plans/${id}/${path}`, { method: "POST", body });
    await reload();
  });
  const changes = data.pendingSlotChange ? [data.pendingSlotChange] : [];
  const show = (session: string) => setFocus({ id: session, at: Date.now() });

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <div>
        <Link href={base} className="text-sm text-muted-foreground hover:text-primary">← Tổng quan</Link>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <h1 className="text-2xl font-semibold">{subject(plan.subjectCode)} {level(plan.levelCode)}</h1>
          <StatusBadge value={PLAN_STATUS[plan.status]} />
        </div>
        {tutor && <p className="mt-1 text-sm text-muted-foreground">Gia sư <Link href={`/tutors/${plan.tutorId}`} className="font-medium text-foreground hover:text-primary hover:underline">{tutor.fullName}</Link></p>}
      </div>
      {error && <ErrorBox error={error} onRetry={reload} />}

      <div className={cn("grid grid-cols-[minmax(0,1fr)] gap-6", role === "TUTOR" && plan.status === "REQUESTED" ? "lg:grid-cols-[minmax(0,1fr)_440px]" : "lg:grid-cols-[minmax(0,1fr)_320px]")}>
        <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-6">
          {refused && <Ended detail={data} role={role} />}
          <Card>
            <CardHeader><CardTitle><h2>{started ? "Tổng quan kỳ học" : "Lịch học"}</h2></CardTitle></CardHeader>
            <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-4">
              {sessions.length || data.preferredSlots.length ? <ScheduleSummary detail={data} list={!started} /> : <Empty>{plan.status === "REQUESTED" ? "Gia sư chưa chốt lịch." : "Không có buổi nào."}</Empty>}
              {plan.status === "REQUESTED" && data.preferredSlots.length > 0 && <p className="text-sm text-muted-foreground">Đây là giờ học sinh muốn học. Lịch chỉ được giữ khi gia sư nhận yêu cầu.</p>}
              {started && <div className="border-t pt-4"><PlanProgress sessions={sessions} /></div>}
            </CardContent>
          </Card>
          {running && (
            <div className="grid grid-cols-[minmax(0,1fr)] items-start gap-6 xl:grid-cols-[repeat(auto-fit,minmax(300px,1fr))]">
              <NextSessionCard sessions={sessions} role={role} now={now} moves={data.moves} changes={changes} onChange={reload} />
              <PendingActions sessions={sessions} role={role} now={now} detail={data} onShow={show} onChange={reload} />
            </div>
          )}
          {started && (
            <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-lg font-semibold text-heading">{closed ? "Lịch sử buổi học" : "Các buổi học"}</h2>
                {canChangeSlot && <Button ref={changer} size="sm" variant="outline" onClick={() => setChanging({})}><Repeat aria-hidden /> Đổi giờ học hằng tuần</Button>}
              </div>
              <WeeklySessions sessions={sessions} role={role} now={now} moves={data.moves} changes={changes} startDate={plan.startDate} focus={focus} closed={closed && sessions.every(isDone)} onChange={reload}
                onChangeSlot={canChangeSlot ? (session) => setChanging({ session }) : undefined} />
            </section>
          )}
          {started && (
            <Card>
              <CardHeader>
                <CardTitle className="flex flex-wrap items-center justify-between gap-2">
                  <h2>Bảng điểm</h2>
                  <Link href={`${base}/exams`} className="text-sm font-normal text-primary hover:underline">Khảo thí</Link>
                </CardTitle>
              </CardHeader>
              <CardContent><Gradebook planId={plan.id} base={base} /></CardContent>
            </Card>
          )}
        </div>

        <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-4">
          <ErrorBox error={action.error} />
          {role === "LEARNER" && plan.status === "PROPOSED" && <PayCard planId={plan.id} />}
          {role === "TUTOR" && plan.status === "REQUESTED" && (
            <>
              <ProposeForm detail={data} onDone={reload} />
              <ReasonAction label="Từ chối yêu cầu" variant="destructive" placeholder="Lý do từ chối, VD: các ca này em đã kín" onSubmit={(reason) => post("reject", { reason })} />
            </>
          )}
          <PlanInfo detail={data} role={role} base={base} />
          {role === "LEARNER" && (plan.status === "REQUESTED" || plan.status === "PROPOSED") && (
            <Button variant="outline" disabled={action.pending} onClick={() => post("cancel")}>Hủy yêu cầu</Button>
          )}
          {role === "LEARNER" && closed && plan.closedAt && now < new Date(plan.closedAt).getTime() + REVIEW_DAYS * 86_400_000 && <ReviewForm planId={plan.id} closedAt={plan.closedAt} />}
          {role === "LEARNER" && started && <RenewButton key={`${plan.id}:${describeBlocks(weeklySlots(sessions))}`} renewal={{ plan, slots: weeklySlots(sessions) }} />}
          {started && <ContactCard planId={plan.id} role={role} />}
          <Link href={`${base}/support?plan=${plan.id}`} className={buttonVariants({ variant: "ghost" })}><LifeBuoy aria-hidden /> Hỗ trợ về kỳ học này</Link>
        </div>
      </div>
      <Modal title="Đổi giờ học hằng tuần" wide open={changing !== null} onClose={() => setChanging(null)} focusAfter={() => changer.current}>
        {changing && <SlotChangeForm detail={data} session={changing.session} onDone={() => { setChanging(null); void reload(); }} onClose={() => setChanging(null)} />}
      </Modal>
    </div>
  );
}

function PlanSkeleton() {
  return (
    <div role="status" className="grid gap-6">
      <span className="sr-only">Đang tải kế hoạch học…</span>
      <Skeleton className="h-8 w-64" />
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px]"><Skeleton className="h-64" /><Skeleton className="h-40" /></div>
    </div>
  );
}

/** Why a request led to no period, and what can be done instead. */
function Ended({ detail: { plan }, role }: { detail: PlanDetail; role: Role }) {
  const text = plan.status === "REJECTED" ? "Gia sư đã từ chối yêu cầu này."
    : plan.status === "EXPIRED" ? (plan.proposedAt ? "Đã hết hạn giữ lịch mà chưa thanh toán. Lịch đã được trả lại." : "Yêu cầu đã hết hạn.") : "Yêu cầu này đã hủy.";
  return (
    <div className="grid gap-2 rounded-xl border bg-muted/60 p-4 text-sm">
      <p className="font-medium">{text}</p>
      {plan.rejectReason && <p>Lý do: {plan.rejectReason}</p>}
      {role === "LEARNER" && <Link href={`/tutors/${plan.tutorId}`} className="w-fit text-primary hover:underline">Xem lịch của gia sư để đặt lại</Link>}
    </div>
  );
}

function PlanInfo({ detail: { plan }, role, base }: { detail: PlanDetail; role: Role; base: string }) {
  const rows: [string, React.ReactNode][] = [["Hình thức", MODE_LABEL[plan.mode]]];
  if (plan.note) rows.push(["Lời nhắn", plan.note]);
  if (plan.status === "PROPOSED" && plan.holdExpiresAt) rows.push(["Giữ lịch đến", <span key="h" className="font-medium text-primary">{fmtDateTime(plan.holdExpiresAt)}</span>]);
  if (plan.paymentStatus === "PAID_HELD") rows.push(["Thanh toán", STARTED_PLAN.includes(plan.status) && !CLOSED_PLAN.includes(plan.status) ? "Đã nhận, Lumi đang giữ tiền" : "Đã nhận"]);
  if (plan.paymentStatus === "PAYMENT_PENDING_MOCK") rows.push(["Thanh toán", <span key="m" className="text-muted-foreground">Dữ liệu mẫu, không qua cổng</span>]);
  if (plan.renewedFrom) {
    rows.push(["Gia hạn từ", <span key="r"><Link className="text-primary hover:underline" href={`${base}/plans/${plan.renewedFrom}`}>kỳ trước</Link>
      {plan.renewalQualifiedAt && <span className="text-muted-foreground"> · gia hạn hợp lệ</span>}</span>]);
  }
  if (plan.closedAt) rows.push(["Kết thúc", fmtDate(plan.closedAt)]);
  return (
    <Card>
      <CardHeader><CardTitle><h2>Thông tin</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1.5">
          {rows.map(([name, value]) => <div key={name} className="contents"><dt className="text-muted-foreground">{name}</dt><dd className="break-words">{value}</dd></div>)}
        </dl>
        {plan.status === "HET_KY_CON_NGHIA_VU" && <p className="text-destructive">Còn buổi tạm khóa, chờ xếp bù hoặc đang có vụ việc; kỳ chưa đóng.</p>}
        {role === "LEARNER" && plan.status !== "REQUESTED" && plan.status !== "REJECTED" && (
          <Link href={`/learner/plans/${plan.id}/payment`} className="w-fit text-primary hover:underline">Thanh toán và tiền từng buổi</Link>
        )}
      </CardContent>
    </Card>
  );
}

/** KN01: no in-app chat; the parties call or text each other once the plan is confirmed. */
function ContactCard({ planId, role }: { planId: string; role: Role }) {
  const { data: contact, error, reload } = useLoad<PlanContact>(`/v1/bookings/plans/${planId}/contact`);
  const { data: me, reload: reloadMe } = useLoad<Me>("/v1/identity/me");
  const [phone, setPhone] = useState("");
  const save = useAction();
  const other = role === "TUTOR" ? contact?.learnerPhone : contact?.tutorPhone;

  return (
    <Card>
      <CardHeader><CardTitle>Liên hệ</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <ErrorBox error={error} />
        {contact && (
          <p>
            <span className="font-medium">{role === "TUTOR" ? "SĐT người thuê" : "SĐT gia sư"}:</span>{" "}
            {other ? <a className="text-primary hover:underline" href={`tel:${other}`}>{other}</a> : <span className="text-muted-foreground">chưa cập nhật</span>}
          </p>
        )}
        {me && !me.phone && (
          <form className="grid gap-1.5" onSubmit={(e) => {
            e.preventDefault();
            void save.run(async () => { await api("/v1/identity/me/phone", { method: "PUT", body: { phone } }); await Promise.all([reloadMe(), reload()]); });
          }}>
            <Label htmlFor="my-phone">SĐT của bạn (để bên kia liên hệ)</Label>
            <div className="flex gap-2">
              <Input id="my-phone" inputMode="tel" required pattern="0[0-9]{9}" title="10 chữ số, bắt đầu bằng 0" value={phone} onChange={(e) => setPhone(e.target.value)} />
              <Button type="submit" disabled={save.pending}>Lưu</Button>
            </div>
            <ErrorBox error={save.error} />
          </form>
        )}
        <p className="text-muted-foreground">Nếu có khiếu nại, hãy lưu lại ảnh chụp tin nhắn trao đổi để làm bằng chứng.</p>
      </CardContent>
    </Card>
  );
}

/**
 * Tutor ticks the weekly cells to teach. Grid-flow plans: exactly sessionsPerWeek of the learner's cells, period fixed by the learner.
 * Older free-text plans: any cells inside the tutor's availability, tutor picks the start date (4 weeks).
 */
function ProposeForm({ detail, onDone }: { detail: PlanDetail; onDone: () => void }) {
  const { plan, preferredSlots } = detail;
  const need = plan.sessionsPerWeek;
  const [startDate, setStartDate] = useState(plan.startDate ?? addDays(isoToday(), 1));
  const weeks = plan.weeks ?? 4;
  const { data } = useLoad<WeekWindow[]>(startDate ? `/v1/bookings/availability/tutors/${plan.tutorId}/free?fromDate=${startDate}&weeks=${weeks}&mode=${plan.mode}` : null);
  const [picked, setPicked] = useState<Block[]>([]);
  const [meetLink, setMeetLink] = useState("");
  const { pending, error, run } = useAction();

  const free = data?.map(norm) ?? [];
  // Options: the learner's sessions still inside free time; older plans without them: any 2h inside free time.
  const options = need !== null ? preferredSlots.map(norm).filter((p) => free.some((z) => inside(z, p))) : free;
  // Grid plans: the learner's sessions are the plan, the tutor does not pick.
  const valid = need !== null ? options : picked.filter((p) => options.some((o) => inside(o, p)));
  const place = (day: number, minute: number) => {
    if (need !== null) return null;
    const zone = options.find((o) => o.dayOfWeek === day && toMin(o.startTime) <= minute && minute < toMin(o.endTime));
    if (!zone) return null;
    const start = Math.max(toMin(zone.startTime), Math.min(minute, toMin(zone.endTime) - SESSION));
    const b = block(day, start, start + SESSION);
    // Two sessions of the tutor on one day need the 60-minute gap.
    return valid.some((p) => clashes(p, b, GAP)) ? null : b;
  };
  const ready = need !== null ? valid.length === need : valid.length > 0;
  const endDate = need !== null && plan.endDate ? plan.endDate : addDays(startDate, weeks * 7 - 1);
  const from = startDate > isoToday() ? startDate : isoToday();

  return (
    <Card className="border-primary/40">
      <CardHeader><CardTitle>Chốt lịch học</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3" onSubmit={(e) => {
          e.preventDefault();
          void run(async () => {
            await api(`/v1/bookings/plans/${plan.id}/propose`, {
              method: "POST",
              body: { startDate: need !== null ? null : startDate, slots: valid.map((p) => ({ dayOfWeek: p.dayOfWeek, startTime: p.startTime })), meetLink: meetLink || null },
            });
            onDone();
          });
        }}>
          {need !== null ? (
            <p className="text-sm">Học sinh muốn <span className="font-semibold">{need} buổi/tuần</span>, {weeks} tuần, vào các buổi dưới đây. Gửi kế hoạch để nhận, hoặc từ chối kèm lý do.</p>
          ) : (
            <div className="grid gap-1.5">
              <Label htmlFor="p-start">Ngày bắt đầu (4 tuần)</Label>
              <Input id="p-start" type="date" required min={addDays(isoToday(), 1)} value={startDate} onChange={(e) => setStartDate(e.target.value)} />
            </div>
          )}
          {need !== null && options.length < need && <p className="text-sm text-destructive">Có buổi học sinh chọn đã kín. Hãy từ chối kèm lý do để học sinh chọn lại.</p>}
          <TimeGrid label="Buổi dạy hằng tuần" zones={options} blocks={valid} place={place}
            onPlace={(b) => setPicked([...valid, b])}
            onBlockClick={(b) => { if (need === null) setPicked(valid.filter((p) => p !== b)); }} blockHint={need === null ? "bấm để bỏ" : undefined} />
          <p className={ready ? "text-xs text-muted-foreground" : "text-xs font-medium text-primary"}>
            Đã chọn {valid.length}{need !== null ? `/${need}` : ""} buổi · ≈ {countSessions(valid, from, endDate)} buổi, {fmtDate(from)} → {fmtDate(endDate)}
          </p>
          {plan.mode === "ONLINE" && (
            <div className="grid gap-1.5">
              <Label htmlFor="p-link">Link học online (tùy chọn)</Label>
              <Input id="p-link" type="url" pattern="https://.*" placeholder="https://meet.google.com/..." value={meetLink} onChange={(e) => setMeetLink(e.target.value)} />
            </div>
          )}
          <ErrorBox error={error} />
          <Button type="submit" disabled={!ready || pending}>{pending ? "Đang gửi…" : "Gửi kế hoạch cho học sinh"}</Button>
          <p className="text-xs text-muted-foreground">Các buổi được giữ tối đa 24 giờ chờ học sinh xác nhận.</p>
        </form>
      </CardContent>
    </Card>
  );
}

function ReviewForm({ planId, closedAt }: { planId: string; closedAt: string | null }) {
  const [content, setContent] = useState("");
  const [sent, setSent] = useState(false);
  const { pending, error, run } = useAction();
  if (sent) return <p className="rounded-lg bg-accent p-3 text-sm">Cảm ơn bạn đã gửi nhận xét.</p>;
  return (
    <Card>
      <CardHeader><CardTitle>Nhận xét gia sư</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3" onSubmit={(e) => {
          e.preventDefault();
          void run(async () => { await api("/v1/tutors/reviews", { method: "POST", body: { planId, content } }); setSent(true); });
        }}>
          <Textarea aria-label="Nội dung nhận xét" required minLength={10} maxLength={2000} value={content} onChange={(e) => setContent(e.target.value)}
            placeholder="Chia sẻ trải nghiệm học (10–2000 ký tự). Không sửa được sau khi gửi." />
          {closedAt && <p className="text-xs text-muted-foreground">Kỳ đóng {fmtDate(closedAt)}; được nhận xét trong 14 ngày.</p>}
          <ErrorBox error={error} />
          <Button type="submit" disabled={pending}>Gửi nhận xét</Button>
        </form>
      </CardContent>
    </Card>
  );
}
