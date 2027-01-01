"use client";
import Link from "next/link";
import { ErrorBox, Skeleton } from "@/components/common";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import type { Role } from "@/features/booking/plan/session-state";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { fmtDateTime } from "@/lib/api";
import type { CourseworkOverview } from "@/types/api";
import { LearnerRows } from "./homework/homework-lists";

const more = "max-md:tap w-fit text-sm font-medium text-primary hover:underline";
const share = ({ done, of }: { done: number; of: number }) => (of ? `${Math.round((done / of) * 100)}% (${done}/${of})` : "Chưa có");

/** Homework and materials on the first page. Its own request and its own error; nothing at all before the first homework or material. */
export function CourseworkCard({ role }: { role: Role }) {
  const { data, error, reload } = useLoad<CourseworkOverview>("/v1/coursework/overview");
  const now = useNow();
  useOnReturn(() => void reload());
  if (data && !data.counts.assigned && !data.materials.length) return null;
  const c = data?.counts;
  const facts: [string, React.ReactNode][] = c ? [
    ...(role === "TUTOR" ? [["Chờ chấm", c.toGrade], ["Chờ học sinh nộp", c.waiting]] as [string, number][] : [["Cần làm", c.waiting], ["Chờ gia sư chấm", c.toGrade]] as [string, number][]),
    ["Cần sửa", c.redo], ["Quá hạn", c.overdue], ["Hoàn thành", share(c.completion)], ["Nộp đúng hạn", share(c.onTime)],
    ["Điểm trung bình", c.average.score === null ? "Chưa có" : `${String(c.average.score).replace(".", ",")}/10 (${c.average.of} bài)`],
  ] : [];
  return (
    <Card>
      <CardHeader><CardTitle className="flex flex-wrap items-center justify-between gap-2"><h2>{role === "TUTOR" ? "Bài tập các lớp" : "Bài tập và tài liệu"}</h2><Link href={role === "TUTOR" ? "/tutor/homework" : "/learner/homework"} className={`${more} font-normal`}>{role === "TUTOR" ? "Mở hàng chờ chấm" : "Tất cả bài tập"}</Link></CardTitle></CardHeader>
      <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-5">
        <ErrorBox error={error} onRetry={() => void reload()} />
        {!data && !error && <Skeleton className="h-24" />}
        {!!c?.assigned && (
          <dl className="grid grid-cols-2 gap-x-6 gap-y-3 text-sm sm:grid-cols-4">
            {facts.map(([label, value]) => <div key={label}><dt className="text-muted-foreground">{label}</dt><dd className="font-semibold text-heading tabular-nums">{value}</dd></div>)}
          </dl>
        )}
        {!!data?.todo.length && <section className="grid grid-cols-[minmax(0,1fr)] gap-2"><h3 className="text-sm font-semibold text-heading">Cần làm trước</h3><LearnerRows rows={data.todo} now={now} /></section>}
        {!!(data?.returned.length || data?.materials.length) && (
          <div className="grid grid-cols-[minmax(0,1fr)] gap-5 sm:grid-cols-2">
            {!!data.returned.length && <Recent title="Bài vừa được trả" items={data.returned.map((r) => ({ key: `${r.homeworkId}-${r.no}`, href: `/learner/homework/${r.homeworkId}`, title: r.title, at: r.returnedAt }))} />}
            {!!data.materials.length && <Recent title="Tài liệu mới" items={data.materials.map((m) => ({ key: m.id, href: `/learner/materials?lop=${m.courseId}`, title: m.title, at: m.releasedAt }))} />}
          </div>
        )}
      </CardContent>
    </Card>
  );
}

function Recent({ title, items }: { title: string; items: { key: string; href: string; title: string; at: string }[] }) {
  return (
    <section className="grid grid-cols-[minmax(0,1fr)] content-start gap-2">
      <h3 className="text-sm font-semibold text-heading">{title}</h3>
      <ul className="grid gap-1.5 text-sm">{items.map((i) => <li key={i.key}><Link href={i.href} className="max-md:tap font-medium text-primary wrap-anywhere hover:underline">{i.title}</Link> <span className="text-muted-foreground">· {fmtDateTime(i.at)}</span></li>)}</ul>
    </section>
  );
}
