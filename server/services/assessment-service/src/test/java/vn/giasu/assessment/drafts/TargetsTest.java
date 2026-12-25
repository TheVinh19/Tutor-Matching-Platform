package vn.giasu.assessment.drafts;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.drafts.DraftConfig.TopicWeight;
import vn.giasu.assessment.drafts.Targets.Target;

/** T-07: the backend, not the model, decides how many questions of each topic and difficulty are written. */
class TargetsTest {
    static final UUID A = UUID.randomUUID();
    static final UUID B = UUID.randomUUID();
    static final UUID C = UUID.randomUUID();

    static List<Target> split(int count, int easy, int medium, int hard, TopicWeight... topics) {
        return Targets.of(new DraftConfig(count, easy, medium, hard, List.of(topics), null));
    }

    static int sum(List<Target> targets, UUID topic, Integer difficulty) {
        return targets.stream().filter(t -> (topic == null || t.topicId().equals(topic)) && (difficulty == null || t.difficulty() == difficulty))
                .mapToInt(Target::count).sum();
    }

    @Test
    void sharesFollowTheWeightsAndAddUp() {
        assertArrayEquals(new int[] {20, 10}, Targets.shares(30, 2, 1));
        assertArrayEquals(new int[] {4, 3, 3}, Targets.shares(10, 1, 1, 1));
        assertArrayEquals(new int[] {3, 5, 2}, Targets.shares(10, 30, 50, 20));
        assertArrayEquals(new int[] {0, 1}, Targets.shares(1, 1, 2));
        assertArrayEquals(new int[] {7, 0}, Targets.shares(7, 5, 0));
    }

    @Test
    void topicsAndDifficultiesBothGetTheirShare() {
        List<Target> targets = split(30, 40, 40, 20, new TopicWeight(A, 2), new TopicWeight(B, 1));
        assertEquals(List.of(20, 10), List.of(sum(targets, A, null), sum(targets, B, null)));
        assertEquals(List.of(12, 12, 6), IntStream.rangeClosed(1, 3).map(d -> sum(targets, null, d)).boxed().toList());
        assertEquals(List.of(new Target(A, 1, 8), new Target(A, 2, 8), new Target(A, 3, 4), new Target(B, 1, 4), new Target(B, 2, 4), new Target(B, 3, 2)), targets);
    }

    @Test
    void withoutAMixItIsTheOneOfTheBank() {
        List<Target> targets = Targets.of(new DraftConfig(10, null, null, null, List.of(new TopicWeight(A, 1)), null));
        assertEquals(List.of(new Target(A, 1, 3), new Target(A, 2, 5), new Target(A, 3, 2)), targets);
    }

    @Test
    void theNumbersAreExactForAnySettings() {
        Random random = new Random(7);
        for (int round = 0; round < 2000; round++) {
            int n = 1 + random.nextInt(50);
            int easy = random.nextInt(101);
            int medium = random.nextInt(101 - easy);
            int[] weights = IntStream.range(0, 1 + random.nextInt(20)).map(i -> 1 + random.nextInt(100)).toArray();
            List<TopicWeight> topics = new ArrayList<>();
            for (int w : weights) topics.add(new TopicWeight(UUID.randomUUID(), w));
            List<Target> targets = split(n, easy, medium, 100 - easy - medium, topics.toArray(TopicWeight[]::new));
            assertTrue(targets.stream().allMatch(t -> t.count() > 0));
            assertEquals(targets.size(), targets.stream().map(t -> t.topicId() + " " + t.difficulty()).distinct().count());
            int[] byTopic = topics.stream().mapToInt(t -> sum(targets, t.topicId(), null)).toArray();
            assertArrayEquals(Targets.shares(n, weights), byTopic);
            assertArrayEquals(Targets.shares(n, easy, medium, 100 - easy - medium), IntStream.rangeClosed(1, 3).map(d -> sum(targets, null, d)).toArray());
        }
    }

    @Test
    void aTopicDoesNotGetAllTheHardQuestions() {
        List<Target> targets = split(12, 34, 33, 33, new TopicWeight(A, 1), new TopicWeight(B, 1), new TopicWeight(C, 1));
        for (UUID topic : List.of(A, B, C)) for (int d = 1; d <= 3; d++) assertTrue(sum(targets, topic, d) >= 1 && sum(targets, topic, d) <= 2, targets.toString());
    }
}
