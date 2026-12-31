package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockingDetails;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The times booking writes into notifications. What people typed into them (a reason) may hold any date and is not judged. */
class NoticeTextTest {
    /** An ISO date, which a raw timestamp also starts with, or a time with seconds. */
    private static final Pattern RAW = Pattern.compile("\\d{4}-\\d{2}-\\d{2}|\\d{2}:\\d{2}:\\d{2}");
    /** A phone number, or a street address or its details as the tests of this module write them. */
    private static final Pattern PRIVATE = Pattern.compile("(?<!\\d)0\\d{9}(?!\\d)|Láng Hạ|cổng xanh|Tràng Thi");
    private static final String SESSION = "Buổi \\d{2}:\\d{2} \\d{2}/\\d{2}/\\d{4}";
    /** The bodies with typed text, as ".*"; the rest has to match. Every other type is booking's own text from start to end. */
    private static final Map<String, String> TYPED = Map.ofEntries(
            Map.entry("SESSION_CANCEL_REPORTED", SESSION + "( cần xếp bù)?: .*"),
            Map.entry("SESSION_LEARNER_ABSENT", SESSION + ": .*\\. Bạn có 24 giờ để phản đối\\."),
            Map.entry("SESSION_TUTOR_ABSENT", SESSION + ": .*"),
            Map.entry("SESSION_CANCELLED", SESSION + " đã hủy: .*"),
            Map.entry("SESSION_FORFEITED", SESSION + "(: .*| không học bù; bạn được trả như buổi học viên vắng\\.)"),
            Map.entry("LEARNER_STRIKE", ".*"), // the time in a proposed no-show is checked in MakeupPostgresTest
            Map.entry("PLAN_REJECTED", ".*"), Map.entry("SLOT_CHANGE_DECLINED", ".*"), Map.entry("SESSION_RESCHEDULE_DECLINED", ".*"),
            Map.entry("SESSION_DISPUTED", ".*"), Map.entry("CASE_APPEALED", ".*"), Map.entry("CASE_DECIDED", ".*"));

    /** Call it after each test: everything sent in it reads well. */
    static void check(Notifier notifier) {
        assertEquals(List.of(), mockingDetails(notifier).getInvocations().stream().filter(i -> i.getMethod().getName().equals("send"))
                .map(i -> java.util.Arrays.stream(i.getArguments()).filter(a -> a == null || a instanceof String).toList()).filter(a -> a.getFirst() != null)
                .filter(a -> !readable((String) a.get(0), (String) a.get(1), (String) a.get(2))).map(a -> a.get(0) + ": " + a.get(2)).toList());
    }

    static boolean readable(String type, String title, String body) {
        String typed = TYPED.get(type);
        return !RAW.matcher(title).find() && !PRIVATE.matcher(title).find() && (typed != null || !PRIVATE.matcher(body).find()) && (typed == null ? !RAW.matcher(body).find() : Pattern.compile(typed, Pattern.DOTALL).matcher(body).matches());
    }

    /** What a notification should show, worked out without Schedule.text(). */
    static String shown(OffsetDateTime t) { return "%1$tH:%1$tM %1$td/%1$tm/%1$tY".formatted(t.atZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh"))); }

    static String shown(LocalDate d) { return "%1$td/%1$tm/%1$tY".formatted(d); }

    /** The email leaves out the bodies in TYPED (EmailText.INSTEAD of notification-service); every other one must be fit to send as it is. */
    @Test
    void privateDetailsAreFound() {
        for (String text : List.of("Gọi 0912345678.", "Học tại 12 ngõ 5 Láng Hạ.")) {
            assertFalse(readable("PLAN_PROPOSED", "Gia sư đã gửi kế hoạch học", text), text);
            assertFalse(readable("CASE_DECIDED", text, "x"), text);
        }
        assertTrue(readable("SESSION_REMINDER", "Còn 60 phút tới buổi học", "Buổi học bắt đầu lúc 13:40 29/12/2026, học trực tiếp tại Phường Láng."));
    }

    @Test
    void rawTimesFromBookingAreFoundAndTypedOnesAreNot() {
        assertTrue(readable("PLAN_PROPOSED", "Gia sư đã gửi kế hoạch học", "8 buổi, cần xác nhận trước 13:40 29/12/2026."));
        for (String raw : List.of("2026-12-29T13:40:20.499048708", "2026-12-29 13:40", "2026-12-29", "13:40:20 29/12/2026")) {
            assertFalse(readable("PLAN_PROPOSED", "Gia sư đã gửi kế hoạch học", "8 buổi, cần xác nhận trước " + raw + "."), raw);
            assertFalse(readable("SESSION_CANCEL_REPORTED", "Học viên báo hủy buổi học", "Buổi " + raw + " cần xếp bù: Ốm"), raw);
            assertFalse(readable("SESSION_LEARNER_ABSENT", "Gia sư báo bạn vắng buổi học", "Buổi " + raw + ": Gọi 2 lần. Bạn có 24 giờ để phản đối."), raw);
            assertTrue(readable("SESSION_CANCEL_REPORTED", "Học viên báo hủy buổi học", "Buổi 09:00 18/01/2027 cần xếp bù: Tôi có lịch thi " + raw), raw);
            assertTrue(readable("PLAN_REJECTED", "Gia sư từ chối yêu cầu", "Tôi có lịch thi " + raw), raw);
        }
    }
}
