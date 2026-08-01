package com.orion.spring.event.integration;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.receive.EventTopicProvider;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TopicRegistryNeutralEventTest {

    @Test
    void discoversOnlyPublishedDistributedDomainEventsAndRetainsManualAndLegacyTopics() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(TopicRegistry.class, () -> new TopicRegistry(
                    List.of(getClass().getPackageName()), Set.of("manual.topic"), context));
            context.refresh();

            TopicRegistry registry = context.getBean(TopicRegistry.class);

            assertThat(registry).isInstanceOf(EventTopicProvider.class);
            assertThat(registry.getTopics())
                    .contains("pure.distributed", "pure.local-first", "legacy.topic", "manual.topic")
                    .doesNotContain("pure.local", "pure.blank", UnannotatedEvent.class.getName());
            assertThat(registry.resolveType("legacy.topic")).isEqualTo(LegacyEvent.class);
            assertThat(registry.resolveType("pure.distributed")).isNull();
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "pure.distributed")
    public static final class DistributedEvent extends BaseEvent {
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "pure.local-first")
    public static final class LocalFirstEvent extends BaseEvent {
    }

    @Published(delivery = Delivery.LOCAL, topic = "pure.local")
    public static final class LocalEvent extends BaseEvent {
    }

    @Published(delivery = Delivery.DISTRIBUTED)
    public static final class BlankTopicEvent extends BaseEvent {
    }

    public static final class UnannotatedEvent extends BaseEvent {
    }

    @Subscribe("legacy.topic")
    public static final class LegacyEvent extends IntegrationEvent {
    }

    public abstract static class BaseEvent implements DomainEvent {
        @Override public String getId() { return getClass().getName(); }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }
}
