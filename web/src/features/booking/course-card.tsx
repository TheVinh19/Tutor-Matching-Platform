"use client";
import Link from "next/link";
import { Avatar } from "@/components/avatar";
import { StatusBadge } from "@/components/common";
import { buttonVariants } from "@/components/ui/button";
import { MODE_LABEL, planLabel } from "@/config/labels";
import { placeArea } from "@/features/places/place";
import { useCatalog } from "@/features/tutors/catalog";
import { fmtClock, fmtDate, fmtDateTime, mediaSrc } from "@/lib/api";
import { fmtShift } from "@/lib/demo-time";
import { cn } from "@/lib/utils";
import { dayOf, shortDate } from "@/lib/week";
import type { PlanCard } from "@/types/api";
import { courseLabel, guardianOf, personOf, weekText, type Course } from "./courses";
import { progressFrom, whenText, type Role } from "./plan/session-state";

// Static class names: Tailwind cannot see classes built at runtime.
export const COURSE_COLOR: Record<number, { bar: string; soft: string }> = {
  1: { bar: "bg-course-1", soft: "bg-course-1-soft" }, 2: { bar: "bg-course-2", soft: "bg-course-2-soft" }, 3: { bar: "bg-course-3", soft: "bg-course-3-soft" },
  4: { bar: "bg-course-4", soft: "bg-course-4-soft" }, 5: { bar: "bg-course-5", soft: "bg-course-5-soft" }, 6: { bar: "bg-course-6", soft: "bg-course-6-soft" },
};
export const avatarSrc = (p: PlanCard) => mediaSrc(p.partner.avatarUrl);
const baseOf = (role: Role) => (role === "TUTOR" ? "/tutor" : "/learner");

/** One course at its current period. The button leads to that period, where everything can be done. */
export function CourseCard({ course, role, now }: { course: Course; role: Role; now: number }) {
  const { subjectLevel } = useCatalog();
  const { current: p, next, no, periods } = course;
  const person = personOf(p.partner, role);
  const guardian = guardianOf(p.partner);
  const progress = progressFrom(p.sessionCounts);
  const about = [MODE_LABEL[p.mode], periods.length > 1 && `Kỳ ${no}`];
  const [title, line] = role === "TUTOR" ? [person, [subjectLevel(p), ...about]] : [subjectLevel(p), [person, ...about]];
  return (
    <li className="relative grid content-start gap-3 overflow-hidden rounded-xl border bg-white p-4 pl-5">
      <span aria-hidden className={cn("absolute inset-y-0 left-0 w-1.5", COURSE_COLOR[course.color].bar)} />
      <div className="flex items-start gap-3">
        <Avatar name={p.partner.learner?.studentName ?? p.partner.name} src={avatarSrc(p)} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1">
            <h3 className="min-w-0 font-semibold text-heading wrap-anywhere">{title}</h3>
            <StatusBadge value={courseLabel(course, role, now)} />
          </div>
          <p className="text-sm text-muted-foreground wrap-anywhere">{line.filter(Boolean).join(" · ")}</p>
          {role === "TUTOR" && guardian && <p className="text-sm text-muted-foreground wrap-anywhere">Phụ huynh: {guardian}</p>}
        </div>
      </div>
      <dl className="grid gap-1 text-sm">
        {p.weekly.length > 0 && <Line name="Lịch học">{weekText(p.weekly)}</Line>}
        {p.startDate && p.endDate && <Line name="Thời gian">{fmtDate(p.startDate)} – {fmtDate(p.endDate)}</Line>}
        {p.place && <Line name="Địa điểm">{placeArea(p.place)}</Line>}
        {next && <Line name="Buổi tới">{whenText(next.startAt, now)}, {shortDate(dayOf(next.startAt))} lúc {fmtClock(next.startAt)}</Line>}
      </dl>
      {progress.total > 0 && (
        <div className="grid gap-1.5">
          <p className="text-sm"><span className="font-semibold text-heading tabular-nums">{progress.taught}/{progress.total}</span> buổi {role === "TUTOR" ? "đã dạy" : "đã học"}</p>
          <div aria-hidden className="h-1.5 overflow-hidden rounded-full bg-border"><div className="h-full bg-success" style={{ width: `${progress.percent}%` }} /></div>
        </div>
      )}
      {(course.upcoming || course.unsettled.length > 0 || course.renewal) && (
        <ul className="grid gap-1.5 rounded-lg bg-muted px-3 py-2 text-sm">
          {course.upcoming && <li>Kỳ {course.upcoming.no} bắt đầu {fmtDate(course.upcoming.startDate)}</li>}
          {course.unsettled.map((n) => (
            <li key={n}><Link href={`${baseOf(role)}/plans/${periods[n - 1].id}`} className="font-medium text-warning hover:underline">Kỳ {n} còn việc cần xử lý</Link></li>
          ))}
          {course.renewal && <li><RenewalLine plan={course.renewal} role={role} now={now} /></li>}
        </ul>
      )}
      <Link href={`${baseOf(role)}/plans/${p.id}`} className={cn(buttonVariants({ variant: "outline" }), "mt-auto w-fit")} aria-label={`${role === "TUTOR" ? "Quản lý lớp" : "Vào khóa học"} ${title}`}>
        {role === "TUTOR" ? "Quản lý lớp" : "Vào khóa học"}
      </Link>
    </li>
  );
}

const Line = ({ name, children }: { name: string; children: React.ReactNode }) => (
  <div className="flex gap-2"><dt className="w-20 shrink-0 text-muted-foreground">{name}</dt><dd className="min-w-0 tabular-nums">{children}</dd></div>
);

function RenewalLine({ plan, role, now }: { plan: PlanCard; role: Role; now: number }) {
  const [state] = planLabel(plan, role, now);
  const payable = role === "LEARNER" && plan.status === "PROPOSED" && isHeld(plan, now);
  return (
    <span className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
      <span>Gia hạn{plan.startDate && ` từ ${fmtDate(plan.startDate)}`}: {state.toLowerCase()}{payable && `, ${holdText(plan, now)}`}</span>
      <Link href={payable ? `/learner/plans/${plan.id}/payment` : `${baseOf(role)}/plans/${plan.id}`} className="font-medium text-primary hover:underline">
        {payable ? "Thanh toán" : role === "TUTOR" && plan.status === "REQUESTED" ? "Trả lời" : "Xem"}
      </Link>
    </span>
  );
}

export const isHeld = (p: PlanCard, now: number) => p.holdExpiresAt !== null && Date.parse(p.holdExpiresAt) > now;
/** "còn 5 giờ (tới T6, 01/01 14:00)" */
export const holdText = (p: PlanCard, now: number) => `còn ${fmtShift((Date.parse(p.holdExpiresAt!) - now) / 1000)} (tới ${fmtDateTime(p.holdExpiresAt)})`;
