package com.orion.starter.jpa;

import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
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

    private final ApplicationContextRunner productionTopology = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionJpaStarterAutoConfig.class,
                    OrionJpaStarterReceiptInvokerAutoConfig.class,
                    OrionProjectionAutoConfig.class))
            .withBean(EventHandlerRegistry.class, EventHandlerRegistry::new)
            .withBean(ReceivedEventRepository.class,
                    () -> mock(ReceivedEventRepository.class))
            .withBean(ProjectionCheckpointStore.class,
                    () -> mock(ProjectionCheckpointStore.class));

    @Test
    @DisplayName("生产排序先装 receipt invoker，再命中 projection registrar 条件")
    void productionOrderingRegistersInvokerBeforeProjectionRegistrar() {
        productionTopology.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(ReceivedEventHandlerInvoker.class);
            assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
        });
    }

    @Test
    @DisplayName("invoker（IS-A ReceivedEventConsumer）+ store → 装配 AsyncProjectionRegistrar")
    void registersRegistrarWhenInvokerAndStorePresent() {
        base.withBean(ReceivedEventHandlerInvoker.class,
                        () -> invoker())
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
                    assertThat(context).hasSingleBean(ReceivedEventConsumer.class);
                    assertThat(context).hasSingleBean(ReceivedEventHandlerInvoker.class);
                });
    }

    @Test
    @DisplayName("普通 ReceivedEventConsumer + store、无 invoker → 启动成功且不装 registrar")
    void plainConsumerAndStoreWithoutInvoker_startsWithoutRegistrar() {
        ReceivedEventConsumer plain = new ReceivedEventConsumer() {
            @Override
            public void consume(ReceivedEventEnvelope<?> eventData) {
                // no-op plain consumer（非 ReceivedEventHandlerInvoker）
            }
        };
        base.withBean(ReceivedEventConsumer.class, () -> plain)
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ReceivedEventConsumer.class);
                    assertThat(context).doesNotHaveBean(ReceivedEventHandlerInvoker.class);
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
        base.withBean(ReceivedEventHandlerInvoker.class, ProjectionAutoConfigOptInTest::invoker)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("orion.projection.enabled=false → 即使 invoker+store 就绪也不装 registrar")
    void propertyDisablesRegistrar() {
        base.withPropertyValues("orion.projection.enabled=false")
                .withBean(ReceivedEventHandlerInvoker.class, ProjectionAutoConfigOptInTest::invoker)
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
        base.withBean(ReceivedEventHandlerInvoker.class, ProjectionAutoConfigOptInTest::invoker)
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .withBean(AsyncProjectionRegistrar.class, () -> custom)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
                    assertThat(context.getBean(AsyncProjectionRegistrar.class)).isSameAs(custom);
                });
    }

    private static ReceivedEventHandlerInvoker invoker() {
        return new ReceivedEventHandlerInvoker(
                mock(ReceivedEventRepository.class), new EventHandlerRegistry(), "c5");
    }
}
