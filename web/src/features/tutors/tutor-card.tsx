import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { MODE_LABEL } from "@/config/labels";
import type { PublicTutor, SubjectLevel } from "@/types/api";

/** Vietnamese names end with the given name, so its first letter is the avatar initial. */
export function initials(name: string): string {
  return name.trim().split(/\s+/).at(-1)?.charAt(0).toUpperCase() || "?";
}

// Static class names: Tailwind cannot see classes built at runtime.
const BAND = ["bg-pastel-1", "bg-pastel-2", "bg-pastel-3", "bg-pastel-4"];
const band = (code = "") => BAND[[...code].reduce((sum, c) => sum + c.charCodeAt(0), 0) % BAND.length];

/** Search result card: only fields the search API returns (no price, rating or session count). */
export function TutorCard({ tutor: t, subjectLevel, area }: {
  tutor: PublicTutor; subjectLevel: (s: SubjectLevel) => string; area: (code: string) => string;
}) {
  const first = t.subjects[0];
  return (
    <article className="flex flex-col overflow-hidden rounded-xl border bg-card transition-shadow hover:shadow-md">
      <div className={`relative h-16 ${band(first?.subjectCode)}`}>
        {first && <span className="absolute top-3 left-3 rounded-md bg-white px-2 py-0.5 text-xs font-semibold text-primary">{subjectLevel(first)}</span>}
      </div>
      <div className="grid flex-1 content-start gap-2 px-4 pb-4">
        <span className="relative -mt-7 flex size-14 items-center justify-center rounded-full border-4 border-white bg-accent text-lg font-bold text-primary" aria-hidden>
          {initials(t.fullName)}
        </span>
        <h3 className="text-base font-semibold text-heading">
          <Link href={`/tutors/${t.accountId}`} className="hover:text-primary">{t.fullName}</Link>
        </h3>
        <div className="flex flex-wrap gap-1.5">
          <Badge>Hạng {t.rank}</Badge>
          <Badge variant="outline">{MODE_LABEL[t.teachingMode]}</Badge>
        </div>
        <p className="line-clamp-2 text-sm text-muted-foreground">{t.bio || "Chưa có giới thiệu."}</p>
        <p className="line-clamp-2 text-sm"><span className="font-medium text-heading">Dạy:</span> {t.subjects.map(subjectLevel).join(", ")}</p>
        {t.areaCodes.length > 0 && <p className="line-clamp-2 text-sm"><span className="font-medium text-heading">Khu vực:</span> {t.areaCodes.map(area).join("; ")}</p>}
      </div>
      <Link href={`/tutors/${t.accountId}`} className="border-t px-4 py-3 text-sm font-medium text-primary hover:bg-muted">Xem hồ sơ →</Link>
    </article>
  );
}
