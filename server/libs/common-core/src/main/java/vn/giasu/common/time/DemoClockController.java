package vn.giasu.common.time;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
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
    record Backlog(long waiting, long delayed) {}

    private final DemoClock clock;
    private final ObjectProvider<DemoJob> jobs;
    private final ObjectProvider<DemoBacklog> backlogs;
    private final DataSource dataSource;

    DemoClockController(DemoClock clock, ObjectProvider<DemoJob> jobs, ObjectProvider<DemoBacklog> backlogs, DataSource dataSource) {
        this.backlogs = backlogs;
        this.clock = clock;
        this.jobs = jobs;
        this.dataSource = dataSource;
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

    /** What still has to happen at the current demo time before the clock may move on. */
    @PostMapping("/internal/demo/settle")
    Backlog settle() {
        List<DemoBacklog> all = backlogs.orderedStream().toList();
        return new Backlog(all.stream().mapToLong(DemoBacklog::waiting).sum(), all.stream().mapToLong(DemoBacklog::delayed).sum());
    }

    /** Deletes everything outside the demo seed and goes back to real time: the only way back, since the clock moves forward only. */
    @PostMapping("/internal/demo/reset")
    ClockView reset() {
        DemoReset.run(dataSource);
        clock.set(Duration.ZERO);
        jobs.orderedStream().forEach(DemoJob::reset);
        return view();
    }
}
