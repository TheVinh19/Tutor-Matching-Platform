package vn.giasu.notification.delivery;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The one way a notice is stored: in the web inbox, with one delivery per channel. EmailJob sends the email afterwards. */
@Component
public class Notices {
    private final JdbcClient jdbc;

    Notices(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** id: the request's own id, so the same request seen twice makes one notice. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(UUID id, UUID recipientId, String type, String title, String body, String refType, UUID refId) {
        int added = jdbc.sql("""
                INSERT INTO notifications (id, recipient_id, type, title, body, ref_type, ref_id) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING""")
                .params(id, recipientId, type, title, body, refType, refId).update();
        if (added == 0) return;
        jdbc.sql("INSERT INTO deliveries (notice_id, channel, recipient_id, status, attempts, sent_at) VALUES (?, 'WEB', ?, 'SENT', 1, app_now())")
                .params(id, recipientId).update();
        if (EmailText.wanted(type)) {
            jdbc.sql("INSERT INTO deliveries (notice_id, channel, recipient_id, status, next_try_at) VALUES (?, 'EMAIL', ?, 'PENDING', real_now())")
                    .params(id, recipientId).update();
        }
    }
}
