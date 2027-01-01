package vn.giasu.tutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.events.OutboxRelay;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.ranks.RankFlags;

/** Profiles, approval, search filters and reviews against real PostgreSQL. booking-service is mocked. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = TutorApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "tutor.exp.sync-delay=3600000", "events.relay.enabled=false"})
class TutorApiPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JwtIssuer issuer;
    @MockitoBean BookingClient booking;
    @MockitoBean PaymentClient payment;
    @MockitoBean IdentityClient identity;
    @MockitoSpyBean RankFlags flags;
    MockMvc mvc;
    final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(booking.expSources(any(), any(), any())).thenReturn(sources(List.of(), 0, 0, 0, 0, 0));
    }

    @Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc;

    static BookingClient.ExpSources sources(List<BookingClient.ExpEvent> events, int taught, int failed, int learners, int renewals, int open) {
        return new BookingClient.ExpSources(events, new BookingClient.ExpStats(taught, failed, learners, renewals, open, 0), List.of(), List.of(), List.of());
    }

    static BookingClient.ExpEvent event(String key, String type, int points) {
        return new BookingClient.ExpEvent(key, type, points, "SESSION", UUID.randomUUID(), Instant.now());
    }

    String token(UUID id, String role) { return "Bearer " + issuer.issue(id, role, role.toLowerCase() + "@t.vn", Duration.ofHours(1)).getTokenValue(); }

    ResultActions call(MockHttpServletRequestBuilder req, UUID id, String role, String json) throws Exception {
        if (id != null) req.header("Authorization", token(id, role));
        if (json != null) req.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(req);
    }

    /** In person: sets out from Cầu Giấy, Hà Nội, and goes 5 km. */
    static String profileJson(String mode, String subjects) {
        return """
                {"fullName":"Gia sư Test","bio":"Giới thiệu","experience":"2 năm","teachingMode":"%s",
                 "subjects":[%s],"travelRange":%s}""".formatted(mode, subjects, "ONLINE".equals(mode) ? null : rangeJson(21.0362, 105.7906, 5));
    }

    static String rangeJson(double lat, double lng, int km) {
        return "{\"lat\":%s,\"lng\":%s,\"ward\":\"Cầu Giấy\",\"province\":\"Hà Nội\",\"radiusKm\":%d}".formatted(lat, lng, km);
    }

    static String videoJson(String url, String subject) { return "{\"url\":\"" + url + "\",\"title\":\"Bài giảng mẫu\"," + subject.substring(1); }

    static String evidenceJson(String kind, String title, String... subjects) {
        return "{\"kind\":\"%s\",\"title\":\"%s\",\"url\":\"https://drive.google.com/x\",\"subjectCodes\":[%s]}".formatted(kind, title,
                java.util.Arrays.stream(subjects).map(s -> "\"" + JsonPath.<String>read(s, "$.subjectCode") + "\"").collect(java.util.stream.Collectors.joining(",")));
    }

    /** Adds evidence as the tutor and returns its id. */
    int addEvidence(UUID tutor, String kind, String title, String... subjects) throws Exception {
        List<Integer> ids = JsonPath.read(call(post("/api/v1/tutors/me/evidence"), tutor, "TUTOR", evidenceJson(kind, title, subjects))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.evidence[*].id");
        return ids.get(ids.size() - 1);
    }

    ResultActions decideSubject(UUID tutor, String subject, boolean approve) throws Exception {
        return call(post("/api/v1/tutors/admin/subjects/" + (approve ? "approve" : "reject")), admin, "ADMIN",
                "{\"accountId\":\"" + tutor + "\",\"reason\":\"Cần bổ sung minh chứng\",\"subjectCode\":\"" + JsonPath.<String>read(subject, "$.subjectCode")
                        + "\",\"levelCodes\":[\"" + JsonPath.<String>read(subject, "$.levelCode") + "\"]}");
    }

    void approveDeclaredSubjects(UUID tutor, String subjects) throws Exception {
        for (String s : subjects.split("(?<=}),")) decideSubject(tutor, s, true).andExpect(status().isOk());
    }

    /** Creates a tutor with an approved profile and an approved video (public, P12) and returns its id. */
    UUID approvedTutor(String mode, String subjects) throws Exception {
        UUID tutor = UUID.randomUUID();
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson(mode, subjects)).andExpect(status().isOk());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());
        approveDeclaredSubjects(tutor, subjects);
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        String video = JsonPath.read(call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKQ", subjects.split("(?<=}),")[0]))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.videos[0].id");
        call(post("/api/v1/tutors/admin/videos/" + video + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        return tutor;
    }

    @Test
    void catalogIsPublic() throws Exception {
        call(get("/api/v1/tutors/catalog"), null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjects[*].code", hasItem("TOAN")));
    }

    @Test
    void submitApproveThenSearchableOnceAcrossManySubjects() throws Exception {
        UUID tutor = UUID.randomUUID();
        String subjects = "{\"subjectCode\":\"TOAN\",\"levelCode\":\"THPT\"},{\"subjectCode\":\"ANH\",\"levelCode\":\"THPT\"}";
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("OFFLINE", subjects))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"));
        call(get("/api/v1/tutors/search?subjects=TOAN"), null, null, null)
                .andExpect(jsonPath("$.items[*].accountId", not(hasItem(tutor.toString()))));

        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("PENDING"));
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("OFFLINE", subjects))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_LOCKED"));
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isNotFound());
        call(get("/api/v1/tutors/admin/profiles?view=PENDING&size=50"), admin, "ADMIN", null)
                .andExpect(jsonPath("$.items[*].accountId", hasItem(tutor.toString())));

        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/approve"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
        approveDeclaredSubjects(tutor, subjects);
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/approve"), admin, "ADMIN", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile.status").value("APPROVED"))
                .andExpect(jsonPath("$.history[*].action", hasItem("APPROVE")));
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/approve"), admin, "ADMIN", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));

        // P12: approved but no approved video yet -> still hidden.
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isNotFound());
        String video = JsonPath.read(call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR",
                        videoJson("https://youtu.be/aqz-KE-bpKQ", "{\"subjectCode\":\"TOAN\",\"levelCode\":\"THPT\"}"))
                .andReturn().getResponse().getContentAsString(), "$.videos[0].id");
        call(post("/api/v1/tutors/admin/videos/" + video + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());

        String body = call(get("/api/v1/tutors/search?subjects=TOAN,ANH&size=50"), null, null, null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$.items[*].accountId");
        org.junit.jupiter.api.Assertions.assertEquals(1, ids.stream().filter(tutor.toString()::equals).count(), "each tutor appears once");

        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isOk()).andExpect(jsonPath("$.rank").value(1));
    }

    @Test
    void searchFiltersByModeLevelAndRank() throws Exception {
        UUID offline = approvedTutor("OFFLINE", "{\"subjectCode\":\"HOA\",\"levelCode\":\"THCS\"}");
        UUID online = approvedTutor("ONLINE", "{\"subjectCode\":\"HOA\",\"levelCode\":\"THPT\"}");
        String base = "/api/v1/tutors/search?size=50&subjects=HOA";
        call(get(base + "&mode=ONLINE"), null, null, null)
                .andExpect(jsonPath("$.items[*].accountId", hasItem(online.toString())))
                .andExpect(jsonPath("$.items[*].accountId", not(hasItem(offline.toString()))));
        call(get(base + "&level=THCS"), null, null, null)
                .andExpect(jsonPath("$.items[*].accountId", hasItem(offline.toString())))
                .andExpect(jsonPath("$.items[*].accountId", not(hasItem(online.toString()))));
        call(get(base + "&ranks=2,3"), null, null, null)
                .andExpect(jsonPath("$.items[*].accountId", not(hasItem(offline.toString()))));
        call(get(base + "&mode=WHATEVER"), null, null, null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void cardsShowFeesFreeDaysAndPublicReviewsAndStayWithoutTheOtherServices() throws Exception {
        String subject = newSubject("CARD_A");
        UUID flex = approvedTutor("FLEX", subject);
        when(payment.rankPricesSoon()).thenReturn(List.of(new PaymentClient.RankPrice(1, Mode.OFFLINE, 250000), new PaymentClient.RankPrice(1, Mode.ONLINE, 200000),
                new PaymentClient.RankPrice(2, Mode.ONLINE, 300000)));
        when(booking.freeDays(eq(List.of(flex)), eq(AppTime.today().plusDays(1)), eq(4))).thenReturn(List.of(new BookingClient.FreeDays(flex, Mode.ONLINE, List.of(2, 4))));
        for (String flags : List.of("false, false", "true, false", "false, true")) {
            jdbc.sql("INSERT INTO reviews (id, plan_id, tutor_id, learner_id, content, hidden, excluded) VALUES (?, ?, ?, ?, 'Dạy rất dễ hiểu', " + flags + ")")
                    .params(UUID.randomUUID(), UUID.randomUUID(), flex, UUID.randomUUID()).update();
        }
        String search = "/api/v1/tutors/search?subjects=CARD_A";
        call(get(search), null, null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].fees[*].perSession", is(List.of(200000, 250000))))
                .andExpect(jsonPath("$.items[0].freeDays[0].days", is(List.of(2, 4)))).andExpect(jsonPath("$.items[0].freeDays[1].days").isEmpty())
                .andExpect(jsonPath("$.items[0].reviewCount").value(1)).andExpect(jsonPath("$.items[0].taughtSessions").value(0))
                .andExpect(jsonPath("$.items[0].newcomer").value(true));
        recommend("subjects=CARD_A&level=THPT").andExpect(jsonPath("$.items[0].tutor.fees[0].perSession").value(200000));

        // A rank without both prices, then no answer at all: the cards stay.
        jdbc.sql("UPDATE tutor_profiles SET rank = 2 WHERE account_id = ?").param(flex).update();
        call(get(search), null, null, null).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].fees").value(org.hamcrest.Matchers.nullValue()));
        when(payment.rankPricesSoon()).thenThrow(PaymentClient.unavailable());
        when(booking.freeDays(any(), any(), anyInt())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x"));
        call(get(search), null, null, null).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].fees").value(org.hamcrest.Matchers.nullValue())).andExpect(jsonPath("$.items[0].freeDays").value(org.hamcrest.Matchers.nullValue()));
        // Where the schedule decides who is listed it is still an error.
        when(booking.tutorsAvailable(anyInt(), any(), any(), any(), any(), any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x"));
        call(get(search + "&day=2&from=18:00&to=20:00"), null, null, null).andExpect(status().isServiceUnavailable());
    }

    static final double KM_PER_DEGREE = 6371 * Math.PI / 180;

    /** Tutor ids for learners who study at (lat, lng), in the order asked for. */
    List<String> at(double lat, double lng, String query) throws Exception {
        return JsonPath.read(mvc.perform(form("/api/v1/tutors/search", "size=50&mode=OFFLINE&lat=" + lat + "&lng=" + lng + "&" + query))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.items[*].accountId");
    }

    ResultActions range(UUID tutor, String json) throws Exception { return call(put("/api/v1/tutors/me/travel-range"), tutor, "TUTOR", json); }

    @Test
    void searchInPersonFindsWhoTravelsThatFar() throws Exception {
        String subject = newSubject("TRAVEL_A");
        String q = "subjects=TRAVEL_A";
        // On the grid, so the distances are exact: near goes 2 km, far 20 km from 10 km further north.
        UUID near = approvedTutor("OFFLINE", subject), far = approvedTutor("FLEX", subject), online = approvedTutor("ONLINE", subject);
        UUID unset = approvedTutor("OFFLINE", subject);
        range(near, rangeJson(21, 105.8, 2)).andExpect(status().isOk());
        range(far, rangeJson(21.09, 105.8, 20)).andExpect(status().isOk());
        jdbc.sql("UPDATE tutor_profiles SET origin_lat = NULL, origin_lng = NULL, origin_ward = NULL, origin_province = NULL, travel_radius_km = NULL WHERE account_id = ?")
                .param(unset).update();

        assertEquals(List.of(near.toString(), far.toString()), at(21, 105.8, q + "&sort=NEAREST"));
        assertEquals(List.of(near.toString(), far.toString()), at(21 + 1.99 / KM_PER_DEGREE, 105.8, q + "&sort=NEAREST"));
        assertEquals(List.of(far.toString()), at(21 + 2.01 / KM_PER_DEGREE, 105.8, q));
        assertEquals(List.of(), at(10.77, 106.7, q));
        mvc.perform(form("/api/v1/tutors/search", q + "&mode=OFFLINE&sort=NEAREST&size=1&page=1&lat=21&lng=105.8")).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].accountId").value(far.toString())).andExpect(jsonPath("$.items[0].distanceKm").value(10));

        // Without a place, or not in person, the place plays no part and no distance is told.
        String all = "/api/v1/tutors/search?size=50&" + q;
        call(get(all), null, null, null).andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.items[0].distanceKm").doesNotExist());
        mvc.perform(form("/api/v1/tutors/search", q + "&mode=ONLINE&lat=10.77&lng=106.7")).andExpect(jsonPath("$.items[*].accountId",
                org.hamcrest.Matchers.containsInAnyOrder(far.toString(), online.toString()))).andExpect(jsonPath("$.items[0].distanceKm").doesNotExist());

        // Free only online at that hour: not for a lesson in person.
        when(booking.tutorsAvailable(anyInt(), any(), any(), any(), any(), eq(ProfileStore.Mode.OFFLINE))).thenReturn(List.of(near));
        assertEquals(List.of(near.toString()), at(21, 105.8, q + "&day=2&from=18:00&to=20:00"));

        call(get(all + "&mode=OFFLINE&lat=21&lng=105.8"), null, null, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOCATION_IN_URL"));
        call(get(all + "&sort=NEAREST"), null, null, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOCATION_REQUIRED"));
        for (String place : List.of("lat=21", "lat=48.85&lng=2.35", "lat=NaN&lng=105.8")) {
            mvc.perform(form("/api/v1/tutors/search", q + "&mode=OFFLINE&" + place)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LOCATION"));
        }
    }

    @Test
    void aTutorSetsTheRangeAndNobodyElseLearnsWhereTheyLive() throws Exception {
        String subject = newSubject("TRAVEL_B");
        UUID tutor = UUID.randomUUID();
        range(tutor, rangeJson(21.03621, 105.79063, 5)).andExpect(status().isNotFound());
        String withoutRange = profileJson("OFFLINE", subject).replaceFirst("\"travelRange\":\\{[^}]*}", "\"travelRange\":null");
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", withoutRange).andExpect(status().isOk()).andExpect(jsonPath("$.travelRange").doesNotExist());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TRAVEL_RANGE_NOT_SET"));
        range(tutor, rangeJson(21.03621, 105.79063, 5)).andExpect(status().isOk()).andExpect(jsonPath("$.travelRange.lat").value(21.03621))
                .andExpect(jsonPath("$.travelRange.radiusKm").value(5));
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", withoutRange).andExpect(jsonPath("$.travelRange.radiusKm").value(5)); // leaving it out keeps it
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());

        UUID approved = approvedTutor("FLEX", subject);
        range(approved, rangeJson(21.03621, 105.79063, 3)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        for (String bad : List.of(rangeJson(21, 105.8, 1), rangeJson(21, 105.8, 21), rangeJson(48.85, 2.35, 5), rangeJson(21, 105.8, 5).replace("Cầu Giấy", " "))) {
            range(approved, bad).andExpect(status().isBadRequest());
        }
        call(put("/api/v1/tutors/me/travel-range"), approved, "LEARNER", rangeJson(21, 105.8, 5)).andExpect(status().isForbidden());

        String page = publicPage(approved).andExpect(jsonPath("$.ward").value("Cầu Giấy")).andReturn().getResponse().getContentAsString();
        String found = mvc.perform(form("/api/v1/tutors/search", "subjects=TRAVEL_B&mode=OFFLINE&lat=21.036&lng=105.79")).andExpect(jsonPath("$.total").value(1))
                .andReturn().getResponse().getContentAsString();
        String travel = "/api/v1/tutors/" + approved + "/travel", place = "{\"lat\":21.036,\"lng\":105.79}";
        String asked = mvc.perform(form(travel, "lat=21.036&lng=105.79")).andExpect(status().isOk()).andExpect(jsonPath("$.within").value(true)).andExpect(jsonPath("$.km").value(0))
                .andReturn().getResponse().getContentAsString();
        for (String seen : List.of(page, found, asked)) {
            for (String secret : List.of("21.036", "105.79", "origin", "match", "travelRange", "radius\":")) {
                org.junit.jupiter.api.Assertions.assertFalse(seen.contains(secret), secret + " in " + seen);
            }
        }
        mvc.perform(form(travel, "lat=21.2&lng=105.79")).andExpect(jsonPath("$.within").value(false)).andExpect(jsonPath("$.km").value(18));
        mvc.perform(form(travel, "lat=21.2")).andExpect(status().isBadRequest());
        mvc.perform(form("/api/v1/tutors/" + tutor + "/travel", "lat=21&lng=105.8")).andExpect(status().isNotFound()); // not public yet
        String internal = "/api/v1/tutors/internal/" + approved + "/travel";
        call(post(internal), approved, "TUTOR", place).andExpect(status().isForbidden());
        call(post(internal), UUID.randomUUID(), "SERVICE", place).andExpect(status().isOk()).andExpect(jsonPath("$.radiusKm").value(3));
        call(post("/api/v1/tutors/internal/" + approvedTutor("ONLINE", subject) + "/travel"), UUID.randomUUID(), "SERVICE", place)
                .andExpect(jsonPath("$.set").value(false)).andExpect(jsonPath("$.within").doesNotExist());
        // Two homes in one square of the grid cannot be told apart, wherever someone searches from.
        assertEquals(1, jdbc.sql("""
                SELECT count(DISTINCT (round((lat / 0.002)::numeric) * 0.002)) FROM (VALUES (21.0352), (21.0360), (21.0368)) v (lat)""").query(Integer.class).single());
    }

    List<String> found(String query) throws Exception {
        return JsonPath.read(call(get("/api/v1/tutors/search?subjects=DIA&level=LUYEN_THI&" + query), null, null, null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.items[*].accountId");
    }

    @Test
    void searchSortsTheWholeFilteredResultBeforePaging() throws Exception {
        String subject = "{\"subjectCode\":\"DIA\",\"levelCode\":\"LUYEN_THI\"}";
        UUID a = approvedTutor("ONLINE", subject);
        UUID b = approvedTutor("ONLINE", subject);
        UUID c = approvedTutor("OFFLINE", subject); // never synced: counts as zero
        when(booking.expSources(eq(a), any(), any())).thenReturn(new BookingClient.ExpSources(List.of(), new BookingClient.ExpStats(5, 0, 2, 0, 0, 2), List.of(), List.of(), List.of()));
        when(booking.expSources(eq(b), any(), any())).thenReturn(new BookingClient.ExpSources(List.of(), new BookingClient.ExpStats(9, 0, 7, 0, 0, 1), List.of(), List.of(), List.of()));
        for (UUID t : List.of(a, b)) call(get("/api/v1/tutors/me/exp"), t, "TUTOR", null).andExpect(status().isOk());
        jdbc.sql("UPDATE tutor_profiles SET rank = 3 WHERE account_id = ?").param(c).update();
        jdbc.sql("UPDATE tutor_profiles SET rank = 2 WHERE account_id = ?").param(a).update();
        String approvedOn = "UPDATE approval_history SET created_at = now() - make_interval(days => ?) WHERE account_id = ? AND action = 'APPROVE'";
        jdbc.sql(approvedOn).params(1, a).update();
        jdbc.sql(approvedOn).params(10, b).update();
        jdbc.sql(approvedOn).params(5, c).update();
        // Approved again today: the first approval is what counts.
        jdbc.sql("INSERT INTO approval_history (account_id, action, actor_id) VALUES (?, 'APPROVE', ?)").params(b, admin).update();

        String A = a.toString(), B = b.toString(), C = c.toString();
        assertEquals(List.of(A, B, C), found("sort=POPULAR"));
        assertEquals(List.of(B, A, C), found("sort=EXPERIENCE"));
        assertEquals(List.of(A, C, B), found("sort=NEWEST"));
        assertEquals(List.of(C, A, B), found("sort=RANK_DESC"));
        assertEquals(List.of(B, A, C), found("sort=RANK_ASC"));
        assertEquals(List.of(B, A), found("sort=EXPERIENCE&mode=ONLINE")); // sorted within the filters
        assertEquals(List.of(A), found("sort=EXPERIENCE&size=1&page=1"));

        // Three equal names: the pages together still hold each tutor once, in the default order.
        List<String> paged = new java.util.ArrayList<>();
        for (int page = 0; page < 3; page++) paged.addAll(found("size=1&page=" + page));
        assertEquals(found("sort=NAME"), paged);
        assertEquals(3, java.util.Set.copyOf(paged).size());

        call(get("/api/v1/tutors/search?sort=RELEVANCE"), null, null, null) // no such score yet
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void scheduleFilterUsesBookingAvailability() throws Exception {
        UUID tutor = approvedTutor("ONLINE", "{\"subjectCode\":\"SINH\",\"levelCode\":\"THPT\"}");
        when(booking.tutorsAvailable(anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of(tutor));
        call(get("/api/v1/tutors/search?subjects=SINH&day=2&from=18:00&to=20:00"), null, null, null)
                .andExpect(jsonPath("$.items[*].accountId", hasItem(tutor.toString())));
        when(booking.tutorsAvailable(anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of());
        call(get("/api/v1/tutors/search?subjects=SINH&day=2&from=18:00&to=20:00"), null, null, null)
                .andExpect(jsonPath("$.total").value(0));
        call(get("/api/v1/tutors/search?day=2&from=18:00"), null, null, null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SCHEDULE_FILTER"));

        // Several sessions: only tutors free for every one of them.
        UUID other = approvedTutor("ONLINE", "{\"subjectCode\":\"SINH\",\"levelCode\":\"THPT\"}");
        when(booking.tutorsAvailable(eq(2), any(), any(), any(), any(), any())).thenReturn(List.of(tutor, other));
        when(booking.tutorsAvailable(eq(3), any(), any(), any(), any(), any())).thenReturn(List.of(tutor));
        call(get("/api/v1/tutors/search?subjects=SINH&day=2&from=08:00&to=10:00&day=3&from=08:00&to=10:00"), null, null, null)
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].accountId").value(tutor.toString()));
        call(get("/api/v1/tutors/search?day=2&from=08:00&to=10:00&day=3&from=08:00"), null, null, null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SCHEDULE_FILTER"));
    }

    @Test
    void invalidProfilesAndRejectFlow() throws Exception {
        UUID tutor = UUID.randomUUID();
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("ONLINE", "{\"subjectCode\":\"XYZ\",\"levelCode\":\"THPT\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNKNOWN_CATALOG_CODE"))
                .andExpect(jsonPath("$.details[0]").value("XYZ"));
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("ONLINE", "{\"subjectCode\":\"SU\",\"levelCode\":\"TIEU_HOC\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LEVEL_NOT_ALLOWED"))
                .andExpect(jsonPath("$.details[0]").value("SU|TIEU_HOC"));
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("OFFLINE", "{\"subjectCode\":\"LY\",\"levelCode\":\"THPT\"}"))
                .andExpect(status().isOk());
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("OFFLINE", ""))
                .andExpect(status().isOk());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROFILE_INCOMPLETE"));
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("OFFLINE", "{\"subjectCode\":\"LY\",\"levelCode\":\"THPT\"}"))
                .andExpect(status().isOk());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/reject"), admin, "ADMIN", "{\"reason\":\"\"}")
                .andExpect(status().isBadRequest());
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/reject"), admin, "ADMIN", "{\"reason\":\"Thiếu minh chứng\"}")
                .andExpect(jsonPath("$.profile.status").value("REJECTED")).andExpect(jsonPath("$.profile.rejectReason").value("Thiếu minh chứng"));
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("OFFLINE", "{\"subjectCode\":\"LY\",\"levelCode\":\"THPT\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"));
        call(get("/api/v1/tutors/me/profile"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());
    }

    @Test
    void reviewRules() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        String json = "{\"planId\":\"" + plan + "\",\"content\":\"Gia sư dạy dễ hiểu, đúng giờ.\"}";

        when(booking.planEligibility(plan)).thenReturn(Optional.of(new BookingClient.PlanEligibility(plan, learner, tutor, "CONFIRMED", null, true)));
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", json).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_NOT_ALLOWED"));

        // Still owing obligations (open dispute): no review yet.
        when(booking.planEligibility(plan)).thenReturn(Optional.of(new BookingClient.PlanEligibility(plan, learner, tutor, "HET_KY_CON_NGHIA_VU", null, true)));
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", json).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_NOT_ALLOWED"));

        when(booking.planEligibility(plan)).thenReturn(Optional.of(new BookingClient.PlanEligibility(plan, learner, tutor, "HOAN_TAT_NGHIA_VU", Instant.now().minus(Duration.ofDays(15)), true)));
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", json).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_WINDOW_CLOSED"));

        when(booking.planEligibility(plan)).thenReturn(Optional.of(new BookingClient.PlanEligibility(plan, learner, tutor, "KET_THUC_CO_HOAN_MOT_PHAN", Instant.now().minus(Duration.ofDays(1)), true)));
        call(post("/api/v1/tutors/reviews"), UUID.randomUUID(), "LEARNER", json).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_PLAN_OWNER"));
        call(post("/api/v1/tutors/reviews"), tutor, "TUTOR", json).andExpect(status().isForbidden());
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", json).andExpect(status().isCreated());
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", json).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_EXISTS"));
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", "{\"planId\":\"" + plan + "\",\"content\":\"ngắn\"}").andExpect(status().isBadRequest());

        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].content").value("Gia sư dạy dễ hiểu, đúng giờ."));
    }

    @Test
    void internalProfileNeedsServiceRole() throws Exception {
        UUID tutor = approvedTutor("FLEX", "{\"subjectCode\":\"TOAN\",\"levelCode\":\"THCS\"}");
        call(get("/api/v1/tutors/internal/profiles/" + tutor), UUID.randomUUID(), "ADMIN", null).andExpect(status().isForbidden());
        call(get("/api/v1/tutors/internal/profiles/" + tutor), UUID.randomUUID(), "SERVICE", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.subjects[0].subjectCode").value("TOAN"));
    }

    /** Names for booking's lists, also of a tutor who is not approved (any more): old courses keep theirs. */
    @Test
    void internalCardsNameManyTutorsAtOnce() throws Exception {
        UUID approved = approvedTutor("FLEX", TOAN);
        UUID draft = UUID.randomUUID();
        jdbc.sql("INSERT INTO tutor_profiles (account_id, full_name, teaching_mode) VALUES (?, 'Nháp', 'ONLINE')").param(draft).update();
        String url = "/api/v1/tutors/internal/cards?ids=";
        call(get(url + approved), approved, "TUTOR", null).andExpect(status().isForbidden());
        call(get(url + approved + "," + draft + "," + UUID.randomUUID()), UUID.randomUUID(), "SERVICE", null).andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$[?(@.accountId == '" + draft + "')].fullName", hasItem("Nháp")));
        String many = java.util.stream.Stream.generate(() -> UUID.randomUUID().toString()).limit(101).collect(java.util.stream.Collectors.joining(","));
        call(get(url + many), UUID.randomUUID(), "SERVICE", null).andExpect(status().isBadRequest());
    }

    static final String TOAN = "{\"subjectCode\":\"TOAN\",\"levelCode\":\"THCS\"}";

    @Autowired vn.giasu.tutor.experience.ExpSyncJob syncJob;

    /** After one round over everybody, only the tutors booking names are asked for again. */
    @Test
    void syncAsksOnlyForTutorsWithChanges() throws Exception {
        UUID changed = approvedTutor("ONLINE", TOAN), quiet = approvedTutor("ONLINE", TOAN);
        syncJob.syncAll();
        when(booking.changedTutors(any())).thenReturn(List.of(changed));
        org.mockito.Mockito.clearInvocations(booking);
        when(booking.expSources(eq(changed), any(), any())).thenReturn(sources(List.of(event("session:x", "SESSION_ON_TIME", 10)), 1, 0, 0, 0, 0));
        syncJob.syncChanged();
        verify(booking, never()).expSources(eq(quiet), any(), any());
        assertEquals(10, jdbc.sql("SELECT sum(points)::int FROM exp_ledger WHERE tutor_id = ?").param(changed).query(Integer.class).single());

        // Booking fails half way: the next run asks from the same moment again, so nothing is lost.
        var since = org.mockito.ArgumentCaptor.forClass(Instant.class);
        when(booking.expSources(eq(changed), any(), any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x"));
        syncJob.syncChanged();
        syncJob.syncChanged();
        verify(booking, org.mockito.Mockito.times(3)).changedTutors(since.capture());
        assertEquals(since.getAllValues().get(1), since.getAllValues().get(2));
        org.mockito.Mockito.doReturn(sources(List.of(), 0, 0, 0, 0, 0)).when(booking).expSources(eq(changed), any(), any());
    }

    @Test
    void adminQueueIsPagedAndFoundByName() throws Exception {
        String name = "Đỗ Ánh " + UUID.randomUUID().toString().substring(0, 8);
        for (int i = 0; i < 3; i++) {
            UUID tutor = approvedTutor("ONLINE", TOAN);
            jdbc.sql("UPDATE tutor_profiles SET full_name = ? WHERE account_id = ?").params(name + " " + i, tutor).update();
        }
        String list = "/api/v1/tutors/admin/profiles?view=APPROVED&size=2&name={name}&page=";
        call(get(list + 0, name.toUpperCase()), admin, "ADMIN", null).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[*].fullName", is(List.of(name + " 0", name + " 1")))).andExpect(jsonPath("$.items[0].subjects[0].subjectCode").value("TOAN"));
        call(get(list + 1, name), admin, "ADMIN", null).andExpect(jsonPath("$.items[*].fullName", is(List.of(name + " 2"))));
        call(get(list + 0, "%"), admin, "ADMIN", null).andExpect(jsonPath("$.total").value(0)); // plain text, not a pattern
        call(get(list + 0, name), UUID.randomUUID(), "SUPPORT", null).andExpect(status().isForbidden());
        call(get("/api/v1/tutors/admin/profiles?size=51"), admin, "ADMIN", null).andExpect(status().isBadRequest());
    }

    @Test
    void reversedDecisionTakesExpBackOnce() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        var session = event("session:a", "SESSION_ON_TIME", 10);
        var period = event("period:p", "PERIOD_COMPLETED", 30);
        when(booking.expSources(eq(tutor), any(), any())).thenReturn(sources(List.of(session, period), 1, 0, 1, 0, 0));
        call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(40));
        // The appeal changes the outcome: neither the session nor the period counts any more.
        when(booking.expSources(eq(tutor), any(), any())).thenReturn(sources(List.of(), 0, 1, 0, 0, 0));
        for (int i = 0; i < 2; i++) {
            call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(0))
                    .andExpect(jsonPath("$.entries", org.hamcrest.Matchers.hasSize(4)));
        }
        // And back again.
        when(booking.expSources(eq(tutor), any(), any())).thenReturn(sources(List.of(session, period), 1, 0, 1, 0, 0));
        for (int i = 0; i < 2; i++) {
            call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(40))
                    .andExpect(jsonPath("$.entries", org.hamcrest.Matchers.hasSize(6)));
        }
    }

    /** What booking would answer: two learners, "a" with a session, "b" with a period and renewals; it leaves out what is excluded and names what is frozen. */
    void twoLearners(UUID tutor, BookingClient.PaidPlan a, List<BookingClient.PaidPlan> b, List<UUID> tests) {
        var all = java.util.stream.Stream.concat(java.util.stream.Stream.of(a), b.stream()).toList();
        when(booking.expSources(eq(tutor), any(), any())).thenAnswer(inv -> {
            java.util.Collection<UUID> out = new java.util.HashSet<>(inv.<java.util.Collection<UUID>>getArgument(1));
            out.addAll(tests);
            java.util.Collection<UUID> reviewing = inv.getArgument(2);
            var events = all.stream().filter(p -> !out.contains(p.id()))
                    .map(p -> new BookingClient.ExpEvent("period:" + p.id(), "PERIOD_COMPLETED", 30, "PLAN", p.id(), Instant.now())).toList();
            return new BookingClient.ExpSources(events, new BookingClient.ExpStats(100, 0, 3, 2, 0, 0), reviewing.stream().map(p -> "period:" + p).toList(),
                    all.stream().filter(p -> !tests.contains(p.id())).toList(), tests);
        });
    }

    static BookingClient.PaidPlan paid(UUID learner, boolean renewal, int daysAgo) {
        return new BookingClient.PaidPlan(UUID.randomUUID(), learner, renewal, Instant.now().minus(Duration.ofDays(daysAgo)));
    }

    ResultActions exp(UUID tutor, int points) throws Exception {
        return call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(points));
    }

    ResultActions judge(UUID flag, String outcome) throws Exception {
        return call(post("/api/v1/tutors/admin/ranks/fraud-flags/" + flag + "/decide"), admin, "ADMIN", "{\"outcome\":\"" + outcome + "\",\"reason\":\"Đã gọi hai bên\"}");
    }

    /** K19, P13: the same phone asks for a review; its EXP waits, then comes or goes with the decision, once however often it is synced. */
    @Test
    void aSharedPhoneHoldsExpUntilAnAdminDecides() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        UUID same = UUID.randomUUID();
        var a = paid(same, false, 30);
        var b = paid(UUID.randomUUID(), false, 30);
        twoLearners(tutor, a, List.of(b), List.of());
        exp(tutor, 60).andExpect(jsonPath("$.view.verifying").value(false));

        // The phone is changed to the tutor's own: what was earned stays, nothing is judged.
        when(identity.sharedPhones(any())).thenReturn(List.of(List.of(tutor, same)));
        for (int i = 0; i < 2; i++) exp(tutor, 60).andExpect(jsonPath("$.view.verifying").value(true)).andExpect(jsonPath("$.entries.length()").value(2));
        String url = "/api/v1/tutors/admin/ranks/" + tutor + "/fraud-flags";
        call(get(url), tutor, "TUTOR", null).andExpect(status().isForbidden());
        UUID flag = UUID.fromString(JsonPath.read(call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].kind").value("SHARED_PHONE"))
                .andExpect(jsonPath("$[0].status").value("REVIEWING")).andExpect(jsonPath("$[0].planIds[0]").value(a.id().toString())).andExpect(jsonPath("$[0].planIds.length()").value(1))
                .andReturn().getResponse().getContentAsString(), "$[0].id"));

        // A new period of the same learner waits too; the other learner's counts at once.
        var a2 = paid(same, false, 1);
        var b2 = paid(b.learnerId(), false, 1);
        twoLearners(tutor, a, List.of(b, a2, b2), List.of());
        for (int i = 0; i < 2; i++) exp(tutor, 90);
        call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].planIds.length()").value(2));

        judge(flag, "CONFIRMED").andExpect(jsonPath("$[0].status").value("CONFIRMED")).andExpect(jsonPath("$[0].decisions[0].reason").value("Đã gọi hai bên"));
        judge(flag, "CONFIRMED").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SAME_OUTCOME"));
        for (int i = 0; i < 2; i++) exp(tutor, 60).andExpect(jsonPath("$.entries.length()").value(4)).andExpect(jsonPath("$.view.verifying").value(false));

        judge(flag, "DISMISSED").andExpect(status().isOk());
        for (int i = 0; i < 2; i++) exp(tutor, 120).andExpect(jsonPath("$.entries.length()").value(6)); // a comes back, a2 comes for the first time
        call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].decisions.length()").value(2)); // not raised again
    }

    @Test
    void aConfirmedSignAsksAgainOnlyAboutNewPeriods() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        UUID one = UUID.randomUUID();
        UUID two = UUID.randomUUID();
        when(payment.sharedAccounts(any())).thenReturn(List.of(List.of(one, two)));
        var a = paid(one, false, 30);
        var b = paid(two, false, 30);
        twoLearners(tutor, a, List.of(b), List.of());
        exp(tutor, 0); // held before it was ever added
        String url = "/api/v1/tutors/admin/ranks/" + tutor + "/fraud-flags";
        UUID flag = UUID.fromString(JsonPath.read(call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$[0].kind").value("SHARED_ACCOUNT"))
                .andExpect(jsonPath("$[0].planIds.length()").value(2)).andReturn().getResponse().getContentAsString(), "$[0].id"));
        judge(flag, "CONFIRMED").andExpect(status().isOk());
        exp(tutor, 0).andExpect(jsonPath("$.entries.length()").value(0));
        var later = paid(one, false, 0);
        twoLearners(tutor, a, List.of(b, later), List.of());
        exp(tutor, 0).andExpect(jsonPath("$.view.verifying").value(true));
        call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].status").value("REVIEWING"))
                .andExpect(jsonPath("$[0].planIds.length()").value(1)).andExpect(jsonPath("$[0].planIds[0]").value(later.id().toString()));
    }

    @Test
    void threeRenewalsIn90DaysAskForAReviewAndStopTheRankFromGoingUp() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        UUID learner = UUID.randomUUID();
        var first = paid(learner, false, 120);
        twoLearners(tutor, first, List.of(paid(learner, true, 95), paid(learner, true, 60), paid(learner, true, 1)), List.of());
        jdbc.sql("INSERT INTO exp_ledger (id, tutor_id, source_key, type, points) VALUES (?, ?, 'test:bulk', 'SESSION_ON_TIME', 1200)").params(UUID.randomUUID(), tutor).update();
        jdbc.sql("UPDATE tutor_profiles SET rank_since = now() - interval '100 days' WHERE account_id = ?").param(tutor).update();
        exp(tutor, 1320).andExpect(jsonPath("$.view.verifying").value(false)).andExpect(jsonPath("$.view.flag").value("ELIGIBLE_UP")); // 94 days from first to last

        // The next one makes three within 90 days. The decision itself finds that out.
        var renewals = List.of(paid(learner, true, 95), paid(learner, true, 60), paid(learner, true, 30), paid(learner, true, 1));
        twoLearners(tutor, first, renewals, List.of());
        String decide = "/api/v1/tutors/admin/ranks/" + tutor + "/decide";
        call(post(decide), admin, "ADMIN", "{\"rank\":2,\"reason\":\"Đủ\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FRAUD_REVIEW"));
        call(get("/api/v1/tutors/admin/ranks/" + tutor), admin, "ADMIN", null).andExpect(jsonPath("$.view.flag").value("OK")).andExpect(jsonPath("$.view.verifying").value(true));
        String url = "/api/v1/tutors/admin/ranks/" + tutor + "/fraud-flags";
        UUID flag = UUID.fromString(JsonPath.read(call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].kind").value("DENSE_RENEWALS"))
                .andExpect(jsonPath("$[0].planIds.length()").value(4)).andReturn().getResponse().getContentAsString(), "$[0].id"));
        judge(flag, "DISMISSED").andExpect(status().isOk());
        call(post(decide), admin, "ADMIN", "{\"rank\":2,\"reason\":\"Đủ\"}").andExpect(jsonPath("$.view.rank").value(2));
        call(get(url), admin, "ADMIN", null).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void anAdminRaisesAFlagByHandAndTestPeriodsLoseTheirReview() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        UUID learner = UUID.randomUUID();
        var a = paid(learner, false, 30);
        var b = paid(learner, false, 1);
        twoLearners(tutor, a, List.of(b), List.of());
        exp(tutor, 60);
        for (var p : List.of(a, b)) when(booking.planEligibility(p.id())).thenReturn(Optional.of(new BookingClient.PlanEligibility(p.id(), learner, tutor, "HOAN_TAT_NGHIA_VU", Instant.now(), true)));
        String review = "{\"planId\":\"%s\",\"content\":\"Gia sư dạy dễ hiểu, đúng giờ.\"}";
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", review.formatted(a.id())).andExpect(status().isCreated());

        String url = "/api/v1/tutors/admin/ranks/" + tutor + "/fraud-flags";
        String doubt = "{\"reason\":\"Hai bên khai không khớp\",\"planIds\":[\"%s\"]}";
        UUID theirs = UUID.randomUUID();
        when(booking.planEligibility(theirs)).thenReturn(Optional.of(new BookingClient.PlanEligibility(theirs, learner, UUID.randomUUID(), "CONFIRMED", null, true)));
        call(post(url), admin, "ADMIN", doubt.formatted(theirs)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_THEIR_PLAN"));
        UUID flag = UUID.fromString(JsonPath.read(call(post(url), admin, "ADMIN", doubt.formatted(a.id())).andExpect(jsonPath("$[0].kind").value("MANUAL"))
                .andExpect(jsonPath("$[0].raisedBy").value(admin.toString())).andReturn().getResponse().getContentAsString(), "$[0].id"));
        exp(tutor, 60);
        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null).andExpect(jsonPath("$.length()").value(1)); // nothing is judged yet
        judge(flag, "CONFIRMED");
        exp(tutor, 30);
        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null).andExpect(jsonPath("$.length()").value(0));
        judge(flag, "DISMISSED");
        exp(tutor, 60);
        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null).andExpect(jsonPath("$.length()").value(1));

        twoLearners(tutor, a, List.of(b), List.of(a.id())); // booking says it was a test
        for (int i = 0; i < 2; i++) exp(tutor, 30);
        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null).andExpect(jsonPath("$.length()").value(0));
        when(booking.planEligibility(b.id())).thenReturn(Optional.of(new BookingClient.PlanEligibility(b.id(), learner, tutor, "HOAN_TAT_NGHIA_VU", Instant.now(), false)));
        call(post("/api/v1/tutors/reviews"), learner, "LEARNER", review.formatted(b.id())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_NOT_ALLOWED"));
    }

    @Test
    void expSyncIsIdempotentAndAdminDecidesRank() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        when(booking.expSources(eq(tutor), any(), any())).thenReturn(sources(List.of(event("session:a", "SESSION_ON_TIME", 10), event("session:b", "SESSION_ON_TIME", 10),
                event("period:p", "PERIOD_COMPLETED", 30), event("renewal:r", "RENEWAL", 50)), 100, 0, 3, 2, 0));
        call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(100));
        call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(100))
                .andExpect(jsonPath("$.entries", org.hamcrest.Matchers.hasSize(4))).andExpect(jsonPath("$.view.flag").value("OK"))
                .andExpect(jsonPath("$.view.completionRate").value(1.0));
        call(get("/api/v1/tutors/me/exp"), UUID.randomUUID(), "LEARNER", null).andExpect(status().isForbidden());

        // Enough EXP and 90 days at rank 1: flagged; the admin promotes one step only.
        jdbc.sql("INSERT INTO exp_ledger (id, tutor_id, source_key, type, points) VALUES (?, ?, 'test:bulk', 'SESSION_ON_TIME', 1100)")
                .params(UUID.randomUUID(), tutor).update();
        jdbc.sql("UPDATE tutor_profiles SET rank_since = now() - interval '100 days' WHERE account_id = ?").param(tutor).update();
        call(get("/api/v1/tutors/admin/ranks?flag=ELIGIBLE_UP"), admin, "ADMIN", null).andExpect(jsonPath("$[*].accountId", hasItem(tutor.toString())));
        String decide = "/api/v1/tutors/admin/ranks/" + tutor + "/decide";
        call(post(decide), admin, "ADMIN", "{\"rank\":3,\"reason\":\"Thử\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ELIGIBLE"));
        call(post(decide), tutor, "TUTOR", "{\"rank\":2,\"reason\":\"Đủ\"}").andExpect(status().isForbidden());
        call(post(decide), admin, "ADMIN", "{\"rank\":2,\"reason\":\"Đủ điều kiện P10\"}")
                .andExpect(jsonPath("$.view.rank").value(2)).andExpect(jsonPath("$.decisions[0].toRank").value(2));

        // Verified penalty: once per session; dropping under 1,200 flags the tutor, rank is not changed automatically.
        String penalty = "/api/v1/tutors/admin/ranks/" + tutor + "/penalties";
        String ref = "\"refType\":\"SESSION\",\"refId\":\"" + UUID.randomUUID() + "\"";
        call(post(penalty), admin, "ADMIN", "{\"points\":50,\"reason\":\"x\"," + ref + "}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PENALTY"));
        call(post(penalty), admin, "ADMIN", "{\"points\":30,\"reason\":\"Đến muộn 40 phút, đã xác minh\"," + ref + "}")
                .andExpect(jsonPath("$.view.exp").value(1170)).andExpect(jsonPath("$.view.rank").value(2)).andExpect(jsonPath("$.view.flag").value("MUST_REVIEW"));
        call(post(penalty), admin, "ADMIN", "{\"points\":100,\"reason\":\"x\"," + ref + "}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PENALTY_EXISTS"));
        call(post(decide), admin, "ADMIN", "{\"rank\":1,\"reason\":\"EXP dưới 1.200\"}").andExpect(jsonPath("$.view.rank").value(1));

        // EXP never shows below zero.
        jdbc.sql("INSERT INTO exp_ledger (id, tutor_id, source_key, type, points) VALUES (?, ?, 'test:neg', 'PENALTY', -5000)")
                .params(UUID.randomUUID(), tutor).update();
        call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(0));
    }

    @Test
    void entryRank2AndPublicNumbers() throws Exception {
        UUID tutor = UUID.randomUUID();
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("ONLINE", TOAN)).andExpect(status().isOk());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());
        String approve = "/api/v1/tutors/admin/profiles/" + tutor + "/approve";
        String entry = "{\"note\":\"Bằng ĐH + 2 năm dạy\",\"entryRank2\":true}";
        approveDeclaredSubjects(tutor, TOAN);
        int degree = addEvidence(tutor, "DEGREE", "Cử nhân Sư phạm Toán", TOAN);
        int experience = addEvidence(tutor, "EXPERIENCE", "2 năm dạy Toán THCS", TOAN);
        call(post("/api/v1/tutors/admin/evidence/" + degree + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        // Both groups submitted but only one approved: still not enough, and the failed approval leaves the profile pending.
        call(post(approve), admin, "ADMIN", entry).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVIDENCE_REQUIRED"))
                .andExpect(jsonPath("$.details[0]").value("TOAN"));
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.rank").value(1));
        call(post("/api/v1/tutors/admin/evidence/" + experience + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        call(post(approve), admin, "ADMIN", entry).andExpect(jsonPath("$.profile.rank").value(2));
        call(get("/api/v1/tutors/me/exp"), tutor, "TUTOR", null).andExpect(jsonPath("$.view.exp").value(1200))
                .andExpect(jsonPath("$.view.entryRank2").value(true)).andExpect(jsonPath("$.view.flag").value("OK"));

        // Rank 2 is account-wide, so a subject added later also needs both evidence groups.
        String ly = "{\"subjectCode\":\"LY\",\"levelCode\":\"THPT\"}";
        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", ly).andExpect(status().isOk());
        decideSubject(tutor, ly, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVIDENCE_REQUIRED"));
        for (String kind : List.of("DEGREE", "EXPERIENCE")) {
            call(post("/api/v1/tutors/admin/evidence/" + addEvidence(tutor, kind, "Vật lý", ly) + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        }
        decideSubject(tutor, ly, true).andExpect(status().isOk());

        // P12: not public until a video is approved; then shown with the 30-day newcomer label.
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isNotFound());
        call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://vimeo.com/1", TOAN)).andExpect(status().isBadRequest());
        for (int i = 0; i < 3; i++) {
            call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://www.youtube.com/watch?v=aqz-KE-bpK" + i, TOAN)).andExpect(status().isOk());
        }
        String extras = call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKQ", TOAN))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VIDEO_LIMIT")).andReturn().getResponse().getContentAsString();
        String video = JsonPath.read(call(get("/api/v1/tutors/me/extras"), tutor, "TUTOR", null).andReturn().getResponse().getContentAsString(), "$.videos[0].id");
        call(post("/api/v1/tutors/admin/videos/" + video + "/reject"), admin, "ADMIN", "{\"reason\":\"Không thấy giảng\"}")
                .andExpect(jsonPath("$.videos[0].status").value("REJECTED"));
        call(get("/api/v1/tutors/admin/profiles?view=NEW_ITEMS&size=50"), admin, "ADMIN", null).andExpect(jsonPath("$.items[*].accountId", hasItem(tutor.toString())));
        List<String> pending = JsonPath.read(call(get("/api/v1/tutors/admin/profiles/" + tutor + "/extras"), admin, "ADMIN", null).andReturn().getResponse().getContentAsString(),
                "$.videos[?(@.status == 'PENDING')].id");
        String second = pending.get(0);
        call(post("/api/v1/tutors/admin/videos/" + second + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(jsonPath("$.taughtSessions").value(0))
                .andExpect(jsonPath("$.completionRate").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.videos", org.hamcrest.Matchers.hasSize(1))).andExpect(jsonPath("$.newcomer").value(true));
        assertFalse(extras.isEmpty());
    }

    @Test
    void newSubjectAfterApprovalIsReviewedSeparately() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        String subject = "{\"subjectCode\":\"ANH\",\"levelCode\":\"THCS\"}";
        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", TOAN).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBJECT_EXISTS"));
        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", subject).andExpect(jsonPath("$.subjects[0].status").value("PENDING"));
        call(get("/api/v1/tutors/internal/profiles/" + tutor), UUID.randomUUID(), "SERVICE", null)
                .andExpect(jsonPath("$.subjects", org.hamcrest.Matchers.hasSize(1))).andExpect(jsonPath("$.rankUnderReview").value(false));
        call(get("/api/v1/tutors/search?subjects=ANH"), null, null, null).andExpect(jsonPath("$.items[*].accountId", not(hasItem(tutor.toString()))));
        String decision = "{\"accountId\":\"" + tutor + "\",\"subjectCode\":\"ANH\",\"levelCodes\":[\"THCS\"]}";
        call(post("/api/v1/tutors/admin/subjects/reject"), admin, "ADMIN", decision).andExpect(status().isBadRequest());
        call(post("/api/v1/tutors/admin/subjects/approve"), admin, "ADMIN", decision).andExpect(jsonPath("$.subjects[*].status", not(hasItem("PENDING"))));
        call(get("/api/v1/tutors/search?subjects=ANH"), null, null, null).andExpect(jsonPath("$.items[*].accountId", hasItem(tutor.toString())));
        call(post("/api/v1/tutors/admin/subjects/approve"), admin, "ADMIN", decision).andExpect(status().isConflict());
    }

    /** The defence demo: Maths and Physics declared, only Maths proven; learners see Physics once its own evidence is in. */
    @Test
    void eachSubjectIsReviewedWithItsOwnEvidence() throws Exception {
        UUID tutor = UUID.randomUUID();
        String ly = "{\"subjectCode\":\"LY\",\"levelCode\":\"THPT\"}";
        String approve = "/api/v1/tutors/admin/profiles/" + tutor + "/approve";
        String both = profileJson("ONLINE", TOAN + "," + ly);
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", both).andExpect(jsonPath("$.subjects", org.hamcrest.Matchers.hasSize(2)));
        call(post("/api/v1/tutors/me/evidence"), tutor, "TUTOR", evidenceJson("DEGREE", "Cử nhân", "{\"subjectCode\":\"HOA\",\"levelCode\":\"THPT\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SUBJECT_NOT_DECLARED"));
        call(post("/api/v1/tutors/me/evidence"), tutor, "TUTOR", evidenceJson("DEGREE", "Cử nhân")).andExpect(status().isBadRequest());
        int degree = addEvidence(tutor, "DEGREE", "Cử nhân Sư phạm Toán", TOAN, ly);
        call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKQ", ly)).andExpect(status().isOk());
        decideSubject(tutor, TOAN, true).andExpect(status().isConflict()); // not submitted yet
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());
        call(post("/api/v1/tutors/admin/evidence/" + degree + "/approve"), tutor, "TUTOR", null).andExpect(status().isForbidden());

        // Sent back with a reason per item; the whole profile is returned, Maths keeps its approval through the re-save.
        call(post("/api/v1/tutors/admin/evidence/" + degree + "/reject"), admin, "ADMIN", "{\"reason\":\"Bằng Toán không gắn được với Lý\"}").andExpect(status().isOk());
        call(post(approve), admin, "ADMIN", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBJECTS_PENDING"));
        decideSubject(tutor, TOAN, true).andExpect(status().isOk());
        decideSubject(tutor, ly, false).andExpect(status().isOk());
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/reject"), admin, "ADMIN", "{\"reason\":\"Sửa mục được đánh dấu\"}").andExpect(status().isOk());
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", both).andExpect(jsonPath("$.subjects", org.hamcrest.Matchers.hasSize(2)));
        call(put("/api/v1/tutors/me/evidence/" + degree), UUID.randomUUID(), "TUTOR", evidenceJson("DEGREE", "Cử nhân", TOAN)).andExpect(status().isNotFound());
        call(put("/api/v1/tutors/me/evidence/" + degree), tutor, "TUTOR", evidenceJson("DEGREE", "Cử nhân Sư phạm Toán", TOAN))
                .andExpect(jsonPath("$.evidence[0].status").value("PENDING")).andExpect(jsonPath("$.evidence[0].subjectCodes", org.hamcrest.Matchers.hasSize(1)))
                .andExpect(jsonPath("$.evidence[0].rejectReason").value("Bằng Toán không gắn được với Lý"));
        call(put("/api/v1/tutors/me/evidence/" + degree), tutor, "TUTOR", evidenceJson("DEGREE", "Khác", TOAN)).andExpect(status().isConflict());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());
        call(get("/api/v1/tutors/admin/profiles/" + tutor + "/extras"), admin, "ADMIN", null)
                .andExpect(jsonPath("$.subjects[?(@.subjectCode == 'TOAN')].status", hasItem("APPROVED")))
                .andExpect(jsonPath("$.subjects[?(@.subjectCode == 'LY')].status", hasItem("PENDING")));

        // Maths goes public alone; the Physics video alone does not make the profile public.
        call(post("/api/v1/tutors/admin/evidence/" + degree + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        decideSubject(tutor, ly, false).andExpect(status().isOk());
        call(post(approve), admin, "ADMIN", null).andExpect(jsonPath("$.profile.subjects", org.hamcrest.Matchers.hasSize(1)));
        String lyVideo = JsonPath.read(call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKW", TOAN))
                .andReturn().getResponse().getContentAsString(), "$.videos[0].id");
        call(post("/api/v1/tutors/admin/videos/" + lyVideo + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isNotFound());
        call(get("/api/v1/tutors/search?subjects=TOAN&size=50"), null, null, null).andExpect(jsonPath("$.items[*].accountId", not(hasItem(tutor.toString()))));
        String toanVideo = JsonPath.read(call(get("/api/v1/tutors/me/extras"), tutor, "TUTOR", null).andReturn().getResponse().getContentAsString(), "$.videos[1].id");
        call(put("/api/v1/tutors/me/videos/" + toanVideo), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKE", TOAN)).andExpect(status().isConflict()); // under review
        call(post("/api/v1/tutors/admin/videos/" + toanVideo + "/reject"), admin, "ADMIN", "{\"reason\":\"Âm thanh nhỏ\"}").andExpect(status().isOk());
        call(put("/api/v1/tutors/me/videos/" + toanVideo), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKE", TOAN)).andExpect(status().isOk());
        call(post("/api/v1/tutors/admin/videos/" + toanVideo + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.subjects", org.hamcrest.Matchers.hasSize(1)))
                .andExpect(jsonPath("$.videos", org.hamcrest.Matchers.hasSize(1))).andExpect(jsonPath("$.videos[0].url").value("https://youtu.be/aqz-KE-bpKE"))
                .andExpect(jsonPath("$.credentials[0].title").value("Cử nhân Sư phạm Toán"))
                .andExpect(jsonPath("$.credentials[0].url").doesNotExist());

        // Physics is asked again, approved (rank 1 needs no evidence), and its video shows up with it.
        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", ly).andExpect(status().isOk());
        decideSubject(tutor, ly, true).andExpect(status().isOk());
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(jsonPath("$.subjects", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$.videos", org.hamcrest.Matchers.hasSize(2)));
    }

    /** Three Maths videos must not lock out a tutor who moves to Physics. */
    @Test
    void videosOfADroppedSubjectCanBeReplaced() throws Exception {
        UUID tutor = UUID.randomUUID();
        String ly = "{\"subjectCode\":\"LY\",\"levelCode\":\"THPT\"}";
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("ONLINE", TOAN)).andExpect(status().isOk());
        for (int i = 0; i < 3; i++) {
            call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpK" + i, TOAN)).andExpect(status().isOk());
        }
        List<String> ids = JsonPath.read(call(get("/api/v1/tutors/me/extras"), tutor, "TUTOR", null).andReturn().getResponse().getContentAsString(), "$.videos[*].id");
        for (String id : ids.subList(0, 2)) call(post("/api/v1/tutors/admin/videos/" + id + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("ONLINE", ly)).andExpect(status().isOk());
        call(post("/api/v1/tutors/me/videos"), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKQ", ly)).andExpect(jsonPath("$.code").value("VIDEO_LIMIT"));
        call(put("/api/v1/tutors/me/videos/" + ids.get(0)), UUID.randomUUID(), "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKQ", ly)).andExpect(status().isNotFound());
        // Approved, and pending on a draft nobody is reviewing: both replaceable, and both wait for review.
        for (String id : List.of(ids.get(0), ids.get(2))) {
            call(put("/api/v1/tutors/me/videos/" + id), tutor, "TUTOR", videoJson("https://youtu.be/aqz-KE-bpKQ", ly)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.videos[?(@.id == '" + id + "')].status", hasItem("PENDING")))
                    .andExpect(jsonPath("$.videos[?(@.id == '" + id + "')].subjectCode", hasItem("LY")));
        }
    }

    @Test
    void incompleteEvidenceCannotBeApprovedAndEveryDecisionIsKept() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        int legacy = jdbc.sql("INSERT INTO tutor_evidence (account_id, kind, url) VALUES (?, 'EXPERIENCE', 'https://drive.google.com/old') RETURNING id")
                .param(tutor).query(Integer.class).single();
        String base = "/api/v1/tutors/admin/evidence/" + legacy;
        call(post(base + "/approve"), admin, "ADMIN", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVIDENCE_INCOMPLETE"));
        call(post(base + "/reject"), admin, "ADMIN", "{\"reason\":\"Thiếu thời gian giảng dạy\"}").andExpect(status().isOk());
        call(put("/api/v1/tutors/me/evidence/" + legacy), tutor, "TUTOR", evidenceJson("EXPERIENCE", "1 năm dạy Toán THCS", TOAN)).andExpect(status().isOk());
        call(post(base + "/approve"), UUID.randomUUID(), "ADMIN", null).andExpect(status().isOk());

        String decisions = "/api/v1/tutors/admin/profiles/" + tutor + "/decisions";
        call(get(decisions), tutor, "TUTOR", null).andExpect(status().isForbidden());
        call(get(decisions), admin, "ADMIN", null)
                .andExpect(jsonPath("$[?(@.itemType == 'EVIDENCE')].status", org.hamcrest.Matchers.contains("APPROVED", "REJECTED")))
                .andExpect(jsonPath("$[?(@.itemType == 'EVIDENCE')].reason", hasItem("Thiếu thời gian giảng dạy")))
                .andExpect(jsonPath("$[0].actorEmail").value("admin@t.vn"))
                .andExpect(jsonPath("$[?(@.itemType == 'SUBJECT')].itemId", hasItem("TOAN")))
                .andExpect(jsonPath("$[*].itemType", hasItem("VIDEO")));
    }

    /** One decision at the highest level covers the lower ones; only a higher level needs a new review. */
    @Test
    void approvedLevelCoversLowerLevelsOfTheSubject() throws Exception {
        UUID tutor = UUID.randomUUID();
        String thpt = "{\"subjectCode\":\"TOAN\",\"levelCode\":\"THPT\"}";
        String primary = "{\"subjectCode\":\"TOAN\",\"levelCode\":\"TIEU_HOC\"}";
        String exam = "{\"subjectCode\":\"TOAN\",\"levelCode\":\"LUYEN_THI\"}";
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", profileJson("ONLINE", TOAN + "," + thpt)).andExpect(status().isOk());
        call(post("/api/v1/tutors/me/profile/submit"), tutor, "TUTOR", null).andExpect(status().isOk());
        decideSubject(tutor, thpt, true).andExpect(jsonPath("$.subjects[*].status", org.hamcrest.Matchers.contains("APPROVED", "APPROVED")));
        call(post("/api/v1/tutors/admin/profiles/" + tutor + "/approve"), admin, "ADMIN", null).andExpect(status().isOk());

        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", primary).andExpect(jsonPath("$.subjects[*].status", not(hasItem("PENDING"))));
        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", exam)
                .andExpect(jsonPath("$.subjects[?(@.levelCode == 'LUYEN_THI')].status", hasItem("PENDING")));
        call(post("/api/v1/tutors/me/subjects"), tutor, "TUTOR", "{\"subjectCode\":\"VAN\",\"levelCode\":\"TIEU_HOC\"}")
                .andExpect(jsonPath("$.subjects[?(@.subjectCode == 'VAN')].status", hasItem("PENDING")));
        decideSubject(tutor, thpt, true).andExpect(status().isConflict()); // the waiting level is not the one the admin saw
    }

    @Test
    void lostRankConditionIsReportedToBooking() throws Exception {
        UUID tutor = approvedTutor("ONLINE", TOAN);
        jdbc.sql("UPDATE tutor_profiles SET rank = 2 WHERE account_id = ?").param(tutor).update(); // rank 2 with 0 EXP
        call(get("/api/v1/tutors/internal/profiles/" + tutor), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$.rankUnderReview").value(true));
        call(post("/api/v1/tutors/admin/ranks/" + tutor + "/decide"), admin, "ADMIN", "{\"rank\":1,\"reason\":\"EXP dưới 1.200\"}").andExpect(status().isOk());
        call(get("/api/v1/tutors/internal/profiles/" + tutor), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$.rankUnderReview").value(false));
    }

    @Test
    void tutorRepliesOnceAndAdminHidesAndRestores() throws Exception {
        UUID tutor = UUID.randomUUID();
        UUID learner = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        when(booking.planEligibility(plan)).thenReturn(Optional.of(new BookingClient.PlanEligibility(plan, learner, tutor, "HOAN_TAT_NGHIA_VU", Instant.now(), true)));
        String id = JsonPath.read(call(post("/api/v1/tutors/reviews"), learner, "LEARNER",
                "{\"planId\":\"" + plan + "\",\"content\":\"Dạy khó hiểu, hay đổi lịch.\"}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        String base = "/api/v1/tutors/reviews/" + id;

        call(post(base + "/reply"), UUID.randomUUID(), "TUTOR", "{\"content\":\"x\"}").andExpect(status().isForbidden());
        call(post(base + "/reply"), tutor, "TUTOR", "{\"content\":\"Em xin lỗi, tháng sau lịch ổn định hơn.\"}")
                .andExpect(jsonPath("$.reply").value("Em xin lỗi, tháng sau lịch ổn định hơn."));
        call(post(base + "/reply"), tutor, "TUTOR", "{\"content\":\"Sửa\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPLY_EXISTS"));
        call(post(base + "/report"), tutor, "TUTOR", "{\"reason\":\"Nội dung sai sự thật\"}").andExpect(jsonPath("$.reportedAt").isNotEmpty());
        call(get("/api/v1/tutors/me/reviews"), tutor, "TUTOR", null).andExpect(jsonPath("$[0].id").value(id));
        call(get("/api/v1/tutors/admin/reviews"), admin, "ADMIN", null).andExpect(jsonPath("$[*].id", hasItem(id)));
        call(get("/api/v1/tutors/admin/reviews"), tutor, "TUTOR", null).andExpect(status().isForbidden());

        String admins = "/api/v1/tutors/admin/reviews/" + id;
        call(post(admins + "/hide"), admin, "ADMIN", "{\"reason\":\"Đã xác minh: sai sự thật\"}").andExpect(jsonPath("$.hidden").value(true));
        call(post(admins + "/hide"), admin, "ADMIN", "{\"reason\":\"lại\"}").andExpect(status().isConflict());
        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(0)));
        call(post(admins + "/restore"), admin, "ADMIN", "{\"reason\":\"Kháng nghị hợp lệ\"}").andExpect(jsonPath("$.hidden").value(false));
        call(get("/api/v1/tutors/" + tutor + "/reviews"), null, null, null)
                .andExpect(jsonPath("$[0].content").value("Dạy khó hiểu, hay đổi lịch.")).andExpect(jsonPath("$[0].reply").isNotEmpty());
        call(get(admins + "/moderation"), admin, "ADMIN", null).andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$[0].action").value("HIDE"));
    }

    // ---- Recommendations ----

    /** A subject of its own, so tutors of other tests are never candidates. Returns the profile JSON for it at THPT. */
    String newSubject(String code) {
        jdbc.sql("INSERT INTO subjects (code, name) VALUES (?, ?)").params(code, "Môn " + code).update();
        return "{\"subjectCode\":\"" + code + "\",\"levelCode\":\"THPT\"}";
    }

    void approvedDaysAgo(UUID tutor, int days) {
        jdbc.sql("UPDATE approval_history SET created_at = now() - make_interval(days => ?) WHERE account_id = ?").params(days, tutor).update();
    }

    void stats(UUID tutor, int taught, int failed, int learners, int renewals) {
        jdbc.sql("INSERT INTO tutor_stats (account_id, taught_sessions, tutor_fault_failed, distinct_learners, renewals) VALUES (?, ?, ?, ?, ?)")
                .params(tutor, taught, failed, learners, renewals).update();
    }

    /** As the web sends it when a place was named: a form, so the place stays out of the URL. */
    ResultActions recommendAt(String form) throws Exception { return mvc.perform(form("/api/v1/tutors/recommendations", form)); }

    static MockHttpServletRequestBuilder form(String path, String form) {
        MockHttpServletRequestBuilder request = post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (String pair : form.split("&")) request.param(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
        return request;
    }

    ResultActions recommend(String query) throws Exception { return call(get("/api/v1/tutors/recommendations?" + query), null, null, null); }

    @Test
    void recommendsPublicTutorsWhoCanTakeNewPlans() throws Exception {
        String subject = newSubject("REC_A");
        UUID noStats = approvedTutor("FLEX", subject);
        UUID underReview = approvedTutor("ONLINE", subject);
        jdbc.sql("UPDATE tutor_profiles SET rank = 3 WHERE account_id = ?").param(underReview).update(); // no EXP: must be reviewed
        approvedDaysAgo(noStats, 29);

        recommend("subjects=REC_A,REC_A&level=THPT").andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates").value(1))
                .andExpect(jsonPath("$.items[0].tutor.accountId").value(noStats.toString()))
                .andExpect(jsonPath("$.items[0].tutor.subjects[0].subjectCode").value("REC_A"))
                .andExpect(jsonPath("$.items[0].mode").value("ONLINE"))
                .andExpect(jsonPath("$.items[0].score").value(0.76)) // the repeated subject counts once
                .andExpect(jsonPath("$.items[0].newcomer").value(true))
                .andExpect(jsonPath("$.items[0].newTutorPick").value(false))
                .andExpect(jsonPath("$.items[0].reasons", is(List.of("Dạy Môn REC_A cấp THPT", "Có video dạy Môn REC_A cấp THPT"))))
                .andExpect(jsonPath("$.items[0].notes").isEmpty());
        approvedDaysAgo(noStats, 31);
        recommend("subjects=REC_A&level=THPT").andExpect(jsonPath("$.items[0].newcomer").value(false));

        String ends = "&lat=21.0362&lng=105.7906"; // the tutor's own street, then Hải Phòng
        recommendAt("subjects=REC_A&level=THPT&mode=OFFLINE" + ends).andExpect(jsonPath("$.items[0].mode").value("OFFLINE"))
                .andExpect(jsonPath("$.items[0].tutor.distanceKm").value(0)).andExpect(jsonPath("$.items[0].tutor.ward").value("Cầu Giấy"));
        String far = "&lat=20.86&lng=106.68";
        recommendAt("subjects=REC_A&level=THPT&mode=OFFLINE" + far).andExpect(jsonPath("$.candidates").value(0));
        recommendAt("subjects=REC_A&level=THPT&mode=OFFLINE&modeFlexible=true" + far).andExpect(jsonPath("$.items[0].mode").value("ONLINE"))
                .andExpect(jsonPath("$.items[0].tutor.distanceKm").doesNotExist());
        recommend("subjects=REC_A&level=THPT&mode=OFFLINE" + ends).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LOCATION_IN_URL"));
        recommend("subjects=REC_A&level=THPT&ranks=2").andExpect(jsonPath("$.candidates").value(0));
        verify(booking, never()).freeSlots(any(), any(), anyInt(), any());
        verify(payment, never()).rankPrices();
    }

    @Test
    void recommendationsAskBookingAndPaymentOnlyForWhatIsNeeded() throws Exception {
        UUID tutor = approvedTutor("ONLINE", newSubject("REC_B"));
        String base = "subjects=REC_B&level=THPT";
        String slots = "&day=1&from=18:00&day=4&from=19:00";
        BookingClient.WeeklySlot monday = new BookingClient.WeeklySlot(1, LocalTime.of(18, 0));
        BookingClient.WeeklySlot thursday = new BookingClient.WeeklySlot(4, LocalTime.of(19, 0));
        when(payment.rankPrices()).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_SERVICE_UNAVAILABLE", "x"));
        when(booking.freeSlots(any(), eq(AppTime.today().plusDays(1)), eq(4), eq(List.of(monday, thursday))))
                .thenReturn(List.of(new BookingClient.FreeSlots(tutor, Mode.ONLINE, List.of(monday))));
        recommend(base + slots).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].notes", is(List.of("Rảnh 1/2 buổi, cần đổi ca Thứ Năm 19:00"))));
        recommend(base + "&budget=150000").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_SERVICE_UNAVAILABLE"));

        org.mockito.Mockito.doReturn(List.of(new PaymentClient.RankPrice(1, Mode.ONLINE, 200000), new PaymentClient.RankPrice(1, Mode.OFFLINE, 250000)))
                .when(payment).rankPrices();
        when(booking.freeSlots(any(), any(), anyInt(), any())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_UNAVAILABLE", "x"));
        recommend(base + "&budget=150000").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].notes", is(List.of("Vượt ngân sách 50.000đ/buổi"))));
        recommend(base + slots).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("BOOKING_UNAVAILABLE"));

        // Nobody to ask about: neither service is needed.
        newSubject("REC_C");
        recommend("subjects=REC_C&level=THPT&budget=150000" + slots).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.candidates").value(0));
    }

    /** Leaving the fee out would change the order without the learner knowing. */
    @Test
    void recommendationsStopWhenAPriceIsMissing() throws Exception {
        approvedTutor("ONLINE", newSubject("REC_E"));
        when(payment.rankPrices()).thenReturn(List.of(new PaymentClient.RankPrice(2, Mode.ONLINE, 300000), new PaymentClient.RankPrice(2, Mode.OFFLINE, 360000)));
        recommend("subjects=REC_E&level=THPT&budget=150000").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PAYMENT_SERVICE_UNAVAILABLE"));
        recommend("subjects=REC_E&level=THPT").andExpect(status().isOk());
    }

    ResultActions tuition(UUID tutor) throws Exception { return call(get("/api/v1/tutors/" + tutor + "/tuition?rank=1"), null, null, null); }

    @Test
    void tuitionShowsOnlyTheTutorsOwnRankAndModes() throws Exception {
        when(payment.rankPrices()).thenReturn(List.of(new PaymentClient.RankPrice(1, Mode.OFFLINE, 250000), new PaymentClient.RankPrice(1, Mode.ONLINE, 200000),
                new PaymentClient.RankPrice(2, Mode.OFFLINE, 360000), new PaymentClient.RankPrice(2, Mode.ONLINE, 300000)));
        UUID both = approvedTutor("FLEX", newSubject("FEE_A"));
        String body = tuition(both).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals("[{\"mode\":\"ONLINE\",\"perSession\":200000},{\"mode\":\"OFFLINE\",\"perSession\":250000}]", body); // nothing else gets out

        jdbc.sql("UPDATE tutor_profiles SET rank = 2 WHERE account_id = ?").param(both).update();
        tuition(both).andExpect(jsonPath("$[0].perSession").value(300000)).andExpect(jsonPath("$[1].perSession").value(360000)); // ?rank=1 changes nothing

        tuition(approvedTutor("ONLINE", newSubject("FEE_B"))).andExpect(jsonPath("$[*].mode", is(List.of("ONLINE"))));
        tuition(approvedTutor("OFFLINE", newSubject("FEE_C"))).andExpect(jsonPath("$[*].mode", is(List.of("OFFLINE"))));
    }

    @Test
    void tuitionIsAnErrorWhenThePriceIsUnknownAndHiddenWithTheProfile() throws Exception {
        UUID tutor = approvedTutor("FLEX", newSubject("FEE_D"));
        when(payment.rankPrices()).thenReturn(List.of(new PaymentClient.RankPrice(1, Mode.ONLINE, 200000)));
        tuition(tutor).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_SERVICE_UNAVAILABLE"));
        when(payment.rankPrices()).thenThrow(PaymentClient.unavailable());
        tuition(tutor).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_SERVICE_UNAVAILABLE"));
        call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isOk()); // the page itself still opens

        jdbc.sql("UPDATE tutor_videos SET status = 'REJECTED' WHERE account_id = ?").param(tutor).update();
        tuition(tutor).andExpect(status().isNotFound());
        tuition(UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void recommendationsReadProfilesAsOfOneMoment() throws Exception {
        UUID tutor = approvedTutor("ONLINE", newSubject("REC_F"));
        org.mockito.Mockito.doAnswer(call -> { // an admin changes the rank after the rank filter ran; own thread, so own transaction
            Object result = call.callRealMethod();
            CompletableFuture.runAsync(() -> jdbc.sql("UPDATE tutor_profiles SET rank = 2 WHERE account_id = ?").param(tutor).update()).join();
            return result;
        }).when(flags).flags(any());
        recommend("subjects=REC_F&level=THPT&ranks=1").andExpect(jsonPath("$.items[0].tutor.rank").value(1));
    }

    @Test
    void oneOfTheFivePlacesGoesToANewTutor() throws Exception {
        String subject = newSubject("REC_D");
        for (int i = 0; i < 6; i++) {
            UUID veteran = approvedTutor("ONLINE", subject);
            stats(veteran, 200, 2, 12, 15);
            approvedDaysAgo(veteran, 400);
        }
        UUID fresh = approvedTutor("ONLINE", subject);
        recommend("subjects=REC_D&level=THPT").andExpect(jsonPath("$.candidates").value(7)).andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.items[3].newTutorPick").value(false))
                .andExpect(jsonPath("$.items[4].tutor.accountId").value(fresh.toString()))
                .andExpect(jsonPath("$.items[4].newTutorPick").value(true))
                .andExpect(jsonPath("$.items[4].reasons[0]").value("Gia sư mới, phù hợp nhu cầu của bạn"));
        stats(fresh, 0, 1, 0, 0); // a session failed through the tutor's fault
        recommend("subjects=REC_D&level=THPT").andExpect(jsonPath("$.items[4].newTutorPick").value(false));
    }

    @Test
    void recommendationsRefuseABadNeed() throws Exception {
        String base = "subjects=TOAN&level=THPT";
        for (String query : List.of("level=THPT", "subjects=&level=THPT", "subjects=TOAN", base + "&budget=0", base + "&budget=abc", base + "&mode=FLEX",
                base + "&modeFlexible=true", base + "&day=8&from=18:00")) {
            recommend(query).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        for (String query : List.of("subjects=TOAN,XYZ&level=THPT", "subjects=TOAN&level=XYZ")) {
            recommend(query).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNKNOWN_CATALOG_CODE"));
        }
        for (String slots : List.of("&day=1", "&from=18:00", "&day=1&from=18:00&day=1&from=08:00", "&day=1&from=07:59", "&day=1&from=20:01", "&day=1&from=18:00&day=2",
                "&day=1&from=18:00:30", "&day=1&day=2&from=&from=18:00", "&day=&day=2&from=19:00&from=18:00")) {
            recommend(base + slots).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SCHEDULE_FILTER"));
        }
    }

    // ---- edits of an approved profile, and pictures ----

    static final String REVISION = "/api/v1/tutors/me/profile/revision";

    static String revisionJson(String bio, String avatar) {
        return """
                {"fullName":"Gia sư Test","bio":"%s","experience":"2 năm","education":"ĐH Sư phạm","teachingMethod":"Học qua bài tập","avatarId":%s}"""
                .formatted(bio, avatar == null ? null : "\"" + avatar + "\"");
    }

    ResultActions uploadPhoto(UUID tutor, String kind, byte[] data) throws Exception {
        return mvc.perform(multipart("/api/v1/tutors/me/photos").file(new MockMultipartFile("file", "a.png", "image/png", data)).param("kind", kind)
                .header("Authorization", token(tutor, "TUTOR")));
    }

    String photo(UUID tutor, String kind) throws Exception {
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(20, 20, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
        return JsonPath.read(uploadPhoto(tutor, kind, out.toByteArray()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** Sends an edit and returns its id, as an admin reads it. */
    int sendRevision(UUID tutor, String bio, String avatar) throws Exception {
        call(put(REVISION), tutor, "TUTOR", revisionJson(bio, avatar)).andExpect(status().isNoContent());
        return JsonPath.read(call(get("/api/v1/tutors/admin/profiles/" + tutor), admin, "ADMIN", null).andExpect(jsonPath("$.revision.content.bio").value(bio))
                .andReturn().getResponse().getContentAsString(), "$.revision.id");
    }

    ResultActions decideRevision(int id, boolean approve) throws Exception {
        return call(post("/api/v1/tutors/admin/revisions/" + id + (approve ? "/approve" : "/reject")), admin, "ADMIN", approve ? null : "{\"reason\":\"Thiếu minh chứng\"}");
    }

    ResultActions publicPage(UUID tutor) throws Exception { return call(get("/api/v1/tutors/" + tutor), null, null, null).andExpect(status().isOk()); }

    int photoStatus(String id, UUID who, String role) throws Exception {
        return call(get("/api/v1/tutors/photos/" + id), who, role, null).andReturn().getResponse().getStatus();
    }

    @Test
    void anEditWaitsForTheAdminWhileTheOldVersionStaysPublic() throws Exception {
        UUID tutor = approvedTutor("FLEX", "{\"subjectCode\":\"SINH\",\"levelCode\":\"THPT\"}");
        int first = sendRevision(tutor, "Bản một", null);
        publicPage(tutor).andExpect(jsonPath("$.bio").value("Giới thiệu")).andExpect(jsonPath("$.education").value(""));
        call(get("/api/v1/tutors/search?subjects=SINH&size=50"), null, null, null).andExpect(jsonPath("$.items[*].accountId", hasItem(tutor.toString())))
                .andExpect(jsonPath("$.items[*].bio", not(hasItem("Bản một"))));
        call(get("/api/v1/tutors/admin/profiles?view=NEW_ITEMS&size=50"), admin, "ADMIN", null).andExpect(jsonPath("$.items[*].accountId", hasItem(tutor.toString())));
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.publicVisible").value(true))
                .andExpect(jsonPath("$.bio").value("Giới thiệu")).andExpect(jsonPath("$.revision.status").value("PENDING")).andExpect(jsonPath("$.revision.content.bio").value("Bản một"));

        // Another one replaces it: what the admin was reading can no longer be approved.
        int second = sendRevision(tutor, "Bản hai", null);
        decideRevision(first, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVISION_CHANGED"));
        publicPage(tutor).andExpect(jsonPath("$.bio").value("Giới thiệu"));

        // Changed at once meanwhile, and still there after the approval.
        call(put("/api/v1/tutors/me/teaching-settings"), tutor, "TUTOR", "{\"teachingMode\":\"OFFLINE\",\"languages\":[\"VI\",\"EN\"],\"coverPreset\":\"cover-3\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.teachingMode").value("OFFLINE"));
        decideRevision(second, true).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.bio").value("Bản hai")).andExpect(jsonPath("$.education").value("ĐH Sư phạm")).andExpect(jsonPath("$.rank").value(1))
                .andExpect(jsonPath("$.teachingMode").value("OFFLINE"))
                .andExpect(jsonPath("$.languages", is(List.of("VI", "EN")))).andExpect(jsonPath("$.coverPreset").value("cover-3"));
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.revision").doesNotExist());
        call(get("/api/v1/tutors/admin/profiles/" + tutor), admin, "ADMIN", null).andExpect(jsonPath("$.revision").doesNotExist()).andExpect(jsonPath("$.history.length()").value(2));
        call(get("/api/v1/tutors/admin/profiles/" + tutor + "/decisions"), admin, "ADMIN", null).andExpect(jsonPath("$[0].itemType").value("REVISION"));
        call(put(REVISION), tutor, "TUTOR", revisionJson("Bản hai", null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NO_CHANGES"));
    }

    /** A decision is saved with its event, which waits in the outbox until Kafka takes it. */
    @Test
    void everyDecisionIsSavedWithTheNewsOfItForTheTutor() throws Exception {
        String subject = "{\"subjectCode\":\"SINH\",\"levelCode\":\"THPT\"}";
        UUID tutor = approvedTutor("ONLINE", subject);
        int evidence = addEvidence(tutor, "DEGREE", "Bằng cử nhân", subject);
        call(post("/api/v1/tutors/admin/evidence/" + evidence + "/reject"), admin, "ADMIN", "{\"reason\":\"Ảnh mờ\"}").andExpect(status().isOk());
        int revision = sendRevision(tutor, "Bản sửa", null);
        decideRevision(revision, true).andExpect(status().isNoContent());
        decideRevision(revision, true).andExpect(status().isConflict()); // decided already: no second event
        assertEquals(List.of("SUBJECT|APPROVED|Sinh học THPT|", "PROFILE|APPROVED||", "VIDEO|APPROVED|Bài giảng mẫu|", "EVIDENCE|REJECTED|Bằng cử nhân|Ảnh mờ", "REVISION|APPROVED||"),
                jdbc.sql("""
                        SELECT concat_ws('|', p ->> 'item', p ->> 'status', coalesce(p ->> 'title', ''), coalesce(p ->> 'reason', ''))
                        FROM (SELECT body::jsonb -> 'payload' AS p, created_at FROM outbox WHERE topic = 'tutor.events' AND event_key = ? AND sent_at IS NULL) e ORDER BY created_at""")
                        .param(tutor.toString()).query(String.class).list());

        // Kafka is down, then back: the news is late, not lost.
        String unsent = "SELECT count(*) FROM outbox WHERE sent_at IS NULL AND event_key = '" + tutor + "'";
        KafkaTemplate<String, String> kafka = mock();
        when(kafka.send(any(), any(), any())).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")));
        new OutboxRelay(jdbc, kafka).relay();
        assertEquals(5, jdbc.sql(unsent).query(Integer.class).single());
        when(kafka.send(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));
        while (jdbc.sql(unsent).query(Integer.class).single() > 0) new OutboxRelay(jdbc, kafka).relay(); // 100 at a time, other tests' first
    }

    @Test
    void picturesArePublicOnlyOnceApprovedAndTheOldOneIsNeverLost() throws Exception {
        UUID tutor = approvedTutor("ONLINE", "{\"subjectCode\":\"SINH\",\"levelCode\":\"THCS\"}");
        UUID other = UUID.randomUUID();
        String one = photo(tutor, "AVATAR");
        int revision = sendRevision(tutor, "Có ảnh", one);
        assertEquals(List.of(404, 404, 200, 200), List.of(photoStatus(one, null, null), photoStatus(one, other, "TUTOR"), photoStatus(one, tutor, "TUTOR"), photoStatus(one, admin, "ADMIN")));
        decideRevision(revision, true).andExpect(status().isNoContent());
        assertEquals(200, photoStatus(one, null, null));
        String url = "/v1/tutors/photos/" + one;
        publicPage(tutor).andExpect(jsonPath("$.avatarUrl").value(url));
        call(get("/api/v1/tutors/search?subjects=SINH&size=50"), null, null, null).andExpect(jsonPath("$.items[*].avatarUrl", hasItem(url)));
        call(get("/api/v1/tutors/internal/cards?ids=" + tutor), UUID.randomUUID(), "SERVICE", null).andExpect(jsonPath("$[0].avatarUrl").value(url));

        // Uploaded, sent, sent back: the public one stays, and the tutor can send the same picture again.
        String two = photo(tutor, "AVATAR");
        decideRevision(sendRevision(tutor, "Ảnh khác", two), false).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.avatarUrl").value(url)).andExpect(jsonPath("$.bio").value("Có ảnh"));
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.revision.rejectReason").value("Thiếu minh chứng")).andExpect(jsonPath("$.revision.content.avatarId").value(two));
        sendRevision(tutor, "Ảnh khác", two);
        call(delete(REVISION), tutor, "TUTOR", null).andExpect(status().isNoContent());
        call(delete(REVISION), tutor, "TUTOR", null).andExpect(status().isConflict());
        assertEquals(List.of(200, 404), List.of(photoStatus(one, null, null), photoStatus(two, tutor, "TUTOR")));

        // Someone else's picture, a picture of the other kind, a page dressed up as a picture, a picture in use.
        for (String wrong : new String[] {photo(other, "AVATAR"), photo(tutor, "COVER")}) {
            call(put(REVISION), tutor, "TUTOR", revisionJson("Sai ảnh", wrong)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PHOTO_NOT_FOUND"));
        }
        uploadPhoto(tutor, "AVATAR", "<html>".getBytes()).andExpect(status().isUnsupportedMediaType());
        call(delete("/api/v1/tutors/me/photos/" + one), tutor, "TUTOR", null).andExpect(status().isConflict());
        call(delete("/api/v1/tutors/me/photos/" + one), other, "TUTOR", null).andExpect(status().isConflict());
        assertEquals(200, photoStatus(one, null, null));
    }

    static String withTop(String json, String headline, int since) { return json.replaceFirst("\\{", "{\"headline\":\"" + headline + "\",\"teachingSince\":" + since + ","); }

    @Test
    void theHeadlineAndTheYearAreReviewedLikeTheRest() throws Exception {
        UUID tutor = approvedTutor("ONLINE", "{\"subjectCode\":\"DIA\",\"levelCode\":\"THPT\"}");
        stats(tutor, 128, 0, 16, 0);
        call(put(REVISION), tutor, "TUTOR", withTop(revisionJson("Giới thiệu", null), " Gia sư Địa ", 2023)).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.headline").value("")).andExpect(jsonPath("$.teachingSince").doesNotExist());
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.headline").value("")).andExpect(jsonPath("$.revision.content.headline").value("Gia sư Địa"))
                .andExpect(jsonPath("$.stats.taughtSessions").value(128)).andExpect(jsonPath("$.stats.distinctLearners").value(16)).andExpect(jsonPath("$.stats.reviewCount").value(0));
        int id = JsonPath.read(call(get("/api/v1/tutors/admin/profiles/" + tutor), admin, "ADMIN", null).andExpect(jsonPath("$.revision.content.teachingSince").value(2023))
                .andReturn().getResponse().getContentAsString(), "$.revision.id");
        decideRevision(id, true).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.headline").value("Gia sư Địa")).andExpect(jsonPath("$.teachingSince").value(2023));
        call(get("/api/v1/tutors/search?subjects=DIA&size=50"), null, null, null).andExpect(jsonPath("$.items[*].headline", hasItem("Gia sư Địa")));
        for (int wrong : new int[] {1969, AppTime.today().getYear() + 1}) {
            call(put(REVISION), tutor, "TUTOR", withTop(revisionJson("x", null), "x", wrong)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        // A draft keeps them too.
        UUID fresh = UUID.randomUUID();
        call(get("/api/v1/tutors/me/card"), fresh, "TUTOR", null).andExpect(status().isOk()).andExpect(jsonPath("$.fullName").doesNotExist());
        call(put("/api/v1/tutors/me/profile"), fresh, "TUTOR", withTop(profileJson("ONLINE", "{\"subjectCode\":\"DIA\",\"levelCode\":\"THPT\"}"), "Nháp", 2020))
                .andExpect(status().isOk()).andExpect(jsonPath("$.headline").value("Nháp")).andExpect(jsonPath("$.teachingSince").value(2020));
        call(get("/api/v1/tutors/me/card"), fresh, "TUTOR", null).andExpect(jsonPath("$.fullName").isNotEmpty());
        call(get("/api/v1/tutors/me/card"), fresh, "LEARNER", null).andExpect(status().isForbidden());
    }

    @Test
    void removingAPictureCountsAtOnceAndNoApprovalBringsItBack() throws Exception {
        String remove = "/api/v1/tutors/me/profile/photos/avatar";
        UUID tutor = approvedTutor("ONLINE", "{\"subjectCode\":\"DIA\",\"levelCode\":\"THCS\"}");
        String one = photo(tutor, "AVATAR");
        decideRevision(sendRevision(tutor, "Có ảnh", one), true).andExpect(status().isNoContent());
        int same = sendRevision(tutor, "Sửa chữ, cùng ảnh", one);
        call(delete(remove), tutor, "TUTOR", null).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.avatarUrl").doesNotExist()).andExpect(jsonPath("$.bio").value("Có ảnh"));
        assertEquals(404, photoStatus(one, tutor, "TUTOR"));
        decideRevision(same, true).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.avatarUrl").doesNotExist()).andExpect(jsonPath("$.bio").value("Sửa chữ, cùng ảnh"));

        // An edit with a new picture keeps it.
        String two = photo(tutor, "AVATAR");
        int other = sendRevision(tutor, "Ảnh mới", two);
        call(delete(remove), tutor, "TUTOR", null).andExpect(status().isNoContent());
        decideRevision(other, true).andExpect(status().isNoContent());
        publicPage(tutor).andExpect(jsonPath("$.avatarUrl").value("/v1/tutors/photos/" + two));

        UUID waiting = UUID.randomUUID();
        call(delete(remove), waiting, "TUTOR", null).andExpect(status().isNotFound());
        call(put("/api/v1/tutors/me/profile"), waiting, "TUTOR", profileJson("ONLINE", "{\"subjectCode\":\"DIA\",\"levelCode\":\"THPT\"}")).andExpect(status().isOk());
        call(post("/api/v1/tutors/me/profile/submit"), waiting, "TUTOR", null).andExpect(status().isOk());
        call(delete(remove), waiting, "TUTOR", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_LOCKED"));
    }

    @Test
    void twoEditsSentAtOnceLeaveOneWaiting() throws Exception {
        UUID tutor = approvedTutor("ONLINE", "{\"subjectCode\":\"SINH\",\"levelCode\":\"LUYEN_THI\"}");
        List<CompletableFuture<Integer>> sent = java.util.stream.IntStream.range(0, 6).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
            try {
                return call(put(REVISION), tutor, "TUTOR", revisionJson("Bản " + i, null)).andReturn().getResponse().getStatus();
            } catch (Exception e) { throw new IllegalStateException(e); }
        })).toList();
        for (var s : sent) assertEquals(204, s.get());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM profile_revisions WHERE account_id = ? AND status = 'PENDING'").param(tutor).query(Integer.class).single());
    }

    @Test
    void onlyAnApprovedTutorSendsEditsAndOthersSaveDirectly() throws Exception {
        UUID tutor = UUID.randomUUID();
        call(put(REVISION), tutor, "TUTOR", revisionJson("x", null)).andExpect(status().isNotFound());
        String avatar = photo(tutor, "AVATAR"); // before the first save
        String json = profileJson("ONLINE", "{\"subjectCode\":\"SINH\",\"levelCode\":\"THPT\"}").replaceFirst("\\{", "{\"avatarId\":\"" + avatar + "\",\"education\":\"ĐH\",\"languages\":[\"EN\"],");
        call(put("/api/v1/tutors/me/profile"), tutor, "TUTOR", json).andExpect(status().isOk()).andExpect(jsonPath("$.avatarId").value(avatar))
                .andExpect(jsonPath("$.education").value("ĐH")).andExpect(jsonPath("$.languages[0]").value("EN")).andExpect(jsonPath("$.publicVisible").value(false));
        call(put(REVISION), tutor, "TUTOR", revisionJson("x", null)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_NOT_APPROVED"));
        call(put("/api/v1/tutors/me/teaching-settings"), tutor, "TUTOR", "{\"teachingMode\":\"OFFLINE\",\"languages\":[]}").andExpect(status().isConflict());
        assertEquals(404, photoStatus(avatar, null, null));
        for (String path : new String[] {"approve", "reject"}) {
            call(post("/api/v1/tutors/admin/revisions/1/" + path), tutor, "TUTOR", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        }
        call(put("/api/v1/tutors/me/teaching-settings"), tutor, "LEARNER", "{\"teachingMode\":\"OFFLINE\",\"languages\":[]}").andExpect(status().isForbidden());
    }

    /** A tab that has not noticed: what was refused or replaced meanwhile must not be sent along. */
    @Test
    void anEditStartsFromWhatTheTutorSaw() throws Exception {
        UUID tutor = approvedTutor("FLEX", "{\"subjectCode\":\"SINH\",\"levelCode\":\"THPT\"}");
        String none = version(tutor);
        call(put(REVISION + "?version=" + none), tutor, "TUTOR", revisionJson("Bản một", null)).andExpect(status().isNoContent());
        String first = version(tutor);
        call(put(REVISION + "?version=" + none), tutor, "TUTOR", revisionJson("Tab khác", null)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVISION_CHANGED"));
        int second = sendRevision(tutor, "Bản hai", photo(tutor, "AVATAR"));
        call(delete(REVISION + "?version=" + first), tutor, "TUTOR", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVISION_CHANGED"));

        String waiting = version(tutor);
        decideRevision(second, false).andExpect(status().isNoContent());
        call(put(REVISION + "?version=" + waiting), tutor, "TUTOR", revisionJson("Vẫn kèm ảnh bị từ chối", null)).andExpect(status().isConflict());
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.revision.status").value("REJECTED")).andExpect(jsonPath("$.revision.content.bio").value("Bản hai"));
        call(put(REVISION + "?version=" + version(tutor)), tutor, "TUTOR", revisionJson("Bản ba", null)).andExpect(status().isNoContent());
        call(delete(REVISION + "?version=" + version(tutor)), tutor, "TUTOR", null).andExpect(status().isNoContent());
    }

    String version(UUID tutor) throws Exception {
        return JsonPath.read(call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.contentVersion");
    }

    /** An edit sent before the headline and the year existed still waits after the upgrade, and approving it works and changes nothing else. */
    @Test
    void anEditFromBeforeTheHeadlineCanStillBeApproved() throws Exception {
        var settings = org.flywaydb.core.Flyway.configure().dataSource(dataSource).schemas("upgrade11").defaultSchema("upgrade11").locations("classpath:db/migration");
        settings.target("11").load().migrate();
        UUID tutor = UUID.randomUUID();
        jdbc.sql("INSERT INTO upgrade11.tutor_profiles (account_id, full_name, bio, experience, teaching_mode, rank, status, reviewed_at) VALUES (?, 'Cũ', 'Bản cũ', '2 năm', 'FLEX', 3, 'APPROVED', now())")
                .param(tutor).update();
        jdbc.sql("""
                INSERT INTO upgrade11.profile_revisions (id, account_id, full_name, bio, experience, education, teaching_method)
                VALUES (900001, ?, 'Tên mới', 'Bản mới', '3 năm', 'ĐH Sư phạm', 'Qua bài tập')""").param(tutor).update();
        settings.target("latest").load().migrate();

        // The API reads the main schema: carry the upgraded rows over as they are.
        for (String table : List.of("tutor_profiles", "profile_revisions")) {
            String columns = jdbc.sql("SELECT string_agg(quote_ident(column_name), ', ') FROM information_schema.columns WHERE table_schema = 'upgrade11' AND table_name = ? AND is_generated = 'NEVER'")
                    .param(table).query(String.class).single();
            jdbc.sql("INSERT INTO " + table + " (" + columns + ") SELECT " + columns + " FROM upgrade11." + table + " WHERE account_id = ?").param(tutor).update();
        }
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.bio").value("Bản cũ")).andExpect(jsonPath("$.revision.status").value("PENDING"));
        decideRevision(900001, true).andExpect(status().isNoContent());
        call(get("/api/v1/tutors/me/profile"), tutor, "TUTOR", null).andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.rank").value(3))
                .andExpect(jsonPath("$.fullName").value("Tên mới")).andExpect(jsonPath("$.bio").value("Bản mới")).andExpect(jsonPath("$.experience").value("3 năm"))
                .andExpect(jsonPath("$.education").value("ĐH Sư phạm")).andExpect(jsonPath("$.teachingMethod").value("Qua bài tập"))
                .andExpect(jsonPath("$.headline").value("")).andExpect(jsonPath("$.teachingSince").doesNotExist()).andExpect(jsonPath("$.revision").doesNotExist());
    }

    @Autowired javax.sql.DataSource dataSource;

    /** The upgrade of a database in use: approval, subjects, evidence and what search finds stay as they are. */
    @Test
    void upgradeFromV9KeepsProfilesAsTheyWere() {
        var settings = org.flywaydb.core.Flyway.configure().dataSource(dataSource).schemas("upgrade").defaultSchema("upgrade").locations("classpath:db/migration");
        settings.target("9").load().migrate();
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO upgrade.tutor_profiles (account_id, full_name, teaching_mode, rank, status, reviewed_at) VALUES (?, 'Cũ', 'FLEX', 3, 'APPROVED', now())").param(id).update();
        jdbc.sql("INSERT INTO upgrade.tutor_subjects (account_id, subject_code, level_code, status) VALUES (?, 'TOAN', 'THPT', 'APPROVED')").param(id).update();
        jdbc.sql("INSERT INTO upgrade.tutor_evidence (account_id, kind, title, url, status) VALUES (?, 'DEGREE', 'Cử nhân', 'https://x.vn', 'APPROVED')").param(id).update();
        List<String> tables = List.of("tutor_profiles", "tutor_subjects", "tutor_evidence");
        var before = tables.stream().map(t -> jdbc.sql("SELECT * FROM upgrade." + t).query().singleRow()).toList();
        settings.target("latest").load().migrate();
        for (int i = 0; i < tables.size(); i++) {
            var after = jdbc.sql("SELECT * FROM upgrade." + tables.get(i)).query().singleRow();
            before.get(i).forEach((column, value) -> assertEquals(value, after.get(column), column));
        }
    }
}
