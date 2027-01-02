import type { MistakeSource, MistakeStatus, WatchKind, Charge, CheckReason, MinutePromise, NoticeState, ChargeKind, ChargeStatus, DeliveryStatus, EvidenceKind, FundKind, FundStatus, LedgerState, OrderStatus, PayoutLineResult, PayoutStatus, PracticeMode, PracticeSession, ReceiptStatus, ReconcileKind, ReconcileSource, ReconcileStatus, RecoveryView, Refund, RefundReason, WaitingReceipt,
  AiCallStatus, AiFeature, AiMinorsRule, AiPrompt, AiProvider, AiTaskKind, AnswerPolicy, CaseInfo, CaseOutcome, Channel, DraftVersion, ExamKind, ExamState, ImportProblem, MarkRule, Outcome, QuestionType, ExpEntry, FraudFlag, FraudStatus, LearningReport, Language, Mode, OfficialRule, PlanStatus, ProfileStatus, QuestionStatus, RankFlag, ReportSection, ReviewStatus, SessionStatus, Strike,
  StrikeProposal, FaqStatus, ItemKind, LookupSection, TicketCategory, TicketPriority, TicketStatus, Topic, Trend, TrialOffer, TrialStatus, AnswerMode, HomeworkGrading, HomeworkProgress, HomeworkStatus, SolutionPolicy, SubmissionState,
} from "@/types/api";

export type Tone = "default" | "secondary" | "outline" | "destructive" | "success" | "warning" | "info";

export const MODE_LABEL: Record<Mode, string> = { ONLINE: "Online", OFFLINE: "Trực tiếp", FLEX: "Linh hoạt" };
export const LANGUAGE_LABEL: Record<Language, string> = { VI: "Tiếng Việt", EN: "Tiếng Anh", ZH: "Tiếng Trung", JA: "Tiếng Nhật", KO: "Tiếng Hàn", FR: "Tiếng Pháp", DE: "Tiếng Đức" };
export const DAY_LABEL = ["", "Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7", "Chủ nhật"];

export const PROFILE_STATUS: Record<ProfileStatus, [string, Tone]> = {
  DRAFT: ["Nháp", "outline"], PENDING: ["Chờ duyệt", "warning"], APPROVED: ["Đã duyệt", "success"], REJECTED: ["Bị từ chối", "destructive"],
};
export const PLAN_STATUS: Record<PlanStatus, [string, Tone]> = {
  REQUESTED: ["Chờ gia sư lập kế hoạch", "warning"], PROPOSED: ["Chờ Học sinh xác nhận", "warning"],
  CONFIRMED: ["Đang học", "info"], HOAN_TAT_NGHIA_VU: ["Hoàn tất nghĩa vụ", "success"],
  KET_THUC_CO_HOAN_MOT_PHAN: ["Kết thúc, hoàn một phần", "outline"], HET_KY_CON_NGHIA_VU: ["Hết kỳ, còn nghĩa vụ", "destructive"],
  REJECTED: ["Gia sư từ chối", "destructive"],
  CANCELLED: ["Đã hủy", "outline"], EXPIRED: ["Hết hạn giữ lịch", "outline"],
};
/**
 * A plan as one of its two people sees it. Bright when it waits for them. A hold that is over is not called expired before the backend says so:
 * a payment made in the last minute is still on its way.
 */
