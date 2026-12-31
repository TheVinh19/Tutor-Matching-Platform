package vn.giasu.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.booking.IdentityClient.LearnerSnapshot;
import vn.giasu.common.security.JwtIssuer;

/** Which course a plan is in, and what each party sees of the other. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = BookingApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "booking.jobs.delay=3600000",
        "events.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
class CoursesPostgresTest {
    static final String PLANS = "/api/v1/bookings/plans";
    static final LearnerSnapshot AN = new LearnerSnapshot("Nguyễn Thị Hoa", "CHILD", "An", 8, "Lấy lại gốc", "Cầu Giấy, Hà Nội", UUID.randomUUID());

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;
    @MockitoBean TutorClient tutors;
    @MockitoBean Notifier notifier;
    @MockitoBean IdentityClient identity;
    MockMvc mvc;

    final UUID tutor = UUID.randomUUID();
    final UUID learner = UUID.randomUUID();
    final LocalDate today = Schedule.today();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(identity.learnerSnapshot(any())).thenReturn(AN);
        when(tutors.cards(any())).thenReturn(Map.of(tutor, new TutorClient.Card(tutor, "Trần Thị Bình", "/v1/tutors/photos/1")));
        when(tutors.requireApproved(any())).thenAnswer(inv -> new TutorClient.TutorProfile(inv.getArgument(0), "GS", "APPROVED", "FLEX", 1,
                List.of(new TutorClient.SubjectLevel("TOAN", "THPT")), false));
        for (int day = 1; day <= 7; day++) {
            jdbc.sql("INSERT INTO availability_slots (id, tutor_id, day_of_week, start_time, end_time, mode, effective_from) VALUES (?, ?, ?, '08:00', '22:00', 'FLEX', ?)")
                    .params(UUID.randomUUID(), tutor, day, today.minusDays(1)).update();
        }
    }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        req.header("Authorization", "Bearer " + issuer.issue(id, role, "x@t.vn", Duration.ofHours(1)).getTokenValue());
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }
    ResultActions asTutor(String path) throws Exception { return call(get(PLANS + path), tutor, "TUTOR", null).andExpect(status().isOk()); }
    ResultActions asLearner(String path) throws Exception { return call(get(PLANS + path), learner, "LEARNER", null).andExpect(status().isOk()); }

    UUID plan(String status, UUID renewedFrom) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO plans (id, learner_id, tutor_id, subject_code, level_code, mode, status, renewed_from) VALUES (?, ?, ?, 'TOAN', 'THPT', 'ONLINE', ?, ?)")
                .params(id, learner, tutor, status, renewedFrom).update();
        return id;
    }

    void session(UUID plan, LocalDate day, String from, String status) {
        OffsetDateTime start = day.atTime(LocalTime.parse(from)).atZone(Schedule.ZONE).toOffsetDateTime();
        jdbc.sql("INSERT INTO sessions (id, plan_id, tutor_id, learner_id, start_at, end_at, block_until, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), plan, tutor, learner, start, start.plusHours(2), start.plusHours(3), status).update();
    }

    UUID requested() throws Exception {
        return UUID.fromString(JsonPath.read(call(post(PLANS), learner, "LEARNER", """
                {"tutorId":"%s","subjectCode":"TOAN","levelCode":"THPT","mode":"ONLINE"}""".formatted(tutor)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.plan.id"));
    }

    static String of(UUID plan, String field) { return "$[?(@.id == '" + plan + "')]." + field; }

    @Test
    void renewalsAreOneCourseAndNothingElseIsMerged() throws Exception {
        UUID first = plan("HOAN_TAT_NGHIA_VU", null);
        UUID second = plan("CONFIRMED", first);
        UUID refused = plan("REJECTED", second);
        UUID third = plan("PROPOSED", second);
        UUID other = plan("CONFIRMED", null); // same people, same subject, asked for on its own
        UUID asked = plan("REQUESTED", null);
        UUID gone = plan("EXPIRED", null);
        ResultActions all = asLearner("/me").andExpect(jsonPath("$", hasSize(7)));
        for (UUID p : List.of(first, second, refused, third)) all.andExpect(jsonPath(of(p, "courseId"), contains(first.toString())));
        all.andExpect(jsonPath(of(other, "courseId"), contains(other.toString())))
                .andExpect(jsonPath(of(asked, "courseId"), contains(nullValue()))).andExpect(jsonPath(of(gone, "courseId"), contains(nullValue())));
        // The first period has another status than the one asked for.
        asTutor("/me?status=PROPOSED").andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].courseId").value(first.toString()));

        jdbc.sql("UPDATE plans SET reject_reason = 'Kín lịch' WHERE id = ?").param(refused).update();
        session(first, today.minusDays(30), "08:00", "CONFIRMED");
        session(first, today.minusDays(29), "08:00", "CONFIRMED");
        session(first, today.minusDays(28), "08:00", "RELEASED");
        session(second, today.plusDays(1), "08:00", "SCHEDULED");
        for (UUID p : List.of(first, third)) {
            asLearner("/" + p).andExpect(jsonPath("$.periods", hasSize(4))).andExpect(jsonPath("$.periods[0].planId").value(first.toString()))
                    .andExpect(jsonPath("$.periods[?(@.planId == '" + refused + "')].status", contains("REJECTED")))
                    .andExpect(jsonPath("$.periods[?(@.planId == '" + refused + "')].rejectReason", contains("Kín lịch")))
                    .andExpect(jsonPath("$.periods[0].sessionCounts", is(Map.of("CONFIRMED", 2))))
                    .andExpect(jsonPath("$.periods[?(@.planId == '" + second + "')].sessionCounts.SCHEDULED", contains(1)));
        }
    }

    @Test
    void timetableAsksForHeldSessionsOnPurpose() throws Exception {
        UUID held = plan("PROPOSED", null);
        session(held, today.plusDays(1), "08:00", "HELD");
        session(held, today.plusDays(2), "08:00", "RELEASED");
        session(plan("CONFIRMED", null), today.plusDays(1), "18:00", "SCHEDULED");
        String mine = "/api/v1/bookings/sessions/me";
        for (var who : Map.of(tutor, "TUTOR", learner, "LEARNER").entrySet()) {
            call(get(mine), who.getKey(), who.getValue(), null).andExpect(jsonPath("$[*].status", contains("SCHEDULED")));
            call(get(mine + "?includeHeld=true"), who.getKey(), who.getValue(), null).andExpect(jsonPath("$[*].status", contains("HELD", "SCHEDULED")));
        }
        call(get(mine + "?includeHeld=true"), UUID.randomUUID(), "LEARNER", null).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void sessionsInShort() throws Exception {
        UUID running = plan("CONFIRMED", null);
        LocalDate monday = today.plusDays(8 - today.getDayOfWeek().getValue());
        session(running, monday.minusWeeks(2), "08:00", "CONFIRMED"); // the weekly time before a change
        session(running, monday, "18:00", "CANCELLED");
        session(running, monday.plusDays(3), "09:00", "SCHEDULED");
        session(running, monday.plusDays(7), "18:00", "SCHEDULED");
        session(running, monday.plusDays(10), "18:00", "SCHEDULED");
        session(running, monday.plusDays(11), "18:00", "RELEASED");
        asLearner("/me").andExpect(jsonPath("$[0].sessionCounts.CONFIRMED").value(1)).andExpect(jsonPath("$[0].sessionCounts.SCHEDULED").value(3))
                .andExpect(jsonPath("$[0].sessionCounts.RELEASED").doesNotExist())
                .andExpect(jsonPath("$[0].weekly[*].dayOfWeek", contains(1, 4))).andExpect(jsonPath("$[0].weekly[*].startTime", contains("18:00:00", "18:00:00")))
                .andExpect(jsonPath("$[0].nextSession.status").value("SCHEDULED")).andExpect(jsonPath("$[0].nextSession.mode").value("ONLINE"))
                .andExpect(jsonPath("$[0].nextSession.startAt").value(org.hamcrest.Matchers.startsWith(monday.plusDays(3).toString())));

        UUID asked = plan("REQUESTED", null);
        jdbc.sql("INSERT INTO plan_preferred_slots (plan_id, day_of_week, start_time) VALUES (?, 5, '18:00'), (?, 2, '18:00')").params(asked, asked).update();
        asTutor("/me?status=REQUESTED").andExpect(jsonPath("$[0].weekly[*].dayOfWeek", contains(2, 5))).andExpect(jsonPath("$[0].nextSession").value(nullValue()))
                .andExpect(jsonPath("$[0].sessionCounts.length()").value(0));
    }

    @Test
    void tutorSeesTheLearnerAsTheyWereWhenAsking() throws Exception {
        UUID old = plan("REQUESTED", null);
        UUID asked = requested();
        when(identity.learnerSnapshot(any())).thenReturn(new LearnerSnapshot("Nguyễn Thị Hoa", "CHILD", "Bống", 3, null, null, null)); // the profile changes later
        asTutor("/me").andExpect(jsonPath(of(asked, "partner.name"), contains("Nguyễn Thị Hoa"))).andExpect(jsonPath(of(asked, "partner.learner.studentName"), contains("An")))
                .andExpect(jsonPath(of(asked, "partner.learner.grade"), contains(8))).andExpect(jsonPath(of(asked, "partner.learner.goal"), contains(nullValue())))
                .andExpect(jsonPath(of(old, "partner.name"), contains(nullValue())));
        asTutor("/" + asked).andExpect(jsonPath("$.partner.learner.goal").value("Lấy lại gốc")).andExpect(jsonPath("$.partner.learner.area").value("Cầu Giấy, Hà Nội"));

        // The learner sees the tutor, and nothing about the profile goes to the other readers of a plan.
        asLearner("/" + asked).andExpect(jsonPath("$.partner.name").value("Trần Thị Bình")).andExpect(jsonPath("$.partner.avatarUrl").value("/v1/tutors/photos/1")).andExpect(jsonPath("$.partner.learner").value(nullValue()));
        for (String path : List.of(PLANS + "/" + asked, "/api/v1/bookings/admin/plans")) {
            String seen = call(get(path), UUID.randomUUID(), "ADMIN", null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(seen).doesNotContain("Hoa", "Lấy lại gốc", "Cầu Giấy", "\"An\"");
        }
        call(get(PLANS + "/" + asked), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());

        call(post(PLANS + "/" + asked + "/reject"), tutor, "TUTOR", "{\"reason\":\"Kín lịch\"}").andExpect(status().isOk());
        asTutor("/" + asked).andExpect(jsonPath("$.partner.learner.studentName").value("An"))
                .andExpect(jsonPath("$.partner.learner.goal").value(nullValue())).andExpect(jsonPath("$.partner.learner.area").value(nullValue()));
    }

    @Test
    void pagesWorkWithoutTheNames() throws Exception {
        when(tutors.cards(any())).thenReturn(Map.of());
        when(identity.learnerSnapshot(any())).thenReturn(new LearnerSnapshot(null, null, null, null, null, null, null));
        UUID asked = requested();
        asLearner("/me").andExpect(jsonPath("$[0].partner.id").value(tutor.toString())).andExpect(jsonPath("$[0].partner.name").value(nullValue()));
        asTutor("/" + asked).andExpect(jsonPath("$.partner.name").value(nullValue()));
    }

    @Test
    void pictureOfTheLearnerNeedsAConfirmedPlanOfThisTutor() throws Exception {
        UUID picture = AN.avatarId();
        when(identity.avatarIds(any())).thenReturn(Map.of(learner, picture));
        when(identity.avatar(learner, picture)).thenReturn(new byte[] {1, 2, 3});
        UUID asked = requested();
        UUID paid = requested();
        jdbc.sql("UPDATE plans SET status = 'CONFIRMED' WHERE id = ?").param(paid).update();
        UUID old = plan("CONFIRMED", null); // from before the picture was kept with the plan
        asTutor("/me").andExpect(jsonPath(of(asked, "partner.avatarUrl"), contains(nullValue())))
                .andExpect(jsonPath(of(paid, "partner.avatarUrl"), contains(endsWith("/plans/" + paid + "/learner-avatar?v=" + picture))))
                .andExpect(jsonPath(of(old, "partner.avatarUrl"), contains(nullValue())));
        String url = PLANS + "/%s/learner-avatar";
        call(get(url.formatted(paid)), tutor, "TUTOR", null).andExpect(status().isOk()).andExpect(content().bytes(new byte[] {1, 2, 3}));
        call(get(url.formatted(asked)), tutor, "TUTOR", null).andExpect(status().isConflict());
        call(get(url.formatted(paid)), UUID.randomUUID(), "TUTOR", null).andExpect(status().isForbidden());
        for (String role : List.of("ADMIN", "SUPPORT", "LEARNER")) call(get(url.formatted(paid)), learner, role, null).andExpect(status().isForbidden());
        call(get(url.formatted(old)), tutor, "TUTOR", null).andExpect(status().isNotFound());
        // The parent asks for the other child: the tutor of the first one does not see that one.
        when(identity.avatarIds(any())).thenReturn(Map.of(learner, UUID.randomUUID()));
        when(identity.avatar(learner, picture)).thenReturn(null);
        asTutor("/me").andExpect(jsonPath(of(paid, "partner.avatarUrl"), contains(nullValue())));
        call(get(url.formatted(paid)), tutor, "TUTOR", null).andExpect(status().isNotFound());
    }

    @Test
    void menuCountsWhatWaitsForThisPerson() throws Exception {
        plan("REQUESTED", null);
        plan("REQUESTED", null);
        UUID payable = plan("PROPOSED", null);
        UUID late = plan("PROPOSED", null);
        plan("CONFIRMED", null);
        jdbc.sql("UPDATE plans SET hold_expires_at = app_now() + interval '1 hour' WHERE id = ?").param(payable).update();
        jdbc.sql("UPDATE plans SET hold_expires_at = app_now() - interval '1 minute' WHERE id = ?").param(late).update();
        asTutor("/me/waiting-count").andExpect(jsonPath("$.waiting").value(2));
        asLearner("/me/waiting-count").andExpect(jsonPath("$.waiting").value(1));
        call(get(PLANS + "/me/waiting-count"), learner, "SUPPORT", null).andExpect(status().isForbidden());
    }

    @Test
    void renewalCannotBeMovedIntoTheOldPeriod() throws Exception {
        UUID old = plan("CONFIRMED", null);
        jdbc.sql("UPDATE plans SET start_date = ?, end_date = ? WHERE id = ?").params(today, today.plusDays(20), old).update();
        UUID next = plan("REQUESTED", old);
        String json = "{\"startDate\":\"%s\",\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"08:00\"}]}";
        call(post(PLANS + "/" + next + "/propose"), tutor, "TUTOR", json.formatted(today.plusDays(20))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        call(post(PLANS + "/" + next + "/propose"), tutor, "TUTOR", json.formatted(today.plusDays(21))).andExpect(status().isOk());
    }

    /** The upgrade of a database in use: old plans stay as they are, and nobody's name is filled in afterwards. */
    @Test
    void upgradeFromV11KeepsPlansAndNamesNobody() {
        var settings = Flyway.configure().dataSource(dataSource).schemas("upgrade").defaultSchema("upgrade").locations("classpath:db/migration");
        settings.target("11").load().migrate();
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO upgrade.plans (id, learner_id, tutor_id, subject_code, level_code, mode, status) VALUES (?, ?, ?, 'TOAN', 'THPT', 'ONLINE', 'CONFIRMED')")
                .params(id, learner, tutor).update();
        Map<String, Object> before = jdbc.sql("SELECT * FROM upgrade.plans WHERE id = ?").param(id).query().singleRow();
        settings.target("latest").load().migrate();
        Map<String, Object> after = jdbc.sql("SELECT * FROM upgrade.plans WHERE id = ?").param(id).query().singleRow();
        assertThat(after).containsAllEntriesOf(before);
        assertThat(after.get("learner_name")).isNull();
    }
}
