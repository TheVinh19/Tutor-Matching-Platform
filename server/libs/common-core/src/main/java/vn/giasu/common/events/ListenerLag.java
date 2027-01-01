package vn.giasu.common.events;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.MessageListenerContainer;
import vn.giasu.common.time.DemoBacklog;

/** Events this service has not finished yet: the end of each topic it listens to, less what its listeners committed after handling. */
class ListenerLag implements DemoBacklog, DisposableBean {
    private static final int SECONDS = 10;

    private final KafkaListenerEndpointRegistry listeners;
    private final KafkaAdmin config;
    private Admin admin;

    ListenerLag(KafkaListenerEndpointRegistry listeners, KafkaAdmin config) {
        this.listeners = listeners;
        this.config = config;
    }

    @Override
    public synchronized long waiting() {
        long lag = 0;
        for (MessageListenerContainer c : listeners.getListenerContainers()) {
            String[] topics = c.getContainerProperties().getTopics();
            if (c.isRunning() && topics != null) lag += lag(c.getGroupId(), List.of(topics));
        }
        return lag;
    }

    private long lag(String group, Collection<String> topics) {
        try {
            if (admin == null) admin = Admin.create(config.getConfigurationProperties());
            Map<TopicPartition, OffsetAndMetadata> done = admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get(SECONDS, TimeUnit.SECONDS);
            // A topic nobody wrote to yet does not exist.
            var known = admin.listTopics().names().get(SECONDS, TimeUnit.SECONDS);
            List<TopicPartition> parts = admin.describeTopics(topics.stream().filter(known::contains).toList()).allTopicNames().get(SECONDS, TimeUnit.SECONDS)
                    .values().stream().flatMap(t -> t.partitions().stream().map(p -> new TopicPartition(t.name(), p.partition()))).toList();
            Map<TopicPartition, Long> from = new HashMap<>(offsets(parts, OffsetSpec.earliest()));
            done.forEach((p, o) -> { if (o != null) from.computeIfPresent(p, (k, first) -> Math.max(first, o.offset())); });
            return offsets(parts, OffsetSpec.latest()).entrySet().stream().mapToLong(e -> Math.max(0, e.getValue() - from.get(e.getKey()))).sum();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException("Kafka does not say what group " + group + " has read", e);
        }
    }

    private Map<TopicPartition, Long> offsets(List<TopicPartition> parts, OffsetSpec at) throws InterruptedException, ExecutionException, java.util.concurrent.TimeoutException {
        return admin.listOffsets(parts.stream().collect(Collectors.toMap(p -> p, p -> at))).all().get(SECONDS, TimeUnit.SECONDS)
                .entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().offset()));
    }

    @Override
    public void destroy() { if (admin != null) admin.close(java.time.Duration.ofSeconds(1)); }
}