export function planLabel(p: { status: PlanStatus; startDate: string | null; holdExpiresAt: string | null; lastPayment?: string }, role: "LEARNER" | "TUTOR", now: number): [string, Tone] {
  const learner = role === "LEARNER";
  switch (p.status) {
    case "REQUESTED": return learner ? ["Chờ gia sư phản hồi", "outline"] : ["Chờ bạn trả lời", "warning"];
    case "PROPOSED":
      if (p.holdExpiresAt && Date.parse(p.holdExpiresAt) <= now) return learner ? ["Hết giờ thanh toán, đang cập nhật kết quả", "outline"] : ["Đang chờ kết quả thanh toán", "outline"];
      if (learner && p.lastPayment === "verifying") return ["Đang xác minh thanh toán", "warning"];
      if (learner && p.lastPayment === "unknown") return ["Kiểm tra thanh toán", "outline"];
      return learner ? ["Chờ bạn thanh toán", "warning"] : ["Chờ học sinh thanh toán", "outline"];
    case "EXPIRED": return ["Hết hạn giữ chỗ", "outline"];
    case "REJECTED": return learner ? ["Gia sư từ chối", "destructive"] : ["Bạn đã từ chối", "outline"];
    case "CANCELLED": return learner ? ["Bạn đã hủy", "outline"] : ["Học sinh đã hủy", "outline"];
    case "CONFIRMED":
      if (p.startDate && Date.parse(`${p.startDate}T00:00:00+07:00`) > now) return ["Sắp bắt đầu", "secondary"];
      return [learner ? "Đang học" : "Đang dạy", "info"];
    case "HET_KY_CON_NGHIA_VU": return ["Còn việc cần xử lý", "warning"];
    case "HOAN_TAT_NGHIA_VU": return ["Đã hoàn thành", "success"];
    case "KET_THUC_CO_HOAN_MOT_PHAN": return ["Đã kết thúc, có hoàn tiền", "outline"];
  }
}
/** What the learner sees on the payment status page (spec 2026-12-10, mục 7). */
export const CHARGE_STATUS: Record<ChargeStatus, [string, Tone]> = {
  PENDING: ["Chờ thanh toán", "warning"], EXPIRED: ["Yêu cầu đã hết hạn", "outline"], FAILED: ["Thanh toán không thành công", "destructive"],
  PAID: ["Đã nhận tiền · Đang xác nhận lịch học", "info"], VOID: ["Không chốt được lịch", "destructive"],
};
/** The same for staff, who look at it long after the payment. */
/** VNPAY code 07: the money was taken, but the payment looks suspicious to them. Not a failure the learner can just try again. */
export const isUnverified = (c: Pick<Charge, "status" | "failReason">) => c.status === "FAILED" && c.failReason === "07";
export const chargeLabel = (c: Pick<Charge, "status" | "failReason">): [string, Tone] => (isUnverified(c) ? ["Đang xác minh", "warning"] : CHARGE_STATUS[c.status]);
export const invoiceStatus = (c: { status: ChargeStatus; planConfirmedAt: string | null }): [string, Tone] =>
  c.status !== "PAID" ? CHARGE_STATUS[c.status] : c.planConfirmedAt ? ["Đã trả, đã chốt lịch", "success"] : ["Đã trả", "info"];
export const REFUND_STATUS: Record<Refund["status"], [string, Tone]> = {
  REFUNDING: ["Đang hoàn", "warning"], REFUNDED: ["Đã hoàn", "success"], REVIEW: ["Chưa hoàn được", "destructive"],
};
export const REVIEW_REASON: Record<WaitingReceipt["reviewReason"], [string, Tone]> = {
  NO_INVOICE: ["Không rõ hóa đơn", "warning"], REFUND_FAILED: ["Hoàn thất bại", "destructive"],
};
export const PROVIDER_LABEL: Record<string, string> = { VNPAY_SANDBOX: "VNPAY Sandbox", SEPAY_SANDBOX: "Chuyển khoản QR (SePay Sandbox)", PARTNER_MOCK: "Lumi Pay (giả lập)" };
/** Why the checkout page failed an invoice. An unknown or missing reason shows the general message. */
export const FAIL_REASON: Record<string, string> = {
  CARD_DECLINED_BALANCE: "Thẻ không đủ số dư.",
  CARD_LOCKED: "Thẻ bị khóa.",
  OTP_FAILED: "Nhập sai OTP quá 3 lần.",
  CANCELLED: "Bạn đã hủy thanh toán.",
  EXPIRED: "Hóa đơn đã hết hạn trước khi xác nhận.",
};
export const failMessage = (reason: string | null | undefined) => `Thanh toán không thành công. ${(reason && FAIL_REASON[reason]) ?? ""}`.trim();
export const REFUND_REASON: Record<RefundReason, string> = {
  LATE: "Thanh toán sau khi yêu cầu đã hết hạn.",
  MISMATCH: "Số tiền nhận được không khớp số tiền cần trả.",
  HOLD_FAILED: "Đối tác không giữ được tiền.",
  PLAN_EXPIRED: "Kế hoạch đã hết hạn giữ lịch hoặc không còn hiệu lực, không chốt được lịch.",
  DUPLICATE: "Kỳ học đã được thanh toán bằng một giao dịch khác.",
  MANUAL: "Quản trị viên đã kiểm tra và hoàn lại.",
  SESSION: "Buổi học không diễn ra và không do lỗi của bạn.",
  PENALTY: "Không phải chịu phạt nữa, tiền phạt được trả lại.",
  PRICE_DROP: "Đổi sang hình thức học rẻ hơn, phần chênh được trả lại.",
  SHORT: "Buổi học thiếu giờ và chưa được bù, hoàn theo số phút thiếu.",
};
export const SESSION_STATUS: Record<SessionStatus, [string, Tone]> = {
  HELD: ["Đang giữ chỗ", "warning"], SCHEDULED: ["Đã chốt", "info"], IN_PROGRESS: ["Đang diễn ra", "info"],
  CANCEL_REPORTED: ["Báo bận/hủy – chờ xử lý", "destructive"],
  COMPLETED_PENDING_CONFIRM: ["Chờ xác nhận", "warning"], CONFIRMED: ["Đã xác nhận", "success"], DISPUTED: ["Bị phản đối", "destructive"],
  LEARNER_ABSENT_PENDING: ["Gia sư báo học sinh vắng", "destructive"], LEARNER_ABSENT: ["Học sinh vắng", "outline"],
  TUTOR_ABSENT_REPORTED: ["Báo gia sư vắng", "destructive"], FAILED_TUTOR: ["Thất bại do gia sư", "destructive"],
  CANCELLED: ["Đã hủy", "outline"], RELEASED: ["Đã giải phóng", "outline"],
  MAKEUP_PENDING: ["Chờ xếp bù", "warning"], LOCKED: ["Tạm khóa", "destructive"], FORFEITED: ["Đã mất buổi", "outline"], PARTIAL_REFUND: ["Đã học, hoàn một phần", "outline"],
};
/** Where a session's money is. The learner must be able to tell "đã trả" from "gia sư đã nhận". */
export const DELIVERY_STATUS: Record<DeliveryStatus, [string, Tone]> = { PENDING: ["Đang chờ", "warning"], FAILED: ["Gửi lỗi", "destructive"], SENT: ["Đã gửi", "success"] };
export const DELIVERY_ERROR: Record<string, string> = {
  NO_ACCOUNT: "Không còn tài khoản này", NO_EMAIL: "Tài khoản không có email", ACCOUNT_UNAVAILABLE: "Chưa lấy được địa chỉ email",
  SMTP_LOGIN: "Máy chủ thư từ chối đăng nhập", SMTP_REFUSED: "Máy chủ thư không nhận", TOO_LATE: "Buổi học đã bắt đầu, không nhắc nữa", RETURNED: "Email bị trả lại",
};

