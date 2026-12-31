package vn.giasu.tutor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The demo seed is good enough to try search on: every filter value finds someone, and nobody hidden is found. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = TutorApplication.class, properties = {"JWT_SECRET=test-secret-test-secret-test-secret-123", "tutor.exp.sync-delay=3600000", "events.relay.enabled=false",
        // Not the demo profile: its clock is static and would outlive this context.
        "spring.flyway.locations=classpath:db/migration,classpath:db/demo"})
class DemoTutorsPostgresTest {
    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @MockitoBean BookingClient booking;

    int total(String query) throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        return com.jayway.jsonpath.JsonPath.read(mvc.perform(MockMvcRequestBuilders.get("/api/v1/tutors/search?" + query)).andReturn().getResponse().getContentAsString(), "$.total");
    }

    @Test
    void onlyPublicTutorsAreFound() throws Exception {
        assertEquals(57, jdbc.sql("SELECT count(*) FROM tutor_profiles").query(Integer.class).single());
        assertEquals(51, total("size=1")); // tutor2 and tutor53..57 are hidden
        assertEquals("PENDING", jdbc.sql("SELECT status FROM profile_revisions").query(String.class).single()); // tutor4's edit, for the admin to compare
    }

    /** Each subject and level: online, and in person in both cities. */
    @Test
    void everySubjectAndLevelIsTaughtEverywhere() {
        List<String> missing = jdbc.sql("""
                SELECT s.code || ' ' || l.code || ' ' || w.place
                FROM subjects s CROSS JOIN levels l CROSS JOIN (VALUES ('ONLINE'), ('Hà Nội'), ('TP. Hồ Chí Minh')) w (place)
                WHERE (s.primary_school OR l.code <> 'TIEU_HOC') AND NOT EXISTS (
                    SELECT 1 FROM tutor_subjects t JOIN tutor_profiles p USING (account_id)
                    WHERE t.subject_code = s.code AND t.level_code = l.code AND t.status = 'APPROVED' AND p.status = 'APPROVED'
                      AND CASE w.place WHEN 'ONLINE' THEN p.teaching_mode <> 'OFFLINE'
                          ELSE p.teaching_mode <> 'ONLINE' AND p.origin_province = w.place END)
                ORDER BY 1""").query(String.class).list();
        assertEquals(List.of(), missing);
        assertEquals(0, jdbc.sql("SELECT count(*) FROM tutor_profiles WHERE teaching_mode <> 'ONLINE' AND travel_radius_km IS NULL").query(Integer.class).single());
    }
}
