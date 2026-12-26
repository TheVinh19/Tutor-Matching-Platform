package vn.giasu.common.time;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Services on the demo clock read business time only through AppTime (Java) and app_now() (SQL): one stray now() and the
 * services drift apart when the clock is moved forward. Real time, for who is connected or how often somebody may write, is asked for by name: real_now() (SQL) or System.nanoTime().
 */
class ClockUsageTest {
    private static final List<String> SERVICES = List.of("tutor-service", "booking-service", "notification-service", "assessment-service", "care-service", "payment-service");
    private static final Pattern SQL_NOW = Pattern.compile("(?<![\\w.])now\\(\\)");
    private static final Pattern JAVA_NOW = Pattern.compile("\\b(Instant|OffsetDateTime|LocalDate|LocalDateTime|LocalTime|ZonedDateTime)\\.now\\((?!AppTime\\.clock)");

    @Test
    void servicesOnTheDemoClockUseAppTime() throws IOException {
        List<String> found = new ArrayList<>();
        for (String service : SERVICES) {
            Path root = Path.of("../../services", service, "src/main/java");
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    List<String> lines = Files.readAllLines(file);
                    for (int i = 0; i < lines.size(); i++) {
                        String line = lines.get(i);
                        if (SQL_NOW.matcher(line).find() || JAVA_NOW.matcher(line).find()) found.add(file + ":" + (i + 1) + ": " + line.strip());
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }
}
