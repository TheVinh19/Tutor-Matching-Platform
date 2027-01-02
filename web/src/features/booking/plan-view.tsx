"use client";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { LifeBuoy, MapPin, Repeat } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, NativeSelect, ReasonAction, Skeleton, StatusBadge, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { describeBlocks } from "@/components/time-grid";
import { UrlTabs } from "@/components/url-tabs";
import { CLOSED_PLAN, planLabel, STARTED_PLAN } from "@/config/labels";
import { useKeptText } from "@/hooks/use-kept-text";
import { useOnReturn } from "@/hooks/use-on-return";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api, fmtDate, mediaSrc } from "@/lib/api";
import { cn } from "@/lib/utils";
import { NextSessionCard, PendingActions, PlanProgress } from "@/features/booking/plan/plan-overview";
import { PlaceChangeForm } from "@/features/booking/plan/place-change";
import { PeriodsList } from "@/features/booking/plan/periods-list";
import { ContactCard, Ended, PlanInfo } from "@/features/booking/plan/plan-info";
import { ProposeForm } from "@/features/booking/plan/propose-form";
import { ReviewForm } from "@/features/booking/plan/review-form";
import { weeklySlots } from "@/features/booking/plan/schedule";
import { ScheduleSummary } from "@/features/booking/plan/schedule-summary";
import { isDone, progressOf, UNSETTLED, type Role } from "@/features/booking/plan/session-state";
import { SlotChangeForm } from "@/features/booking/plan/slot-change";
import { WeeklySessions, type Focus } from "@/features/booking/plan/weekly-sessions";
import { RenewButton } from "@/features/booking/request/renew-button";
import { useCatalog } from "@/features/tutors/catalog";
import { Gradebook } from "@/features/assessment/gradebook";
import { ClassHomework } from "@/features/coursework/homework/homework-lists";
import { ClassMaterials } from "@/features/coursework/materials/class-materials";
import { PeriodIncome } from "@/features/payments/income-view";
import { PaymentStatus, PayCard } from "@/features/payments/plan-payment";
import type { PlanPage, Session } from "@/types/api";
import { useLastPayments } from "./use-my-plans";
import { cameToNothing, guardianOf, periodsInOrder, personOf, turnText } from "./courses";

const REVIEW_DAYS = 14; // tutor-service closes the review then

/** One period of a course, or a request that is not paid yet. */
export function PlanView({ id, role }: { id: string; role: Role }) {
  const { data: page, error, reload: reloadPage } = useLoad<PlanPage>(`/v1/bookings/plans/${id}`);
  const toPay = role === "LEARNER" && page?.plan.status === "PROPOSED";
  const { payments, reload: reloadPayment } = useLastPayments(toPay ? [id] : []);
  const reload = async () => { reloadPayment(); await reloadPage(); };
  useOnReturn(() => void reloadPage());
  const data = page && (toPay ? { ...page, plan: { ...page.plan, lastPayment: payments[id] ?? "unknown" } } : page);
  if (!data) return <><h1 className="sr-only">Kế hoạch học</h1>{error ? <ErrorBox error={error} onRetry={reload} /> : <PlanSkeleton />}</>;
  const started = STARTED_PLAN.includes(data.plan.status);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <Header data={data} role={role} started={started} />
      {error && <ErrorBox error={error} onRetry={reload} />}
      {started ? <CourseTabs data={data} role={role} reload={reload} /> : <RequestBody data={data} role={role} reload={reload} />}
    </div>
  );
}

type Part = { data: PlanPage; role: Role; reload: () => Promise<void> };
const baseOf = (role: Role) => (role === "TUTOR" ? "/tutor" : "/learner");

