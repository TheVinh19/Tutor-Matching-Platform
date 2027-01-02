package vn.giasu.assessment.classes;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;

/** Keeps the copy in step with booking: by its events, and every hour for what an event did not bring. */
@Component
class ClassEvents implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(ClassEvents.class);

    private final Classes classes;
    private final ProcessedEvents processed;
    private final JdbcClient jdbc;

    ClassEvents(Classes classes, ProcessedEvents processed, JdbcClient jdbc) {
        this.classes = classes;
        this.processed = processed;
        this.jdbc = jdbc;
    }

    @KafkaListener(topics = "booking.classes")
    @Transactional
    public void on(String body) {
        ProcessedEvents.Event event = processed.parse(body);
        if (!"ClassChanged".equals(event.type()) || !processed.firstTime(event.eventId())) return;
        try {
            classes.refresh(UUID.fromString(event.payload().path("planId").asString()));
        } catch (ApiException e) {
            // EventRetry skips an ApiException for good; this one is worth waiting for.
            if (e.status() == HttpStatus.SERVICE_UNAVAILABLE) throw new IllegalStateException("Booking did not answer", e);
            throw e;
        }
    }

    @Scheduled(fixedDelayString = "${assessment.classes.sync-delay:3600000}", initialDelayString = "${assessment.classes.sync-delay:3600000}")
    void sync() {
        List<UUID> open = jdbc.sql("SELECT DISTINCT course_id FROM class_plans WHERE status IN ('CONFIRMED', 'HET_KY_CON_NGHIA_VU')").query(UUID.class).list();
        for (UUID course : open) {
            try {
                classes.refreshCourse(course);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.warn("Class {} not read again: {}", course, e.toString());
            }
        }
    }

    @Override
    public void runDue() {}

    @Override
    public void afterJump() { sync(); }

    @Override
    public void reset() { sync(); }
}
