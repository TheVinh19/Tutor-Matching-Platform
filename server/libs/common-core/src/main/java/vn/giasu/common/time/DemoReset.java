package vn.giasu.common.time;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Runs the service's classpath:demo/reset.sql (back to the demo seed) in one transaction: all of it or nothing. */
public final class DemoReset {
    private DemoReset() {}

    public static void run(DataSource dataSource) {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                new ResourceDatabasePopulator(new ClassPathResource("demo/reset.sql")).populate(c);
                c.commit();
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Demo reset failed", e);
        }
    }
}