/** Who and what, then the period to look at and the renewal. */
function Header({ data: { plan, partner, periods, sessions, places }, role, started }: { data: PlanPage; role: Role; started: boolean }) {
  const { subjectLevel } = useCatalog();
  const now = useNow();
  const base = baseOf(role);
  const person = partner && personOf(partner, role);
  const guardian = partner && guardianOf(partner);
  // The backend takes one renewal of a period.
  const turn = role === "LEARNER" && plan.status === "PROPOSED" ? null : turnText(plan, role, now); // the payment card says it, and knows more
  const renewed = periods.some((p) => p.renewedFrom === plan.id && !cameToNothing(p));
  const [list] = useKeptText("courses-list");
  return (
    <div className="grid gap-4">
      <div>
        <Link href={started ? `${base}/courses${list}` : `${base}/requests`} className="max-md:tap text-sm text-muted-foreground hover:text-primary">
          ← {started ? (role === "TUTOR" ? "Lớp học của tôi" : "Khóa học của tôi") : "Yêu cầu"}
        </Link>
        <div className="mt-2 flex items-start gap-3">
          <Avatar name={partner?.learner?.studentName ?? partner?.name} src={mediaSrc(partner?.avatarUrl)} className="size-12" />
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <h1 className="text-2xl font-bold tracking-tight text-heading wrap-anywhere">{subjectLevel(plan)}</h1>
              <StatusBadge value={planLabel(plan, role, now)} />
            </div>
            <p className="mt-0.5 text-sm text-muted-foreground wrap-anywhere">
              {role === "LEARNER" ? <>Gia sư <Link href={`/tutors/${plan.tutorId}`} className="font-medium text-foreground hover:text-primary hover:underline">{partner?.name ?? "của bạn"}</Link></>
                : <><span className="font-medium text-foreground">{person}</span>{guardian && ` · Phụ huynh: ${guardian}`}</>}
            </p>
            {turn && <p className="mt-1 text-sm font-medium text-heading">{turn}</p>}
          </div>
        </div>
      </div>
      {started && (
        <div className="flex flex-wrap items-center gap-3 empty:hidden">
          <PeriodPicker periods={periods} planId={plan.id} base={base} />
          {role === "LEARNER" && !renewed && <RenewButton key={`${plan.id}:${describeBlocks(weeklySlots(sessions))}`} renewal={{ plan, slots: weeklySlots(sessions), place: places.find((p) => p.id === plan.placeId)?.address }} />}
        </div>
      )}
    </div>
  );
}

/** Goes to the same tab of another period. Nothing to choose while there is only one. */
function PeriodPicker({ periods, planId, base }: { periods: PlanPage["periods"]; planId: string; base: string }) {
  const router = useRouter();
  const tab = useSearchParams().get("tab");
  const paid = periodsInOrder(periods, (p) => p.planId);
  if (paid.length < 2) return null;
  return (
    <NativeSelect aria-label="Kỳ học" value={planId} className="w-auto bg-white" onChange={(e) => router.push(`${base}/plans/${e.target.value}${tab ? `?tab=${tab}` : ""}`)}>
      {paid.map((p, i) => <option key={p.planId} value={p.planId}>Kỳ {i + 1}{p.startDate && p.endDate && ` · ${fmtDate(p.startDate)} – ${fmtDate(p.endDate)}`}</option>)}
    </NativeSelect>
  );
}

