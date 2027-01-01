"use client";
import { useSyncExternalStore } from "react";
import Link from "next/link";
import { BadgeCheck, CirclePlay } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { ProfileCover, TUTOR_COVER } from "@/components/profile-cover";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, Skeleton } from "@/components/common";
import { EVIDENCE_LABEL, fmtRate, LANGUAGE_LABEL, MODE_LABEL } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, mediaSrc } from "@/lib/api";
import { addDays, isoToday, norm, TimeGrid } from "@/components/time-grid";
import { teachesAt } from "@/features/places/place";
import { useCatalog } from "@/features/tutors/catalog";
import { backToList } from "@/features/tutors/list-return";
import { groupSubjects } from "@/features/tutors/subject-groups";
import { yearsTaught } from "@/features/tutors/profile-parts";
import { BookingCard, type Account } from "@/features/booking/request/booking-card";
import type { PublicTutor, Review, WeekWindow } from "@/types/api";

export function TutorDetail({ id, account }: { id: string; account: Account | null }) {
  const { data: tutor, error, reload } = useLoad<PublicTutor>(`/v1/tutors/${id}`);
  // From tomorrow, like the cards and the booking steps: today is too late to start.
  const { data: free, error: freeError, reload: reloadFree } = useLoad<WeekWindow[]>(`/v1/bookings/availability/tutors/${id}/free?fromDate=${addDays(isoToday(), 1)}&weeks=4`);
  const { data: reviews, error: reviewsError, reload: reloadReviews } = useLoad<Review[]>(`/v1/tutors/${id}/reviews`);
  const { subject, level, levels } = useCatalog();

  // The list this page was opened from, with its filters. The server cannot know it.
  const list = useSyncExternalStore(() => () => {}, () => backToList(id), () => "/tutors");
  const back = <Link href={list} className="max-md:tap w-fit text-sm text-muted-foreground hover:text-primary">← Danh sách gia sư</Link>;

  if (error && !tutor) return <div className="grid gap-3">{back}<ErrorBox error={error} onRetry={() => void reload()} /></div>;
  if (!tutor) return <DetailSkeleton back={back} />;

  const videos = tutor.videos ?? [];
  const years = yearsTaught(tutor.teachingSince, isoToday());
  const groups = groupSubjects(tutor.subjects).map((g) => ({ ...g, credentials: tutor.credentials?.filter((c) => c.subjectCodes.includes(g.subjectCode)) ?? [] }));

  // On small screens the booking card comes right after the name, not under the whole profile.
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_360px] lg:grid-rows-[auto_1fr]">
      <div className="grid gap-3">
        {back}
        <Card className="gap-0 py-0">
          <ProfileCover src={mediaSrc(tutor.coverUrl)} preset={tutor.coverPreset ?? TUTOR_COVER} />
          <CardContent className="grid gap-2 pb-5">
            <Avatar name={tutor.fullName} src={mediaSrc(tutor.avatarUrl)} className="relative -mt-15 size-26 border-4 border-white text-4xl" />
            <h1 className="font-serif text-3xl font-semibold wrap-anywhere text-heading sm:text-4xl">
              {tutor.fullName}
              <span title="Hồ sơ đã được Lumi duyệt" className="ml-2 inline-block align-[-0.1em]"><BadgeCheck className="size-6 text-info" aria-hidden /><span className="sr-only">Hồ sơ đã được Lumi duyệt</span></span>
            </h1>
            {tutor.headline && <p className="text-base wrap-anywhere">{tutor.headline}</p>}
            <div className="flex flex-wrap gap-1.5">
              <Badge>Hạng {tutor.rank}</Badge>
              <Badge variant="outline">{MODE_LABEL[tutor.teachingMode]}</Badge>
              {years && <Badge variant="outline">{years} năm kinh nghiệm (gia sư tự khai)</Badge>}
              {tutor.newcomer && <Badge variant="secondary">Mới tham gia</Badge>}
            </div>
            <p className="text-sm text-muted-foreground">{tutor.taughtSessions ?? 0} buổi đã dạy trên Lumi (tất cả các môn){reviews && ` · ${reviews.length} nhận xét`}</p>
          </CardContent>
        </Card>
      </div>
      <aside className="lg:sticky lg:top-20 lg:col-start-2 lg:row-span-2 lg:row-start-1 lg:self-start">
        <BookingCard tutor={tutor} names={{ subject, level }} account={account} calendarId="lich-trong" />
      </aside>
      <div className="grid min-w-0 grid-cols-[minmax(0,1fr)] content-start gap-6">
        <Card>
          <CardHeader><CardTitle>Gia sư dạy gì?</CardTitle></CardHeader>
          <CardContent className="grid gap-4 text-sm">
            {groups.map((g) => (
              <section key={g.key} className="grid gap-1.5 border-b pb-4 last:border-0 last:pb-0">
                <h2 className="text-base font-semibold text-heading">{subject(g.subjectCode)} · {levels(g.levelCodes)}</h2>
                {g.credentials.map((c, i) => (
                  <p key={i} className="flex gap-2">
                    <BadgeCheck className="mt-0.5 size-4 shrink-0 text-success" aria-hidden />
                    <span><span className="font-medium">Lumi đã đối chiếu {EVIDENCE_LABEL[c.kind].toLowerCase()}:</span> {c.title}</span>
                  </p>
                ))}
                {g.credentials.length === 0 && <p className="text-muted-foreground">Chưa có bằng cấp hay kinh nghiệm được Lumi đối chiếu cho môn này.</p>}
                {videos.map((v, i) => v.subjectCode === g.subjectCode && g.levelCodes.includes(v.levelCode ?? "") && (
                  <a key={i} href={`#video-${i}`} className="flex w-fit gap-2 text-primary hover:underline">
                    <CirclePlay className="mt-0.5 size-4 shrink-0" aria-hidden /> Xem cách giảng: {v.title}
                  </a>
                ))}
              </section>
            ))}
          </CardContent>
        </Card>
        <Card>
          <CardHeader><CardTitle>Giới thiệu</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm">
            <p className="whitespace-pre-line">{tutor.bio || "Chưa có giới thiệu."}</p>
            {tutor.education && <p className="whitespace-pre-line"><span className="font-medium">Học vấn (gia sư tự khai):</span> {tutor.education}</p>}
            <p className="whitespace-pre-line"><span className="font-medium">Kinh nghiệm (gia sư tự khai):</span> {tutor.experience || "—"}</p>
            {tutor.teachingMethod && <p className="whitespace-pre-line"><span className="font-medium">Phương pháp giảng dạy:</span> {tutor.teachingMethod}</p>}
            {!!tutor.languages?.length && <p><span className="font-medium">Ngôn ngữ giảng dạy:</span> {tutor.languages.map((l) => LANGUAGE_LABEL[l]).join(", ")}</p>}
            {teachesAt(tutor) && <p><span className="font-medium">Khu vực dạy trực tiếp:</span> {teachesAt(tutor)}</p>}
            <p className="text-muted-foreground">
              Trên Lumi, tất cả các môn: {tutor.taughtSessions ?? 0} buổi đã dạy · Tỷ lệ hoàn thành: {fmtRate(tutor.completionRate)}
              {(tutor.tutorFaultFailed ?? 0) > 0 && <> · {tutor.tutorFaultFailed} buổi thất bại do gia sư</>}
            </p>
          </CardContent>
        </Card>
        {videos.length > 0 && (
          <Card>
            <CardHeader><CardTitle>Video dạy minh họa</CardTitle></CardHeader>
            <CardContent className="grid gap-3 sm:grid-cols-2">
              {videos.map(({ url, title, subjectCode, levelCode }, i) => {
                const id = /(?:v=|youtu\.be\/)([\w-]{11})/.exec(url)?.[1];
                return (
                  <figure key={i} id={`video-${i}`} className="grid scroll-mt-24 content-start gap-1.5">
                    {id ? (
                      <iframe className="aspect-video w-full rounded-md" src={`https://www.youtube-nocookie.com/embed/${id}`}
                        title={`${title ?? "Video dạy minh họa"} – ${tutor.fullName}`} loading="lazy" allowFullScreen
                        allow="accelerometer; encrypted-media; gyroscope; picture-in-picture" />
                    ) : <a href={url} target="_blank" rel="noreferrer" className="text-primary hover:underline">{url}</a>}
                    {title && <figcaption className="text-sm font-medium">{title}{subjectCode && levelCode && ` · ${subject(subjectCode)} ${level(levelCode)}`}</figcaption>}
                  </figure>
                );
              })}
            </CardContent>
          </Card>
        )}
        <Card id="lich-trong" className="scroll-mt-20">
          <CardHeader><CardTitle>Khoảng còn trống 4 tuần tới</CardTitle></CardHeader>
          <CardContent>
            {free?.length ? <TimeGrid label="Khoảng còn trống của gia sư" zones={free.map(norm)} />
              : free ? <Empty>Gia sư chưa khai lịch rảnh hoặc đã kín lịch.</Empty>
              : freeError ? <ErrorBox error={freeError} onRetry={() => void reloadFree()} />
              : <><span role="status" className="sr-only">Đang tải lịch trống…</span><Skeleton className="h-64 w-full" /></>}
          </CardContent>
        </Card>
        <Card>
          <CardHeader><CardTitle>Nhận xét{reviews && ` (${reviews.length})`}</CardTitle></CardHeader>
          <CardContent className="grid gap-3">
            {reviews?.length ? reviews.map((r) => (
              <blockquote key={r.id} className="border-l-2 border-primary pl-3 text-sm">
                <p className="whitespace-pre-line">{r.content}</p>
                <footer className="mt-1 text-xs text-muted-foreground">{fmtDate(r.createdAt)}</footer>
                {r.reply && (
                  <div className="mt-2 rounded-md bg-muted p-2">
                    <p className="text-xs font-medium">Gia sư phản hồi</p>
                    <p className="whitespace-pre-line">{r.reply}</p>
                  </div>
                )}
              </blockquote>
            )) : reviews ? <Empty>Chưa có nhận xét.</Empty>
              : reviewsError ? <ErrorBox error={reviewsError} onRetry={() => void reloadReviews()} />
              : <><span role="status" className="sr-only">Đang tải nhận xét…</span><Skeleton className="h-16 w-full" /></>}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}

/** The same places as the page itself, so nothing jumps when the tutor arrives. */
function DetailSkeleton({ back }: { back: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_360px]">
      <div className="grid gap-3">
        {back}
        <span role="status" className="sr-only">Đang tải hồ sơ gia sư…</span>
        <Card className="gap-0 py-0">
          <Skeleton className="aspect-4/1 min-h-30 w-full rounded-none" />
          <CardContent className="grid gap-3 pb-5">
            <Skeleton className="relative -mt-15 size-26 rounded-full border-4 border-white" />
            <Skeleton className="h-9 w-1/2" /><Skeleton className="h-5 w-3/4" /><Skeleton className="h-6 w-1/3" /><Skeleton className="h-4 w-2/3" />
          </CardContent>
        </Card>
      </div>
      <Skeleton className="h-96 rounded-xl" />
      <Skeleton className="h-64 rounded-xl" />
    </div>
  );
}