export const FUND_STATUS: Record<FundStatus, [string, Tone]> = {
  HELD: ["Lumi đang giữ", "info"], LOCKED: ["Tạm khóa", "destructive"], ELIGIBLE: ["Chờ trả gia sư", "warning"], PAYING: ["Đang trả gia sư", "warning"],
  PAID_OUT: ["Đã trả gia sư", "success"], REFUNDING: ["Đang hoàn", "warning"], REFUNDED: ["Đã hoàn", "success"], REVIEW: ["Chưa hoàn được", "destructive"],
};
/** The same places as the tutor sees them. */
export const INCOME_STATUS: Record<FundStatus, [string, Tone]> = {
  ...FUND_STATUS,
  HELD: ["Dự kiến", "info"], ELIGIBLE: ["Chờ kỳ chi", "warning"], PAYING: ["Đang chi", "warning"], PAID_OUT: ["Đã nhận", "success"],
  REFUNDING: ["Hoàn học viên", "outline"], REFUNDED: ["Đã hoàn học viên", "outline"], REVIEW: ["Hoàn học viên", "outline"],
};
export const FUND_KIND: Record<FundKind, string> = { SESSION: "Học phí", TOP_UP: "Thu bù đổi lịch", PENALTY: "Tiền phạt" };
export const CHARGE_KIND: Record<ChargeKind, string> = { PLAN: "Học phí cả kỳ", RENEWAL: "Gia hạn", TOP_UP: "Thu bù đổi lịch", PENALTY: "Tiền phạt" };
export const RECEIPT_STATUS: Record<ReceiptStatus, [string, Tone]> = {
  ALLOCATED: ["Đã ghi nhận", "success"], REFUNDING: ["Đang hoàn", "warning"], REFUNDED: ["Đã hoàn", "outline"], REVIEW: ["Chờ xử lý", "destructive"],
};
export const REFUND_ORDER: Record<OrderStatus, [string, Tone]> = {
  PENDING: ["Chờ gửi lệnh", "warning"], SENT: ["Đang hoàn", "info"], DONE: ["Đã hoàn", "success"], FAILED: ["Bị từ chối", "destructive"],
};
/** Places of the ledger, for an admin. */
export const LEDGER_STATE: Record<LedgerState, string> = {
  EXTERNAL: "Bên ngoài", HELD: "Đang giữ", LOCKED: "Tạm khóa", ELIGIBLE: "Chờ kỳ chi", PAYING: "Đang chi", PAID_OUT: "Đã chi gia sư", FEE: "Phí Lumi",
  REFUNDING: "Đang hoàn", REFUNDED: "Đã hoàn", REVIEW: "Chờ xử lý", RECEIVABLE: "Cần thu lại từ gia sư", LOSS: "Lumi chịu",
};
export const RECONCILE_SOURCE: Record<ReconcileSource, string> = { PARTNER: "Đối tác giả lập", SEPAY: "SePay Sandbox", VNPAY: "VNPAY Sandbox", LEDGER: "Sổ của Lumi" };
export const RECONCILE_STATUS: Record<ReconcileStatus, [string, Tone]> = {
  OK: ["Khớp", "success"], MISMATCH: ["Có sai lệch", "destructive"], FAILED: ["Chưa lấy được dữ liệu", "warning"], SKIPPED: ["Chưa cấu hình", "outline"],
};
export const RECONCILE_KIND: Record<ReconcileKind, string> = {
  MISSING_HERE: "Lumi chưa ghi nhận", MISSING_THERE: "Bên kia không có", AMOUNT: "Lệch số tiền", STATUS: "Lệch kết quả", BALANCE: "Sổ và chi tiết lệch nhau",
};
export const PAYOUT_STATUS: Record<PayoutStatus, [string, Tone]> = {
  PENDING: ["Chờ gửi lệnh", "warning"], SENT: ["Đang chi", "info"], DONE: ["Đã chi", "success"], FAILED: ["Chi lỗi", "destructive"],
};
export const PAYOUT_LINE: Record<PayoutLineResult, [string, Tone]> = {
  PAYOUT: ["Đưa vào lệnh chi", "success"], FEE_ONLY: ["Toàn bộ là phí", "outline"], LOCKED: ["Có vụ việc, hoãn", "destructive"],
  CHANGED: ["Đã đổi kết quả, hoãn", "warning"], NO_ACCOUNT: ["Thiếu tài khoản nhận", "warning"],
};
/** A line has no result between the closing on the 8th and payday. */
export const payoutLine = (result: PayoutLineResult | null): [string, Tone] => result ? PAYOUT_LINE[result] : ["Chờ chi", "warning"];
export const RECOVERY_STATUS: Record<RecoveryView["recovery"]["status"], [string, Tone]> = {
  DUE: ["Chưa xử lý", "warning"], RECOVERED: ["Đã thu đủ", "success"], HARD_TO_RECOVER: ["Khó thu hồi", "destructive"], SETTLED: ["Đã trả gia sư", "success"],
};
export const RANK_LABEL = ["", "Hạng 1 · Cơ bản", "Hạng 2 · Kinh nghiệm", "Hạng 3 · Chuyên gia"];
export const RANK_FLAG: Record<RankFlag, [string, Tone]> = {
  OK: ["Ổn định", "outline"], ELIGIBLE_UP: ["Đủ điều kiện lên Hạng", "success"], MUST_REVIEW: ["Mất điều kiện giữ Hạng", "destructive"],
};
export const FRAUD_KIND: Record<FraudFlag["kind"], string> = {
  SHARED_PHONE: "Dùng chung số điện thoại", SHARED_ACCOUNT: "Dùng chung tài khoản nhận tiền", DENSE_RENEWALS: "Gia hạn dày bất thường", MANUAL: "Admin ghi nhận",
};
export const FRAUD_STATUS: Record<FraudStatus, [string, Tone]> = { REVIEWING: ["Đang xác minh", "warning"], CONFIRMED: ["Đã xác nhận gian lận", "destructive"], DISMISSED: ["Đã gỡ", "outline"] };
export const EXP_TYPE: Record<ExpEntry["type"], string> = {
  INITIAL: "Khởi tạo Hạng 2 đầu vào", SESSION_ON_TIME: "Buổi dạy đúng giờ", PERIOD_COMPLETED: "Kỳ hoàn tất nghĩa vụ",
  RENEWAL: "Gia hạn hợp lệ", PENALTY: "Phạt sau xác minh",
};
/** Rank completion rate; P12: no sample shows "chưa có dữ liệu". */
export const fmtRate = (rate: number | null | undefined) => (rate == null ? "Chưa có dữ liệu" : `${Math.round(rate * 1000) / 10}%`);
export const CASE_STATUS: Record<CaseInfo["status"], [string, Tone]> = {
  OPEN: ["Đang xử lý", "warning"], DECIDED: ["Đã kết luận", "outline"], APPEALED: ["Đang kháng nghị", "destructive"],
};
export const CASE_KIND: Record<CaseInfo["kind"], string> = { DISPUTE: "Phản đối buổi học", TUTOR_ABSENT: "Gia sư không dạy", MAKEUP: "Quá hạn chưa xếp bù", PLACE: "Vấn đề về địa điểm học", SHORT: "Buổi học thiếu giờ" };
/** What became of the notice a case waits for. */
export const NOTICE_STATE: Record<NoticeState, string> = {
  WAITING: "đang gửi thông báo cho gia sư", DELIVERED: "gia sư đã được báo", FAILED: "chưa gửi được thông báo cho gia sư", RETURNED: "email gửi gia sư bị trả lại",
};
export const CHECK_REASON: Record<CheckReason, string> = {
  NO_REPORT: "Buổi chưa có báo cáo", ODD_TIME: "Giờ dạy ghi nhận bất thường, chưa được giải thích", NO_CONTACT_LOG: "Báo vắng không ghi cách liên hệ học viên",
  NOTICE_FAILED: "Chưa gửi được thông báo cho học viên", EMAIL_RETURNED: "Email gửi học viên bị trả lại",
};
export const OUTCOME_LABEL: Record<CaseOutcome, string> = {
  TUTOR_FAULT: "Lỗi gia sư", TUTOR_SHORT: "Thiếu giờ do gia sư (hoàn một phần)", LEARNER_WRONG: "Người thuê khiếu nại sai", NO_FAULT: "Không lỗi bên nào",
};
export const STRIKE_LABEL: Record<Strike["kind"], string> = { SELF_CANCEL: "Tự ý hủy", NO_SHOW: "Vắng không báo", FALSE_COMPLAINT: "Khiếu nại sai" };
export const PROMISE_STATUS: Record<MinutePromise["status"], [string, Tone]> = {
  PROPOSED: ["Chờ học viên trả lời", "warning"], AGREED: ["Đã hẹn", "info"], DECLINED: ["Không đồng ý", "outline"], WITHDRAWN: ["Đã thay", "outline"],
  DONE: ["Đã bù", "success"], REFUNDED: ["Đã hoàn tiền", "outline"],
};
export const REVIEW_STATUS: Record<ReviewStatus, [string, Tone]> = {
  PENDING: ["Chờ duyệt", "warning"], APPROVED: ["Đã duyệt", "success"], REJECTED: ["Cần sửa", "destructive"],
};
export const EVIDENCE_LABEL: Record<EvidenceKind, string> = { DEGREE: "Bằng cấp / chứng chỉ", EXPERIENCE: "Kinh nghiệm dạy" };
export const TRIAL_STATUS: Record<TrialStatus, [string, Tone]> = {
  REQUESTED: ["Chờ gia sư trả lời", "warning"], ACCEPTED: ["Đã hẹn", "info"], DECLINED: ["Gia sư từ chối", "outline"], CANCELLED: ["Đã hủy", "outline"],
  EXPIRED: ["Hết hạn trả lời", "outline"], DONE: ["Đã xong", "success"],
};
export const TRIAL_BARRED: Record<NonNullable<TrialOffer["barredBy"]>, string> = {
  ALREADY_LEARNING: "Bạn đã học chính thức với gia sư này nên không cần học thử.", TRIAL_USED: "Bạn đã dùng lượt học thử với gia sư này.",
  TRIAL_LIMIT: "Bạn đã dùng đủ 3 lượt học thử trong 30 ngày.",
};
export const PARTY_LABEL = { LEARNER: "Học sinh", TUTOR: "Gia sư" } as const;
/** Periods that are over normally: contact stays visible, the learner may review within 14 days. */
export const CLOSED_PLAN: PlanStatus[] = ["HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN"];

