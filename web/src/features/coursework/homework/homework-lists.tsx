"use client";
import Link from "next/link";
import { MessageSquareText, Plus } from "lucide-react";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle, StatusBadge, TabBar } from "@/components/common";
import { buttonVariants } from "@/components/ui/button";
import { HOMEWORK_PROGRESS, HOMEWORK_STATUS } from "@/config/labels";
import { coursesOf, learnerTag, personOf } from "@/features/booking/courses";
import type { Role } from "@/features/booking/plan/session-state";
import { useMyPlans } from "@/features/booking/use-my-plans";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { useUrlState } from "@/hooks/use-url-state";
import { fmtDateTime } from "@/lib/api";
import type { LearnerHomeworkRow, TutorHomeworkRow } from "@/types/api";
import { scoreText } from "../grading/result";
import { Badges, dueText } from "./due-line";
import { inOrder, isOpen } from "./homework-state";

const isUuid = (v: string) => /^[0-9a-f-]{36}$/.test(v);
const ROW = "flex flex-wrap items-center justify-between gap-x-4 gap-y-2 bg-white px-4 py-3 text-sm outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset";
const LIST = "grid gap-px overflow-hidden rounded-xl border bg-border";
const Unread = ({ n }: { n: number }) => (n > 0 ? <span className="inline-flex items-center gap-1 text-xs font-medium text-primary"><MessageSquareText className="size-4" aria-hidden />{n} tin mới</span> : null);

export function LearnerRows({ rows, now, about }: { rows: LearnerHomeworkRow[]; now: number; about?: (h: LearnerHomeworkRow) => string }) {
  return (
    <ul className={LIST}>
      {rows.map((h) => (
        <li key={h.id}><Link href={`/learner/homework/${h.id}`} className={ROW}>
          <span className="grid min-w-0 flex-1 basis-56 gap-0.5"><span className="font-medium wrap-anywhere">{h.title}</span>{about && <span className="text-muted-foreground wrap-anywhere">{about(h)}</span>}<span className="text-muted-foreground">{isOpen(h) ? dueText(h) : h.latestAt ? `Nộp ${fmtDateTime(h.latestAt)}` : h.status === "CANCELLED" ? "Bạn không cần nộp bài này nữa" : "Đã đóng nhận bài"}</span></span>
          <span className="flex flex-wrap items-center gap-3"><Unread n={h.unread} /><Badges h={h} now={now} /></span>
        </Link></li>
      ))}
    </ul>
  );
}

const tutorDue = ({ homework: h, redoDueAt }: TutorHomeworkRow) =>
  h.status === "DRAFT" ? "Chưa giao" : h.status === "SCHEDULED" ? `Giao lúc ${fmtDateTime(h.openAt)}` : redoDueAt ? `Hạn bài sửa ${fmtDateTime(redoDueAt)}` : h.dueWaiting ? "Hạn nộp chờ lịch mới của buổi học" : h.dueAt ? `Hạn nộp ${fmtDateTime(h.dueAt)}` : "Không có hạn nộp";

function TutorRows({ rows, about }: { rows: TutorHomeworkRow[]; about?: (r: TutorHomeworkRow) => string }) {
  return (
    <ul className={LIST}>
      {rows.map((r) => {
        const { homework: h } = r;
        return (
          <li key={h.id}><Link href={`/tutor/homework/${h.id}`} className={ROW}>
            <span className="grid min-w-0 flex-1 basis-56 gap-0.5"><span className="font-medium wrap-anywhere">{h.title}</span>{about && <span className="text-muted-foreground wrap-anywhere">{about(r)}</span>}<span className="text-muted-foreground">{tutorDue(r)}{r.latestAt && ` · nộp lần ${r.latestNo} ${fmtDateTime(r.latestAt)}`}</span></span>
            <span className="flex flex-wrap items-center gap-1.5"><Unread n={r.unread} />{h.status !== "CANCELLED" && <StatusBadge value={HOMEWORK_STATUS[h.status]} />}{h.openedAt && <StatusBadge value={HOMEWORK_PROGRESS[r.progress]} />}{r.latestLate && <StatusBadge value={["Nộp muộn", "warning"]} />}{r.score !== null && <span className="font-semibold text-heading">{scoreText(r.score, h.maxPoints)}</span>}</span>
          </Link></li>
        );
      })}
    </ul>
  );
}

/** The homework of one class, or of one lesson of it. */
export function ClassHomework({ role, planId, courseId, sessionId, closed }: { role: Role; planId: string; courseId?: string; sessionId?: string; closed: boolean }) {
  const list = useLoad<(LearnerHomeworkRow | TutorHomeworkRow)[]>(`/v1/coursework/homework?${new URLSearchParams(sessionId ? { sessionId } : { courseId: courseId ?? planId })}`);
  const now = useNow();
  useOnReturn(() => void list.reload());
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      {role === "TUTOR" && !closed && <Link href={`/tutor/homework/new?lop=${planId}${sessionId ? `&buoi=${sessionId}` : ""}`} className={buttonVariants({ size: "sm", className: "w-fit" })}><Plus aria-hidden /> Giao bài tập</Link>}
      {list.error ? <ErrorBox error={list.error} onRetry={list.reload} /> : !list.data ? <Loading className="h-20" /> : !list.data.length ? <Empty>{sessionId ? "Buổi này chưa có bài tập." : "Lớp này chưa có bài tập."}</Empty>
        : role === "TUTOR" ? <TutorRows rows={list.data as TutorHomeworkRow[]} /> : <LearnerRows rows={inOrder(list.data as LearnerHomeworkRow[], now)} now={now} />}
    </div>
  );
}

