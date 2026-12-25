package vn.giasu.assessment.questions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Approved questions a tutor may use: the shared bank and their own private ones. */
@Component
public class QuestionBank {
    public record Candidate(UUID id, int difficulty) {}

    static final String USABLE = "status = 'APPROVED' AND subject_code = :subject AND level_code = :level AND (owner_tutor_id IS NULL OR owner_tutor_id = :tutor)";

    private final JdbcClient jdbc;

    QuestionBank(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** No topics = every topic. used: bank questions to leave out. */
    public List<Candidate> candidates(String subject, String level, UUID tutor, Collection<UUID> topics, Collection<UUID> used) {
        String sql = "SELECT id, difficulty FROM questions WHERE " + USABLE + (topics.isEmpty() ? "" : " AND topic_id IN (:topics)")
                + (used.isEmpty() ? "" : " AND id NOT IN (:used)");
        JdbcClient.StatementSpec spec = jdbc.sql(sql).param("subject", subject).param("level", level).param("tutor", tutor);
        if (!topics.isEmpty()) spec = spec.param("topics", topics);
        if (!used.isEmpty()) spec = spec.param("used", used);
        return spec.query(Candidate.class).list();
    }

    /** False for a question of another subject or level, or one the tutor may not see. */
    public boolean usable(UUID question, String subject, String level, UUID tutor) {
        return jdbc.sql("SELECT count(*) FROM questions WHERE id = :id AND " + USABLE).param("id", question).param("subject", subject)
                .param("level", level).param("tutor", tutor).query(Integer.class).single() > 0;
    }

    /** Easy/medium/hard targets 30/50/20%; a short bucket is filled from the others; final order shuffled. */
    public static List<UUID> pick(List<Candidate> candidates, int n, Random rnd) {
        Map<Integer, List<Candidate>> buckets = new HashMap<>();
        for (Candidate c : candidates) buckets.computeIfAbsent(c.difficulty(), k -> new ArrayList<>()).add(c);
        buckets.values().forEach(b -> Collections.shuffle(b, rnd));
        int easy = Math.round(n * 0.3f);
        int hard = Math.round(n * 0.2f);
        int[] target = {0, easy, n - easy - hard, hard};
        List<UUID> picked = new ArrayList<>();
        List<Candidate> rest = new ArrayList<>();
        for (int d = 1; d <= 3; d++) {
            List<Candidate> b = buckets.getOrDefault(d, List.of());
            int take = Math.min(target[d], b.size());
            b.subList(0, take).forEach(c -> picked.add(c.id()));
            rest.addAll(b.subList(take, b.size()));
        }
        Collections.shuffle(rest, rnd);
        for (int i = 0; picked.size() < n && i < rest.size(); i++) picked.add(rest.get(i).id());
        Collections.shuffle(picked, rnd);
        return picked;
    }
}
