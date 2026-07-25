package com.orion.starter.jpa;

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
 * C5 验收 ②③④：异步投影 opt-in / 消费门控 / MissingBean 兜让。
 *
 * <p>隔离测 {@link OrionProjectionAutoConfig}（不启全量 JPA）；
 * store 与 invoker 用 mock 替身表达 classpath 已 opt-in 后的运行条件。</p>
 */
@DisplayName("C5：OrionProjectionAutoConfig opt-in 门控")
class ProjectionAutoConfigOptInTest {

    private final ApplicationContextRunner base = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionProjectionAutoConfig.class));

    @Test
    @DisplayName("IntegrationEventConsumer + ProjectionCheckpointStore → 装配 AsyncProjectionRegistrar")
    void registersRegistrarWhenConsumerAndStorePresent() {
        base.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mock(ReceivedEventRepository.class), "c5"))
                .withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
                    assertThat(context).hasSingleBean(IntegrationEventConsumer.class);
                });
    }

    @Test
    @DisplayName("仅有 store、无 IntegrationEventConsumer → 不装 registrar（异步不激活）")
    void noRegistrarWithoutConsumer() {
        base.withBean(ProjectionCheckpointStore.class, () -> mock(ProjectionCheckpointStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("仅有 invoker、无 ProjectionCheckpointStore → 不装 registrar（未引入 projection-jpa）")
    void noRegistrarWithoutStore() {
        base.withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mock(ReceivedEventRepository.class), "c5"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("orion.projection.enabled=false → 即使两 bean 就绪也不装 registrar")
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
