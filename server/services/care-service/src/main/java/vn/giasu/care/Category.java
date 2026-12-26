package vn.giasu.care;

import java.util.EnumSet;
import java.util.Set;

/** What a support request or a FAQ is about. The old codes TUTOR and FEEDBACK only live in old rows. */
public enum Category {
    ACCOUNT, PROFILE, TUTOR_APPROVAL, TUTOR_BOOKING, STUDY_PLAN, SCHEDULE, CANCEL, ABSENCE, EXAM, PAYMENT, REFUND, PAYOUT, PLATFORM_FEE, RANK_EXP,
    DISPUTE, VIOLATION, AI, TECHNICAL, OTHER;

    private static final Set<Category> TUTOR_ONLY = EnumSet.of(PAYOUT, PLATFORM_FEE);
    private static final Set<Category> URGENT_BY_NATURE = EnumSet.of(ABSENCE, PAYMENT, REFUND, DISPUTE, VIOLATION);
    /** FAQ on money, penalties, rank and disputes: only an admin publishes or changes them (D-10). */
    private static final Set<Category> ADMIN_FAQ = EnumSet.of(PAYMENT, REFUND, PAYOUT, PLATFORM_FEE, RANK_EXP, DISPUTE, VIOLATION, CANCEL, ABSENCE);

    public boolean tutorOnly() { return TUTOR_ONLY.contains(this); }
    public String priority() { return URGENT_BY_NATURE.contains(this) ? "HIGH" : "NORMAL"; }
    public boolean adminFaq() { return ADMIN_FAQ.contains(this); }
}
