import Link from "next/link";
import { CalendarDays, Check, MapPin, MessageSquareText, TriangleAlert } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { Badge } from "@/components/ui/badge";
import { Skeleton } from "@/components/common";
import { MODE_LABEL } from "@/config/labels";
import { fmtKm, teachesAt } from "@/features/places/place";
import { cardDays, cardPrice, cardTrust, type WantedMode } from "@/features/tutors/card-facts";
import { cardId, keepReturn, type ListPart } from "@/features/tutors/list-return";
import { mediaSrc } from "@/lib/api";
import type { PublicTutor, Recommendation, SubjectLevel } from "@/types/api";

const MAX_SUBJECTS = 4;

/**
 * Search result card: only fields the search API returns, and a line goes away when its service did not answer. With match: why this tutor is
 * recommended instead of the subjects. mode: the one being looked for. part: the list the card is in, to come back to it from the profile.
 */
export function TutorCard({ tutor: t, match, mode = "", part, subjectLevel }: {
  tutor: PublicTutor; match?: Recommendation; mode?: WantedMode; part?: ListPart; subjectLevel: (s: SubjectLevel) => string;
}) {
  const wanted = match?.mode ?? mode;
  const price = cardPrice(t, wanted);
  const facts = [[CalendarDays, cardDays(t, wanted)], [MessageSquareText, cardTrust(t)]] as const;
  const where = teachesAt(t);
  const more = t.subjects.length - MAX_SUBJECTS;
  return (
    // The name link stretches over the whole card, so a click anywhere opens the profile (one link for screen readers).
    <article id={part && cardId(part, t.accountId)} className="group relative flex h-full flex-col rounded-xl border bg-card p-4 transition focus-within:ring-2 focus-within:ring-ring hover:border-primary/40 hover:shadow-md">
      <div className="flex items-start gap-3">
        <Avatar name={t.fullName} src={mediaSrc(t.avatarUrl)} className="size-12 text-lg" />
        <div className="grid min-w-0 gap-1">
          <h3 className="truncate text-base font-semibold text-heading">
            <Link href={`/tutors/${t.accountId}`} onNavigate={() => keepReturn(part ? { query: window.location.search, tutorId: t.accountId, part } : null)} className="outline-none group-hover:text-primary after:absolute after:inset-0 after:rounded-xl">{t.fullName}</Link>
          </h3>
          <div className="flex flex-wrap gap-1.5">
            <Badge>Hạng {t.rank}</Badge>
            <Badge variant="outline">{MODE_LABEL[match?.mode ?? t.teachingMode]}</Badge>
            {(match?.newcomer ?? t.newcomer) && <Badge variant="secondary">Mới tham gia</Badge>}
          </div>
        </div>
      </div>
      {where && wanted !== "ONLINE" && (
        <p className="mt-3 flex items-start gap-1.5 text-sm text-muted-foreground">
          <MapPin className="mt-0.5 size-4 shrink-0" aria-hidden />
          <span className="line-clamp-2">{where}{typeof t.distanceKm === "number" && <span className="font-medium text-heading"> · {fmtKm(t.distanceKm)} (đường thẳng)</span>}</span>
        </p>
      )}
      {match ? (
        <ul aria-label="Vì sao phù hợp" className="mt-3 grid gap-1.5 text-sm text-heading">
          {match.reasons.map((r) => <li key={r} className="flex items-start gap-1.5"><Check className="mt-0.5 size-4 shrink-0 text-success" aria-hidden />{r}</li>)}
          {match.notes.map((n) => (
            <li key={n} className="flex items-start gap-1.5 text-warning">
              <TriangleAlert className="mt-0.5 size-4 shrink-0" aria-hidden /><span><span className="sr-only">Lưu ý: </span>{n}</span>
            </li>
          ))}
        </ul>
      ) : (
        <>
          <ul aria-label="Môn dạy" className="mt-3 flex flex-wrap gap-1.5">
            {t.subjects.slice(0, MAX_SUBJECTS).map((s) => (
              <li key={s.subjectCode + s.levelCode} className="rounded-md bg-muted px-2 py-0.5 text-xs font-medium text-heading">{subjectLevel(s)}</li>
            ))}
            {more > 0 && <li className="rounded-md px-1 py-0.5 text-xs text-muted-foreground">+{more} môn</li>}
          </ul>
          <p className="mt-2 line-clamp-2 text-sm text-muted-foreground">{t.headline || t.bio || "Chưa có giới thiệu."}</p>
        </>
      )}
      <ul aria-label="Lịch và nhận xét" className="mt-3 grid gap-1 text-sm text-muted-foreground empty:hidden">
        {facts.map(([Icon, text]) => text && <li key={text} className="flex items-start gap-1.5"><Icon className="mt-0.5 size-4 shrink-0" aria-hidden />{text}</li>)}
      </ul>
      <p className="mt-auto flex flex-wrap items-end justify-between gap-x-3 gap-y-1 pt-4">
        {price && <span className="text-sm font-semibold text-heading tabular-nums"><span className="block text-xs font-normal text-muted-foreground">Học phí dự kiến</span>{price}</span>}
        <span aria-hidden className="text-sm font-semibold text-primary group-hover:underline">Xem hồ sơ</span>
      </p>
    </article>
  );
}

/** Same footprint as TutorCard while results load. */
export function TutorCardSkeleton() {
  return (
    <div className="flex flex-col gap-3 rounded-xl border bg-card p-4">
      <div className="flex items-center gap-3"><Skeleton className="size-12 rounded-full" /><div className="grid flex-1 gap-2"><Skeleton className="h-4 w-2/3" /><Skeleton className="h-4 w-1/3" /></div></div>
      <Skeleton className="h-5 w-full" />
      <Skeleton className="h-10 w-4/5" />
      <Skeleton className="h-11 w-2/3" />
      <Skeleton className="h-9 w-1/2" />
    </div>
  );
}