// ---- P16 / P18 ----
export const EXAM_KIND: Record<ExamKind, string> = {
  PLACEMENT: "Đầu kỳ", PERIODIC: "Định kỳ", MIDTERM: "Giữa kỳ", FINAL: "Cuối kỳ", CUSTOM: "Tùy chọn",
};
export const EXAM_STATE: Record<ExamState, [string, Tone]> = {
  SCHEDULED: ["Chưa mở", "secondary"], OPEN: ["Chưa làm", "secondary"], IN_PROGRESS: ["Đang làm", "info"], GRADING: ["Chờ chấm tự luận", "warning"], SUBMITTED: ["Đã nộp", "success"],
  MISSED: ["Quá hạn, chưa làm", "destructive"], CANCELLED: ["Đã thu hồi", "outline"],
};
/** What the server's comparison rules say about a topic or a whole exam. */
export const TREND: Record<Trend, string> = {
  IMPROVED: "Tiến bộ", DECLINED: "Giảm", UNCLEAR: "Chưa rõ thay đổi", NOT_ENOUGH_DATA: "Chưa đủ dữ liệu", NOT_COMPARABLE: "Không so được",
};
export const REPORT_STATUS: Record<LearningReport["status"], [string, Tone]> = { DRAFT: ["Bản nháp", "outline"], PUBLISHED: ["Đã công bố", "success"] };
/** In the order they are read. */
export const REPORT_SECTION: Record<ReportSection, string> = {
  SUMMARY: "Nhận xét chung", STRENGTHS: "Điểm mạnh", WEAKNESSES: "Cần ôn", ADVICE: "Việc nên làm", NOTE: "Ghi chú",
};
export const ANSWER_POLICY: Record<AnswerPolicy, string> = { AFTER_SUBMIT: "Ngay khi làm xong", AFTER_DUE: "Sau hạn nộp", WHEN_RELEASED: "Khi tôi mở" };
export const OFFICIAL_RULE: Record<OfficialRule, string> = { BEST: "Lượt cao nhất", LATEST: "Lượt mới nhất", FIRST: "Lượt đầu" };
export const VERSION_REASON: Record<DraftVersion["reason"], string> = {
  MANUAL: "Bạn tự lưu", BEFORE_AI: "Trước khi dùng đề xuất của AI", BEFORE_RESTORE: "Trước khi quay lại bản cũ", BEFORE_IMPORT: "Trước khi sửa theo tệp gốc", ASSIGNED: "Bản đã giao",
};
/** What an import leaves to the tutor: what is wrong, and what the button that settles it says. */
export const IMPORT_PROBLEM: Record<ImportProblem, [string, string]> = {
  ANSWER_UNCERTAIN: ["Đáp án chỉ thấy qua chữ nhấn mạnh trong tệp.", "Bỏ qua gợi ý"],
  ANSWER_CONFLICT: ["Tệp ghi hai đáp án khác nhau cho câu này.", "Đáp án đã đúng"],
  ANSWER_MISSING: ["Không tìm thấy đáp án trong tệp.", "Tôi sẽ tự chọn"],
  ANSWER_INCOMPLETE: ["Tệp chỉ ghi đáp án của một số ý.", "Đáp án đã đủ"],
  UNREADABLE: ["Có phần không đọc được. So với bản gốc rồi bổ sung.", "Đã so với bản gốc"],
  HARD_TO_READ: ["Có chữ khó đọc. So với bản gốc.", "Đã so với bản gốc"],
};
export const QUESTION_TYPE: Record<QuestionType, string> = {
  MULTIPLE_CHOICE: "Một đáp án", MULTI_SELECT: "Nhiều đáp án", TRUE_FALSE: "Đúng/Sai", SHORT_ANSWER: "Trả lời ngắn", ESSAY: "Tự luận",
};
export const MARK_RULE: Record<MarkRule, string> = {
  ALL_OR_NOTHING: "đúng hết mới có điểm", PARTIAL: "chấm từng phần", STEPS: "đúng 1, 2, 3, 4 ý được 10%, 25%, 50%, 100% điểm", EQUAL: "mỗi ý đúng được phần điểm bằng nhau",
};
export const OUTCOME: Record<Outcome, [string, Tone]> = {
  RIGHT: ["Đúng", "success"], PARTIAL: ["Đúng một phần", "warning"], WRONG: ["Sai", "destructive"], BLANK: ["Không trả lời", "outline"], WAITING: ["Chờ chấm", "warning"],
};
export const MISTAKE_STATUS: Record<MistakeStatus, [string, Tone]> = {
  UNFIXED: ["Chưa khắc phục", "destructive"], PRACTISING: ["Đang luyện", "info"], MASTERED: ["Đã nắm vững", "success"], WAITING: ["Chờ chấm", "warning"],
};
export const MISTAKE_SOURCE: Record<MistakeSource, string> = { EXAM: "Bài kiểm tra", PRACTICE: "Tự luyện", MOCK_EXAM: "Thi thử", HOMEWORK: "Bài tập", SIMILAR: "Câu tương tự" };
export const DIFFICULTY_LABEL = ["", "Dễ", "Trung bình", "Khó"];
export const QUESTION_STATUS: Record<QuestionStatus, [string, Tone]> = {
  PENDING: ["Chờ duyệt", "warning"], APPROVED: ["Đã duyệt", "success"], REJECTED: ["Bị từ chối", "destructive"],
};
export const TOPIC_STATUS: Record<Topic["status"], [string, Tone]> = { ACTIVE: ["Đang dùng", "success"], HIDDEN: ["Đã ẩn", "outline"] };
export const PRACTICE_MODE: Record<PracticeMode, string> = { PRACTICE: "Luyện tập", MOCK_EXAM: "Thi thử" };
export const PRACTICE_STATUS: Record<PracticeSession["status"], [string, Tone]> = {
  GENERATING: ["Đang tạo đề", "info"], IN_PROGRESS: ["Đang làm", "warning"], DONE: ["Đã xong", "success"], FAILED: ["Không tạo được", "destructive"],
};
/** School grades of each level. */
export const GRADES: Record<string, number[]> = { TIEU_HOC: [1, 2, 3, 4, 5], THCS: [6, 7, 8, 9], THPT: [10, 11, 12], LUYEN_THI: [12] };
export const QUESTION_ORIGIN: Record<string, string> = { MANUAL: "Admin soạn", IMPORT: "Nhập CSV", TUTOR: "Gia sư", AI: "AI nháp" };
export const TICKET_CATEGORY: Record<TicketCategory, string> = {
  ACCOUNT: "Tài khoản và đăng nhập", PROFILE: "Hồ sơ cá nhân", TUTOR_APPROVAL: "Đăng ký và xét duyệt gia sư", TUTOR_BOOKING: "Tìm kiếm và đặt gia sư",
  STUDY_PLAN: "Kế hoạch học tập", SCHEDULE: "Lịch học và đổi lịch", CANCEL: "Hủy buổi học", ABSENCE: "Gia sư hoặc học sinh vắng mặt", EXAM: "Bài kiểm tra và khảo thí",
  PAYMENT: "Thanh toán", REFUND: "Hoàn tiền", PAYOUT: "Thu nhập và rút tiền của gia sư", PLATFORM_FEE: "Phí nền tảng", RANK_EXP: "Hạng, EXP và đánh giá",
  DISPUTE: "Khiếu nại và tranh chấp", VIOLATION: "Báo cáo hành vi vi phạm", AI: "Chức năng AI", TECHNICAL: "Lỗi kỹ thuật", OTHER: "Góp ý và vấn đề khác",
  TUTOR: "Gia sư (nhóm cũ)", FEEDBACK: "Góp ý (nhóm cũ)",
};
export const TICKET_STATUS: Record<TicketStatus, [string, Tone]> = {
  NEW: ["Chờ tiếp nhận", "warning"], IN_PROGRESS: ["Đang xử lý", "info"], WAITING_USER: ["Chờ người dùng phản hồi", "warning"],
  WAITING_ADMIN: ["Chờ Admin xử lý", "warning"], RESOLVED: ["Đã giải quyết", "success"], CLOSED: ["Đã đóng", "outline"],
};
/** The same status said to the author of the request. */
export const MY_TICKET_STATUS: Record<TicketStatus, [string, Tone]> = { ...TICKET_STATUS, WAITING_USER: ["Chờ bạn phản hồi", "warning"] };
export const TICKET_PRIORITY: Record<TicketPriority, [string, Tone]> = { NORMAL: ["Thường", "outline"], HIGH: ["Cao", "warning"], URGENT: ["Khẩn cấp", "destructive"] };
export const FAQ_STATUS: Record<FaqStatus, [string, Tone]> = { DRAFT: ["Bản nháp", "warning"], PUBLISHED: ["Đã xuất bản", "success"], HIDDEN: ["Đã ẩn", "outline"] };
export const LOOKUP_SECTION: Record<LookupSection, string> = {
  ACCOUNT: "Tài khoản", TUTOR: "Hồ sơ gia sư", PLANS: "Kế hoạch và buổi học", PAYMENTS: "Thanh toán", PAYOUTS: "Chi trả gia sư",
};
export const CHANNEL_LABEL: Record<Channel, string> = { PHONE: "Gọi điện", MESSAGE: "Nhắn tin", EMAIL: "Email", OTHER: "Khác" };
export const PROPOSAL_STATUS: Record<StrikeProposal["status"], [string, Tone]> = {
  PENDING: ["Chờ admin duyệt", "warning"], APPROVED: ["Đã duyệt", "success"], REJECTED: ["Bị từ chối", "outline"],
};
/** Plans past the request stage: exams, gradebook and support tickets can refer to them. */
export const STARTED_PLAN: PlanStatus[] = ["CONFIRMED", "HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN", "HET_KY_CON_NGHIA_VU"];
/** Care staff see accounts by the last 8 characters of the id (care-service returns no names; demo ids share their prefix). */
export const shortId = (id: string) => id.slice(-8);

