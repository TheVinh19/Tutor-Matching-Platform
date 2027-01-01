package vn.giasu.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.giasu.common.security.JwtIssuer;

/** WS-01: the learner's profile and pictures, and who gets to them. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "demo.password=Demo-pass-123"})
class LearnerProfilePostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static final String API = "/api/v1/identity";
    static final UUID TUTOR = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final UUID LEARNER = UUID.fromString("00000000-0000-0000-0000-000000000004");
    static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000005");

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        jdbc.update("DELETE FROM learner_profiles");
        jdbc.update("DELETE FROM account_photos");
        jdbc.update("DELETE FROM saved_addresses");
        jdbc.update("UPDATE accounts SET full_name = NULL, birth_date = NULL");
    }

    ResultActions as(UUID id, String role, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", bearer(id, role)));
    }
    ResultActions learner(MockHttpServletRequestBuilder request) throws Exception { return as(LEARNER, "LEARNER", request); }
    ResultActions service(String path) throws Exception { return as(UUID.randomUUID(), "SERVICE", get(API + "/internal/accounts" + path)); }
    String bearer(UUID id, String role) { return "Bearer " + context.getBean(JwtIssuer.class).issue(id, role, "x", Duration.ofHours(1)).getTokenValue(); }

    ResultActions upload(UUID id, String role, String kind, byte[] data) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, API + "/me/photos/" + kind).file(new MockMultipartFile("file", "a.png", "image/png", data)).header("Authorization", bearer(id, role)));
    }
    static byte[] png() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
    static MockHttpServletRequestBuilder save(String json) { return put(API + "/me/learner-profile").contentType(MediaType.APPLICATION_JSON).content(json); }

    @Test
    void savesTheProfileAndOffersOnlyWhatATutorMaySeeToBooking() throws Exception {
        learner(get(API + "/me/learner-profile")).andExpect(status().isOk()).andExpect(jsonPath("$.interests").isEmpty()).andExpect(jsonPath("$.goal").doesNotExist());
        learner(put(API + "/me/full-name").contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Nguyễn Thị Hoa\"}")).andExpect(status().isOk());
        learner(save("""
                {"bio":"  Mẹ của An ","area":"Cầu Giấy, Hà Nội","learnerKind":"CHILD","studentName":"An","grade":8,"goal":"Lấy lại gốc",
                 "interests":["TOAN","ANH","TOAN"],"preferredMode":"ONLINE","coverPreset":"cover-2"}"""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bio").value("Mẹ của An")).andExpect(jsonPath("$.interests.length()").value(2));
        learner(get(API + "/me")).andExpect(jsonPath("$.coverPreset").value("cover-2")).andExpect(jsonPath("$.avatarId").doesNotExist());

        service("/" + LEARNER + "/learner-snapshot").andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Nguyễn Thị Hoa")).andExpect(jsonPath("$.studentName").value("An")).andExpect(jsonPath("$.grade").value(8))
                .andExpect(jsonPath("$.bio").doesNotExist()).andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.phone").doesNotExist());
        service("/" + OTHER + "/learner-snapshot").andExpect(status().isOk()).andExpect(jsonPath("$.studentName").doesNotExist());
        service("/" + TUTOR + "/learner-snapshot").andExpect(status().isNotFound());

        // Studying oneself: the child's name does not stay behind.
        learner(save("{\"learnerKind\":\"SELF\",\"studentName\":\"An\",\"goal\":\" \"}")).andExpect(jsonPath("$.studentName").doesNotExist()).andExpect(jsonPath("$.goal").doesNotExist());
    }

    /** P13: who shares a phone number, never the number. */
    @Test
    void sharedPhonesNameTheAccountsOnly() throws Exception {
        String ids = "{\"ids\":[\"" + TUTOR + "\",\"" + LEARNER + "\",\"" + OTHER + "\"]}";
        jdbc.update("UPDATE accounts SET phone = CASE WHEN id = ? THEN NULL ELSE '0922222222' END WHERE id IN (?, ?, ?)", OTHER, TUTOR, LEARNER, OTHER);
        String found = as(UUID.randomUUID(), "SERVICE", post(API + "/internal/accounts/shared-phones").contentType(MediaType.APPLICATION_JSON).content(ids))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].length()").value(2)).andReturn().getResponse().getContentAsString();
        assertThat(found).contains(TUTOR.toString(), LEARNER.toString()).doesNotContain("0922");
        as(UUID.randomUUID(), "ADMIN", post(API + "/internal/accounts/shared-phones").contentType(MediaType.APPLICATION_JSON).content(ids)).andExpect(status().isForbidden());
        jdbc.update("UPDATE accounts SET phone = NULL");
    }

    @Test
    void refusesWrongValues() throws Exception {
        for (String bad : new String[] {"{\"grade\":13}", "{\"interests\":[\"<b>\"]}", "{\"interests\":[null]}", "{\"coverPreset\":\"url(x)\"}", "{\"goal\":\"" + "a".repeat(501) + "\"}"}) {
            learner(save(bad)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void picturesBelongToTheirOwner() throws Exception {
        String first = JsonPath.read(upload(LEARNER, "LEARNER", "avatar", png()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.avatarId");
        String second = JsonPath.read(upload(LEARNER, "LEARNER", "avatar", png()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.avatarId");
        assertThat(second).isNotEqualTo(first);
        learner(get(API + "/me")).andExpect(jsonPath("$.avatarId").value(second));
        learner(get(API + "/me/photos/avatar")).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Cache-Control", "max-age=300, private"));
        upload(LEARNER, "LEARNER", "cover", "<html>".getBytes()).andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("PICTURE_TYPE"));
        upload(LEARNER, "LEARNER", "banner", png()).andExpect(status().isNotFound());

        as(OTHER, "LEARNER", get(API + "/me/photos/avatar")).andExpect(status().isNotFound());
        as(TUTOR, "TUTOR", get(API + "/me/learner-profile")).andExpect(status().isForbidden());
        upload(TUTOR, "TUTOR", "avatar", png()).andExpect(status().isForbidden());
        for (String path : new String[] {"/" + LEARNER + "/avatar", "/" + LEARNER + "/learner-snapshot", "/avatars?ids=" + LEARNER}) {
            as(TUTOR, "TUTOR", get(API + "/internal/accounts" + path)).andExpect(status().isForbidden());
        }

        service("/" + LEARNER + "/avatar").andExpect(status().isOk());
        service("/" + LEARNER + "/avatar?photo=" + second).andExpect(status().isOk());
        service("/" + LEARNER + "/avatar?photo=" + first).andExpect(status().isNotFound()); // replaced
        service("/" + LEARNER + "/learner-snapshot").andExpect(jsonPath("$.avatarId").value(second));
        service("/avatars?ids=" + LEARNER + "," + OTHER).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$['" + LEARNER + "']").value(second));
        service("/avatars?ids=" + Stream.generate(() -> UUID.randomUUID().toString()).limit(101).collect(Collectors.joining(","))).andExpect(status().isBadRequest());

        learner(delete(API + "/me/photos/avatar")).andExpect(status().isNoContent());
        learner(get(API + "/me/photos/avatar")).andExpect(status().isNotFound());
    }

    static MockHttpServletRequestBuilder basics(String json) { return put(API + "/me/basics").contentType(MediaType.APPLICATION_JSON).content(json); }

    @Test
    void theTopOfTheProfileIsSavedAsOneAndStaysPrivate() throws Exception {
        learner(basics("""
                {"fullName":" Nguyễn Văn An ","headline":" Ôn thi khối A01 ","phone":"0911111111","birthDate":"2009-03-14","area":"Cầu Giấy, Hà Nội"}"""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Nguyễn Văn An")).andExpect(jsonPath("$.birthDate").value("2009-03-14"))
                .andExpect(jsonPath("$.emailVerified").isBoolean()).andExpect(jsonPath("$.facebookLinked").value(false));
        learner(save("{\"learnerKind\":\"SELF\",\"grade\":12,\"school\":\" THPT Cầu Giấy \",\"hobbies\":\"Cờ vua\",\"area\":\"Cầu Giấy, Hà Nội\"}"))
                .andExpect(jsonPath("$.headline").value("Ôn thi khối A01")).andExpect(jsonPath("$.school").value("THPT Cầu Giấy")).andExpect(jsonPath("$.hobbies").value("Cờ vua"));

        for (String path : new String[] {"/learner-snapshot", "/contact", "/email", "/support-view"}) {
            String seen = service("/" + LEARNER + path).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertThat(seen).doesNotContain("2009", "THPT", "Cờ vua", "A01");
        }

        // Nothing is saved when one field is wrong, and a name or phone cannot be emptied.
        for (String bad : new String[] {"{\"fullName\":\"B\",\"phone\":\"123\"}", "{\"fullName\":\"B\",\"phone\":\"0922222222\",\"birthDate\":\"2999-01-01\"}",
                "{\"fullName\":\"B\",\"phone\":\"0922222222\",\"birthDate\":\"1899-12-31\"}", "{\"fullName\":\" \",\"phone\":\"0922222222\"}", "{\"fullName\":\"B\"}"}) {
            learner(basics(bad)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.details[0].field").exists());
        }
        learner(get(API + "/me")).andExpect(jsonPath("$.fullName").value("Nguyễn Văn An")).andExpect(jsonPath("$.phone").value("0911111111"));
    }

    /** The profile row is written first; the account then fails in the database itself. */
    @Test
    void theTopIsSavedAsAWholeOrNotAtAll() throws Exception {
        learner(basics("{\"fullName\":\"An\",\"headline\":\"Cũ\",\"phone\":\"0911111111\",\"area\":\"Hà Nội\"}")).andExpect(status().isOk());
        jdbc.execute("ALTER TABLE accounts ADD CONSTRAINT refuse_for_test CHECK (phone <> '0999999999') NOT VALID");
        try {
            learner(basics("{\"fullName\":\"Bình\",\"headline\":\"Mới\",\"phone\":\"0999999999\",\"area\":\"Huế\"}")).andExpect(status().is5xxServerError());
        } finally {
            jdbc.execute("ALTER TABLE accounts DROP CONSTRAINT refuse_for_test");
        }
        learner(get(API + "/me/learner-profile")).andExpect(jsonPath("$.headline").value("Cũ")).andExpect(jsonPath("$.area").value("Hà Nội"));
        learner(get(API + "/me")).andExpect(jsonPath("$.fullName").value("An")).andExpect(jsonPath("$.phone").value("0911111111"));
    }

    @Test
    void aTutorSavesOnlyWhatIsNotReviewed() throws Exception {
        as(TUTOR, "TUTOR", basics("{\"phone\":\"0933333333\",\"birthDate\":\"1998-06-21\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.birthDate").value("1998-06-21"));
        for (String reviewed : new String[] {"fullName", "headline", "area"}) {
            for (String value : new String[] {"x", "", "   "}) {
                as(TUTOR, "TUTOR", basics("{\"phone\":\"0944444444\",\"" + reviewed + "\":\"" + value + "\"}")).andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.details[0].field").value(reviewed));
            }
        }
        as(TUTOR, "TUTOR", get(API + "/me")).andExpect(jsonPath("$.phone").value("0933333333")).andExpect(jsonPath("$.fullName").doesNotExist());
        as(UUID.fromString("00000000-0000-0000-0000-000000000001"), "ADMIN", basics("{}")).andExpect(status().isForbidden());
    }

    /** The upgrade of a database in use: the accounts stay as they are and the new API reads them at once. */
    @Test
    void upgradeFromV7KeepsAccounts() {
        var settings = Flyway.configure().dataSource(dataSource).schemas("upgrade").defaultSchema("upgrade");
        settings.target("7").load().migrate();
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO upgrade.accounts (id, email, password_hash, role, facebook_subject, full_name) VALUES (?, 'old@example.org', 'hash', 'LEARNER', '1:2', 'Hoa')", id);
        var before = jdbc.queryForMap("SELECT * FROM upgrade.accounts WHERE id = ?", id);
        settings.target("latest").load().migrate();
        assertThat(jdbc.queryForMap("SELECT * FROM upgrade.accounts WHERE id = ?", id)).containsAllEntriesOf(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM upgrade.learner_profiles", Long.class)).isZero();
    }

    static final String BOOK = API + "/me/addresses";
    static MockHttpServletRequestBuilder address(MockHttpServletRequestBuilder request, String name, double lat, boolean makeDefault) {
        return request.contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"%s","place":{"line":" 144 Xuân Thủy ","detail":null,"ward":"Cầu Giấy","province":"Hà Nội","lat":%s,"lng":105.78},"makeDefault":%s}""".formatted(name, lat, makeDefault));
    }
    static String idOf(ResultActions book, int n) throws Exception { return JsonPath.read(book.andReturn().getResponse().getContentAsString(), "$[" + n + "].id"); }

    @Test
    void theAddressBookAlwaysHasOneDefault() throws Exception {
        learner(get(BOOK)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        String home = idOf(learner(address(post(BOOK), "Nhà", 21.03, false)).andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].isDefault").value(true)).andExpect(jsonPath("$[0].place.line").value("144 Xuân Thủy")).andExpect(jsonPath("$[0].place.detail").value("")), 0);
        String gran = idOf(learner(address(post(BOOK), "Nhà bà", 21.05, true)).andExpect(jsonPath("$[0].name").value("Nhà bà"))
                .andExpect(jsonPath("$[1].isDefault").value(false)), 0);
        // Saying no to "default" on the default one keeps it: there always is one.
        learner(address(put(BOOK + "/" + gran), "Nhà ngoại", 21.05, false)).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Nhà ngoại")).andExpect(jsonPath("$[0].isDefault").value(true));
        learner(delete(BOOK + "/" + gran)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(home)).andExpect(jsonPath("$[0].isDefault").value(true));
        learner(delete(BOOK + "/" + gran)).andExpect(status().isOk());
    }

    @Test
    void theAddressBookIsOnlyForItsOwnerAndOnlyForPlacesLumiReaches() throws Exception {
        String home = idOf(learner(address(post(BOOK), "Nhà", 21.03, true)), 0);
        as(OTHER, "LEARNER", get(BOOK)).andExpect(jsonPath("$").isEmpty());
        as(OTHER, "LEARNER", address(put(BOOK + "/" + home), "Của tôi", 21.03, true)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));
        as(OTHER, "LEARNER", delete(BOOK + "/" + home)).andExpect(status().isOk());
        for (String role : new String[] {"TUTOR", "SUPPORT", "ADMIN", "SERVICE"}) as(LEARNER, role, get(BOOK)).andExpect(status().isForbidden());
        learner(address(post(BOOK), "Tokyo", 35.6, false)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        learner(address(post(BOOK), " ", 21.03, false)).andExpect(status().isBadRequest());
        learner(get(BOOK)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Nhà"));
        for (int i = 2; i <= 10; i++) learner(address(post(BOOK), "Nơi " + i, 21.03, false)).andExpect(status().isCreated());
        learner(address(post(BOOK), "Nơi 11", 21.03, true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_MANY_ADDRESSES"));
        learner(get(BOOK)).andExpect(jsonPath("$.length()").value(10)).andExpect(jsonPath("$[0].name").value("Nhà"));
    }
}
