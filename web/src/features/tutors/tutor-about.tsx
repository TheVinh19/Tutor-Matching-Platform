"use client";
import Link from "next/link";
import { BadgeCheck, CirclePlay } from "lucide-react";
import { ErrorBox, Skeleton } from "@/components/common";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { EVIDENCE_LABEL } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import type { FullReview, MyTutorProfile, ProfileExtras, RankDetail } from "@/types/api";

/** What the profile says about the tutor now, as learners read it. editable: false while the first review locks it. */
export function TutorAbout({ profile: p, editable }: { profile: MyTutorProfile; editable: boolean }) {
  const extras = useLoad<ProfileExtras>("/v1/tutors/me/extras");
  const { subject } = useCatalog();
  const checked = extras.data?.evidence.filter((e) => e.status === "APPROVED") ?? [];
  const videos = extras.data?.videos.filter((v) => v.status === "APPROVED") ?? [];
  return (
    <div className="grid gap-4">
      {p.status === "APPROVED" && <Numbers rank={p.rank} />}
      <Card>
        <CardHeader><CardTitle>Giới thiệu</CardTitle></CardHeader>
        <CardContent>
          <dl className="grid gap-4 md:grid-cols-2">
            <Fact label="Về bạn" value={p.bio} ask="Viết vài dòng giới thiệu" editable={editable} wide />
            <Fact label="Học vấn" value={p.education} ask="Bạn học trường nào, ngành gì?" editable={editable} />
            <Fact label="Kinh nghiệm" value={p.experience} ask="Bạn đã dạy những ai, bao lâu?" editable={editable} />
            <Fact label="Phương pháp giảng dạy" value={p.teachingMethod} ask="Một buổi học của bạn diễn ra thế nào?" editable={editable} wide />
          </dl>
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Đã được Lumi duyệt</CardTitle></CardHeader>
        <CardContent className="grid gap-3 text-sm">
          <ErrorBox error={extras.error} onRetry={() => void extras.reload()} />
          {!extras.data && !extras.error && <Skeleton className="h-16" />}
          {extras.data && checked.length + videos.length === 0 && <p className="text-muted-foreground">Chưa có bằng cấp, kinh nghiệm hay video nào được duyệt.</p>}
          <ul className="grid gap-2">
            {checked.map((e) => (
              <li key={e.id} className="flex gap-2">
                <BadgeCheck className="mt-0.5 size-4 shrink-0 text-success" aria-hidden />
                <span className="min-w-0 wrap-anywhere"><span className="font-medium">{EVIDENCE_LABEL[e.kind]}:</span> {e.title} · {e.subjectCodes.map(subject).join(", ")}</span>
              </li>
            ))}
            {videos.map((v) => (
              <li key={v.id} className="flex gap-2">
                <CirclePlay className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
                <a href={v.url} target="_blank" rel="noreferrer" className="max-md:tap min-w-0 wrap-anywhere text-primary hover:underline">{v.title ?? "Video dạy minh họa"}</a>
              </li>
            ))}
          </ul>
          <Link href="/tutor/teaching-profile" className="max-md:tap w-fit font-medium text-primary hover:underline">Gửi thêm ở Hồ sơ giảng dạy</Link>
        </CardContent>
      </Card>
    </div>
  );
}

/** Each number has its own request: one that fails leaves the others. */
function Numbers({ rank }: { rank: number }) {
  const exp = useLoad<RankDetail>("/v1/tutors/me/exp");
  const reviews = useLoad<FullReview[]>("/v1/tutors/me/reviews");
  const stats = exp.data?.view.stats;
  const cell = (label: string, value: React.ReactNode, href: string) => (
    <div className="grid gap-0.5 rounded-xl bg-white p-4 ring-1 ring-foreground/10">
      <dt className="text-xs font-medium text-muted-foreground">{label}</dt>
      <dd className="text-xl font-bold tabular-nums"><Link href={href} className="text-heading hover:text-primary">{value ?? "—"}</Link></dd>
    </div>
  );
  return (
    <dl className="grid grid-cols-2 gap-3 md:grid-cols-4">
      {cell("Buổi đã dạy", stats?.taughtSessions, "/tutor/rank")}
      {cell("Học viên", stats?.distinctLearners, "/tutor/rank")}
      {cell("Nhận xét", reviews.data?.filter((r) => !r.hidden).length, "/tutor/reviews")}
      {cell("Hạng", rank, "/tutor/rank")}
    </dl>
  );
}

function Fact({ label, value, ask, editable, wide }: { label: string; value: string; ask: string; editable: boolean; wide?: boolean }) {
  return (
    <div className={wide ? "grid content-start gap-1 md:col-span-2" : "grid content-start gap-1"}>
      <dt className="text-xs font-semibold text-muted-foreground">{label}</dt>
      <dd className="wrap-anywhere whitespace-pre-line">
        {value || (editable ? <Link href="/tutor/profile/edit" className="max-md:tap text-primary hover:underline">{ask}</Link> : <span className="text-muted-foreground">Chưa nhập</span>)}
      </dd>
    </div>
  );
}
