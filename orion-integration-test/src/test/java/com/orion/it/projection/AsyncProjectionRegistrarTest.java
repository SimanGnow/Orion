package com.orion.it.projection;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.event.core.integration.SimpleBrokerPosition;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a AsyncProjectionRegistrar 装配 + fail-fast + 生产发现派发测试（ContextRunner）。
 *
 * <p>场景：① 有 store + 具体 IntegrationEvent -> 命中注册；② 无 store -> 不装配；
 * ③ 非法泛型（DomainEvent / 抽象 IntegrationEvent）-> 启动期 fail-fast；
 * ④ starter imports 自动发现 + consume 具体事件实际派发到 Projection。</p>
 */
@DisplayName("AsyncProjectionRegistrar 装配 + fail-fast")
class AsyncProjectionRegistrarTest {

    private static final String PROJECTION_AUTO_CONFIG =
            "com.orion.starter.jpa.OrionProjectionAutoConfig";
    private static final String IMPORTS_PATH =
            "/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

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

    @Test
    @DisplayName("④ starter imports 发现 OrionProjectionAutoConfig + consume 具体事件派发到 Projection")
    void viaStarterImports_concreteEvent_dispatchesToProjection() throws Exception {
        // 生产发现链路：合并后的 imports 必须列出 OrionProjectionAutoConfig
        // （否则真实 starter 启动不装 registrar；IT 上 classpath 有多份 imports，须 getResources 全扫）
        List<String> registered = readAllAutoConfigurationImports();
        assertThat(registered)
                .as("AutoConfiguration.imports（全 classpath 合并）须含 %s（生产自动发现）", PROJECTION_AUTO_CONFIG)
                .contains(PROJECTION_AUTO_CONFIG);

        // 配置类从 imports FQCN 加载（非硬编码 AutoConfigurations.of 掩盖 imports 缺口）
        Class<?> autoConfigClass = Class.forName(PROJECTION_AUTO_CONFIG);

        AtomicReference<TestIntegrationEvent> received = new AtomicReference<>();
        RecordingProjection projection = new RecordingProjection(received);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(autoConfigClass))
                .withBean(ReceivedEventRepository.class, AsyncProjectionRegistrarTest::mockRepo)
                .withBean(IntegrationEventHandlerInvoker.class,
                        () -> new IntegrationEventHandlerInvoker(mockRepo(), "test-consumer"))
                .withBean(ProjectionCheckpointStore.class, () -> (ProjectionCheckpoint) -> {})
                .withBean(Projection.class, () -> projection)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AsyncProjectionRegistrar.class);

                    IntegrationEventHandlerInvoker invoker =
                            context.getBean(IntegrationEventHandlerInvoker.class);
                    TestIntegrationEvent payload = new TestIntegrationEvent();
                    invoker.consume(new TestPositionedEventData(payload));

                    assertThat(received.get())
                            .as("consume(具体 IntegrationEvent) 须实际派发到 Projection.on")
                            .isSameAs(payload);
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

    /** 记录 on() 收到的事件，证明 invoker.consume 实际命中投影。 */
    static class RecordingProjection implements Projection<TestIntegrationEvent> {
        private final AtomicReference<TestIntegrationEvent> received;
        RecordingProjection(AtomicReference<TestIntegrationEvent> received) {
            this.received = received;
        }
        @Override public void on(TestIntegrationEvent event) { received.set(event); }
        @Override public String projectionName() { return "RecordingProjection"; }
    }

    static class DomainEventProjection implements Projection<com.orion.api.event.DomainEvent> {
        @Override public void on(com.orion.api.event.DomainEvent event) { }
        @Override public String projectionName() { return "DomainEventProjection"; }
    }

    static class AbstractProjection implements Projection<IntegrationEvent> {
        @Override public void on(IntegrationEvent event) { }
        @Override public String projectionName() { return "AbstractProjection"; }
    }

    static class TestPositionedEventData implements PositionedIntegrationEventData<TestIntegrationEvent> {
        private final TestIntegrationEvent payload;
        TestPositionedEventData(TestIntegrationEvent payload) { this.payload = payload; }
        @Override public BrokerPosition getBrokerPosition() {
            return SimpleBrokerPosition.kafka("test-topic", 0, 42L);
        }
        @Override public String getEventId() { return payload.getId(); }
        @Override public Instant getTimestamp() { return Instant.now(); }
        @Override public String getTopic() { return "test-topic"; }
        @Override public TestIntegrationEvent getPayload() { return payload; }
        @Override public Class<TestIntegrationEvent> getType() { return TestIntegrationEvent.class; }
    }

    /**
     * Spring Boot 合并 classpath 上全部 AutoConfiguration.imports；
     * 不可用 getResourceAsStream（只返回第一个 jar 的文件，IT 上常是 outbox-jpa）。
     */
    private static List<String> readAllAutoConfigurationImports() throws Exception {
        Enumeration<URL> urls = Thread.currentThread().getContextClassLoader()
                .getResources(IMPORTS_PATH.startsWith("/") ? IMPORTS_PATH.substring(1) : IMPORTS_PATH);
        List<String> registered = new ArrayList<>();
        while (urls.hasMoreElements()) {
            URL url = urls.nextElement();
            try (InputStream stream = url.openStream()) {
                String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                Arrays.stream(content.split("\n"))
                        .map(String::trim)
                        .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                        .forEach(registered::add);
            }
        }
        assertThat(registered).as("classpath 须含至少一个 %s", IMPORTS_PATH).isNotEmpty();
        return registered.stream().distinct().collect(Collectors.toList());
    }

    private static ReceivedEventRepository mockRepo() {
        return new ReceivedEventRepository() {
            @Override public void save(
                    com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                    String consumerId) { }
            @Override public boolean exists(String consumerId, String eventId) { return false; }
        };
    }
}
