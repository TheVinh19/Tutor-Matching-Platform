package vn.giasu.common.events;

import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.core.JacksonException;
import vn.giasu.common.web.ApiException;

/**
 * Listener retries: the same event again after 1s, 2s, 4s ... up to a minute apart, until it succeeds. spring-kafka's default tries
 * 10 times in a row and then commits past the event, so a database restart would lose a payment. Only an event that can never be
 * applied (malformed, or refused by a business rule) is logged as an error and skipped, so it does not block the ones behind it.
 */
public class EventRetry extends DefaultErrorHandler {
    EventRetry() { this(1_000, 60_000); } // the longest wait stays well under max.poll.interval (5 minutes)

    EventRetry(long firstMillis, long maxMillis) {
        super(backOff(firstMillis, maxMillis));
        // ProcessedEvents.parse throws MessageConversionException, which spring-kafka already never retries.
        addNotRetryableExceptions(ApiException.class, JacksonException.class);
    }

    private static ExponentialBackOff backOff(long firstMillis, long maxMillis) {
        ExponentialBackOff backOff = new ExponentialBackOff(firstMillis, 2);
        backOff.setMaxInterval(maxMillis);
        return backOff;
    }
}
