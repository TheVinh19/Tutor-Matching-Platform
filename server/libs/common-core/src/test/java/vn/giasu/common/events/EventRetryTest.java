package vn.giasu.common.events;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.web.ApiException;

class EventRetryTest {
    private final EventRetry retry = new EventRetry(1, 2);
    private final ConsumerRecord<String, String> record = new ConsumerRecord<>("payment.events", 0, 7, "plan", "{}");
    private final Consumer<?, ?> consumer = mock();
    private final MessageListenerContainer container = mock();

    private void fail(Exception cause) {
        when(container.getContainerProperties()).thenReturn(new ContainerProperties("payment.events"));
        when(container.isRunning()).thenReturn(true);
        retry.handleRemaining(new ListenerExecutionFailedException("listener failed", cause), List.of(record), consumer, container);
    }

    /** spring-kafka's default gives up after 10 attempts in a row and commits past the event. */
    @Test
    void longFailureNeverSkipsTheEvent() {
        for (int i = 0; i < 50; i++) {
            assertThrows(RuntimeException.class, () -> fail(new IllegalStateException("database down")));
        }
        verify(consumer, times(50)).seek(new TopicPartition("payment.events", 0), 7L); // same event again every time
    }

    @Test
    void eventThatCanNeverBeAppliedDoesNotBlockTheOthers() {
        ProcessedEvents events = new ProcessedEvents(null, JsonMapper.builder().build());
        for (String body : List.of("not json", "{}", "{\"eventId\":\"x\",\"type\":\"A\",\"payload\":{}}")) {
            Exception malformed = assertThrows(RuntimeException.class, () -> events.parse(body));
            assertDoesNotThrow(() -> fail(malformed));
        }
        assertDoesNotThrow(() -> fail(new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "x")));
        verify(consumer, never()).seek(new TopicPartition("payment.events", 0), 7L);
    }
}
