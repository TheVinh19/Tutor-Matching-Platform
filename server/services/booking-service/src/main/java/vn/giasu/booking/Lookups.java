package vn.giasu.booking;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClientException;

/** Names and pictures of many people from another service. They only decorate a page, so a failure leaves them out instead of failing it. */
final class Lookups {
    /** The most ids the internal APIs take at once. */
    static final int BATCH = 100;
    private static final Logger log = LoggerFactory.getLogger(Lookups.class);

    private Lookups() {}

    /** load gets at most BATCH ids, joined by commas. */
    static <T> Map<UUID, T> all(Collection<UUID> ids, Function<String, Map<UUID, T>> load) {
        List<UUID> distinct = ids.stream().distinct().toList();
        Map<UUID, T> found = new HashMap<>();
        try {
            for (int i = 0; i < distinct.size(); i += BATCH) {
                found.putAll(load.apply(distinct.subList(i, Math.min(i + BATCH, distinct.size())).stream().map(UUID::toString).collect(Collectors.joining(","))));
            }
        } catch (RestClientException e) {
            log.warn("Showing a page without some names or pictures: {}", e.getMessage());
        }
        return found;
    }
}
