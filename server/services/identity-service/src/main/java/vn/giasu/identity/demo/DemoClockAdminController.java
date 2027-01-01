package vn.giasu.identity.demo;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.security.InternalClients;
import vn.giasu.common.time.DemoReset;
import vn.giasu.common.web.ApiException;

/**
 * Admin control of the demo clock (profile demo only). Moves every service with a demo clock forward together, stopping at each
 * service's next deadline so time-driven jobs run in order and at their own time (spec 2026-12-10, mục 8). Forward only.
 */
@RestController
@Profile("demo")
@RequestMapping("/api/v1/identity/admin/demo/clock")
@PreAuthorize("hasRole('ADMIN')")
class DemoClockAdminController {
    record ClockView(Instant now, long shiftSeconds, Instant nextDue) {}
    record JumpRequest(Long advanceMinutes, Instant to) {}
    /** emailsWaiting: refused once by the mail server; what depends on them happens only after they are sent. */
    record JumpResult(Instant now, long shiftSeconds, int steps, long emailsWaiting) {}
    record ShiftRequest(long shiftMillis) {}
    record Backlog(long waiting, long delayed) {}

    private static final int MAX_STEPS = 2000;
    private static final Duration MAX_JUMP = Duration.ofDays(400);
    /** A step runs all jobs due at that time, which can take minutes. */
    private static final Duration RUN_JOBS = Duration.ofMinutes(10);
    /** How long the events of one step may take before the jump stops there. */
    private static final Duration SETTLE = Duration.ofSeconds(60);

    /** Job order at each step: booking first, so services reading its results see them. */
    private final Map<String, RestClient> services = new LinkedHashMap<>();
    private final DataSource dataSource;

    DemoClockAdminController(InternalClients clients, DataSource dataSource,
                             @Value("${BOOKING_SERVICE_URL:http://localhost:8083}") String booking,
                             @Value("${PAYMENT_SERVICE_URL:http://localhost:8084}") String payment,
                             @Value("${TUTOR_SERVICE_URL:http://localhost:8082}") String tutor,
                             @Value("${ASSESSMENT_SERVICE_URL:http://localhost:8086}") String assessment,
                             @Value("${NOTIFICATION_SERVICE_URL:http://localhost:8085}") String notification,
                             @Value("${CARE_SERVICE_URL:http://localhost:8087}") String care) {
        services.put("booking", clients.create(booking + "/api/v1/bookings", RUN_JOBS));
        // Payment right after booking; it also moves the mock partner's clock and resets its data.
        services.put("payment", clients.create(payment + "/api/v1/payments", RUN_JOBS));
        services.put("tutor", clients.create(tutor + "/api/v1/tutors", RUN_JOBS));
        services.put("assessment", clients.create(assessment + "/api/v1/assessments", RUN_JOBS));
        services.put("notification", clients.create(notification + "/api/v1/notifications", RUN_JOBS));
        services.put("care", clients.create(care + "/api/v1/care", RUN_JOBS));
        this.dataSource = dataSource;
    }

    /** Demo time as booking sees it, with the earliest next deadline of any service. */
    @GetMapping
    ClockView view() {
        ClockView booking = clock("booking");
        Instant next = nextDue(booking.now().plus(MAX_JUMP));
        return new ClockView(booking.now(), booking.shiftSeconds(), next.isBefore(booking.now().plus(MAX_JUMP)) ? next : null);
    }

    private ClockView clock(String service) {
        return call(service, c -> c.get().uri("/internal/demo/clock").retrieve().body(ClockView.class));
    }

    /** Earliest pending deadline of any service, or {@code limit} when none comes sooner. */
    private Instant nextDue(Instant limit) {
        Instant next = limit;
        for (String name : services.keySet()) {
            Instant due = clock(name).nextDue();
            if (due != null && due.isBefore(next)) next = due;
        }
        return next;
    }

