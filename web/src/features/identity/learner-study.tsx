"use client";
import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { ErrorBox, Skeleton, StatusBadge } from "@/components/common";
import { AddPrompt, Chips, Facts, MoreLink, ProfilePanel, ProfileSection } from "@/components/profile-section";
import { MODE_LABEL, planLabel, STARTED_PLAN, CLOSED_PLAN } from "@/config/labels";
import { ExamStateBadge } from "@/features/assessment/learner-exams";
import { AddressBook } from "@/features/identity/address-book";
import { useCatalog } from "@/features/tutors/catalog";
import { DEFAULT_SORT, NO_FILTERS, searchQuery } from "@/features/tutors/search-params";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { fmtDate } from "@/lib/api";
import type { ExamView, LearnerInfo, Plan } from "@/types/api";

const row = "flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 text-sm hover:border-primary/50 hover:bg-accent/30";

/** What the learner is looking for, is studying now, and the latest results. */
export function LearnerStudy({ info, onEdit }: { info: LearnerInfo; onEdit: () => void }) {
  const plans = useLoad<Plan[]>("/v1/bookings/plans/me");
  const exams = useLoad<ExamView[]>("/v1/assessments/exams/me");
  const { subject, subjectLevel } = useCatalog();
  const now = useNow();
  const running = plans.data?.filter((p) => STARTED_PLAN.includes(p.status) && !CLOSED_PLAN.includes(p.status));
  const done = exams.data?.filter((v) => v.state === "SUBMITTED")
    .sort((a, b) => (b.attempt?.submittedAt ?? "").localeCompare(a.attempt?.submittedAt ?? "")).slice(0, 5);
  const needs = info.interests.length > 0 || !!info.goal || !!info.preferredMode;
  const query = searchQuery({ filters: { ...NO_FILTERS, subjects: info.interests, mode: info.preferredMode ?? "" }, sort: DEFAULT_SORT, page: 0 });
  return (
    <ProfilePanel>
      <ProfileSection title="Nhu cầu học" onEdit={onEdit}>
        {needs ? (
          <>
            {info.interests.length > 0 && <Chips items={info.interests.map(subject)} />}
            <Facts rows={[["Mục tiêu", info.goal], ["Hình thức mong muốn", info.preferredMode && MODE_LABEL[info.preferredMode]]]} />
            <Link href={`/tutors?${query}`} className={buttonVariants({ variant: "outline", className: "w-fit" })}>Tìm gia sư phù hợp</Link>
          </>
        ) : <AddPrompt onClick={onEdit}>Chọn môn và mục tiêu để tìm gia sư nhanh hơn</AddPrompt>}
      </ProfileSection>
      <AddressBook />
      <ProfileSection title="Đang học">
        <ErrorBox error={plans.error} onRetry={() => void plans.reload()} />
        {!running && !plans.error && <Skeleton className="h-16" />}
        {running?.length === 0 && <p className="text-muted-foreground">Bạn chưa có kỳ học nào đang chạy. <Link href="/tutors" className="font-medium text-primary hover:underline">Tìm gia sư</Link></p>}
        <div className="grid gap-2 empty:hidden">
          {running?.map((p) => (
            <Link key={p.id} href={`/learner/plans/${p.id}`} className={row}>
              <span className="grid gap-0.5">
                <span className="font-medium">{subjectLevel(p)} · {MODE_LABEL[p.mode]}</span>
                <span className="text-muted-foreground">{fmtDate(p.startDate)} – {fmtDate(p.endDate)}</span>
              </span>
              <StatusBadge value={planLabel(p, "LEARNER", now)} />
            </Link>
          ))}
        </div>
        <MoreLink href="/learner/courses">Xem Khóa học của tôi</MoreLink>
      </ProfileSection>
      <ProfileSection title="Kết quả gần đây">
        <ErrorBox error={exams.error} onRetry={() => void exams.reload()} />
        {!done && !exams.error && <Skeleton className="h-16" />}
        {done?.length === 0 && <p className="text-muted-foreground">Chưa có bài kiểm tra nào đã nộp.</p>}
        <div className="grid gap-2 empty:hidden">
          {done?.map((v) => (
            <Link key={v.exam.id} href={`/learner/exams/${v.exam.id}`} className={row}>
              <span className="grid min-w-0 gap-0.5">
                <span className="font-medium wrap-anywhere">{v.exam.title}</span>
                <span className="text-muted-foreground">{subjectLevel(v.exam)} · nộp {fmtDate(v.attempt?.submittedAt)}</span>
              </span>
              <ExamStateBadge view={v} />
            </Link>
          ))}
        </div>
      </ProfileSection>
    </ProfilePanel>
  );
}
