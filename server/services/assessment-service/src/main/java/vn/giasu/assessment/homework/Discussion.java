package vn.giasu.assessment.homework;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** What tutor and learner write to each other about one homework. */
@Component
class Discussion {
    record Comment(UUID id, Integer submissionNo, UUID authorId, String body, OffsetDateTime createdAt) {}

    private final JdbcClient jdbc;
    private final Homeworks homeworks;

    Discussion(JdbcClient jdbc, Homeworks homeworks) {
        this.jdbc = jdbc;
        this.homeworks = homeworks;
    }

    List<Comment> list(UUID id, UUID caller, boolean tutor) {
        find(id, caller, tutor);
        return jdbc.sql("SELECT id, submission_no, author_id, body, created_at FROM homework_comments WHERE homework_id = ? ORDER BY created_at, id LIMIT 1000").param(id).query(Comment.class).list();
    }

    /** One notice until the other side has read it, not one for every message. */
    @Transactional
    void add(UUID id, UUID caller, boolean tutor, UUID clientId, Integer submissionNo, String body) {
        find(id, caller, tutor);
        Homework h = homeworks.lock(id);
        UUID other = tutor ? h.learnerId() : h.tutorId();
        boolean waiting = jdbc.sql("""
                SELECT count(*) FROM homework_comments c WHERE c.homework_id = ? AND c.author_id = ?
                  AND c.created_at > coalesce((SELECT read_at FROM homework_comment_reads WHERE homework_id = c.homework_id AND account_id = ?), '-infinity')""")
                .params(id, caller, other).query(Long.class).single() > 0;
        int added = jdbc.sql("INSERT INTO homework_comments (homework_id, submission_no, author_id, client_id, body, created_at) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (homework_id, author_id, client_id) DO NOTHING")
                .params(id, submissionNo, caller, clientId, body.strip(), Homeworks.moment()).update();
        if (added > 0 && !waiting) {
            homeworks.notice(other, "HOMEWORK_COMMENT", "Tin nhắn mới về bài tập", (tutor ? "Gia sư" : "Học sinh") + " vừa viết trong phần trao đổi của một bài tập.", id);
        }
    }

    @Transactional
    void read(UUID id, UUID caller, boolean tutor) {
        find(id, caller, tutor);
        jdbc.sql("INSERT INTO homework_comment_reads (homework_id, account_id, read_at) VALUES (?, ?, ?) ON CONFLICT (homework_id, account_id) DO UPDATE SET read_at = excluded.read_at")
                .params(id, caller, Homeworks.moment()).update();
    }

    /** With nobody there yet to read it, there is nothing to say. */
    private void find(UUID id, UUID caller, boolean tutor) {
        Homework h = tutor ? homeworks.ofTutor(id, caller) : homeworks.ofLearner(id, caller);
        if (h.openedAt() == null) throw Homeworks.state("Bài chưa được giao nên chưa trao đổi được");
    }
}
