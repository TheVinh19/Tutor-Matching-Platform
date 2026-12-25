package vn.giasu.assessment.drafts;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import vn.giasu.assessment.drafts.DraftConfig.TopicWeight;

/** How many questions of each topic and difficulty an exam gets. Worked out here so that a model never decides it. */
public final class Targets {
    public record Target(UUID topicId, int difficulty, int count) {}

    private Targets() {}

    /** Needs a number of questions and at least one topic. Without a mix: 30/50/20, as when questions are taken from the bank. */
    public static List<Target> of(DraftConfig c) {
        int n = c.questionCount();
        int[] topics = shares(n, c.topics().stream().mapToInt(TopicWeight::weight).toArray());
        int[] levels = c.easy() == null ? shares(n, 30, 50, 20) : shares(n, c.easy(), c.medium(), c.hard());
        int[][] cells = new int[topics.length][levels.length];
        int[] topicLeft = topics.clone();
        int[] levelLeft = levels.clone();
        // One question at a time to the cell furthest below its exact share, so every topic gets its part of the easy and the hard ones.
        for (int i = 0; i < n; i++) {
            int topic = -1;
            int level = -1;
            long most = Long.MIN_VALUE;
            for (int t = 0; t < topics.length; t++) {
                for (int l = 0; l < levels.length; l++) {
                    long below = (long) topics[t] * levels[l] - (long) n * cells[t][l];
                    if (topicLeft[t] > 0 && levelLeft[l] > 0 && below > most) {
                        most = below;
                        topic = t;
                        level = l;
                    }
                }
            }
            cells[topic][level]++;
            topicLeft[topic]--;
            levelLeft[level]--;
        }
        List<Target> targets = new ArrayList<>();
        for (int t = 0; t < topics.length; t++) {
            for (int l = 0; l < levels.length; l++) if (cells[t][l] > 0) targets.add(new Target(c.topics().get(t).topicId(), l + 1, cells[t][l]));
        }
        return targets;
    }

    /** Splits a whole number by weight; what rounding leaves over goes to the largest fractions. */
    static int[] shares(int total, int... weights) {
        long sum = IntStream.of(weights).asLongStream().sum();
        int[] shares = new int[weights.length];
        int left = total;
        for (int i = 0; i < weights.length; i++) left -= shares[i] = (int) ((long) total * weights[i] / sum);
        boolean[] raised = new boolean[weights.length];
        for (; left > 0; left--) {
            int best = -1;
            for (int i = 0; i < weights.length; i++) {
                if (!raised[i] && (best < 0 || (long) total * weights[i] % sum > (long) total * weights[best] % sum)) best = i;
            }
            raised[best] = true;
            shares[best]++;
        }
        return shares;
    }
}
