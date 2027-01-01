"use client";
import Link from "next/link";
import { useState } from "react";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle, StatusBadge, TabBar } from "@/components/common";
import { Plus } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { SUBMISSION_STATE } from "@/config/labels";
import { coursesOf, learnerTag } from "@/features/booking/courses";
import { useMyPlans } from "@/features/booking/use-my-plans";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { useUrlState } from "@/hooks/use-url-state";
import { fmtDateTime } from "@/lib/api";
import type { GradingQueue } from "@/types/api";
import { GivenHomework } from "../homework/homework-lists";
import { scoreText } from "./result";

const TABS = [["cho-cham", "Chờ chấm"], ["da-giao", "Đã giao"]] as const;

/** /tutor/homework */
export function TutorHomeworkPage() {
  const [tab, setTab] = useUrlState<(typeof TABS)[number][0]>("muc", "cho-cham", (v) => TABS.some(([t]) => t === v));
  return (
    <>
      <PageTitle title="Bài tập" description="Giao bài, chấm và trả bài cho các lớp của bạn."><Link href="/tutor/homework/new" className={buttonVariants()}><Plus aria-hidden /> Giao bài tập</Link></PageTitle>
      <TabBar tabs={TABS} value={tab} onChange={setTab} />
      {tab === "cho-cham" ? <Queue /> : <GivenHomework />}
    </>
  );
}

const STATES = [["", "Chờ chấm"], ["NEW", "Mới nộp"], ["LATE", "Nộp muộn"], ["RESUBMITTED", "Nộp lại"], ["GRADING", "Đang chấm"], ["RETURNED", "Đã trả"]] as const;
const PAGE = 40;
const isDay = (v: string) => /^\d{4}-\d{2}-\d{2}$/.test(v);

function Queue() {
  const plans = useMyPlans("TUTOR");
  const { subject: subjectName, subjectLevel } = useCatalog();
  const now = useNow();
  const [course, setCourse] = useUrlState<string>("lop", "", (v) => /^[0-9a-f-]{36}$/.test(v));
  const [subject, setSubject] = useUrlState<string>("mon", "", (v) => /^[A-Z0-9_]+$/.test(v));
  const [state, setState] = useUrlState<string>("trang-thai", "", (v) => STATES.some(([s]) => s === v));
  const [attempt, setAttempt] = useUrlState<string>("lan", "", (v) => /^\d{1,2}$/.test(v));
  const [from, setFrom] = useUrlState<string>("tu-ngay", "", isDay);
  const [to, setTo] = useUrlState<string>("den-ngay", "", isDay);
  const [page, setPage] = useState(0);
  const query = new URLSearchParams(Object.entries({ courseId: course, subject, state, attempt, submittedFrom: from, submittedTo: to, page: String(page) }).filter(([, v]) => v));
  const list = useLoad<GradingQueue>(`/v1/coursework/grading?${query}`);
  useOnReturn(() => void list.reload());
  const filter = (set: (v: string) => void) => (e: { target: { value: string } }) => { set(e.target.value); setPage(0); };
  const courses = coursesOf(plans.data ?? [], now);
  const filtered = !!(course || subject || state || attempt || from || to);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <NativeSelect aria-label="Trạng thái" className="w-auto" value={state} onChange={filter(setState)}>{STATES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</NativeSelect>
        <NativeSelect aria-label="Lớp" className="w-auto" value={course} onChange={filter(setCourse)}><option value="">Mọi lớp</option>{courses.map((c) => <option key={c.id} value={c.id}>{learnerTag(c.current)} · {subjectLevel(c.current)}</option>)}</NativeSelect>
        <NativeSelect aria-label="Môn" className="w-auto" value={subject} onChange={filter(setSubject)}><option value="">Mọi môn</option>{[...new Set(courses.map((c) => c.current.subjectCode))].map((s) => <option key={s} value={s}>{subjectName(s)}</option>)}</NativeSelect>
        <NativeSelect aria-label="Lần nộp" className="w-auto" value={attempt} onChange={filter(setAttempt)}><option value="">Mọi lần nộp</option>{[1, 2, 3, 4, 5].map((n) => <option key={n} value={n}>Lần {n}</option>)}</NativeSelect>
        <label className="flex items-center gap-1.5">Nộp từ<Input type="date" className="w-auto" value={from} max={to || undefined} onChange={filter(setFrom)} /></label>
        <label className="flex items-center gap-1.5">đến<Input type="date" className="w-auto" value={to} min={from || undefined} onChange={filter(setTo)} /></label>
      </div>
      {list.error ? <ErrorBox error={list.error} onRetry={list.reload} /> : !list.data ? <Loading className="h-48" /> : !list.data.items.length ? <Empty>{filtered ? "Không có bài nộp nào khớp." : "Không có bài nào chờ chấm."}</Empty> : (
        <ul className="grid gap-px overflow-hidden rounded-xl border bg-border">
          {list.data.items.map((r) => {
            const plan = plans.data?.find((p) => p.id === r.planId);
            return (
              <li key={`${r.homeworkId}:${r.no}`}>
                <Link href={`/tutor/homework/${r.homeworkId}/submissions/${r.no}`} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 bg-white px-4 py-3 text-sm outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset">
                  <span className="grid min-w-0 flex-1 basis-56 gap-0.5"><span className="font-medium wrap-anywhere">{r.title}</span><span className="text-muted-foreground wrap-anywhere">{plan ? learnerTag(plan) : "Học sinh"} · {plan ? subjectLevel(plan) : subjectName(r.subjectCode)}</span><span className="text-muted-foreground">Nộp lần {r.no}, {fmtDateTime(r.submittedAt)}</span></span>
                  <span className="flex flex-wrap items-center gap-1.5"><StatusBadge value={SUBMISSION_STATE[r.state]} />{r.late && <StatusBadge value={["Nộp muộn", "warning"]} />}{r.correction && <StatusBadge value={["Bài sửa", "outline"]} />}{r.score !== null && <span className="font-semibold text-heading">{scoreText(r.score, r.maxPoints)}</span>}</span>
                </Link>
              </li>
            );
          })}
        </ul>
      )}
      {!!list.data && (list.data.total > PAGE || page > 0) && (
        <div className="flex flex-wrap items-center justify-center gap-3 text-sm">
          <Button size="sm" variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>Trang trước</Button>
          <span className="text-muted-foreground tabular-nums">{page + 1}/{Math.max(1, Math.ceil(list.data.total / PAGE))}</span>
          <Button size="sm" variant="outline" disabled={(page + 1) * PAGE >= list.data.total} onClick={() => setPage(page + 1)}>Trang sau</Button>
        </div>
      )}
    </div>
  );
}
