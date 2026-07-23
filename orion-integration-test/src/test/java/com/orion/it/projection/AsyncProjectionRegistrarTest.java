package com.orion.it.projection;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a AsyncProjectionRegistrar 装配 + fail-fast 测试（ContextRunner）。
 *
 * <p>三种场景：① 有 store + 具体 IntegrationEvent -> 命中注册；② 无 store -> 不装配；
 * ③ 非法泛型（DomainEvent / 抽象 IntegrationEvent）-> 启动期 fail-fast。</p>
 */
@DisplayName("AsyncProjectionRegistrar 装配 + fail-fast")
class AsyncProjectionRegistrarTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    com.orion.starter.jpa.OrionProjectionAutoConfig.class))
            .withBean(ReceivedEventRepository.class, AsyncProjectionRegistrarTest::mockRepo)
            .withBean(IntegrationEventHandlerInvoker.class,
                    () -> new IntegrationEventHandlerInvoker(mockRepo(), "test-consumer"));

    @Test
    @DisplayName("① 有 store + 具体 IntegrationEvent 子类 -> registrar 装配 + 启动成功")
    void withStoreAndConcreteEvent_registrarWired() {
        runner
                .withBean(ProjectionCheckpointStore.class, () -> (ProjectionCheckpoint) -> {})
                .withBean(Projection.class, TestProjection::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("② 无 ProjectionCheckpointStore -> registrar 不装配")
    void withoutStore_registrarNotWired() {
        runner
                .withBean(Projection.class, TestProjection::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AsyncProjectionRegistrar.class);
                });
    }

    @Test
    @DisplayName("③a Projection<DomainEvent>（非 IntegrationEvent）-> 启动期 fail-fast")
    void domainEventProjection_failsFast() {
        runner
                .withBean(ProjectionCheckpointStore.class, () -> (ProjectionCheckpoint) -> {})
                .withBean(Projection.class, DomainEventProjection::new)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("不是 IntegrationEvent 子类");
                });
    }

    @Test
    @DisplayName("③b Projection<core.IntegrationEvent>（抽象类）-> 启动期 fail-fast")
    void abstractClassProjection_failsFast() {
        runner
                .withBean(ProjectionCheckpointStore.class, () -> (ProjectionCheckpoint) -> {})
                .withBean(Projection.class, AbstractProjection::new)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("抽象类");
                });
    }

    // --- fixtures ---

    static class TestIntegrationEvent extends IntegrationEvent {
        TestIntegrationEvent() { super(); }
    }

    static class TestProjection implements Projection<TestIntegrationEvent> {
        @Override public void on(TestIntegrationEvent event) { }
        @Override public String projectionName() { return "TestProjection"; }
    }

    static class DomainEventProjection implements Projection<com.orion.api.event.DomainEvent> {
        @Override public void on(com.orion.api.event.DomainEvent event) { }
        @Override public String projectionName() { return "DomainEventProjection"; }
    }

    static class AbstractProjection implements Projection<IntegrationEvent> {
        @Override public void on(IntegrationEvent event) { }
        @Override public String projectionName() { return "AbstractProjection"; }
    }

    private static ReceivedEventRepository mockRepo() {
        return new ReceivedEventRepository() {
            @Override public void save(IntegrationEventData<?> eventData, String consumerId) { }
            @Override public boolean exists(String consumerId, String eventId) { return false; }
            @Override public void save(IntegrationEventData<?> eventData) { }
        };
    }
}
