import type { Mode, ProfileExtras, ProfileStatus, SubjectLevel } from "@/types/api";

export const STEPS = [
  { id: "thong-tin", title: "Thông tin cá nhân" },
  { id: "mon-day", title: "Môn và hình thức dạy" },
  { id: "minh-chung", title: "Minh chứng và video" },
  { id: "kiem-tra", title: "Kiểm tra và gửi" },
] as const;
export type StepId = (typeof STEPS)[number]["id"];
/** fix: the admin sent something back; todo: required before submitting; optional: can be left out. */
export type StepNote = { text: string; tone: "fix" | "todo" | "optional" | "done" };

/** A submitted or approved profile cannot be edited (the backend answers PROFILE_LOCKED). */
export const isLocked = (status?: ProfileStatus) => status === "PENDING" || status === "APPROVED";

/** Lessons in person need to say how far the tutor goes. */
export const needsRange = (form: { teachingMode: Mode; travelRange: object | null }) => form.teachingMode !== "ONLINE" && !form.travelRange;

/** What each section still needs. Submitting requires a name, one subject and, in person, the travel range; evidence and videos are optional. */
export function stepNotes(form: { fullName: string; subjects: SubjectLevel[]; teachingMode: Mode; travelRange: object | null }, extras: ProfileExtras | null, status?: ProfileStatus): Record<StepId, StepNote> {
  const locked = isLocked(status);
  // While editing, a sent-back subject stops counting as soon as it is unticked.
  const kept = new Set(form.subjects.map((s) => s.subjectCode));
  const badSubjects = new Set(extras?.subjects.filter((s) => s.status === "REJECTED" && (locked || kept.has(s.subjectCode))).map((s) => s.subjectCode)).size;
  const items = [...(extras?.evidence ?? []), ...(extras?.videos ?? [])];
  const badItems = items.filter((i) => i.status === "REJECTED").length;

  const info: StepNote = form.fullName.trim() ? { text: "Đã đủ", tone: "done" } : { text: "Cần nhập họ tên", tone: "todo" };
  const teaching: StepNote = badSubjects ? { text: `${badSubjects} môn cần sửa`, tone: "fix" }
    : locked ? { text: "Đã đủ", tone: "done" }
    : !form.subjects.length ? { text: "Cần chọn ít nhất một môn", tone: "todo" }
    : needsRange(form) ? { text: "Cần chọn phạm vi dạy trực tiếp", tone: "todo" } : { text: "Đã đủ", tone: "done" };
  const proof: StepNote = badItems ? { text: `${badItems} mục cần sửa`, tone: "fix" }
    : extras?.videos.length ? { text: `Đã gửi ${items.length} mục`, tone: "done" }
    : { text: "Tùy chọn · chưa có video", tone: "optional" };
  const send: StepNote = status === "APPROVED" ? { text: "Hồ sơ đã duyệt", tone: "done" }
    : status === "PENDING" ? { text: "Đang chờ duyệt", tone: "done" }
    : info.tone === "todo" || teaching.tone === "todo" ? { text: "Còn mục bắt buộc", tone: "todo" }
    : { text: "Sẵn sàng gửi", tone: "todo" };
  return { "thong-tin": info, "mon-day": teaching, "minh-chung": proof, "kiem-tra": send };
}

/** Where to open the page: what was sent back, then what is required, then what is optional, then the summary. */
export function firstStep(notes: Record<StepId, StepNote>): StepId {
  const ids = STEPS.map((s) => s.id);
  const sections = ids.filter((id) => id !== "kiem-tra");
  return sections.find((id) => notes[id].tone === "fix") ?? sections.find((id) => notes[id].tone === "todo")
    ?? (notes["kiem-tra"].tone === "todo" ? sections.find((id) => notes[id].tone === "optional") : undefined) ?? "kiem-tra";
}
