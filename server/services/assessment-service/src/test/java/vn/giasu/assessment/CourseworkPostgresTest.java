package vn.giasu.assessment;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import vn.giasu.assessment.BookingClient.ClassSession;
import vn.giasu.assessment.BookingClient.ClassView;
import vn.giasu.assessment.BookingClient.PlanSummary;
import vn.giasu.assessment.classes.Classes;
import vn.giasu.common.web.ApiException;

/** Booking as the coursework tests need it: periods with lessons that can change, and files. */
abstract class CourseworkPostgresTest extends ApiPostgresTest {
    static final String CW = "/api/v1/coursework";
    static final byte[] PDF = "%PDF-1.7 one page".getBytes(StandardCharsets.US_ASCII);

    @Autowired Classes classes;
    private final Map<UUID, ClassView> booked = new LinkedHashMap<>();

    /** One period and what booking would say about it. */
    record Course(UUID plan, UUID course, UUID learner, UUID tutor) {}

    Course course(UUID tutor) { return course(tutor, UUID.randomUUID(), null); }

    Course course(UUID tutor, UUID learner, UUID renews) {
        UUID plan = UUID.randomUUID();
        Course c = new Course(plan, renews == null ? plan : renews, learner, tutor);
        booked.put(plan, new ClassView(plan, c.course(), learner, tutor, "TOAN", "THCS", "CONFIRMED", LocalDate.now().plusMonths(renews == null ? 0 : 1), LocalDate.now().plusMonths(2), null, false, List.of()));
        book(plan);
        return c;
    }

    /** A class in a subject of its own, so its questions are nobody else's. */
    Course course(UUID tutor, String subject) {
        Course c = course(tutor);
        ClassView v = booked.get(c.plan());
        booked.put(c.plan(), new ClassView(v.planId(), v.courseId(), v.learnerId(), v.tutorId(), subject, v.levelCode(), v.status(), v.startDate(), v.endDate(), v.closedAt(), v.caseOpen(), v.sessions()));
        book(c.plan());
        return c;
    }

    /** Adds the lesson, or changes it. */
    UUID lesson(Course c, UUID id, String status, OffsetDateTime start) {
        UUID session = id == null ? UUID.randomUUID() : id;
        ClassView v = booked.get(c.plan());
        List<ClassSession> others = v.sessions().stream().filter(s -> !s.id().equals(session)).toList();
        boolean taught = List.of("COMPLETED_PENDING_CONFIRM", "CONFIRMED", "PARTIAL_REFUND").contains(status);
        OffsetDateTime at = start.truncatedTo(ChronoUnit.MILLIS);
        List<ClassSession> all = new java.util.ArrayList<>(others);
        all.add(new ClassSession(session, at, at.plusHours(2), status, taught));
        booked.put(c.plan(), new ClassView(v.planId(), v.courseId(), v.learnerId(), v.tutorId(), v.subjectCode(), v.levelCode(), v.status(), v.startDate(), v.endDate(), v.closedAt(), v.caseOpen(), all));
        book(c.plan());
        book(c.plan());
        return session;
    }

    UUID lesson(Course c, int inHours) { return lesson(c, null, "SCHEDULED", OffsetDateTime.now().plusHours(inHours)); }

    void period(Course c, String status) {
        ClassView v = booked.get(c.plan());
        OffsetDateTime closed = List.of("CONFIRMED", "HET_KY_CON_NGHIA_VU").contains(status) ? null : OffsetDateTime.now();
        booked.put(c.plan(), new ClassView(v.planId(), v.courseId(), v.learnerId(), v.tutorId(), v.subjectCode(), v.levelCode(), status, v.startDate(), v.endDate(), closed, v.caseOpen(), v.sessions()));
        book(c.plan());
    }

    /** The period ended then, as booking would say. */
    void ended(Course c, OffsetDateTime at, boolean caseOpen) {
        ClassView v = booked.get(c.plan());
        booked.put(c.plan(), new ClassView(v.planId(), v.courseId(), v.learnerId(), v.tutorId(), v.subjectCode(), v.levelCode(), "HOAN_TAT_NGHIA_VU", v.startDate(), v.endDate(), at, caseOpen, v.sessions()));
        book(c.plan());
    }

    /** What the event of booking would do. */
    void told(Course c) { classes.refresh(c.plan()); }

    void forgets(Course c) { when(booking.classView(c.plan())).thenReturn(Optional.empty()); }

    void isDown(Course c) { when(booking.classView(c.plan())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x")); }

    ClassView view(Course c) { return booked.get(c.plan()); }

    private void book(UUID plan) {
        ClassView v = booked.get(plan);
        org.mockito.Mockito.doReturn(Optional.of(v)).when(booking).classView(plan);
        List<PlanSummary> chain = booked.values().stream().filter(p -> p.courseId().equals(v.courseId()))
                .map(p -> new PlanSummary(p.planId(), p.learnerId(), p.tutorId(), p.subjectCode(), p.levelCode(), p.status(), null)).toList();
        chain.forEach(p -> org.mockito.Mockito.doReturn(chain).when(booking).chain(p.id()));
    }

    ResultActions upload(UUID who, String role, UUID clientId, String name, byte[] data) throws Exception {
        return mvc.perform(multipart(CW + "/files").file(new MockMultipartFile("file", name, null, data)).param("clientId", clientId.toString())
                .header("Authorization", "Bearer " + issuer.issue(who, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    String file(UUID who, String role) throws Exception { return read(upload(who, role, UUID.randomUUID(), "bai.pdf", PDF).andExpect(status().isCreated()), "$.id"); }

    /** A PDF in the tutor's library; returns the item. */
    String doc(UUID tutor, String title) throws Exception { return doc(tutor, title, file(tutor, "TUTOR")); }

    String doc(UUID tutor, String title, String file) throws Exception {
        return read(call(post(CW + "/library/items"), tutor, "TUTOR", "{\"id\":\"%s\",\"kind\":\"DOC\",\"title\":\"%s\",\"fileId\":\"%s\"}".formatted(UUID.randomUUID(), title, file))
                .andExpect(status().isCreated()), "$.id");
    }

    /** Notices of this type the account was sent. */
    int notices(UUID to, String type) {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE topic = 'notification.requests' AND event_key = ? AND body::jsonb ->> 'type' = ?").params(to.toString(), type).query(Integer.class).single();
    }
}
