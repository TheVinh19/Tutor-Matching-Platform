package vn.giasu.assessment.classes;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import vn.giasu.assessment.BookingClient;
import vn.giasu.assessment.BookingClient.ClassView;
import vn.giasu.common.web.ApiException;

/** The copy of booking's classes that materials, lesson plans and homework work with. Booking stays the owner; this only reads it again. */
@Component
public class Classes {
    public record Period(UUID planId, UUID courseId, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, LocalDate startDate,
                         LocalDate endDate, OffsetDateTime closedAt) {
        /** New homework, and new materials for the period. */
        public boolean takesNewWork() { return "CONFIRMED".equals(status); }

        public boolean closed() { return !"CONFIRMED".equals(status) && !LEFTOVERS.equals(status); }
    }
    public record Lesson(UUID sessionId, UUID planId, OffsetDateTime startAt, OffsetDateTime endAt, String status, boolean taught) {
        public SessionPhase phase() { return SessionPhase.of(status, taught); }
    }

    /** The period is over but for a makeup or a dispute. */
    private static final String LEFTOVERS = "HET_KY_CON_NGHIA_VU";
    private static final Set<String> AGREED = Set.of("CONFIRMED", LEFTOVERS, "HOAN_TAT_NGHIA_VU", "KET_THUC_CO_HOAN_MOT_PHAN");
    private static final String PERIOD = "SELECT plan_id, course_id, learner_id, tutor_id, subject_code, level_code, status, start_date, end_date, closed_at FROM class_plans";
    private static final String LESSON = "SELECT session_id, plan_id, start_at, end_at, status, taught FROM class_sessions";

    private final JdbcClient jdbc;
    private final BookingClient booking;
    private final TransactionTemplate tx;
    private final ObjectProvider<ClassListener> listeners;

    Classes(JdbcClient jdbc, BookingClient booking, TransactionTemplate tx, ObjectProvider<ClassListener> listeners) {
        this.jdbc = jdbc;
        this.booking = booking;
        this.tx = tx;
        this.listeners = listeners;
    }

    /**
     * Reads the period from booking and stores what it says. The lock is held while booking answers: two at once would otherwise store the older
     * answer last. Never call it while a homework is locked (plan phase 5, lock order). Throws BOOKING_UNAVAILABLE when booking does not answer.
     */
    public void refresh(UUID planId) {
        tx.executeWithoutResult(t -> {
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('class:' || ?, 0))").param(planId.toString()).query((rs, n) -> 0).list();
            Optional<ClassView> view = booking.classView(planId);
            if (view.isEmpty()) {
                if (jdbc.sql("UPDATE class_plans SET status = 'GONE', seen_at = app_now() WHERE plan_id = ?").param(planId).update() == 0) return;
                jdbc.sql("UPDATE class_sessions SET status = 'CANCELLED', taught = false WHERE plan_id = ?").param(planId).update();
            } else if (AGREED.contains(view.get().status())) {
                store(view.get());
            } else {
                return;
            }
            listeners.orderedStream().forEach(l -> l.classChanged(planId));
        });
    }

    /** Every period of the class, also a renewal whose event never came. */
    public void refreshCourse(UUID courseId) {
        List<UUID> plans;
        try {
            plans = booking.chain(courseId).stream().map(BookingClient.PlanSummary::id).toList();
        } catch (ApiException e) {
            if (e.status() != HttpStatus.NOT_FOUND) throw e;
            plans = ofCourse(courseId).stream().map(Period::planId).toList();
        }
        plans.forEach(this::refresh);
    }

    private void store(ClassView v) {
        jdbc.sql("""
                INSERT INTO class_plans (plan_id, course_id, learner_id, tutor_id, subject_code, level_code, status, start_date, end_date, closed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (plan_id) DO UPDATE SET status = excluded.status, start_date = excluded.start_date, end_date = excluded.end_date,
                    closed_at = excluded.closed_at, seen_at = app_now()""")
                .params(v.planId(), v.courseId(), v.learnerId(), v.tutorId(), v.subjectCode(), v.levelCode(), v.status(), v.startDate(), v.endDate(), v.closedAt()).update();
        for (BookingClient.ClassSession s : v.sessions()) {
            jdbc.sql("""
                    INSERT INTO class_sessions (session_id, plan_id, start_at, end_at, status, taught) VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (session_id) DO UPDATE SET start_at = excluded.start_at, end_at = excluded.end_at, status = excluded.status, taught = excluded.taught""")
                    .params(s.id(), v.planId(), s.startAt(), s.endAt(), s.status(), s.taught()).update();
        }
        // A lesson booking does not list any more was let go before it was agreed.
        List<UUID> known = v.sessions().stream().map(BookingClient.ClassSession::id).toList();
        jdbc.sql("UPDATE class_sessions SET status = 'CANCELLED', taught = false WHERE plan_id = :plan" + (known.isEmpty() ? "" : " AND session_id NOT IN (:known)"))
                .param("plan", v.planId()).param("known", known).update();
    }

    /** Asks booking again first, so that it also works before the first event came. */
    public Period fresh(UUID planId, UUID tutor) {
        refresh(planId);
        return ofTutor(planId, tutor);
    }

    public Period ofTutor(UUID planId, UUID tutor) {
        return period(planId).filter(p -> p.tutorId().equals(tutor)).orElseThrow(BookingClient::notFound);
    }

    public Period ofLearner(UUID planId, UUID learner) {
        return period(planId).filter(p -> p.learnerId().equals(learner)).orElseThrow(BookingClient::notFound);
    }

    public Optional<Period> period(UUID planId) { return jdbc.sql(PERIOD + " WHERE plan_id = ?").param(planId).query(Period.class).optional(); }

    /** Oldest first. */
    public List<Period> ofCourse(UUID courseId) {
        return jdbc.sql(PERIOD + " WHERE course_id = ? ORDER BY start_date NULLS LAST, seen_at, plan_id").param(courseId).query(Period.class).list();
    }

    public Optional<Lesson> lesson(UUID sessionId) { return jdbc.sql(LESSON + " WHERE session_id = ?").param(sessionId).query(Lesson.class).optional(); }

    /** The lesson, when it is one of this tutor's. */
    public Lesson lessonOfTutor(UUID sessionId, UUID tutor) {
        Lesson l = lesson(sessionId).orElseThrow(Classes::noLesson);
        if (period(l.planId()).filter(p -> p.tutorId().equals(tutor)).isEmpty()) throw noLesson();
        return l;
    }

    public List<Lesson> lessons(UUID courseId) {
        return jdbc.sql(LESSON + " WHERE plan_id IN (SELECT plan_id FROM class_plans WHERE course_id = ?) ORDER BY start_at, session_id").param(courseId).query(Lesson.class).list();
    }

    /** New materials for the whole class: while one of its periods runs. */
    public boolean courseRuns(UUID courseId) { return ofCourse(courseId).stream().anyMatch(Period::takesNewWork); }

    public static ApiException noLesson() { return new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Không tìm thấy buổi học"); }

    public static ApiException over() { return new ApiException(HttpStatus.CONFLICT, "CLASS_OVER", "Kỳ học này đã kết thúc nên không nhận nội dung mới"); }
}
