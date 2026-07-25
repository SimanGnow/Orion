package com.orion.starter.jpa;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * C5 验收 ②③④ + followup #1：异步投影 opt-in / 条件与注入一致 / MissingBean。
 */
@DisplayName("C5：OrionProjectionAutoConfig opt-in 门控")
class ProjectionAutoConfigOptInTest {

    private final ApplicationContextRunner base = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionProjectionAutoConfig.class));

    @Test
    @DisplayName("invoker（IS-A IntegrationEventConsumer）+ store → 装配 AsyncProjectionRegistrar")
    void registersRegistrarWhenInvokerAndStorePresent() {
        base.withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mock(ReceivedEventRepository.class), "c5"))
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
                    assertThat(context).hasSingleBean(IntegrationEventConsumer.class);
                    assertThat(context).hasSingleBean(IntegrationEventHandlerInvoker.class);
                });
    }

    @Test
    @DisplayName("普通 IntegrationEventConsumer + store、无 invoker → 启动成功且不装 registrar")
    void plainConsumerAndStoreWithoutInvoker_startsWithoutRegistrar() {
        IntegrationEventConsumer plain = new IntegrationEventConsumer() {
            @Override
            public void consume(IntegrationEventData<?> eventData) {
                // no-op plain consumer（非 IntegrationEventHandlerInvoker）
            }
        };
        base.withBean(IntegrationEventConsumer.class, () -> plain)
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(IntegrationEventConsumer.class);
                    assertThat(context).doesNotHaveBean(IntegrationEventHandlerInvoker.class);
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("仅有 store、无 consumer/invoker → 不装 registrar")
    void noRegistrarWithoutConsumer() {
        base.withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("仅有 invoker、无 store → 不装 registrar")
    void noRegistrarWithoutStore() {
        base.withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mock(ReceivedEventRepository.class), "c5"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("orion.projection.enabled=false → 即使 invoker+store 就绪也不装 registrar")
    void propertyDisablesRegistrar() {
        base.withPropertyValues("orion.projection.enabled=false")
                .withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mock(ReceivedEventRepository.class), "c5"))
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("用户自定义 AsyncProjectionRegistrar → 默认 bean 退让")
    void customRegistrarBacksOffDefault() {
        AsyncProjectionRegistrar custom = mock(AsyncProjectionRegistrar.class);
        base.withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mock(ReceivedEventRepository.class), "c5"))
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .withBean(AsyncProjectionRegistrar.class, () -> custom)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
                    assertThat(context.getBean(AsyncProjectionRegistrar.class)).isSameAs(custom);
                });
    }
}
