package vn.giasu.notification.delivery;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.Filter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.listener.AcknowledgingConsumerAwareMessageListener;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.notification.NotificationApplication;
import vn.giasu.notification.email.Mail;

/** From a request on Kafka to an email the mail server took: once each, tried again, never with private text in it. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = NotificationApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123",
        "spring.kafka.listener.auto-startup=false", "events.relay.enabled=false", "notification.email.delay=3600000", "WEB_URL=https://lumi.test/"})
class DeliveryPostgresTest {
    static final String ADMIN = "/api/v1/notifications/admin/deliveries";
    /** Account id to what identity answers; an id not here is unknown to it. */
    static final Map<String, String> ACCOUNTS = new ConcurrentHashMap<>();
    static HttpServer identity;

    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JwtIssuer issuer;
    @Autowired EmailJob job;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @MockitoBean Mail mail;
    MockMvc mvc;
    final UUID person = UUID.randomUUID();
    final UUID session = UUID.randomUUID();

    @BeforeAll
    static void startIdentity() throws Exception {
        identity = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        identity.createContext("/api/v1/identity/internal/accounts/", exchange -> {
            String account = ACCOUNTS.get(exchange.getRequestURI().getPath().split("/")[6]);
            byte[] body = (account == null ? "{}" : account).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(account == null ? 404 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        identity.start();
    }

    @AfterAll
    static void stopIdentity() { identity.stop(0); }

    @DynamicPropertySource
    static void identityUrl(DynamicPropertyRegistry registry) {
        registry.add("IDENTITY_SERVICE_URL", () -> "http://localhost:" + identity.getAddress().getPort());
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        jdbc.sql("DELETE FROM notifications").update();
        jdbc.sql("DELETE FROM outbox").update();
        ACCOUNTS.put(person.toString(), "{\"email\":\"person@example.org\",\"role\":\"TUTOR\"}");
    }

    ResultActions call(MockHttpServletRequestBuilder req, String role) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + issuer.issue(person, role, "x@t.vn", Duration.ofHours(1)).getTokenValue()));
    }

    static String request(UUID event, UUID notice, UUID recipient, String type, String title, String body, UUID session) {
        return """
                {"eventId":"%s","type":"%s","occurredAt":"2027-01-01T01:00:00Z","payload":{"noticeId":"%s","recipientId":"%s","title":"%s","body":"%s","refType":%s,"refId":%s}}"""
                .formatted(event, type, notice, recipient, title, body, session == null ? "null" : "\"SESSION\"", session == null ? "null" : "\"" + session + "\"");
    }

    @SuppressWarnings("unchecked")
    void deliver(String body) {
        var container = listeners.getListenerContainers().stream()
                .filter(c -> List.of(c.getContainerProperties().getTopics()).contains("notification.requests")).findFirst().orElseThrow();
        ((AcknowledgingConsumerAwareMessageListener<String, String>) container.getContainerProperties().getMessageListener())
                .onMessage(new ConsumerRecord<>("notification.requests", 0, 0, "k", body), null, null);
    }

    UUID ask(UUID recipient, String type, String title, String body) {
        UUID notice = UUID.randomUUID();
        deliver(request(UUID.randomUUID(), notice, recipient, type, title, body, session));
        return notice;
    }

    String email(UUID notice) {
        return jdbc.sql("SELECT status || '|' || attempts || '|' || coalesce(error, '') FROM deliveries WHERE notice_id = ? AND channel = 'EMAIL'")
                .param(notice).query(String.class).optional().orElse("none");
    }

    void due(UUID notice) { jdbc.sql("UPDATE deliveries SET next_try_at = now() - interval '1 second' WHERE notice_id = ? AND channel = 'EMAIL'").param(notice).update(); }

    @Test
    void aRequestSeenTwiceMakesOneNoticeAndOneEmail() {
        UUID event = UUID.randomUUID();
        UUID notice = UUID.randomUUID();
        String body = request(event, notice, person, "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.", session);
        deliver(body);
        deliver(body);
        deliver(request(UUID.randomUUID(), notice, person, "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.", session));
        assertEquals(List.of("EMAIL PENDING", "WEB SENT"), jdbc.sql("SELECT channel || ' ' || status FROM deliveries WHERE notice_id = ? ORDER BY 1")
                .param(notice).query(String.class).list());
        job.runDue();
        job.runDue();
        verify(mail, times(1)).send(eq("person@example.org"), eq("Xác nhận buổi học"), anyString());
        assertEquals("SENT|1|", email(notice));
    }

    @Test
    void anEmailTheServerRefusedIsTriedAgainLater() {
        doThrow(new MailSendException("550 person@example.org is unknown")).when(mail).send(any(), any(), any());
        UUID notice = ask(person, "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.");
        job.runDue();
        job.runDue(); // not yet
        assertEquals("PENDING|1|SMTP_REFUSED", email(notice));
        verify(mail, times(1)).send(any(), any(), any());
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM deliveries WHERE notice_id = ? AND next_try_at BETWEEN now() + interval '20 seconds' AND now() + interval '30 seconds'")
                .param(notice).query(Long.class).single());
        reset(mail);
        due(notice);
        job.runDue();
        assertEquals("SENT|2|", email(notice));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM deliveries WHERE notice_id = ? AND channel = 'EMAIL' AND sent_at IS NOT NULL").param(notice).query(Long.class).single());
    }

    @Test
    void waitsGrowAndEndWithAnAdmin() throws Exception {
        assertEquals(List.of(30L, 60L, 120L, 240L, 480L, 960L, 1800L, 1800L),
                java.util.stream.IntStream.rangeClosed(1, 8).mapToObj(i -> EmailJob.wait(i).toSeconds()).toList());
        doThrow(new MailSendException("down")).when(mail).send(any(), any(), any());
        UUID notice = ask(person, "PAYOUT_DONE", "Đã chuyển 200.000đ tiền dạy", "Đợt tháng 1/2027");
        for (int i = 0; i < EmailJob.MAX_ATTEMPTS; i++) { due(notice); job.runDue(); }
        assertEquals("FAILED|12|SMTP_REFUSED", email(notice));
        call(get(ADMIN + "?status=FAILED"), "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.failed").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.items[0].noticeId").value(notice.toString())).andExpect(jsonPath("$.items[0].error").value("SMTP_REFUSED"))
                .andExpect(jsonPath("$.items[0].body").doesNotExist());
        reset(mail);
        call(post(ADMIN + "/" + notice + "/retry"), "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        job.runDue();
        assertEquals("SENT|13|", email(notice));
        call(post(ADMIN + "/" + notice + "/retry"), "ADMIN").andExpect(status().isConflict());
        call(post(ADMIN + "/" + UUID.randomUUID() + "/retry"), "ADMIN").andExpect(status().isNotFound());
        for (String role : List.of("LEARNER", "TUTOR")) {
            call(get(ADMIN + "?status=FAILED"), role).andExpect(status().isForbidden());
            call(post(ADMIN + "/" + notice + "/retry"), role).andExpect(status().isForbidden());
        }
    }

    @Test
    void anEmailRepeatsNothingAPersonTyped() {
        ask(person, "SESSION_LEARNER_ABSENT", "Gia sư báo bạn vắng buổi học", "Buổi 08:00: Gọi 0912345678 không nghe. Bạn có 24 giờ để phản đối.");
        job.runDue();
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(mail).send(any(), any(), text.capture());
        assertFalse(text.getValue().contains("0912345678"), text.getValue());
        assertTrue(text.getValue().contains("24 giờ để phản đối"), text.getValue());
        assertTrue(text.getValue().contains("https://lumi.test/tutor/sessions/" + session), text.getValue());
    }

    @Test
    void onlyNoticesWithADeadlineATimeOrMoneyAreEmailed() {
        UUID quiet = ask(person, "TICKET_REPLIED", "CSKH đã trả lời", "");
        UUID nowhere = ask(UUID.randomUUID(), "PLAN_CONFIRMED", "Đã chốt lịch học", "");
        UUID staff = UUID.randomUUID();
        ACCOUNTS.put(staff.toString(), "{\"email\":null,\"role\":\"ADMIN\"}");
        UUID noAddress = ask(staff, "PLAN_CONFIRMED", "Đã chốt lịch học", "");
        UUID late = ask(person, "SESSION_REMINDER", "Còn 30 phút tới buổi học", "");
        jdbc.sql("UPDATE notifications SET created_at = now() - interval '31 minutes' WHERE id = ?").param(late).update();
        job.runDue();
        assertEquals("none", email(quiet));
        assertEquals("FAILED|1|NO_ACCOUNT", email(nowhere));
        assertEquals("FAILED|1|NO_EMAIL", email(noAddress));
        assertEquals("FAILED|1|TOO_LATE", email(late));
        verify(mail, never()).send(any(), any(), any());
    }

    @Test
    void workersShareTheQueueAndTakeOverWhatACrashedOneLeft() throws Exception {
        doAnswer(a -> { Thread.sleep(20); return null; }).when(mail).send(any(), any(), any());
        for (int i = 0; i < 20; i++) ask(person, "PLAN_CONFIRMED", "Đã chốt lịch học " + i, "");
        try (var pool = Executors.newFixedThreadPool(4)) {
            for (Future<?> f : pool.invokeAll(java.util.Collections.nCopies(4, Executors.callable(job::runDue)))) f.get();
        }
        verify(mail, times(20)).send(any(), any(), any());

        UUID left = ask(person, "PLAN_CONFIRMED", "Đã chốt lịch học", "");
        jdbc.sql("UPDATE deliveries SET attempts = 1, next_try_at = now() + interval '2 minutes' WHERE notice_id = ? AND channel = 'EMAIL'").param(left).update(); // claimed
        job.runDue();
        assertEquals("PENDING|1|", email(left));
        due(left); // the claim ran out
        job.runDue();
        assertEquals("SENT|2|", email(left));
    }

    List<String> results(UUID notice) {
        return jdbc.sql("SELECT body::jsonb ->> 'type' FROM outbox WHERE topic = 'notification.events' AND event_key = ? ORDER BY created_at")
                .param(notice.toString()).query(String.class).list();
    }

    /** Booking counts 24 and 72 hours from this, so it must come once, only after SMTP took the email, and never for one still failing. */
    @Test
    void whoAskedIsToldWhenANoticeArrived() {
        doThrow(new MailSendException("down")).when(mail).send(any(), any(), any());
        UUID notice = ask(person, "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.");
        job.runDue();
        assertEquals(List.of(), results(notice));
        assertEquals(0L, job.waiting());
        assertEquals(1L, job.delayed());
        reset(mail);
        due(notice);
        job.runDue();
        job.runDue();
        assertEquals(List.of("NoticeDelivered"), results(notice));
        assertEquals(0L, job.delayed());
        // The later of the two channels: the email, tried again after the web notice was there.
        assertEquals(true, jdbc.sql("""
                SELECT (body::jsonb -> 'payload' ->> 'at')::timestamptz = (SELECT max(sent_at) FROM deliveries WHERE notice_id = ?)
                    AND body::jsonb -> 'payload' ->> 'recipientId' = ? FROM outbox WHERE event_key = ?""")
                .params(notice, person.toString(), notice.toString()).query(Boolean.class).single());
        UUID nowhere = ask(UUID.randomUUID(), "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.");
        job.runDue();
        assertEquals(List.of("NoticeFailed"), results(nowhere));
    }

    @Test
    void aRetryByHandLeavesAnEmailThatIsBeingSentAlone() throws Exception {
        doThrow(new MailSendException("x")).when(mail).send(any(), any(), any());
        UUID notice = ask(person, "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.");
        job.runDue();
        reset(mail);
        doAnswer(a -> {
            call(post(ADMIN + "/" + notice + "/retry"), "ADMIN").andExpect(status().isOk());
            assertEquals(0L, jdbc.sql("SELECT count(*) FROM deliveries WHERE notice_id = ? AND channel = 'EMAIL' AND next_try_at <= now()").param(notice).query(Long.class).single());
            return null;
        }).when(mail).send(any(), any(), any());
        call(post(ADMIN + "/" + notice + "/retry"), "ADMIN").andExpect(status().isOk()); // waiting for its next try: now
        job.runDue();
        assertEquals("SENT|2|", email(notice));
        verify(mail, times(1)).send(any(), any(), any());
    }

    @Test
    void anAdminMarksAnEmailThatCameBack() throws Exception {
        UUID notice = ask(person, "SESSION_COMPLETED", "Xác nhận buổi học", "Bạn có 24 giờ.");
        String url = ADMIN + "/" + notice + "/returned";
        String reason = "{\"reason\":\" Hộp thư không tồn tại \"}";
        call(post(url).contentType("application/json").content(reason), "ADMIN").andExpect(status().isConflict()); // not sent yet
        job.runDue();
        call(post(url).contentType("application/json").content(reason), "TUTOR").andExpect(status().isForbidden());
        call(post(url).contentType("application/json").content("{\"reason\":\" \"}"), "ADMIN").andExpect(status().isBadRequest());
        call(post(url).contentType("application/json").content(reason), "ADMIN").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.error").value("RETURNED"))
                .andExpect(jsonPath("$.returnReason").value("Hộp thư không tồn tại"));
        call(post(url).contentType("application/json").content(reason), "ADMIN").andExpect(status().isConflict());
        assertEquals(List.of("NoticeDelivered", "NoticeReturned"), results(notice));
        call(post(ADMIN + "/" + notice + "/retry"), "ADMIN").andExpect(status().isOk());
        job.runDue();
        assertEquals(List.of("NoticeDelivered", "NoticeReturned", "NoticeDelivered"), results(notice));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM deliveries WHERE notice_id = ? AND returned_by = ? AND return_reason IS NOT NULL")
                .params(notice, person).query(Long.class).single());
    }
}
