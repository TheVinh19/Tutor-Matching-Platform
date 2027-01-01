"use client";
import Link from "next/link";
import { ErrorBox, PageTitle } from "@/components/common";
import { buttonVariants } from "@/components/ui/button";
import { coursesOf, isWaiting } from "@/features/booking/courses";
import { NextSessionCard } from "@/features/booking/plan/plan-overview";
import { nextSession } from "@/features/booking/plan/session-state";
import { RestrictionBanner } from "@/features/disputes/restriction-banner";
import { Greeting } from "@/features/identity/greeting";
import { useLive } from "@/features/notifications/use-live";
import { useLoad } from "@/hooks/use-load";
import { cn } from "@/lib/utils";
import { longDayText } from "@/lib/week";
import type { Session, SessionMove } from "@/types/api";
import { CourseworkCard } from "@/features/coursework/overview-cards";
import { OpenTrials } from "@/features/trials/trial-list";
import { Courses, Today, Todos, Waiting } from "./overview-parts";
import { sessionsToday } from "./today";

/** /learner: the next lesson, today, what waits, and the courses going on. */
export function LearnerOverview() {
  const { live, now, name, todos, error, reload, plans } = useLive("LEARNER");
  const moves = useLoad<SessionMove[]>("/v1/bookings/sessions/me/moves");
  const today = live ? sessionsToday(live.sessions, now) : [];
  const next = live && nextSession(live.sessions, now);
  const courses = plans.data ? coursesOf(plans.data, now) : [];
  const fresh = !!live && !courses.length && !live.plans.some(isWaiting);
  const more = today.some((s) => s.id !== next?.id); // the next lesson has its own card
  const reloadAll = () => { reload(); void moves.reload(); };
  const shared = {
    role: "LEARNER" as const, now, moves: moves.data ?? [], changes: live?.changes ?? [], onChange: reloadAll,
    nameOf: (s: Session) => { const p = live?.plans.find((x) => x.id === s.planId); return p ? name(p) : ""; },
  };
  return (
    <>
      <PageTitle title={<Greeting />} description={live && !fresh ? `${longDayText(new Date(now).toISOString())}. ${today.length ? `Hôm nay bạn có ${today.length} buổi học.` : "Hôm nay bạn không có buổi học."}` : undefined}>
        {!fresh && <Link href="/tutors" className={buttonVariants({ variant: "outline" })}>Tìm gia sư</Link>}
      </PageTitle>
      <div className="mb-6 empty:hidden"><RestrictionBanner /></div>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        {!live ? <Waiting error={error} reload={reloadAll} /> : (
          <>
            {error && <ErrorBox error={error} onRetry={reloadAll} />}
            {fresh ? (
              <div className="grid justify-items-center gap-3 rounded-xl border bg-card px-4 py-10 text-center">
                <h2 className="text-lg font-semibold text-heading">Bắt đầu với một gia sư phù hợp</h2>
                <p className="max-w-md text-sm text-muted-foreground">Chọn môn, xem hồ sơ và lịch rảnh của gia sư rồi gửi yêu cầu học. Khóa học và lịch học sẽ hiện ở đây.</p>
                <Link href="/tutors" className={buttonVariants()}>Tìm gia sư</Link>
              </div>
            ) : (
              <div className={cn("grid grid-cols-[minmax(0,1fr)] items-start gap-6", more && "lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]")}>
                <NextSessionCard sessions={live.sessions} {...shared} />
                {more && <Today sessions={today} base="/learner" empty="" {...shared} />}
              </div>
            )}
            <OpenTrials role="LEARNER" />
            <CourseworkCard role="LEARNER" />
            <Todos todos={todos ?? []} now={now} base="/learner" className="max-lg:order-first" />
            <Courses courses={courses} role="LEARNER" now={now} base="/learner" />
          </>
        )}
      </div>
    </>
  );
}
