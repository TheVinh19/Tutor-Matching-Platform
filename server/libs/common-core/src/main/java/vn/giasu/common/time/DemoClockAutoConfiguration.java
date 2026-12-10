package vn.giasu.common.time;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Demo profile only, in services that set demo.clock.base and have the demo_clock table; otherwise AppTime is the real clock. */
@AutoConfiguration
@Profile("demo")
@ConditionalOnClass(JdbcClient.class)
@ConditionalOnProperty("demo.clock.base")
@Import(DemoClockController.class)
public class DemoClockAutoConfiguration {
    @Bean
    DemoClock demoClock(JdbcClient jdbc) {
        return new DemoClock(jdbc);
    }
}