// ---- P17 ----
export const AI_PROVIDER: Record<AiProvider, string> = {
  OPENAI: "OpenAI", GEMINI: "Google Gemini", CLAUDE: "Anthropic Claude", MOCK: "Mock (không gọi mạng)",
};
export const AI_FEATURE: Record<AiFeature, string> = {
  CHAT: "Hỏi đáp", GENERATE: "Tạo đề", EDIT: "Sửa đề", REVIEW: "Rà soát đề", REPORT: "Báo cáo", PRACTICE: "Tự luyện", EXPLAIN: "Hỏi thêm, giải thích",
  MATERIAL: "Soạn học liệu", TEST: "Thử prompt", SUPPORT_REPLY: "CSKH: soạn trả lời", SUPPORT_SUMMARY: "CSKH: tóm tắt", SUPPORT_TRIAGE: "CSKH: gợi ý phân loại", SUPPORT_FAQ: "CSKH: nháp FAQ",
};
export const AI_MINORS_RULE: Record<AiMinorsRule, string> = {
  NOT_ALLOWED: "Không cho người dưới 18 tuổi dùng", GUARDIAN_CONSENT: "Cần cha mẹ hoặc người giám hộ đồng ý", SAFEGUARDS: "Cần biện pháp bảo vệ người dưới 18 tuổi",
  NONE: "Không có điều kiện về tuổi",
};
export const AI_PROMPT_STATUS: Record<AiPrompt["status"], [string, Tone]> = {
  DRAFT: ["Nháp", "warning"], ACTIVE: ["Đang dùng", "success"], ARCHIVED: ["Đã thay", "outline"],
};
export const AI_TASK_KIND: Record<AiTaskKind, string> = {
  GENERATE: "Tạo câu mới", ADD: "Thêm câu", REPLACE: "Thay câu", ADJUST: "Chỉnh câu", DISTRACTORS: "Đáp án nhiễu", EXPLANATION: "Lời giải", METADATA: "Chủ đề, độ khó", TOTAL: "Tất cả",
};
export const AI_STATUS: Record<AiCallStatus, string> = { OK: "Thành công", ERROR: "Lỗi", INVALID: "Sai định dạng", BLOCKED: "Bị chặn" };

