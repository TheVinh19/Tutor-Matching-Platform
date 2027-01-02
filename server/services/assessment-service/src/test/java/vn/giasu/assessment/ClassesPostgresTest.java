package vn.giasu.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.BookingClient.ClassView;
import vn.giasu.assessment.classes.SessionPhase;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;

class ClassesPostgresTest extends CourseworkPostgresTest {
    @Autowired List<DemoJob> jobs;
    @Autowired JsonMapper json;
    private final UUID tutor = UUID.randomUUID();

    private Object events() { return jobs.stream().filter(j -> j.getClass().getName().contains("ClassEvents")).findFirst().orElseThrow(); }

    private String event(UUID id, UUID plan) {
        return json.writeValueAsString(Map.of("eventId", id, "type", "ClassChanged", "occurredAt", "2027-01-02T00:00:00Z", "payload", Map.of("planId", plan)));
    }

    private void on(String body) { ReflectionTestUtils.invokeMethod(events(), "on", body); }

    @Test
    void repeated_and_reordered_events_end_with_the_newest_state() {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        UUID first = UUID.randomUUID();
        on(event(first, c.plan()));
        assertEquals(SessionPhase.AHEAD, classes.lesson(session).orElseThrow().phase());
        OffsetDateTime later = OffsetDateTime.now().plusDays(9);
        lesson(c, session, "MAKEUP_PENDING", later);
        on(event(UUID.randomUUID(), c.plan()));
        on(event(first, c.plan()));
        assertEquals(SessionPhase.PAUSED, classes.lesson(session).orElseThrow().phase());
        assertEquals(later.toInstant().toEpochMilli(), classes.lesson(session).orElseThrow().startAt().toInstant().toEpochMilli());
    }

    @Test
    void a_plan_that_was_never_paid_is_not_a_class() {
        Course c = course(tutor);
        period(c, "PENDING_PAYMENT");
        told(c);
        assertTrue(classes.period(c.plan()).isEmpty());
    }

    @Test
    void another_tutor_gets_404() {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        assertThrows(ApiException.class, () -> classes.ofTutor(c.plan(), UUID.randomUUID()));
        assertThrows(ApiException.class, () -> classes.lessonOfTutor(session, UUID.randomUUID()));
    }

    @Test
    void two_refreshes_at_once_keep_the_later_state() throws Exception {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        ClassView old = view(c);
        lesson(c, session, "CANCELLED", OffsetDateTime.now());
        ClassView now = view(c);
        CountDownLatch asked = new CountDownLatch(1);
        // The first one got the old answer and is slow to store it.
        doAnswer(i -> {
            if (asked.getCount() == 0) return Optional.of(now);
            asked.countDown();
            Thread.sleep(400);
            return Optional.of(old);
        }).when(booking).classView(c.plan());
        CompletableFuture<Void> slow = CompletableFuture.runAsync(() -> told(c));
        assertTrue(asked.await(5, TimeUnit.SECONDS));
        told(c);
        slow.join();
        assertEquals(SessionPhase.STOPPED, classes.lesson(session).orElseThrow().phase());
    }

    @Test
    void a_lost_event_is_repaired() {
        Course c = course(tutor);
        told(c);
        Course next = course(tutor, c.learner(), c.course());
        assertTrue(classes.period(next.plan()).isEmpty());
        ((DemoJob) events()).afterJump();
        assertEquals(2, classes.ofCourse(c.course()).size());
    }

    @Test
    void a_class_booking_forgot_is_stopped() {
        Course c = course(tutor);
        UUID session = lesson(c, 24);
        told(c);
        forgets(c);
        told(c);
        assertEquals("GONE", classes.period(c.plan()).orElseThrow().status());
        assertEquals(SessionPhase.STOPPED, classes.lesson(session).orElseThrow().phase());
    }

    @Test
    void booking_that_does_not_answer_is_asked_again() throws Exception {
        Course c = course(tutor);
        isDown(c);
        UUID event = UUID.randomUUID();
        // EventRetry skips an ApiException, so it must be something else.
        assertThrows(IllegalStateException.class, () -> on(event(event, c.plan())));
        period(c, "CONFIRMED");
        on(event(event, c.plan()));
        assertTrue(classes.period(c.plan()).isPresent());
        assertTrue(Class.forName("vn.giasu.assessment.classes.ClassEvents").getMethod("on", String.class).isAnnotationPresent(KafkaListener.class));
    }
}
