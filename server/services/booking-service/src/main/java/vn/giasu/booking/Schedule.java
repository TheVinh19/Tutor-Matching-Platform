package vn.giasu.booking;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import vn.giasu.common.time.AppTime;

/** Fixed schedule rules from the requirements (CA, DK, P02/P04/P08). Times are Vietnam local; DB stores timestamptz. */
public final class Schedule {
    private Schedule() {}

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final LocalTime DAY_START = LocalTime.of(8, 0);
    public static final LocalTime DAY_END = LocalTime.of(22, 0);
    public static final Duration SESSION_LENGTH = Duration.ofMinutes(120);
    /** Minimum gap between two sessions of the same tutor. */
    public static final Duration GAP = Duration.ofMinutes(60);
    public static final Duration HOLD = Duration.ofHours(24);
    /** A proposal must be confirmed at least this long before its first session. */
    public static final Duration CUTOFF_BEFORE_FIRST = Duration.ofHours(12);
    public static final Duration CONFIRM_WINDOW = Duration.ofHours(24);
    /** P14: what the tutor has to answer a case with evidence. */
    public static final Duration EVIDENCE_WINDOW = Duration.ofHours(72);
    /** The tutor's cancel report waits this long (or until the session start) for a new time, then the session is cancelled. */
    public static final Duration CANCEL_REPORT_WINDOW = Duration.ofHours(24);
    /** The learner calls a session off without a penalty this long before it starts, at most FREE_CANCELS times per session. */
    public static final Duration EARLY_CANCEL = Duration.ofHours(12);
    public static final int FREE_CANCELS = 2;
    /** Days to pay the penalty; in the last days of a period also the days to pick the makeup, which then runs this long after it. */
    public static final int PENALTY_DAYS = 7;
    /** What the learner always has left after a penalty payment or a decided case. */
    public static final Duration LAST_CHANCE = Duration.ofHours(24);
    /** Either side may say they are ready this early. */
    public static final Duration READY_EARLY = Duration.ofMinutes(60);
    /** The tutor may press "start" this early, and either side may say they are present. */
    public static final Duration START_EARLY = Duration.ofMinutes(15);
    /** Starting later than this after the planned start is recorded as late. */
    public static final Duration LATE_GRACE = Duration.ofMinutes(10);
    /** Absence of the other party can be reported this long after the planned start (P11). */
    public static final Duration ABSENT_WAIT = Duration.ofMinutes(15);
    /** The learner is reminded to renew this many days before the period ends (P12). */
    public static final int RENEWAL_REMINDER_DAYS = 14;
    /** A weekly slot change request waits this long (or until the first affected session) for the other party. */
    public static final Duration SLOT_CHANGE_WINDOW = Duration.ofHours(24);
    public static final int DEFAULT_WEEKS = 4;
    /** A period has at least 28 days (DK01, NT03). */
    public static final int MIN_WEEKS = 4;
    public static final int MAX_WEEKS = 26;

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(ZONE);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** A time as people read it in a notification: Vietnam time, "13:40 29/12/2026". */
    public static String text(OffsetDateTime t) { return DATE_TIME.format(t); }

    public static String text(LocalDate d) { return DATE.format(d); }

    public static LocalDate today() { return LocalDate.now(AppTime.clock(ZONE)); }
}
