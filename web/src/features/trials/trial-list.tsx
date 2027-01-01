"use client";
import Link from "next/link";
import { Empty, ErrorBox, Loading, StatusBadge } from "@/components/common";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { MODE_LABEL, TRIAL_STATUS } from "@/config/labels";
import type { Role } from "@/features/booking/plan/session-state";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useOnReturn } from "@/hooks/use-on-return";
import { fmtClock } from "@/lib/api";
import { dayOf, dayText } from "@/lib/week";
import type { Trial } from "@/types/api";

const baseOf = (role: Role) => (role === "TUTOR" ? "/tutor" : "/learner");
/** A tutor knows the student, a learner the tutor. */
export const trialPerson = (t: Trial) => t.student?.studentName ?? t.partnerName ?? "";

function Row({ trial: t, role }: { trial: Trial; role: Role }) {
  const { subjectLevel } = useCatalog();
  return (
    <li className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 py-3 text-sm first:pt-0 last:pb-0">
      <div className="min-w-0">
        <Link href={`${baseOf(role)}/trials/${t.id}`} className="max-md:tap font-medium text-primary hover:underline wrap-anywhere">{[subjectLevel(t), trialPerson(t)].filter(Boolean).join(", ")}</Link>
        <p className="text-muted-foreground tabular-nums">{dayText(t.startAt)}, {fmtClock(t.startAt)} – {fmtClock(t.endAt)} · {MODE_LABEL[t.mode]}</p>
      </div>
      <StatusBadge value={role === "TUTOR" && t.status === "REQUESTED" ? ["Chờ bạn trả lời", "warning"] : role === "TUTOR" && t.status === "DECLINED" ? ["Bạn đã từ chối", "outline"] : TRIAL_STATUS[t.status]} />
    </li>
  );
}

const useTrials = () => { const trials = useLoad<Trial[]>("/v1/bookings/trials/me"); useOnReturn(() => void trials.reload()); return trials; };

/** All of them, the newest time first. */
export function TrialList({ role }: { role: Role }) {
  const { data, error, reload } = useTrials();
  if (error && !data) return <ErrorBox error={error} onRetry={() => void reload()} />;
  if (!data) return <Loading />;
  if (!data.length) {
    return role === "TUTOR" ? <Empty>Chưa có yêu cầu học thử nào. Bật nhận học thử ở <Link href="/tutor/availability" className="font-medium text-primary hover:underline">lịch rảnh</Link>.</Empty>
      : <Empty>Bạn chưa học thử với ai. Gia sư nhận học thử có nút này ngay trên hồ sơ. <Link href="/tutors" className="font-medium text-primary hover:underline">Tìm gia sư</Link></Empty>;
  }
  return <ul className="divide-y rounded-xl border bg-card p-4">{data.map((t) => <Row key={t.id} trial={t} role={role} />)}</ul>;
}

/** Those still open, for the overview. Nothing while there are none; failing only leaves it out. */
export function OpenTrials({ role }: { role: Role }) {
  const open = useTrials().data?.filter((t) => t.status === "REQUESTED" || t.status === "ACCEPTED" || (t.status === "DONE" && (role === "LEARNER" ? !t.choice : !t.tutorFeedback)));
  if (!open?.length) return null;
  return (
    <Card>
      <CardHeader><CardTitle><h2>Học thử</h2></CardTitle></CardHeader>
      <CardContent><ul className="divide-y">{open.map((t) => <Row key={t.id} trial={t} role={role} />)}</ul></CardContent>
    </Card>
  );
}

/** The accepted ones of a week, above the timetable: they belong to no course, so they have no place in its colours. */
export function TrialStrip({ role, days }: { role: Role; days: string[] }) {
  const shown = useTrials().data?.filter((t) => (t.status === "ACCEPTED" || t.status === "DONE") && days.includes(dayOf(t.startAt)));
  if (!shown?.length) return null;
  return (
    <section aria-label="Buổi học thử trong tuần" className="rounded-lg border bg-card p-4">
      <h2 className="mb-2 text-sm font-semibold text-heading">Học thử trong tuần</h2>
      <ul className="divide-y">{shown.map((t) => <Row key={t.id} trial={t} role={role} />)}</ul>
    </section>
  );
}
