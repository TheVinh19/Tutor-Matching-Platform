package vn.giasu.common.time;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Demo clock of one service. /internal/** (role SERVICE) is driven by identity's demo clock admin, which moves every service
 * together; GET /demo/clock lets the web show the demo time.
 */
@RestController
@RequestMapping("${demo.clock.base}")
class DemoClockController {
    record ClockView(Instant now, long shiftSeconds, Instant nextDue) {}
    record ShiftRequest(long shiftMillis) {}

    private final DemoClock clock;
    private final ObjectProvider<DemoJob> jobs;

    DemoClockController(DemoClock clock, ObjectProvider<DemoJob> jobs) {
        this.clock = clock;
        this.jobs = jobs;
    }

    @GetMapping({"/demo/clock", "/internal/demo/clock"})
    ClockView view() {
        Optional<Instant> next = jobs.orderedStream().map(DemoJob::nextDue).flatMap(Optional::stream).min(Comparator.naturalOrder());
        return new ClockView(AppTime.instant(), clock.shift().toSeconds(), next.orElse(null));
    }

    @PutMapping("/internal/demo/clock")
    ClockView set(@RequestBody ShiftRequest request) {
        clock.set(Duration.ofMillis(request.shiftMillis()));
        return view();
    }

    @PostMapping("/internal/demo/jobs/run")
    ClockView run(@RequestParam(defaultValue = "false") boolean last) {
        List<DemoJob> all = jobs.orderedStream().toList();
        all.forEach(DemoJob::runDue);
        if (last) all.forEach(DemoJob::afterJump);
        return view();
    }
}
