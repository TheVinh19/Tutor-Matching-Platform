import { coursesOf } from "../booking/courses.ts";
import type { Mode, MyTutorProfile, PlanCard, ProfileContent, TeachingSettings, TutorProfile } from "@/types/api";

/** Public once an approved profile shows it; until then only the tutor and the admins get it. */
export const photoSrc = (id: string | null) => (id ? `/bff/v1/tutors/photos/${id}` : null);

/** What an admin approves as a whole. */
export const contentOf = ({ fullName, bio, experience, education, teachingMethod, avatarId, coverId, headline, teachingSince }: ProfileContent): ProfileContent =>
  ({ fullName, bio, experience, education, teachingMethod, avatarId, coverId, headline, teachingSince });
/** What an approved tutor may change at once. */
export const settingsOf = ({ teachingMode, areaCodes, languages, coverPreset }: TeachingSettings): TeachingSettings => ({ teachingMode, areaCodes, languages, coverPreset });

/** The server trims texts, so spaces at the ends are no change. */
export const sameContent = (a: ProfileContent, b: ProfileContent) => {
  const text = (c: ProfileContent) => JSON.stringify(Object.values(contentOf(c)).map((v) => (typeof v === "string" ? v.trim() : v)));
  return text(a) === text(b);
};

/** Names what the change started from: refused with REVISION_CHANGED when that was decided or replaced meanwhile. */
export const revisionPath = (p: MyTutorProfile) => `/v1/tutors/me/profile/revision?version=${p.contentVersion}`;

/**
 * Where a change of the profile goes. Once approved, the content waits for an admin and the settings count at once; before that one request
 * saves the whole profile. A profile waiting for its first review is locked, and the server refuses both.
 */
export const contentRequest = (p: MyTutorProfile, content: ProfileContent) => (p.status === "APPROVED"
  ? { path: revisionPath(p), body: content }
  : { path: "/v1/tutors/me/profile", body: { ...settingsOf(p), subjects: p.subjects, ...content } });
export const settingsRequest = (p: TutorProfile, settings: TeachingSettings) => (p.status === "APPROVED"
  ? { path: "/v1/tutors/me/teaching-settings", body: settings }
  : { path: "/v1/tutors/me/profile", body: { ...contentOf(p), subjects: p.subjects, ...settings } });

/** Where a change of one part starts from: the edit that waits, so that both stay in it; never one that was sent back, or what was refused would go along unseen. */
export const editBase = (p: MyTutorProfile): ProfileContent => contentOf(p.revision?.status === "PENDING" ? p.revision.content : p);

/** The request for a change of some parts of the content; null when there is nothing to send. Back to what is public means the waiting edit has no purpose left. */
export function partRequest(p: MyTutorProfile, change: Partial<ProfileContent>): { path: string; method: "PUT" | "DELETE"; body?: object } | null {
  const next = { ...editBase(p), ...change };
  if (p.status === "APPROVED" && sameContent(next, p)) return p.revision?.status === "PENDING" ? { path: revisionPath(p), method: "DELETE" } : null;
  return { ...contentRequest(p, next), method: "PUT" };
}

const PART: Record<keyof ProfileContent, string> = {
  fullName: "họ tên", headline: "tiêu đề", avatarId: "ảnh đại diện", coverId: "ảnh bìa", bio: "giới thiệu", education: "học vấn", experience: "kinh nghiệm", teachingSince: "năm bắt đầu dạy", teachingMethod: "phương pháp giảng dạy",
};
/** What a waiting edit changes: its keys, and in words. */
export function waitingParts(p: MyTutorProfile): { keys: (keyof ProfileContent)[]; words: string } {
  const sent = p.revision?.status === "PENDING" ? p.revision.content : null;
  const keys = sent ? (Object.keys(PART) as (keyof ProfileContent)[]).filter((k) => sent[k] !== p[k]) : [];
  return { keys, words: keys.map((k) => PART[k]).join(", ") };
}

/** Whole years of teaching by the year the tutor gave; null in the first year or when they gave none. */
export const yearsTaught = (since: number | null | undefined, today: string) => (since && Number(today.slice(0, 4)) > since ? Number(today.slice(0, 4)) - since : null);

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
