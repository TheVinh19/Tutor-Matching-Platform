package vn.giasu.common.events;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Services with spring-kafka get the outbox (tables outbox and processed_events in their own database). */
@AutoConfiguration(afterName = {"org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration"})
@ConditionalOnClass({KafkaTemplate.class, JdbcClient.class})
@ConditionalOnBean(JdbcClient.class)
public class EventsAutoConfiguration {
    @Bean
    Outbox outbox(JdbcClient jdbc, JsonMapper json) { return new Outbox(jdbc, json); }

    @Bean
    ProcessedEvents processedEvents(JdbcClient jdbc, JsonMapper json) { return new ProcessedEvents(jdbc, json); }

    /** The only CommonErrorHandler bean: Spring Boot gives it to every @KafkaListener container. */
    @Bean
    EventRetry eventRetry() { return new EventRetry(); }

    /** Tests turn the relay off (events.relay.enabled=false) and read the outbox table instead. */
    @Bean
    @ConditionalOnProperty(name = "events.relay.enabled", matchIfMissing = true)
    OutboxRelay outboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka) { return new OutboxRelay(jdbc, kafka); }

    /** Lets a jump of the demo clock wait for the events of each step. */
    @Bean
    @Profile("demo")
    ListenerLag listenerLag(KafkaListenerEndpointRegistry listeners, KafkaAdmin config) { return new ListenerLag(listeners, config); }
}
