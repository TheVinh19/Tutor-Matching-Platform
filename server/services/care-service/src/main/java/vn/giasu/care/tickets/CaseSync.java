package vn.giasu.care.tickets;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import vn.giasu.care.Clients;
import vn.giasu.care.Clients.CaseRef;
import vn.giasu.care.Clients.CaseState;
import vn.giasu.care.tickets.Tickets.Row;
import vn.giasu.common.events.ProcessedEvents;
import vn.giasu.common.web.ApiException;

/**
 * Keeps requests in step with their cases in booking: opens the case the author agreed to, and follows its decisions and appeals. Events
 * only say that something changed; the status is always read from booking, so late, repeated or lost events end up the same.
 */
@Component
class CaseSync {
    private static final Logger log = LoggerFactory.getLogger(CaseSync.class);
    private static final Set<String> TYPES = Set.of("CaseDecided", "CaseAppealed");

    private final Tickets tickets;
    private final TicketDesk desk;
    private final Clients clients;
    private final ProcessedEvents processed;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    CaseSync(Tickets tickets, TicketDesk desk, Clients clients, ProcessedEvents processed, JdbcClient jdbc, TransactionTemplate tx) {
        this.tickets = tickets;
        this.desk = desk;
        this.clients = clients;
        this.processed = processed;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** Step 2 and 3 of confirming, with no transaction open while booking works. Booking opens one case per request however often it is asked. */
    void open(UUID ticketId) {
        Row t = tickets.get(ticketId);
        if (!t.confirming()) return;
        CaseRef made;
        try {
            made = clients.caseFromTicket(t.id(), t.authorId(), t.sessionId(), t.caseDraft());
        } catch (ApiException refused) {
            desk.caseRefused(ticketId, refused.code(), refused.getMessage());
            return;
        } catch (RestClientException e) {
            log.warn("Case of request {} not confirmed by booking yet: {}", ticketId, e.getClass().getSimpleName());
            return;
        }
        desk.caseOpened(ticketId, made.caseId(), made.status());
    }

    @KafkaListener(topics = "booking.events")
    void on(String body) {
        ProcessedEvents.Event event = processed.parse(body);
        if (!TYPES.contains(event.type())) return;
        UUID caseId = UUID.fromString(event.payload().path("caseId").asString());
        List<UUID> requests = jdbc.sql("SELECT id FROM tickets WHERE case_id = ?").param(caseId).query(UUID.class).list();
        if (requests.isEmpty()) return; // opened on the lesson itself, or care has not stored it yet: the job below finds it
        List<CaseState> now = clients.caseStatuses(List.of(caseId));
        tx.executeWithoutResult(s -> {
            if (processed.firstTime(event.eventId())) now.forEach(c -> requests.forEach(id -> desk.caseChanged(id, c.status())));
        });
    }

    /** What an event or an answer from booking did not bring. */
    @Scheduled(fixedDelayString = "${care.cases.delay:300000}", initialDelayString = "${care.cases.delay:300000}")
    void reconcile() {
        for (UUID id : jdbc.sql("SELECT id FROM tickets WHERE case_confirming_at < real_now() - interval '1 minute' ORDER BY case_confirming_at LIMIT 100").query(UUID.class).list()) {
            try {
                open(id);
            } catch (RuntimeException e) { // the others must not wait for this one
                log.error("Case of request {} not opened", id, e);
            }
        }
        List<UUID> open = jdbc.sql("SELECT DISTINCT case_id FROM tickets WHERE case_id IS NOT NULL AND status NOT IN ('RESOLVED', 'CLOSED')").query(UUID.class).list();
        for (int from = 0; from < open.size(); from += 100) {
            List<CaseState> states;
            try {
                states = clients.caseStatuses(open.subList(from, Math.min(from + 100, open.size())));
            } catch (RestClientException e) {
                log.warn("Cases not reconciled: {}", e.getClass().getSimpleName());
                return;
            }
            for (CaseState c : states) {
                for (UUID id : jdbc.sql("SELECT id FROM tickets WHERE case_id = ? AND case_status IS DISTINCT FROM ? AND status NOT IN ('RESOLVED', 'CLOSED')")
                        .params(c.id(), c.status()).query(UUID.class).list()) {
                    desk.caseChanged(id, c.status());
                }
            }
        }
    }
}
