"use client";
import Link from "next/link";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, Skeleton, StatusBadge } from "@/components/common";
import { MODE_LABEL, SESSION_STATUS } from "@/config/labels";
import { CourseCard } from "@/features/booking/course-card";
import type { Course } from "@/features/booking/courses";
import { SessionActions, sessionPath } from "@/features/booking/plan/session-actions";
import type { Role } from "@/features/booking/plan/session-state";
import { TodoList } from "@/features/notifications/todo-list";
import type { LiveTodo } from "@/features/notifications/todos";
import { fmtClock } from "@/lib/api";
import type { Session, SessionMove, SlotChange } from "@/types/api";

const more = "max-md:tap text-sm font-medium text-primary hover:underline";

/** The first few things that wait. Nothing at all while nothing does. */
export function Todos({ todos, now, base, className }: { todos: LiveTodo[]; now: number; base: string; className?: string }) {
  if (!todos.length) return null;
  return (
    <section className={className} aria-labelledby="viec">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 id="viec" className="text-lg font-semibold text-heading">Cần bạn xử lý ({todos.length})</h2>
        {todos.length > 5 && <Link href={`${base}/notifications?tab=can-xu-ly`} className={more}>Xem tất cả</Link>}
      </div>
      <TodoList todos={todos.slice(0, 5)} now={now} />
    </section>
  );
}

/** The sessions of today, each with what can be done now. */
export function Today({ sessions, role, now, moves, changes, nameOf, base, empty, onChange }: {
  sessions: Session[]; role: Role; now: number; moves: SessionMove[]; changes: SlotChange[]; nameOf: (s: Session) => string; base: string; empty: React.ReactNode; onChange: () => void;
}) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center justify-between gap-2">
          <h2>{role === "TUTOR" ? "Lịch dạy hôm nay" : "Hôm nay"}</h2>
          <Link href={`${base}/schedule`} className={`${more} font-normal`}>Xem thời khóa biểu</Link>
        </CardTitle>
      </CardHeader>
      <CardContent>
        {!sessions.length && <p className="text-sm text-muted-foreground">{empty}</p>}
        <ul className="divide-y">
          {sessions.map((s) => (
            <li key={s.id} className="grid gap-2 py-3 text-sm first:pt-0 last:pb-0">
              <div className="grid gap-1">
                <p className="flex flex-wrap items-center gap-x-3 gap-y-1">
                  <span className="text-base font-semibold text-heading tabular-nums">{fmtClock(s.startAt)} – {fmtClock(s.endAt)}</span>
                  {s.status !== "SCHEDULED" && <StatusBadge value={SESSION_STATUS[s.status]} />}
                </p>
                <p className="wrap-anywhere"><Link href={sessionPath(s.id, role)} className="max-md:tap font-medium text-primary hover:underline">{nameOf(s) || "Mở buổi học"}</Link> <span className="text-muted-foreground">· {MODE_LABEL[s.mode]}</span></p>
              </div>
              <SessionActions session={s} role={role} now={now} moves={moves} changes={changes} onChange={onChange} />
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}

/** Three courses at most: those going on, then those to begin. */
export function Courses({ courses, role, now, base }: { courses: Course[]; role: Role; now: number; base: string }) {
  const open = [...courses.filter((c) => c.group === "dang-hoc"), ...courses.filter((c) => c.group === "sap-bat-dau")];
  if (!open.length) return null;
  return (
    <section aria-labelledby="khoa">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 id="khoa" className="text-lg font-semibold text-heading">{role === "TUTOR" ? "Lớp đang dạy" : "Đang học"}</h2>
        <Link href={`${base}/courses`} className={more}>{role === "TUTOR" ? "Tất cả lớp học" : "Tất cả khóa học"}</Link>
      </div>
      <ul className="grid gap-4 lg:grid-cols-2 xl:grid-cols-3">{open.slice(0, 3).map((c) => <CourseCard key={c.id} course={c} role={role} now={now} />)}</ul>
    </section>
  );
}

/** Until the page knows how things stand: what failed, or that it is loading. */
export function Waiting({ error, reload }: { error: React.ComponentProps<typeof ErrorBox>["error"]; reload: () => void }) {
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  return <div role="status" className="grid gap-6 lg:grid-cols-2"><span className="sr-only">Đang tải tổng quan…</span><Skeleton className="h-44" /><Skeleton className="h-44" /></div>;
}
