package vn.giasu.identity;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.giasu.identity.authentication.GoogleCredentials;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Flyway V1 + DemoAccountSeeder on real PostgreSQL: all 5 demo accounts log in with the right role. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "JWT_SECRET=test-secret-test-secret-test-secret-123",
    "demo.password=Demo-pass-123"
})
class DemoAccountsPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @MockitoBean GoogleCredentials google;
    @MockitoBean vn.giasu.identity.authentication.FacebookCredentials facebook;
    @MockitoBean vn.giasu.identity.authentication.ProviderPictures pictures;

    @Test
    void facebookRequiresInboxProofThenUsesAppScopedId() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(facebook.verify("new")).thenReturn(new vn.giasu.identity.authentication.FacebookCredentials.Profile("1:2", "fb@example.org", null));
        String login = "{\"credential\":\"new\"}";
        auth(mvc, "/facebook", login).andExpect(jsonPath("$.code").value("ROLE_REQUIRED"));
        auth(mvc, "/facebook", "{\"credential\":\"new\",\"role\":\"TUTOR\"}")
                .andExpect(jsonPath("$.code").value("FACEBOOK_CODE_REQUIRED"));
        setCode("fb@example.org", "FACEBOOK");
        auth(mvc, "/facebook", "{\"credential\":\"new\",\"role\":\"TUTOR\",\"code\":\"000000\"}").andExpect(status().isBadRequest());
        auth(mvc, "/facebook", "{\"credential\":\"new\",\"role\":\"TUTOR\",\"code\":\"123456\"}").andExpect(status().isOk());
        auth(mvc, "/facebook", login).andExpect(jsonPath("$.role").value("TUTOR"));
    }

    @Test
    void allDemoAccountsLogInWithTheirRole() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        String[][] expected = {
            {"admin@demo.giasu.vn", "ADMIN"}, {"tutor1@demo.giasu.vn", "TUTOR"}, {"tutor2@demo.giasu.vn", "TUTOR"},
            {"learner1@demo.giasu.vn", "LEARNER"}, {"learner2@demo.giasu.vn", "LEARNER"}, {"support@demo.giasu.vn", "SUPPORT"}};
        for (String[] account : expected) {
            mvc.perform(post("/api/v1/identity/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"login\":\"" + account[0] + "\",\"password\":\"Demo-pass-123\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.role").value(account[1]));
        }
    }

    @Test
    void supportViewMasksTheEmailAndLeavesOutThePhone() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        String path = "/api/v1/identity/internal/accounts/00000000-0000-0000-0000-000000000004/support-view";
        String staff = context.getBean(vn.giasu.common.security.JwtIssuer.class).issue(java.util.UUID.fromString("00000000-0000-0000-0000-000000000006"), "SUPPORT", "x", java.time.Duration.ofHours(1)).getTokenValue();
        mvc.perform(get(path).header("Authorization", "Bearer " + staff)).andExpect(status().isForbidden());
        String service = context.getBean(vn.giasu.common.security.JwtIssuer.class).issue(java.util.UUID.randomUUID(), "SERVICE", "x", java.time.Duration.ofHours(1)).getTokenValue();
        mvc.perform(get(path).header("Authorization", "Bearer " + service)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LEARNER"))
                .andExpect(jsonPath("$.email").value("l***@demo.giasu.vn")).andExpect(jsonPath("$.phone").doesNotExist());
    }

    @Test
    void registerVerifyThenLogInAndRejectDuplicateRegistration() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        String body = "{\"username\":\"HocSinh.An\",\"email\":\"an@example.org\",\"password\":\"matkhau123\",\"role\":\"LEARNER\"}";
        mvc.perform(post("/api/v1/identity/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value("an@example.org"));
        mvc.perform(post("/api/v1/identity/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        mvc.perform(post("/api/v1/identity/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"hocsinh.an\",\"password\":\"matkhau123\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(jsonPath("$.details.email").value("an@example.org"));
        auth(mvc, "/verify-email/resend", "{\"email\":\"an@example.org\"}")
                .andExpect(status().isTooManyRequests());
        setCode("an@example.org", "VERIFY");
        auth(mvc, "/verify-email", "{\"email\":\"an@example.org\",\"code\":\"123456\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LEARNER"));
        auth(mvc, "/login", "{\"login\":\"hocsinh.an\",\"password\":\"matkhau123\",\"remember\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.expiresIn").value(2592000));
    }

    @Test
    void forgottenPasswordUsesGenericResponseAndInvalidatesOldPassword() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        auth(mvc, "/register", "{\"username\":\"recover.me\",\"email\":\"recover@example.org\",\"password\":\"old-pass-123\",\"role\":\"LEARNER\"}")
                .andExpect(status().isCreated());
        auth(mvc, "/password/forgot", "{\"email\":\"unknown@example.org\"}").andExpect(status().isAccepted());
        auth(mvc, "/password/forgot", "{\"email\":\"recover@example.org\"}").andExpect(status().isAccepted());
        setCode("recover@example.org", "RESET");
        auth(mvc, "/password/reset", "{\"email\":\"recover@example.org\",\"code\":\"123456\",\"newPassword\":\"new-pass-123\"}")
                .andExpect(status().isNoContent());
        auth(mvc, "/login", "{\"login\":\"recover.me\",\"password\":\"old-pass-123\"}").andExpect(status().isUnauthorized());
        auth(mvc, "/login", "{\"login\":\"recover.me\",\"password\":\"new-pass-123\"}").andExpect(status().isOk());
    }

    @Test
    void fiveWrongAttemptsInvalidateCodeAndExpiredCodeIsRejected() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        auth(mvc, "/register", "{\"username\":\"attempts\",\"email\":\"attempts@example.org\",\"password\":\"old-pass-123\",\"role\":\"LEARNER\"}")
                .andExpect(status().isCreated());
        setCode("attempts@example.org", "VERIFY");
        for (int i = 0; i < 5; i++) {
            auth(mvc, "/verify-email", "{\"email\":\"attempts@example.org\",\"code\":\"000000\"}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CODE"));
        }
        String correct = "{\"email\":\"attempts@example.org\",\"code\":\"123456\"}";
        auth(mvc, "/verify-email", correct).andExpect(status().isBadRequest());
        jdbc.update("UPDATE email_codes SET attempts = 0, expires_at = now() - interval '1 second' "
                + "WHERE account_id = (SELECT id FROM accounts WHERE email = 'attempts@example.org')");
        auth(mvc, "/verify-email", correct).andExpect(status().isBadRequest());
    }

    private void setCode(String email, String purpose) {
        jdbc.update("UPDATE email_codes SET code_hash = ? WHERE purpose = ? AND account_id = (SELECT id FROM accounts WHERE email = ?)",
                encoder.encode("123456"), purpose, email);
    }

    @Test
    void googleCreatesOrLinksByVerifiedEmailAndReplacesUnverifiedPassword() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        when(google.verify("new")).thenReturn(new GoogleCredentials.Person("google@example.org", null));
        when(google.verify("existing")).thenReturn(new GoogleCredentials.Person("learner1@demo.giasu.vn", null));
        when(google.verify("reserved")).thenReturn(new GoogleCredentials.Person("reserved@example.org", null));
        auth(mvc, "/google", "{\"credential\":\"new\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_REQUIRED"));
        auth(mvc, "/google", "{\"credential\":\"new\",\"role\":\"TUTOR\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TUTOR"));
        auth(mvc, "/google", "{\"credential\":\"existing\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("00000000-0000-0000-0000-000000000004"));
        auth(mvc, "/register", "{\"username\":\"reserved\",\"email\":\"reserved@example.org\",\"password\":\"old-pass-123\",\"role\":\"LEARNER\"}")
                .andExpect(status().isCreated());
        auth(mvc, "/google", "{\"credential\":\"reserved\",\"role\":\"LEARNER\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("LEARNER"));
        auth(mvc, "/login", "{\"login\":\"reserved\",\"password\":\"old-pass-123\"}").andExpect(status().isUnauthorized());
    }

    /** Nobody has used an account whose email was never proven, so Google and Facebook ask for the role as they do for a new email. */
    @Test
    void theRoleOfAnUnprovenAccountIsTheOneConfirmedWithGoogleOrFacebook() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        for (String who : java.util.List.of("g", "f", "both")) {
            String email = who + "@left.example.org";
            when(google.verify(who)).thenReturn(new GoogleCredentials.Person(email, null));
            when(facebook.verify(who)).thenReturn(new vn.giasu.identity.authentication.FacebookCredentials.Profile("1:" + who, email, null));
            // Without a role nothing is created, neither for a new email nor for one left unproven.
            int before = accountCount();
            for (String provider : java.util.List.of("/google", "/facebook")) {
                auth(mvc, provider, social(who, null, null)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROLE_REQUIRED"));
            }
            org.assertj.core.api.Assertions.assertThat(accountCount()).isEqualTo(before);
            auth(mvc, "/register", "{\"username\":\"left." + who + "\",\"email\":\"" + email + "\",\"password\":\"old-pass-123\",\"role\":\"TUTOR\"}")
                    .andExpect(status().isCreated());
            for (String provider : java.util.List.of("/google", "/facebook")) {
                auth(mvc, provider, social(who, null, null)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROLE_REQUIRED"));
            }
            org.assertj.core.api.Assertions.assertThat(accountCount()).isEqualTo(before + 1);
            org.assertj.core.api.Assertions.assertThat(roleOf(email)).isEqualTo("TUTOR");
        }

        auth(mvc, "/google", social("g", "LEARNER", null)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LEARNER"));
        // In use from here on: another role changes nothing.
        auth(mvc, "/google", social("g", "TUTOR", null)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LEARNER"));

        auth(mvc, "/facebook", social("f", "TUTOR", null)).andExpect(jsonPath("$.code").value("FACEBOOK_CODE_REQUIRED"));
        auth(mvc, "/facebook", social("f", "LEARNER", null)).andExpect(jsonPath("$.code").value("FACEBOOK_CODE_REQUIRED"));
        setCode("f@left.example.org", "FACEBOOK");
        auth(mvc, "/facebook", social("f", "LEARNER", "000000")).andExpect(jsonPath("$.code").value("INVALID_CODE"));
        auth(mvc, "/facebook", social("f", null, "123456")).andExpect(jsonPath("$.code").value("ROLE_REQUIRED"));
        org.assertj.core.api.Assertions.assertThat(roleOf("f@left.example.org")).isEqualTo("TUTOR");
        auth(mvc, "/facebook", social("f", "LEARNER", "123456")).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LEARNER"));
        auth(mvc, "/facebook", social("f", "TUTOR", null)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("LEARNER"));

        // Google proves the email while Facebook waits for its code: that code is gone, and the role stays.
        auth(mvc, "/facebook", social("both", "TUTOR", null)).andExpect(jsonPath("$.code").value("FACEBOOK_CODE_REQUIRED"));
        setCode("both@left.example.org", "FACEBOOK");
        auth(mvc, "/google", social("both", "LEARNER", null)).andExpect(status().isOk());
        auth(mvc, "/facebook", social("both", "TUTOR", "123456")).andExpect(jsonPath("$.code").value("INVALID_CODE"));
        org.assertj.core.api.Assertions.assertThat(roleOf("both@left.example.org")).isEqualTo("LEARNER");
    }

    @Test
    void onlyANewLearnerWhoAgreedGetsThePictureOnce() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        for (String who : java.util.List.of("yes", "no", "tutor")) {
            when(google.verify(who)).thenReturn(new GoogleCredentials.Person(who + "@pic.example.org", "https://lh3.googleusercontent.com/" + who));
        }
        when(facebook.verify("fb")).thenReturn(new vn.giasu.identity.authentication.FacebookCredentials.Profile("1:pic", "fb@pic.example.org", "https://a.fbcdn.net/fb"));
        String yes = "\",\"role\":\"LEARNER\",\"usePicture\":true}";
        auth(mvc, "/google", "{\"credential\":\"yes" + yes).andExpect(status().isOk());
        auth(mvc, "/google", "{\"credential\":\"yes" + yes).andExpect(status().isOk()); // signs in again
        auth(mvc, "/google", social("no", "LEARNER", null)).andExpect(status().isOk());
        auth(mvc, "/google", "{\"credential\":\"tutor\",\"role\":\"TUTOR\",\"usePicture\":true}").andExpect(status().isOk());
        auth(mvc, "/facebook", "{\"credential\":\"fb" + yes).andExpect(jsonPath("$.code").value("FACEBOOK_CODE_REQUIRED"));
        setCode("fb@pic.example.org", "FACEBOOK");
        auth(mvc, "/facebook", "{\"credential\":\"fb\",\"code\":\"123456" + yes).andExpect(status().isOk());

        org.mockito.Mockito.verify(pictures).copyAfterCommit(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("https://lh3.googleusercontent.com/yes"));
        org.mockito.Mockito.verify(pictures).copyAfterCommit(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("https://a.fbcdn.net/fb"));
        org.mockito.Mockito.verifyNoMoreInteractions(pictures);
    }

    /** Known limit: someone who proves the email with a code keeps the role recorded at sign-up. */
    @Test
    void provingTheEmailWithACodeKeepsTheRecordedRole() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        for (String purpose : java.util.List.of("VERIFY", "RESET")) {
            String name = "kept." + purpose.toLowerCase(java.util.Locale.ROOT);
            String email = name + "@example.org";
            auth(mvc, "/register", "{\"username\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"old-pass-123\",\"role\":\"TUTOR\"}")
                    .andExpect(status().isCreated());
            if (purpose.equals("RESET")) auth(mvc, "/password/forgot", "{\"email\":\"" + email + "\"}").andExpect(status().isAccepted());
            setCode(email, purpose);
            String proof = "{\"email\":\"" + email + "\",\"code\":\"123456\",\"newPassword\":\"old-pass-123\"}";
            auth(mvc, purpose.equals("RESET") ? "/password/reset" : "/verify-email", proof).andExpect(status().is2xxSuccessful());
            auth(mvc, "/login", "{\"login\":\"" + name + "\",\"password\":\"old-pass-123\"}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("TUTOR"));
        }
    }

    private static String social(String credential, String role, String code) {
        return "{\"credential\":\"" + credential + "\"" + (role == null ? "" : ",\"role\":\"" + role + "\"")
                + (code == null ? "" : ",\"code\":\"" + code + "\"") + "}";
    }

    private int accountCount() {
        return jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class);
    }

    private String roleOf(String email) {
        return jdbc.queryForObject("SELECT role FROM accounts WHERE email = ?", String.class, email);
    }

    private static org.springframework.test.web.servlet.ResultActions auth(MockMvc mvc, String path, String body) throws Exception {
        return mvc.perform(post("/api/v1/identity/auth" + path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void phoneIsSetByOwnerAndContactIsServiceOnly() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        String token = com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/v1/identity/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"learner2@demo.giasu.vn\",\"password\":\"Demo-pass-123\"}"))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String bearer = "Bearer " + token;
        mvc.perform(get("/api/v1/identity/me").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("0901000005"));
        mvc.perform(put("/api/v1/identity/me/phone").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"12345\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/identity/me/phone").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0987654321\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("0987654321"));
        // Users never read someone else's phone directly; only booking-service (role SERVICE) may.
        mvc.perform(get("/api/v1/identity/internal/accounts/00000000-0000-0000-0000-000000000002/contact").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }

    /** Accounts from before V6 have no name; a tutor cannot get around the review of theirs. */
    @Test
    void onlyLearnersSetTheirFullNameHere() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        for (String who : java.util.List.of("learner1", "tutor1")) {
            boolean learner = "learner1".equals(who);
            String bearer = "Bearer " + com.jayway.jsonpath.JsonPath.read(auth(mvc, "/login", "{\"login\":\"" + who + "@demo.giasu.vn\",\"password\":\"Demo-pass-123\"}")
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
            mvc.perform(get("/api/v1/identity/me").header("Authorization", bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.fullName").isEmpty());
            mvc.perform(put("/api/v1/identity/me/full-name").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"  Trần Thị Bình \"}"))
                    .andExpect(learner ? status().isOk() : status().isForbidden());
            mvc.perform(get("/api/v1/identity/me").header("Authorization", bearer))
                    .andExpect(learner ? jsonPath("$.fullName").value("Trần Thị Bình") : jsonPath("$.fullName").isEmpty());
            mvc.perform(put("/api/v1/identity/me/full-name").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\" \"}"))
                    .andExpect(learner ? status().isBadRequest() : status().is4xxClientError());
        }
    }

    @Test
    void aRestartKeepsWhatTheUserOfADemoAccountFilledIn() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        String bearer = "Bearer " + com.jayway.jsonpath.JsonPath.read(auth(mvc, "/login", "{\"login\":\"tutor2@demo.giasu.vn\",\"password\":\"Demo-pass-123\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(put("/api/v1/identity/me/basics").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"0987654321\",\"birthDate\":\"1998-06-21\"}"))
                .andExpect(status().isOk());
        context.getBean(org.springframework.boot.ApplicationRunner.class).run(null);
        mvc.perform(get("/api/v1/identity/me").header("Authorization", bearer))
                .andExpect(jsonPath("$.phone").value("0987654321")).andExpect(jsonPath("$.birthDate").value("1998-06-21"));
    }

    @Test
    void adminCreatesSupportAccountAndSignUpCannotPickIt() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        String admin = "Bearer " + com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/v1/identity/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"login\":\"admin@demo.giasu.vn\",\"password\":\"Demo-pass-123\"}"))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String learner = "Bearer " + com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/v1/identity/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"login\":\"learner1@demo.giasu.vn\",\"password\":\"Demo-pass-123\"}"))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String body = "{\"username\":\"cskh.lan\",\"password\":\"matkhau123\"}";
        mvc.perform(post("/api/v1/identity/admin/accounts/support").header("Authorization", learner)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/identity/admin/accounts/support").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("SUPPORT"));
        mvc.perform(post("/api/v1/identity/admin/accounts/support").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        mvc.perform(post("/api/v1/identity/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"cskh.lan\",\"password\":\"matkhau123\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("SUPPORT"));
        // CS-16: a disabled account can neither log in nor go on with a token from before, also after a restart.
        String support = "00000000-0000-0000-0000-000000000006";
        String login = "{\"login\":\"support@demo.giasu.vn\",\"password\":\"Demo-pass-123\",\"remember\":true}";
        String staff = "Bearer " + com.jayway.jsonpath.JsonPath.read(auth(mvc, "/login", login).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
        String path = "/api/v1/identity/admin/accounts/%s/status";
        mvc.perform(get("/api/v1/identity/me").header("Authorization", staff)).andExpect(status().isOk());
        mvc.perform(put(path.formatted(support)).header("Authorization", staff).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESTRICTED\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(path.formatted("00000000-0000-0000-0000-000000000004")).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESTRICTED\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_STAFF_ACCOUNT"));
        mvc.perform(put(path.formatted(support)).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESTRICTED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESTRICTED"));
        context.getBean(org.springframework.boot.ApplicationRunner.class).run(null);
        mvc.perform(get("/api/v1/identity/me").header("Authorization", staff)).andExpect(status().isUnauthorized());
        auth(mvc, "/login", login).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_RESTRICTED"));
        mvc.perform(put(path.formatted(support)).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/identity/me").header("Authorization", staff)).andExpect(status().isOk());
        // Public sign-up only offers LEARNER or TUTOR.
        mvc.perform(post("/api/v1/identity/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"tu.xung\",\"password\":\"matkhau123\",\"role\":\"SUPPORT\"}"))
                .andExpect(status().isBadRequest());
    }
}
