package vn.giasu.booking.sessions;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.giasu.booking.plans.Plans.Session;

/**
 * Who said they are ready or present for a lesson, and how the two tried to reach each other. Ready is not present, present is not taught,
 * and nobody is absent for not pressing anything: an absence has its own report. Callers that write hold the row lock of the session.
 */
@Component
class Attendance {
    enum Party { LEARNER, TUTOR }
    enum Kind { READY, PRESENT }
    enum Channel { PHONE, MESSAGE, EMAIL, OTHER }

    /** onBehalfOf: the student, when a parent pressed it. */
    record Mark(Party party, Kind kind, OffsetDateTime at, String onBehalfOf) {}
    record Contact(Party party, Channel channel, String note, OffsetDateTime at) {}

    /** More than anybody needs for one lesson. */
    static final int MAX_CONTACTS = 10;

    private final JdbcClient jdbc;

    Attendance(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Again changes nothing: the first time stays. */
    void mark(Session s, Party party, Kind kind, UUID actor) {
        jdbc.sql("""
                INSERT INTO session_attendance (session_id, party, kind, slot_start, actor_id, on_behalf_of)
                SELECT :session, :party, :kind, :slot, :actor, CASE WHEN :party = 'LEARNER' AND learner_kind = 'CHILD' THEN student_name END
                FROM plans WHERE id = :plan ON CONFLICT DO NOTHING""")
                .param("session", s.id()).param("party", party.name()).param("kind", kind.name()).param("slot", s.startAt()).param("actor", actor)
                .param("plan", s.planId()).update();
    }

    /** Of the time the lesson has now, oldest first. */
    List<Mark> marks(Session s) {
        return jdbc.sql("SELECT party, kind, at, on_behalf_of FROM session_attendance WHERE session_id = ? AND slot_start = ? ORDER BY at, kind DESC")
                .params(s.id(), s.startAt()).query(Mark.class).list();
    }

    boolean bothPresent(Session s) { return marks(s).stream().filter(m -> m.kind() == Kind.PRESENT).count() == 2; }

    /** False when this side wrote down too many already. */
    boolean contact(Session s, Party party, Channel channel, String note) {
        return jdbc.sql("""
                INSERT INTO session_contacts (id, session_id, party, slot_start, channel, note)
                SELECT :id, :session, :party, :slot, :channel, :note
                WHERE (SELECT count(*) FROM session_contacts WHERE session_id = :session AND party = :party AND slot_start = :slot) < :max""")
                .param("id", UUID.randomUUID()).param("session", s.id()).param("party", party.name()).param("slot", s.startAt())
                .param("channel", channel.name()).param("note", note).param("max", MAX_CONTACTS).update() == 1;
    }

    List<Contact> contacts(Session s) {
        return jdbc.sql("SELECT party, channel, note, at FROM session_contacts WHERE session_id = ? AND slot_start = ? ORDER BY at, id")
                .params(s.id(), s.startAt()).query(Contact.class).list();
    }
}