/** A paid period. ?session= opens that session in the schedule. */
function CourseTabs({ data, role, reload }: Part) {
  const { plan, sessions, periods } = data;
  const now = useNow();
  const asked = useSearchParams().get("session");
  const [focus, setFocus] = useState<Focus | null>(null);
  const [changing, setChanging] = useState<{ session?: Session } | null>(null);
  const [moving, setMoving] = useState(false);
  const mover = useRef<HTMLButtonElement>(null);
  const changer = useRef<HTMLButtonElement>(null);
  useEffect(() => { if (asked) setFocus({ id: asked, at: 0 }); }, [asked]);
  const base = baseOf(role);
  const closed = CLOSED_PLAN.includes(plan.status);
  const asking = data.pendingSlotChange ?? data.pendingPlaceChange; // one at a time
  const canChangePlace = role === "LEARNER" && !closed && !asking && sessions.some((s) => s.mode === "OFFLINE" && ["SCHEDULED", ...UNSETTLED].includes(s.status));
  const canChangeSlot = plan.status === "CONFIRMED" && !asking && sessions.some((s) => s.status === "SCHEDULED");
  const changes = data.pendingSlotChange ? [data.pendingSlotChange] : [];
  const show = (session: string) => {
    window.history.pushState(null, "", "?tab=lich");
    setFocus({ id: session, at: Date.now() });
  };

  const overview = (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
      <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-6">
        {!closed && (
          <div className="grid grid-cols-[minmax(0,1fr)] items-start gap-6 xl:grid-cols-[repeat(auto-fit,minmax(300px,1fr))]">
            <NextSessionCard sessions={sessions} role={role} now={now} moves={data.moves} changes={changes} onChange={reload} />
            <PendingActions sessions={sessions} role={role} now={now} detail={data} onShow={show} onChange={reload} />
          </div>
        )}
        <Card>
          <CardHeader><CardTitle><h2>Tiến độ</h2></CardTitle></CardHeader>
          <CardContent>{sessions.length ? <PlanProgress progress={progressOf(sessions)} /> : <Empty>Không có buổi nào.</Empty>}</CardContent>
        </Card>
      </div>
      <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-4">
        {role === "LEARNER" && closed && plan.reviewsOpen && plan.closedAt && now < new Date(plan.closedAt).getTime() + REVIEW_DAYS * 86_400_000 && <ReviewForm planId={plan.id} closedAt={plan.closedAt} />}
        <PlanInfo detail={data} learner={data.partner?.learner} role={role} base={base}>
          {canChangePlace && <Button ref={mover} size="sm" variant="outline" className="w-fit" onClick={() => setMoving(true)}><MapPin aria-hidden /> {plan.placeId ? "Đổi địa điểm học" : "Thêm địa điểm học"}</Button>}
        </PlanInfo>
        <ContactCard planId={plan.id} role={role} />
        <SupportLink planId={plan.id} base={base} text="Hỗ trợ về kỳ học này" />
      </div>
    </div>
  );

  const schedule = (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <Card>
        <CardHeader><CardTitle><h2>Lịch học</h2></CardTitle></CardHeader>
        <CardContent>{sessions.length ? <ScheduleSummary detail={data} /> : <Empty>Không có buổi nào.</Empty>}</CardContent>
      </Card>
      <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-lg font-semibold text-heading">{closed ? "Lịch sử buổi học" : "Các buổi học"}</h2>
          {canChangeSlot && <Button ref={changer} size="sm" variant="outline" onClick={() => setChanging({})}><Repeat aria-hidden /> Đổi giờ học hằng tuần</Button>}
        </div>
        <WeeklySessions sessions={sessions} role={role} now={now} moves={data.moves} changes={changes} startDate={plan.startDate} focus={focus} closed={closed && sessions.every(isDone)} onChange={reload}
          onChangeSlot={canChangeSlot ? (session) => setChanging({ session }) : undefined} />
      </section>
    </div>
  );

  const exams = (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center justify-between gap-2">
          <h2>Bảng điểm</h2>
          <Link href={`${base}/exams`} className="text-sm font-normal text-primary hover:underline">{role === "TUTOR" ? "Giao và chấm bài" : "Tất cả bài kiểm tra"}</Link>
        </CardTitle>
      </CardHeader>
      <CardContent><Gradebook planId={plan.id} base={base} /></CardContent>
    </Card>
  );

  return (
    <>
      <UrlTabs key={plan.id} label="Khóa học" initial={asked ? "lich" : undefined} tabs={[
        { id: "tong-quan", title: "Tổng quan", content: overview },
        { id: "lich", title: "Lịch và buổi học", content: schedule },
        { id: "tai-lieu", title: "Tài liệu", content: <ClassMaterials courseId={periods[0]?.planId ?? plan.id} planId={plan.id} sessions={sessions} role={role} name={data.partner ? personOf(data.partner, role) : "Lớp"} closed={closed} /> },
        { id: "bai-tap", title: "Bài tập", content: <ClassHomework role={role} planId={plan.id} courseId={periods[0]?.planId ?? plan.id} closed={closed} /> },
        { id: "bai-kiem-tra", title: "Bài kiểm tra", content: exams },
        role === "TUTOR" ? { id: "hoc-phi", title: "Thu nhập", content: <PeriodIncome planId={plan.id} /> }
          : { id: "hoc-phi", title: "Học phí", content: <PaymentStatus planId={plan.id} within={data} /> },
        { id: "cac-ky", title: "Các kỳ", content: <PeriodsList periods={periods} planId={plan.id} role={role} now={now} /> },
      ]} />
      <Modal title="Đổi giờ học hằng tuần" wide open={changing !== null} onClose={() => setChanging(null)} focusAfter={() => changer.current}>
        {changing && <SlotChangeForm detail={data} role={role} session={changing.session} onDone={() => { setChanging(null); void reload(); }} onClose={() => setChanging(null)} />}
      </Modal>
      <Modal title={plan.placeId ? "Đổi địa điểm học" : "Thêm địa điểm học"} open={moving} onClose={() => setMoving(false)} focusAfter={() => mover.current}>
        {moving && <PlaceChangeForm detail={data} onDone={() => { setMoving(false); void reload(); }} onClose={() => setMoving(false)} />}
      </Modal>
    </>
  );
}

