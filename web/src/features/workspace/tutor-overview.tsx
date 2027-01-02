"use client";
import Link from "next/link";
import { CalendarDays, GraduationCap, Inbox, UsersRound } from "lucide-react";
import { ErrorBox, PageTitle, Skeleton, StatCard, StatusBadge } from "@/components/common";
import { buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { PROFILE_STATUS } from "@/config/labels";
import { coursesOf } from "@/features/booking/courses";
import { nextSession, whenText } from "@/features/booking/plan/session-state";
import { useLive } from "@/features/notifications/use-live";
import { useLoad } from "@/hooks/use-load";
import { fmtClock, fmtDate, fmtMoney } from "@/lib/api";
import { dayText, longDayText } from "@/lib/week";
import type { Income, ProfileStatus, Session, SessionMove, TutorProfile } from "@/types/api";
import { CourseworkCard } from "@/features/coursework/overview-cards";
import { OpenTrials } from "@/features/trials/trial-list";
import { Courses, Today, Todos, Waiting } from "./overview-parts";
import { sessionsToday } from "./today";

/** /tutor: today's lessons, the money, what waits, and the classes going on. */
export function TutorOverview() {
  const { live, now, name, todos, error, reload, plans } = useLive("TUTOR");
  const moves = useLoad<SessionMove[]>("/v1/bookings/sessions/me/moves");
  const profile = useLoad<TutorProfile | null>("/v1/tutors/me/profile");
  // Without a profile the API answers 404.
  const status: ProfileStatus | "NONE" | null = profile.data?.status ?? (profile.error?.status === 404 ? "NONE" : null);
  const today = live ? sessionsToday(live.sessions, now) : [];
  const next = live && nextSession(live.sessions, now);
  const courses = plans.data ? coursesOf(plans.data, now) : [];
  const teaching = courses.filter((c) => c.group === "dang-hoc");
  const reloadAll = () => { reload(); void moves.reload(); };
  const nameOf = (s: Session) => { const p = live?.plans.find((x) => x.id === s.planId); return p ? name(p) : ""; };
  const given = profile.data?.fullName?.trim().split(/\s+/).at(-1);
  const unapproved = status !== null && status !== "APPROVED";
  return (
    <>
      <PageTitle title={`Chào ${given ?? "bạn"} 👋`} description={live ? `${longDayText(new Date(now).toISOString())}.` : undefined}>
        <Link href="/tutor/availability" className={buttonVariants({ variant: "outline" })}>Mở lịch rảnh</Link>
      </PageTitle>
      {unapproved && <div className="mb-6"><ProfileCard status={status} reason={profile.data?.rejectReason} /></div>}
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        {!live ? <Waiting error={error} reload={reloadAll} /> : (
          <>
            {error && <ErrorBox error={error} onRetry={reloadAll} />}
            {/* Someone not approved yet has only zeros to show. */}
            {(!unapproved || live.plans.length > 0) && (
              <>
                <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
                  <StatCard tone={3} icon={GraduationCap} value={teaching.length} label="Lớp đang dạy" href="/tutor/courses" />
                  <StatCard tone={1} icon={CalendarDays} value={today.length} label="Buổi hôm nay" href="/tutor/schedule" />
                  <StatCard tone={2} icon={Inbox} value={live.plans.filter((p) => p.status === "REQUESTED").length} label="Yêu cầu chờ trả lời" href="/tutor/requests" />
                  <StatCard tone={4} icon={UsersRound} value={new Set(teaching.map((c) => c.current.learnerId)).size} label="Học viên" />
                </div>
                <div className="grid grid-cols-[minmax(0,1fr)] items-start gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
                  <Today sessions={today} role="TUTOR" now={now} moves={moves.data ?? []} changes={live.changes} nameOf={nameOf} base="/tutor" onChange={reloadAll}
                    empty={<>Hôm nay bạn không có buổi dạy.{next && ` Buổi tới: ${nameOf(next)}, ${dayText(next.startAt)} lúc ${fmtClock(next.startAt)} (${whenText(next.startAt, now).toLowerCase()}).`}</>} />
                  <IncomeCard />
                </div>
              </>
            )}
            <OpenTrials role="TUTOR" />
            <CourseworkCard role="TUTOR" />
            <Todos todos={todos ?? []} now={now} base="/tutor" className="max-lg:order-first" />
            <Courses courses={courses} role="TUTOR" now={now} base="/tutor" />
          </>
        )}
      </div>
    </>
  );
}

const PROFILE_TEXT: Record<Exclude<ProfileStatus, "APPROVED"> | "NONE", string> = {
  NONE: "Tạo hồ sơ và gửi duyệt để học sinh tìm thấy bạn.",
  DRAFT: "Hồ sơ chưa gửi duyệt nên học sinh chưa tìm thấy bạn.",
  PENDING: "Quản trị viên đang duyệt hồ sơ. Trong lúc chờ, bạn có thể mở lịch rảnh.",
  REJECTED: "Hồ sơ chưa được duyệt. Sửa theo lý do bên dưới rồi gửi lại.",
};

function ProfileCard({ status, reason }: { status: ProfileStatus | "NONE"; reason?: string | null }) {
  if (status === "APPROVED") return null;
  return (
    <Card className="ring-warning/50">
      <CardHeader><CardTitle className="flex flex-wrap items-center gap-2"><h2>Hồ sơ gia sư</h2>{status !== "NONE" && <StatusBadge value={PROFILE_STATUS[status]} />}</CardTitle></CardHeader>
      <CardContent className="grid justify-items-start gap-3 text-sm">
        <p>{PROFILE_TEXT[status]}</p>
        {status === "REJECTED" && reason && <p>Lý do: {reason}</p>}
        <Link href="/tutor/teaching-profile" className={buttonVariants({ size: "sm" })}>{status === "NONE" ? "Tạo hồ sơ" : status === "PENDING" ? "Xem hồ sơ" : "Sửa hồ sơ"}</Link>
      </CardContent>
    </Card>
  );
}

/** Its own request and its own error: the rest of the page does not wait for the money. */
function IncomeCard() {
  const { data, error, reload } = useLoad<Income>("/v1/payments/tutor/income");
  return (
    <Card>
      <CardHeader><CardTitle><h2>Thu nhập</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <ErrorBox error={error} onRetry={() => void reload()} />
        {!data && !error && <Skeleton className="h-16" />}
        {data && (
          <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1.5">
            <dt className="text-muted-foreground">Dự kiến</dt><dd className="text-right font-semibold tabular-nums">{fmtMoney(data.totals.held)}</dd>
            <dt className="text-muted-foreground">Chờ kỳ chi</dt><dd className="text-right font-semibold tabular-nums">{fmtMoney(data.totals.eligible + data.totals.paying)}</dd>
            <dt className="text-muted-foreground">Ngày chi tới</dt><dd className="text-right tabular-nums">{fmtDate(data.nextPayday)}</dd>
          </dl>
        )}
        <Link href="/tutor/income" className="max-md:tap w-fit font-medium text-primary hover:underline">Xem thu nhập</Link>
      </CardContent>
    </Card>
  );
}
