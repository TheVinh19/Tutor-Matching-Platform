package vn.giasu.notification.delivery;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which notices also go out by email, and what the email says. Only those with a deadline, a lesson time or money do (P04, P11, P14).
 * An email leaves Lumi, so it never repeats what a person typed, an address or a phone number: it says what happened and links to the
 * page, which checks who is reading.
 */
final class EmailText {
    /** The body is written by Lumi from start to end, so the email repeats it. */
    private static final Set<String> WHOLE = Set.of(
            "SESSION_REMINDER", "SESSION_COMPLETED", "SESSION_CHECKED", "MINUTES_PROMISED", "SESSION_RESCHEDULED", "SESSION_RESCHEDULE_OFFER", "SESSION_LOCKED", "MEET_LINK_CHANGED",
            "MAKEUP_NEEDED", "MAKEUP_REMINDER", "PENALTY_PAID", "PENALTY_REMINDER", "CASE_OPENED",
            "PLAN_REQUESTED", "PLAN_PROPOSED", "PLAN_CONFIRMED", "PLAN_CONFIRM_FAILED", "PLAN_CANCELLED", "PLAN_RENEWAL_REMINDER",
            "PLAN_COMPLETED", "PLAN_OPEN_OBLIGATION",
            "SLOT_CHANGE_REQUESTED", "SLOT_CHANGE_ACCEPTED", "SLOT_CHANGE_PAYMENT", "SLOT_CHANGE_FAILED", "SLOT_CHANGE_EXPIRED", "SLOT_CHANGE_CANCELLED",
            "PLACE_CHANGE_REQUESTED", "PLACE_CHANGE_ACCEPTED", "PLACE_CHANGE_EXPIRED",
            "PAYMENT_RECEIVED", "PAYMENT_REFUNDING", "PAYMENT_REFUNDED", "REFUND_FAILED",
            "TRIAL_REQUESTED", "TRIAL_ACCEPTED", "TRIAL_DECLINED", "TRIAL_CANCELLED", "TRIAL_EXPIRED", "TRIAL_REMINDER", "TRIAL_LINK_CHANGED",
            "SESSION_NOT_STARTED", "SESSION_NOT_ENDED",
            "TUTOR_BLOCKED", "TUTOR_UNBLOCKED", "PAYOUT_ACCOUNT_NEEDED", "PAYOUT_DONE", "PAYOUT_RECOVERY");

    /** The body holds something typed by a person or private: the email says this instead. */
    private static final Map<String, String> INSTEAD = Map.ofEntries(
            Map.entry("SESSION_CANCEL_REPORTED", "Buổi học này cần xếp lịch khác."),
            Map.entry("SESSION_CANCELLED", "Buổi học không diễn ra nữa."),
            Map.entry("SESSION_FORFEITED", "Buổi học này không được học bù."),
            Map.entry("SESSION_LEARNER_ABSENT", "Nếu không đúng, bạn có 24 giờ để phản đối."),
            Map.entry("SESSION_TUTOR_ABSENT", "Vụ việc đã được mở, bạn có 72 giờ để nộp bằng chứng."),
            Map.entry("SESSION_DISPUTED", "Vụ việc đã được mở, bạn có 72 giờ để nộp bằng chứng."),
            Map.entry("SESSION_RESCHEDULE_DECLINED", "Hãy gửi khoảng thời gian khác."),
            Map.entry("CASE_APPEALED", "Vụ việc được xem xét lại."),
            Map.entry("CASE_DECIDED", "Xem kết luận và hạn kháng nghị trong trang vụ việc."),
            Map.entry("PLAN_REJECTED", "Bạn có thể gửi yêu cầu cho gia sư khác."),
            Map.entry("SLOT_CHANGE_DECLINED", "Lịch cũ giữ nguyên."),
            Map.entry("PLACE_CHANGE_DECLINED", "Các buổi vẫn học ở nơi cũ."),
            Map.entry("HOMEWORK_ASSIGNED", "Gia sư vừa giao một bài tập. Xem đề và hạn nộp trong Lumi."),
            Map.entry("HOMEWORK_DUE_SOON", "Một bài tập sắp đến hạn nộp."),
            Map.entry("HOMEWORK_CANCELLED", "Một bài tập đã được hủy, bạn không cần nộp nữa."),
            Map.entry("HOMEWORK_RETURNED", "Gia sư đã trả bài. Xem kết quả và nhận xét trong Lumi."),
            Map.entry("HOMEWORK_REDO", "Gia sư muốn bạn sửa và nộp lại một bài tập."),
            Map.entry("LEARNER_STRIKE", "Xem lý do và số lần vi phạm trong tài khoản của bạn."),
            Map.entry("REFUND_ACCOUNT_CHANGED", "Nếu không phải bạn đổi, hãy đổi mật khẩu và liên hệ Hỗ trợ ngay."));

    private EmailText() {}

    static boolean wanted(String type) { return WHOLE.contains(type) || INSTEAD.containsKey(type); }

    static String of(String type, String title, String body, String url, String helpUrl) {
        return title + "\n\n" + INSTEAD.getOrDefault(type, body) + "\n\nXem chi tiết: " + url + "\nLiên hệ hỗ trợ: " + helpUrl
                + "\n\nLumi gửi thư này tự động, vui lòng không trả lời.";
    }

    /** The page the notice is about, for this role. The web asks for a login first and comes back to it. */
    static String path(String role, String refType, UUID refId) {
        String base = "TUTOR".equals(role) ? "/tutor" : "/learner";
        return switch (refType == null ? "" : refType) {
            case "SESSION" -> base + "/sessions/" + refId;
            case "TRIAL" -> base + "/trials/" + refId;
            case "PLAN" -> base + "/plans/" + refId;
            case "MATERIAL" -> base + "/plans/" + refId + "?tab=tai-lieu";
            case "HOMEWORK" -> base + "/homework/" + refId;
            case "CASE" -> base + "/cases/" + refId;
            case "INCOME" -> base + "/income";
            case "PROFILE" -> base + "/profile";
            default -> base + "/notifications";
        };
    }
}