/** Before a plan is paid for: what is asked, and what each side can do about it. */
function RequestBody({ data, role, reload }: Part) {
  const { plan, sessions, preferredSlots } = data;
  const action = useAction();
  const base = baseOf(role);
  const answering = role === "TUTOR" && plan.status === "REQUESTED";
  // Beside the form while answering: the place counts for the answer.
  const info = <PlanInfo detail={data} learner={data.partner?.learner} role={role} base={base} />;
  const post = (path: string, body?: unknown) => action.run(async () => {
    await api(`/v1/bookings/plans/${plan.id}/${path}`, { method: "POST", body });
    await reload();
  });
  return (
    <div className={cn("grid grid-cols-[minmax(0,1fr)] gap-6", answering ? "lg:grid-cols-[minmax(0,1fr)_440px]" : "lg:grid-cols-[minmax(0,1fr)_320px]")}>
      <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-6">
        {cameToNothing(plan) && <Ended detail={data} role={role} />}
        <Card>
          <CardHeader><CardTitle><h2>Lịch học</h2></CardTitle></CardHeader>
          <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-4">
            {sessions.length || preferredSlots.length ? <ScheduleSummary detail={data} list /> : <Empty>{plan.status === "REQUESTED" ? "Gia sư chưa chốt lịch." : "Không có buổi nào."}</Empty>}
            {plan.status === "REQUESTED" && preferredSlots.length > 0 && <p className="text-sm text-muted-foreground">Đây là giờ học sinh muốn học. Lịch chỉ được giữ khi gia sư nhận yêu cầu.</p>}
          </CardContent>
        </Card>
        {answering && info}
      </div>
      <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-4">
        <ErrorBox error={action.error} />
        {role === "LEARNER" && plan.status === "PROPOSED" && <PayCard planId={plan.id} onOver={reload} />}
        {answering && (
          <>
            <ProposeForm detail={data} onDone={reload} />
            <ReasonAction label="Từ chối yêu cầu" variant="destructive" placeholder="Lý do từ chối, VD: các ca này em đã kín" onSubmit={(reason) => post("reject", { reason })} />
          </>
        )}
        {!answering && info}
        {role === "LEARNER" && plan.status !== "REQUESTED" && plan.status !== "REJECTED" && (
          <Link href={`/learner/plans/${plan.id}/payment`} className="max-md:tap w-fit text-sm text-primary hover:underline">Trạng thái thanh toán</Link>
        )}
        {role === "LEARNER" && (plan.status === "REQUESTED" || plan.status === "PROPOSED") && (
          <Button variant="outline" disabled={action.pending} onClick={() => post("cancel")}>Hủy yêu cầu</Button>
        )}
        <SupportLink planId={plan.id} base={base} text="Hỗ trợ về yêu cầu này" />
      </div>
    </div>
  );
}

const SupportLink = ({ planId, base, text }: { planId: string; base: string; text: string }) => (
  <Link href={`${base}/support?plan=${planId}`} className={buttonVariants({ variant: "ghost" })}><LifeBuoy aria-hidden /> {text}</Link>
);

function PlanSkeleton() {
  return (
    <div role="status" className="grid gap-6">
      <span className="sr-only">Đang tải kế hoạch học…</span>
      <Skeleton className="h-8 w-64" />
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px]"><Skeleton className="h-64" /><Skeleton className="h-40" /></div>
    </div>
  );
}
