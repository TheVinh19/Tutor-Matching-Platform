import Link from "next/link";
import { Check, MapPin, TriangleAlert } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { Badge } from "@/components/ui/badge";
import { Skeleton } from "@/components/common";
import { MODE_LABEL } from "@/config/labels";
import { fmtKm, teachesAt } from "@/features/places/place";
import { mediaSrc } from "@/lib/api";
import type { PublicTutor, Recommendation, SubjectLevel } from "@/types/api";

const MAX_SUBJECTS = 4;

/** Search result card: only fields the search API returns (no price, rating or session count). With match: why this tutor is recommended instead. */
export function TutorCard({ tutor: t, match, subjectLevel }: {
  tutor: PublicTutor; match?: Recommendation; subjectLevel: (s: SubjectLevel) => string;
}) {
  const where = teachesAt(t);
  const more = t.subjects.length - MAX_SUBJECTS;
  return (
    // The name link stretches over the whole card, so a click anywhere opens the profile (one link for screen readers).
    <article className="group relative flex h-full flex-col rounded-xl border bg-card p-4 transition focus-within:ring-2 focus-within:ring-ring hover:border-primary/40 hover:shadow-md">
      <div className="flex items-start gap-3">
        <Avatar name={t.fullName} src={mediaSrc(t.avatarUrl)} className="size-12 text-lg" />
        <div className="grid min-w-0 gap-1">
          <h3 className="truncate text-base font-semibold text-heading">
            <Link href={`/tutors/${t.accountId}`} className="outline-none group-hover:text-primary after:absolute after:inset-0 after:rounded-xl">{t.fullName}</Link>
          </h3>
          <div className="flex flex-wrap gap-1.5">
            <Badge>Hạng {t.rank}</Badge>
            <Badge variant="outline">{MODE_LABEL[match?.mode ?? t.teachingMode]}</Badge>
            {match?.newcomer && <Badge variant="secondary">Mới tham gia</Badge>}
          </div>
        </div>
      </div>
      {where && match?.mode !== "ONLINE" && (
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
      <span aria-hidden className="mt-auto pt-4 text-sm font-semibold text-primary group-hover:underline">Xem hồ sơ →</span>
    </article>
  );
}

/** Same footprint as TutorCard while results load. */
export function TutorCardSkeleton() {
  return (
    <div className="flex flex-col gap-3 rounded-xl border bg-card p-4">
      <div className="flex items-center gap-3"><Skeleton className="size-12 rounded-full" /><div className="grid flex-1 gap-2"><Skeleton className="h-4 w-2/3" /><Skeleton className="h-4 w-1/3" /></div></div>
      <Skeleton className="h-5 w-full" />
      <Skeleton className="h-4 w-4/5" />
      <Skeleton className="h-4 w-1/3" />
    </div>
  );
}