export const ITEM_KIND: Record<ItemKind, string> = { DOC: "Tài liệu", LINK: "Liên kết", LESSON: "Giáo án", HOMEWORK: "Bài tập mẫu" };

export const ANSWER_MODE: Record<AnswerMode, string> = { BOTH: "Viết trực tiếp và gửi ảnh, tệp", TEXT: "Viết trực tiếp", FILE: "Gửi ảnh hoặc tệp", CONFIRM: "Chỉ xác nhận đã làm xong" };
export const HOMEWORK_GRADING: Record<HomeworkGrading, string> = { OVERALL: "Một điểm cho cả bài", PER_QUESTION: "Điểm từng câu", COMMENT: "Chỉ nhận xét" };
export const SOLUTION_POLICY: Record<SolutionPolicy, string> = { WITH_RESULT: "Khi trả bài và hết lượt nộp", AFTER_DUE: "Sau khi hết hạn nộp", MANUAL: "Khi tôi bấm mở" };
export const HOMEWORK_STATUS: Record<HomeworkStatus, [string, Tone]> = {
  DRAFT: ["Bản nháp", "outline"], SCHEDULED: ["Hẹn giờ giao", "warning"], OPEN: ["Đang nhận bài", "info"], CLOSED: ["Đã đóng", "secondary"], ARCHIVED: ["Lưu trữ", "outline"], CANCELLED: ["Đã hủy", "outline"],
};
/** How far the learner is, in the words both sides see. */
export const HOMEWORK_PROGRESS: Record<HomeworkProgress, [string, Tone]> = {
  NOT_STARTED: ["Chưa làm", "outline"], IN_PROGRESS: ["Đang làm", "info"], SUBMITTED: ["Đã nộp", "info"], GRADING: ["Đang chấm", "info"], REDO: ["Cần làm lại", "warning"], GRADED: ["Đã chấm", "success"], DONE: ["Hoàn thành", "success"],
  CANCELLED: ["Đã hủy", "outline"],
};
export const SUBMISSION_STATE: Record<SubmissionState, [string, Tone]> = {
  SUBMITTED: ["Chờ chấm", "warning"], REPLACED: ["Đã nộp lại", "outline"], GRADING: ["Đang chấm", "info"], REDO: ["Đã yêu cầu sửa", "warning"], RETURNED: ["Đã trả", "success"],
};
/** What the tutor reads about an attempt, without a judgement. */
export const WATCH_KIND: Record<WatchKind, string> = {
  HIDDEN: "Rời trang làm bài", SHOWN: "Trở lại trang làm bài", FULLSCREEN_LEFT: "Thoát toàn màn hình", OFFLINE: "Mất kết nối", ONLINE: "Có kết nối lại",
};
