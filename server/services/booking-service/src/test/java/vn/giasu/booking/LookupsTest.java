package vn.giasu.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class LookupsTest {
    private static Map<UUID, String> answer(String ids) {
        return Arrays.stream(ids.split(",")).map(UUID::fromString).collect(Collectors.toMap(Function.identity(), UUID::toString));
    }

    @Test
    void asksForEachPersonOnceInBatches() {
        List<UUID> people = Stream.generate(UUID::randomUUID).limit(101).collect(Collectors.toCollection(ArrayList::new));
        people.addAll(List.copyOf(people)); // two plans with each
        List<Integer> sizes = new ArrayList<>();
        Map<UUID, String> found = Lookups.all(people, ids -> {
            sizes.add(ids.split(",").length);
            return answer(ids);
        });
        assertEquals(List.of(100, 1), sizes);
        assertEquals(101, found.size());
        assertEquals(Map.of(), Lookups.all(List.of(), ids -> { throw new AssertionError("nobody to ask for"); }));
    }

    @Test
    void keepsWhatItHasWhenTheServiceStopsAnswering() {
        List<UUID> people = Stream.generate(UUID::randomUUID).limit(150).toList();
        Map<UUID, String> found = Lookups.all(people, ids -> {
            if (ids.split(",").length < Lookups.BATCH) throw new ResourceAccessException("down");
            return answer(ids);
        });
        assertEquals(100, found.size());
    }
}