/** What is still going on from other lessons of the same period. Nothing while there is none, or when it cannot be told: the list above says what failed. */
export function EarlierHomework({ role, planId, sessionId }: { role: Role; planId: string; sessionId: string }) {
  const list = useLoad<(LearnerHomeworkRow | TutorHomeworkRow)[]>("/v1/coursework/homework");
  const now = useNow();
  useOnReturn(() => void list.reload());
  const tutor = (list.data ?? []) as TutorHomeworkRow[], learner = (list.data ?? []) as LearnerHomeworkRow[];
  const given = role === "TUTOR" ? tutor.filter(({ homework: h, progress }) => h.planId === planId && h.sessionId !== sessionId && (["SUBMITTED", "GRADING", "REDO"].includes(progress) || (h.status === "OPEN" && ["NOT_STARTED", "IN_PROGRESS"].includes(progress)))) : [];
  const open = role === "LEARNER" ? inOrder(learner.filter((h) => h.planId === planId && h.sessionId !== sessionId && isOpen(h)), now) : [];
  if (!given.length && !open.length) return null;
  return <section className="grid grid-cols-[minmax(0,1fr)] gap-2"><h3 className="text-sm font-semibold text-heading">Bài khác của lớp chưa xong</h3>{role === "TUTOR" ? <TutorRows rows={given} /> : <LearnerRows rows={open} now={now} />}</section>;
}

const TABS = [["can-lam", "Cần làm"], ["da-nop", "Đã nộp"], ["tat-ca", "Tất cả"]] as const;

/** /learner/homework: what every tutor has given, the most pressing first. */
export function MyHomework() {
  const list = useLoad<LearnerHomeworkRow[]>("/v1/coursework/homework");
  const plans = useMyPlans("LEARNER");
  const { subjectLevel } = useCatalog();
  const now = useNow();
  useOnReturn(() => void list.reload());
  const [tab, setTab] = useUrlState<(typeof TABS)[number][0]>("muc", "can-lam", (v) => TABS.some(([t]) => t === v));
  const all = inOrder(list.data ?? [], now);
  const rows = all.filter((h) => (tab === "tat-ca" ? true : tab === "can-lam" ? isOpen(h) : h.latestNo > 0));
  const about = (h: LearnerHomeworkRow) => { const p = plans.data?.find((x) => x.id === h.planId); return p ? `${subjectLevel(p)} · ${personOf(p.partner, "LEARNER")}` : ""; };
  return (
    <>
      <PageTitle title="Bài tập của tôi" description="Bài cần sửa và bài sắp hết hạn đứng trước." />
      <TabBar tabs={TABS.map(([key, label]) => [key, key === "can-lam" && list.data ? `${label} (${all.filter(isOpen).length})` : label] as const)} value={tab} onChange={setTab} />
      {list.error ? <ErrorBox error={list.error} onRetry={list.reload} /> : !list.data ? <Loading className="h-48" /> : rows.length ? <LearnerRows rows={rows} now={now} about={about} />
        : <Empty>{tab === "can-lam" ? "Không có bài nào cần làm." : tab === "da-nop" ? "Bạn chưa nộp bài nào." : "Gia sư chưa giao bài tập nào."}</Empty>}
    </>
  );
}

const SHOWN = [["", "Mọi trạng thái"], ["nhap", "Nháp và hẹn giờ"], ["dang-nhan", "Đang nhận bài"], ["da-dong", "Đã đóng"], ["cu", "Lưu trữ và đã hủy"]] as const;
const SHOWN_OF: Record<string, string> = { DRAFT: "nhap", SCHEDULED: "nhap", OPEN: "dang-nhan", CLOSED: "da-dong", ARCHIVED: "cu", CANCELLED: "cu" };

/** Everything this tutor has written or given. */
export function GivenHomework() {
  const list = useLoad<TutorHomeworkRow[]>("/v1/coursework/homework");
  const plans = useMyPlans("TUTOR");
  const { subjectLevel } = useCatalog();
  const now = useNow();
  useOnReturn(() => void list.reload());
  const [course, setCourse] = useUrlState<string>("lop", "", isUuid);
  const [shown, setShown] = useUrlState<string>("tinh-trang", "", (v) => SHOWN.some(([s]) => s === v));
  const courses = coursesOf(plans.data ?? [], now).filter((c) => list.data?.some((r) => r.homework.courseId === c.id));
  const rows = (list.data ?? []).filter((r) => (!course || r.homework.courseId === course) && (!shown || SHOWN_OF[r.homework.status] === shown));
  const about = (r: TutorHomeworkRow) => { const p = plans.data?.find((x) => x.id === r.homework.planId); return p ? `${learnerTag(p)} · ${subjectLevel(p)}` : ""; };
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <div className="flex flex-wrap gap-2">
        <NativeSelect aria-label="Lớp" className="w-auto" value={course} onChange={(e) => setCourse(e.target.value)}><option value="">Mọi lớp</option>{courses.map((c) => <option key={c.id} value={c.id}>{learnerTag(c.current)} · {subjectLevel(c.current)}</option>)}</NativeSelect>
        <NativeSelect aria-label="Tình trạng" className="w-auto" value={shown} onChange={(e) => setShown(e.target.value)}>{SHOWN.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</NativeSelect>
      </div>
      {list.error ? <ErrorBox error={list.error} onRetry={list.reload} /> : !list.data ? <Loading className="h-48" /> : rows.length ? <TutorRows rows={rows} about={about} /> : <Empty>{list.data.length ? "Không có bài nào khớp." : "Bạn chưa giao bài tập nào."}</Empty>}
    </div>
  );
}
