"use client";
import { ErrorBox, Skeleton } from "@/components/common";
import { AddPrompt, Chips, Facts, MoreLink, PrivacyNote, ProfilePanel, ProfileSection, Prose } from "@/components/profile-section";
import { fmtRate, LANGUAGE_LABEL, RANK_LABEL } from "@/config/labels";
import { waitingParts } from "@/features/tutors/profile-parts";
import type { TutorPart } from "@/features/tutors/tutor-edit";
import { useLoad } from "@/hooks/use-load";
import { fmtDate } from "@/lib/api";
import type { FullReview, MyTutorProfile, ProfileContent, RankDetail } from "@/types/api";

/** What the profile says about the tutor, as learners read it now. No pencils while the first review locks it. */
export function TutorAbout({ profile: p, edit }: { profile: MyTutorProfile; edit: (part: TutorPart) => void }) {
  const { keys } = waitingParts(p);
  const locked = p.status === "PENDING";
  const part = (id: TutorPart, title: string, ask: string, content: React.ReactNode, ...waits: (keyof ProfileContent)[]) => (
    <ProfileSection title={title} waiting={waits.some((k) => keys.includes(k))} onEdit={locked ? undefined : () => edit(id)}>
      {content || (locked ? <p className="text-muted-foreground">Chưa nhập</p> : <AddPrompt onClick={() => edit(id)}>{ask}</AddPrompt>)}
    </ProfileSection>
  );
  return (
    <ProfilePanel>
      {part("bio", "Về bạn", "Viết vài dòng giới thiệu", p.bio && <Prose>{p.bio}</Prose>, "bio")}
      {part("education", "Học vấn", "Bạn học trường nào, ngành gì?", p.education && <Prose>{p.education}</Prose>, "education")}
      {part("experience", "Kinh nghiệm", "Bạn đã dạy những ai, bao lâu?", (p.experience || p.teachingSince) && (
        <>
          {p.experience && <Prose>{p.experience}</Prose>}
          <Facts rows={[["Bắt đầu dạy từ năm", p.teachingSince]]} />
        </>
      ), "experience", "teachingSince")}
      {part("teachingMethod", "Phương pháp giảng dạy", "Một buổi học của bạn diễn ra thế nào?", p.teachingMethod && <Prose>{p.teachingMethod}</Prose>, "teachingMethod")}
      {part("languages", "Ngôn ngữ dạy", "Chọn ngôn ngữ bạn dùng để giảng bài", p.languages.length > 0 && <Chips items={p.languages.map((l) => LANGUAGE_LABEL[l])} />)}
      <PrivacyNote>
        Học sinh thấy phần giới thiệu, học vấn, kinh nghiệm, phương pháp và ngôn ngữ dạy trên trang công khai. Email và ngày sinh chỉ mình bạn thấy. Số điện thoại hiện với học sinh đã chốt kế hoạch; CSKH và quản trị viên xem được khi cần hỗ trợ.
      </PrivacyNote>
    </ProfilePanel>
  );
}

/** Rank and results on Lumi. Each part has its own request: one that fails leaves the other. */
export function TutorResults({ profile: p }: { profile: MyTutorProfile }) {
  const approved = p.status === "APPROVED";
  const exp = useLoad<RankDetail>(approved ? "/v1/tutors/me/exp" : null);
  const reviews = useLoad<FullReview[]>(approved ? "/v1/tutors/me/reviews" : null);
  if (!approved) return <ProfilePanel><ProfileSection title="Thành tích"><p className="text-muted-foreground">Số buổi dạy, Hạng và nhận xét hiện ở đây sau khi hồ sơ được duyệt.</p></ProfileSection></ProfilePanel>;
  const view = exp.data?.view;
  // Newest first already; a hidden one is not public.
  const latest = reviews.data?.filter((r) => !r.hidden).slice(0, 2);
  return (
    <ProfilePanel>
      <ProfileSection title="Hạng và EXP">
        <ErrorBox error={exp.error} onRetry={() => void exp.reload()} />
        <Facts rows={[["Hạng hiện tại", RANK_LABEL[p.rank]], ["EXP", view && view.exp.toLocaleString("vi-VN")]]} />
        <MoreLink href="/tutor/rank">Xem EXP và điều kiện lên Hạng</MoreLink>
      </ProfileSection>
      <ProfileSection title="Trên Lumi">
        <Facts rows={[["Buổi đã dạy", String(p.stats.taughtSessions)], ["Học sinh đã dạy", String(p.stats.distinctLearners)], ["Tỷ lệ hoàn thành", view && fmtRate(view.completionRate)]]} />
      </ProfileSection>
      <ProfileSection title="Nhận xét gần đây">
        <ErrorBox error={reviews.error} onRetry={() => void reviews.reload()} />
        {!latest && !reviews.error && <Skeleton className="h-16" />}
        {latest?.length === 0 && <p className="text-muted-foreground">Chưa có nhận xét.</p>}
        {latest?.map((r) => (
          <blockquote key={r.id} className="border-l-2 border-primary pl-3.5">
            <p className="max-w-[70ch] wrap-anywhere whitespace-pre-line">{r.content}</p>
            <footer className="mt-1 text-xs text-muted-foreground">{fmtDate(r.createdAt)}</footer>
          </blockquote>
        ))}
        {!!latest?.length && <MoreLink href="/tutor/reviews">Xem tất cả nhận xét</MoreLink>}
      </ProfileSection>
    </ProfilePanel>
  );
}