    @PostMapping
    JumpResult jump(@RequestBody JumpRequest request) {
        Instant current = clock("booking").now();
        Instant target = request.to() != null ? request.to()
                : request.advanceMinutes() != null ? current.plus(Duration.ofMinutes(request.advanceMinutes())) : null;
        if (target == null) throw new ApiException(HttpStatus.BAD_REQUEST, "CLOCK_TARGET_REQUIRED", "Chọn số phút cần tua hoặc thời điểm đích");
        if (!target.isAfter(current)) throw new ApiException(HttpStatus.BAD_REQUEST, "CLOCK_BACKWARD", "Đồng hồ demo chỉ tua tới");
        if (Duration.between(current, target).compareTo(MAX_JUMP) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CLOCK_JUMP_TOO_FAR", "Mỗi lần tua tối đa 400 ngày");
        }
        requireNoOpenSepayInvoice();
        // A deadline may still be on its way: a lesson completed a second ago.
        long emailsWaiting = settle();
        int steps = 0;
        while (true) {
            Instant next = nextDue(target);
            long shiftMillis = Duration.between(Instant.now(), next).toMillis();
            boolean last = !next.isBefore(target);
            services.keySet().forEach(name -> call(name, c -> c.put().uri("/internal/demo/clock").body(new ShiftRequest(shiftMillis))
                    .retrieve().body(ClockView.class)));
            services.keySet().forEach(name -> call(name, c -> c.post().uri("/internal/demo/jobs/run?last={last}", last)
                    .retrieve().body(ClockView.class)));
            emailsWaiting = settle();
            steps++;
            if (last) break;
            if (steps >= MAX_STEPS) {
                throw new ApiException(HttpStatus.CONFLICT, "CLOCK_TOO_MANY_STEPS", "Quá nhiều mốc trong khoảng tua; đồng hồ dừng ở mốc " + next);
            }
        }
        ClockView done = clock("booking");
        return new JumpResult(done.now(), done.shiftSeconds(), steps, emailsWaiting);
    }

    /** Waits until no service has an event to send, to read or an email to try for the first time. Twice in a row: one's last event is another's first. */
    private long settle() {
        long until = System.nanoTime() + SETTLE.toNanos();
        for (int quiet = 0; ; ) {
            List<Backlog> all = services.keySet().stream()
                    .map(name -> call(name, c -> c.post().uri("/internal/demo/settle").retrieve().body(Backlog.class))).toList();
            quiet = all.stream().allMatch(b -> b.waiting() == 0) ? quiet + 1 : 0;
            if (quiet == 2) return all.stream().mapToLong(Backlog::delayed).sum();
            if (System.nanoTime() > until) {
                throw new ApiException(HttpStatus.CONFLICT, "CLOCK_EVENTS_WAITING",
                        "Các dịch vụ chưa xử lý xong sự kiện của mốc hiện tại nên đồng hồ dừng ở đây. Thử tua lại sau ít phút");
            }
            if (quiet == 0) LockSupport.parkNanos(Duration.ofMillis(100).toNanos());
        }
    }

    /** SePay and VNPAY run on real time (spec 2026-12-10, mục 7): payment refuses here while a learner can still transfer, and takes no new one meanwhile. */
    private void requireNoOpenSepayInvoice() {
        boolean ready = call("payment", c -> c.post().uri("/internal/demo/clock/prepare")
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() != HttpStatus.CONFLICT.value() && response.getStatusCode().isError()) {
                        throw new RestClientException("HTTP " + response.getStatusCode().value());
                    }
                    return response.getStatusCode().is2xxSuccessful();
                }));
        if (!ready) {
            throw new ApiException(HttpStatus.CONFLICT, "SEPAY_PENDING",
                    "Còn hóa đơn SePay hoặc VNPAY đang chờ thanh toán, chưa tua được. Chờ thanh toán xong hoặc hết hạn (tối đa 10 phút)");
        }
    }

    /** Runs every service's due jobs at the current demo time, booking first. */
    @PostMapping("/run-jobs")
    ClockView runJobs() {
        services.keySet().forEach(name -> call(name, c -> c.post().uri("/internal/demo/jobs/run?last=true").retrieve().body(ClockView.class)));
        return view();
    }

    /**
     * Back to the demo seed and real time: every service deletes what is not seed data and sets its shift to 0, then the
     * accounts outside the seed go. Same as infra/postgres/clean-non-demo.ps1. Safe to repeat if a service failed halfway.
     */
    @PostMapping("/reset")
    ClockView reset() {
        services.keySet().forEach(name -> call(name, c -> c.post().uri("/internal/demo/reset").retrieve().body(ClockView.class)));
        DemoReset.run(dataSource);
        return view();
    }

    private <T> T call(String service, Function<RestClient, T> request) {
        try {
            return request.apply(services.get(service));
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "DEMO_CLOCK_SERVICE_ERROR", "Không gọi được đồng hồ demo của " + service + "-service");
        }
    }
}
