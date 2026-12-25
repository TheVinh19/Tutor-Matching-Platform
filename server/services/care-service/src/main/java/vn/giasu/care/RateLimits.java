package vn.giasu.care;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.giasu.common.web.ApiException;

/**
 * How often one account may write, in real time.
 * shortcut: counted in memory, so a restart starts from zero and two instances count apart; move to the database when care-service scales out.
 */
@Component
public class RateLimits {
    public enum Kind {
        REQUEST(5, Duration.ofHours(1), "Bạn đã gửi 5 yêu cầu trong 1 giờ qua, vui lòng nhắn tiếp trong yêu cầu đang có hoặc thử lại sau"),
        MESSAGE(20, Duration.ofMinutes(1), "Bạn nhắn quá nhanh, vui lòng chờ một chút"),
        FILE(20, Duration.ofDays(1), "Bạn đã gửi 20 tệp trong 24 giờ qua, vui lòng thử lại sau");

        final int max;
        final Duration window;
        final String message;

        Kind(int max, Duration window, String message) {
            this.max = max;
            this.window = window;
            this.message = message;
        }
    }

    private record Key(Kind kind, UUID account) {}

    private final Map<Key, ArrayDeque<Long>> hits = new ConcurrentHashMap<>();

    /** Counts one use, or throws 429 when the account has none left. */
    public void hit(Kind kind, UUID account) {
        long now = System.nanoTime();
        hits.compute(new Key(kind, account), (k, times) -> {
            ArrayDeque<Long> kept = times == null ? new ArrayDeque<>() : times;
            while (!kept.isEmpty() && now - kept.peekFirst() > kind.window.toNanos()) kept.removeFirst();
            if (kept.size() >= kind.max) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_" + kind + "S", kind.message);
            kept.addLast(now);
            return kept;
        });
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 3_600_000)
    void forget() {
        long now = System.nanoTime();
        hits.entrySet().removeIf(e -> e.getValue().isEmpty() || now - e.getValue().peekLast() > e.getKey().kind().window.toNanos());
    }
}
