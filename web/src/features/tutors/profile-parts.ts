import { coursesOf } from "../booking/courses.ts";
import type { Mode, PlanCard, ProfileContent, TeachingSettings, TutorProfile } from "@/types/api";

/** Public once an approved profile shows it; until then only the tutor and the admins get it. */
export const photoSrc = (id: string | null) => (id ? `/bff/v1/tutors/photos/${id}` : null);

/** What an admin approves as a whole. */
export const contentOf = ({ fullName, bio, experience, education, teachingMethod, avatarId, coverId }: ProfileContent): ProfileContent =>
  ({ fullName, bio, experience, education, teachingMethod, avatarId, coverId });
/** What an approved tutor may change at once. */
export const settingsOf = ({ teachingMode, areaCodes, languages, coverPreset }: TeachingSettings): TeachingSettings => ({ teachingMode, areaCodes, languages, coverPreset });

/** The server trims texts, so spaces at the ends are no change. */
export const sameContent = (a: ProfileContent, b: ProfileContent) => {
  const text = (c: ProfileContent) => JSON.stringify(Object.values(contentOf(c)).map((v) => v?.trim() ?? null));
  return text(a) === text(b);
};

/**
 * Where a change of the profile goes. Once approved, the content waits for an admin and the settings count at once; before that one request
 * saves the whole profile. A profile waiting for its first review is locked, and the server refuses both.
 */
export const contentRequest = (p: TutorProfile, content: ProfileContent) => (p.status === "APPROVED"
  ? { path: "/v1/tutors/me/profile/revision", body: content }
  : { path: "/v1/tutors/me/profile", body: { ...settingsOf(p), subjects: p.subjects, ...content } });
export const settingsRequest = (p: TutorProfile, settings: TeachingSettings) => (p.status === "APPROVED"
  ? { path: "/v1/tutors/me/teaching-settings", body: settings }
  : { path: "/v1/tutors/me/profile", body: { ...contentOf(p), subjects: p.subjects, ...settings } });

/** Classes going on or about to start in a mode the tutor stops offering: their learners could not renew. */
export function classesDropped(plans: readonly PlanCard[], to: Mode, now: number): number {
  return to === "FLEX" ? 0 : coursesOf(plans, now).filter((c) => c.group !== "da-ket-thuc" && c.current.mode !== to).length;
}

/** The profile page used to hold what is now two pages; null when the address is still right. */
export function movedProfile(tab?: string, muc?: string): string | null {
  if (muc) return `/tutor/teaching-profile?muc=${encodeURIComponent(muc)}`;
  if (tab === "day-hoc") return "/tutor/teaching-profile";
  return tab === "lien-he" ? "/tutor/profile?tab=tai-khoan" : null;
}
