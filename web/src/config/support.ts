import type { LookupSection, TicketCategory, TicketPriority } from "@/types/api";

/** What a request may be linked to in the form. A lesson needs its plan, an invoice too. */
type Link = "PLAN" | "SESSION" | "CHARGE";
export const CATEGORY_GROUPS: { title: string; items: TicketCategory[] }[] = [
  { title: "Tài khoản", items: ["ACCOUNT", "PROFILE", "TUTOR_APPROVAL"] },
  { title: "Học và dạy", items: ["TUTOR_BOOKING", "STUDY_PLAN", "SCHEDULE", "CANCEL", "ABSENCE", "EXAM"] },
  { title: "Tiền", items: ["PAYMENT", "REFUND", "PAYOUT", "PLATFORM_FEE"] },
  { title: "Xếp hạng", items: ["RANK_EXP"] },
  { title: "Khiếu nại", items: ["DISPUTE", "VIOLATION"] },
  { title: "Khác", items: ["AI", "TECHNICAL", "OTHER"] },
];
const PLAN_AND_SESSION: Link[] = ["PLAN", "SESSION"];
const LINKS: Partial<Record<TicketCategory, Link[]>> = {
  TUTOR_BOOKING: ["PLAN"], STUDY_PLAN: ["PLAN"], EXAM: ["PLAN"], SCHEDULE: PLAN_AND_SESSION, CANCEL: PLAN_AND_SESSION, ABSENCE: PLAN_AND_SESSION,
  DISPUTE: PLAN_AND_SESSION, VIOLATION: PLAN_AND_SESSION, PAYMENT: ["PLAN", "CHARGE"], REFUND: ["PLAN", "CHARGE"],
};
export const linksOf = (category: TicketCategory): Link[] => LINKS[category] ?? [];

const TUTOR_ONLY: TicketCategory[] = ["PAYOUT", "PLATFORM_FEE"];
/** care-service refuses these two for a learner. */
export const categoryGroups = (role: "LEARNER" | "TUTOR") =>
  CATEGORY_GROUPS.map((g) => ({ ...g, items: g.items.filter((c) => role === "TUTOR" || !TUTOR_ONLY.includes(c)) }));

/** FAQ in these categories are published, changed and hidden by an admin only. care-service has the same list and decides. */
const ADMIN_FAQ: TicketCategory[] = ["PAYMENT", "REFUND", "PAYOUT", "PLATFORM_FEE", "RANK_EXP", "DISPUTE", "VIOLATION", "CANCEL", "ABSENCE"];
export const adminFaq = (category: TicketCategory) => ADMIN_FAQ.includes(category);

const SECTIONS: Record<Exclude<LookupSection, "ACCOUNT">, TicketCategory[]> = {
  TUTOR: ["TUTOR_APPROVAL", "RANK_EXP"],
  PLANS: ["TUTOR_BOOKING", "STUDY_PLAN", "SCHEDULE", "CANCEL", "ABSENCE", "EXAM", "PAYMENT", "REFUND", "DISPUTE", "VIOLATION"],
  PAYMENTS: ["CANCEL", "PAYMENT", "REFUND", "DISPUTE"],
  PAYOUTS: ["PAYOUT", "PLATFORM_FEE"],
};
/** Which look-ups to offer; care-service checks again. An admin may open every section that exists for the author's role. */
export function lookupSections(category: TicketCategory, authorRole: "LEARNER" | "TUTOR", admin: boolean): LookupSection[] {
  const more = (Object.keys(SECTIONS) as (keyof typeof SECTIONS)[])
    .filter((s) => (admin || SECTIONS[s].includes(category)) && (authorRole === "TUTOR" || (s !== "TUTOR" && s !== "PAYOUTS")));
  return ["ACCOUNT", ...more];
}

export const PRIORITIES: TicketPriority[] = ["NORMAL", "HIGH", "URGENT"];

/** Fixed answers staff start from; they read and change them before sending. */
export const REPLY_TEMPLATES: { title: string; body: string }[] = [
  { title: "Chào và nhận việc", body: "Chào bạn, mình là nhân viên hỗ trợ của Lumi. Mình đã nhận yêu cầu và đang kiểm tra, mình sẽ trả lời bạn ngay tại đây." },
  { title: "Xin thêm thông tin", body: "Để kiểm tra chính xác, bạn cho mình biết thêm: thời điểm xảy ra, buổi học hoặc giao dịch liên quan, và ảnh chụp màn hình nếu có nhé." },
  { title: "Đang chờ bộ phận khác", body: "Yêu cầu của bạn cần Quản trị viên xem lại. Mình theo dõi và báo bạn tại đây khi có kết quả, bạn không cần gửi yêu cầu mới." },
  { title: "Hướng dẫn xong", body: "Bạn thử lại theo các bước trên giúp mình. Nếu vẫn chưa được, bạn nhắn lại tại đây kèm ảnh màn hình nhé." },
  { title: "Kết thúc", body: "Vấn đề của bạn đã được xử lý. Trong 7 ngày, nếu còn vướng mắc bạn bấm \"Vấn đề chưa xong\" để mình xem lại. Cảm ơn bạn đã liên hệ Lumi." },
];

/** The same limits as care-service; checked here first so nobody waits for an upload that will be refused. */
export const FILE_TYPES = ["application/pdf", "image/jpeg", "image/png"];
export const MAX_FILE_BYTES = 10 * 1024 * 1024;
export const MAX_FILES_AT_ONCE = 5;
