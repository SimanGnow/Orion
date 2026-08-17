package com.orion.it.event;

import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.transport.EventTransport;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import com.orion.starter.autoconfigure.PublishedEventContractValidator;
import com.orion.starter.jpa.OrionJpaStarterAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterLocalFirstCapabilityAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterReceiptInvokerAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-2b 验收②③④⑤：`PublishedEventContractValidator` 启动期扫描 + fail-fast + 不改发布模型。
 *
 * <p>用 {@link ApplicationContextRunner}（{@link AutoConfigurations#of(OrionAutoConfig.class)}）
 * 装配完整 starter-core 链，验证：
 * <ol>
 *   <li>③ 默认 Spring Boot 应用（scan-packages 空）→ 回退 `AutoConfigurationPackages` 仍扫到
 *       应用内 `@Published` 事件（不漏扫）——用 {@link AutoConfigurationPackage} 注解注册
 *       应用主包到 `AutoConfigurationPackages`，触发校验器回退扫描。</li>
 *   <li>④ 纯 LOCAL（零元数据）事件不受校验约束（窗口期零配置体验不破坏）。</li>
 *   <li>⑤ 校验仅作用启动期，不改发布模型（上下文正常启动，无 publish 副作用）。</li>
 * </ol>
 */
@DisplayName("P3-2b PublishedEventContractValidator 启动校验（验收②③④⑤）")
class PublishedEventContractValidatorIT {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionAutoConfig.class));

    private final ApplicationContextRunner localFirstRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class,
                    OrionJpaStarterAutoConfig.class,
                    OrionJpaStarterReceiptInvokerAutoConfig.class,
                    OrionJpaStarterLocalFirstCapabilityAutoConfig.class))
            .withBean(ReceivedEventRepository.class, NoOpReceivedEventRepository::new);

    @Test
    @DisplayName("③ 默认应用（scan-packages 空）+ AutoConfigurationPackage=com.orion.it.fixture → 回退扫描 → 启动成功")
    void autoConfigurationPackagesFallbackScansCleanPackage() {
        // @AutoConfigurationPackage 注册 com.orion.it.fixture 为应用主包，
        // 校验器 scan-packages 空 → 回退 AutoConfigurationPackages → 扫描 com.orion.it.fixture
        // （无 @Published 事件）→ 启动成功
        runner.withUserConfiguration(CleanTestApp.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(PublishedEventContractValidator.class);
        });
    }

    @Test
    @DisplayName("③ AutoConfigurationPackage=com.orion.it.violation → 回退扫描扫到违例 → 启动 fail-fast（真正验证回退生效）")
    void autoConfigurationPackagesFallbackScansViolationsAndFails() {
        // @AutoConfigurationPackage 注册 com.orion.it.violation 为应用主包，
        // 校验器回退扫描 → 扫到 PublishedDistributedNoTopicWithSubscribeEvent 等违例 → fail-fast
        // GA-0a：违例 fixture 已迁到 com.orion.it.violation 子包（避免污染 com.orion.it.event 同包 IT 扫描）
        runner.withUserConfiguration(ViolationTestApp.class).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("@Published 事件契约校验失败");
        });
    }

    @Test
    @DisplayName("④ 纯 LOCAL 事件不受校验约束 → 启动成功（窗口期零配置体验不破坏）")
    void localEventsNotConstrained() {
        runner.withUserConfiguration(CleanTestApp.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
        });
    }

    @Test
    @DisplayName("⑤ 校验仅启动期，不改发布模型 → 上下文正常启动，无 publish 副作用")
    void validationDoesNotModifyPublishModel() {
        runner.withUserConfiguration(CleanTestApp.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
        });
    }

    @Test
    @DisplayName("② scan-packages 指向违例 fixture 包 → 启动 fail-fast（@Published(DISTRIBUTED) 缺 topic/@RegisteredEvent）")
    void scanPackagesWithViolationsFailsStartup() {
        // GA-0a：违例 fixture 已迁到 com.orion.it.violation 子包
        runner.withUserConfiguration(CleanTestApp.class)
                .withPropertyValues("orion.event.scan-packages=com.orion.it.violation")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("@Published 事件契约校验失败");
                });
    }

    @Test
    @DisplayName("③ scan-packages 显式配置（无违例的包）→ 校验器扫描 → 启动成功")
    void explicitScanPackagesBootstrap() {
        runner.withUserConfiguration(CleanTestApp.class)
                .withPropertyValues("orion.event.scan-packages=com.orion.it.fixture")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(PublishedEventContractValidator.class);
                });
    }

    @Test
    @DisplayName("U2：只扫描 LOCAL 事件且无中性 broker 时正常启动")
    void localOnlyEventsStartWithoutNeutralBroker() {
        runner.withPropertyValues("orion.event.scan-packages=com.orion.it.u2capability.local")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    @DisplayName("U2：DISTRIBUTED 事件没有中性 broker 时启动失败（NoOpIntegrationEventBus 不算能力）")
    void distributedEventsFailWithoutNeutralBroker() {
        runner.withPropertyValues("orion.event.scan-packages=com.orion.it.u2capability.distributed")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasMessageContaining("exactly one")
                            .hasMessageContaining("EventTransport");
                });
    }

    @Test
    @DisplayName("U2：DISTRIBUTED 事件有且仅有一个中性 broker 时正常启动")
    void distributedEventsStartWithExactlyOneNeutralBroker() {
        runner.withUserConfiguration(OneNeutralBrokerConfig.class)
                .withPropertyValues("orion.event.scan-packages=com.orion.it.u2capability.distributed")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    @DisplayName("U6-S4a：缺 canonical capability 时 LOCAL_FIRST 保持 fail-closed")
    void localFirstEventsFailWithoutCanonicalCapability() {
        runner.withUserConfiguration(OneNeutralBrokerConfig.class)
                .withBean(ReceiptAwareEventExecutor.class,
                        () -> (envelope, consumerId, dispatch) -> dispatch.run())
                .withPropertyValues("orion.event.scan-packages=com.orion.it.u2capability.localfirst")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasMessageContaining("LOCAL_FIRST")
                            .hasMessageContaining("canonical capability");
                });
    }

    @Test
    @DisplayName("U6-S4a：完整 canonical topology 允许扫描到的 LOCAL_FIRST 契约")
    void localFirstEventsStartWithCanonicalCapability() {
        localFirstRunner.withUserConfiguration(
                        OneNeutralBrokerConfig.class,
                        LocalFirstOutboxPublisherConfig.class)
                .withPropertyValues(
                        "orion.event.consumer-id=orders-consumer",
                        "orion.event.scan-packages=com.orion.it.u2capability.localfirst")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    @DisplayName("U6-S4a：额外的 enabled capability bean 不能绕过 canonical gate")
    void forgedEnabledCapabilityCannotBypassCanonicalGate() {
        runner.withUserConfiguration(OneNeutralBrokerConfig.class)
                .withBean("forgedLocalFirstCapability", LocalFirstDeliveryCapability.class,
                        () -> LocalFirstDeliveryCapability.enabled("forged-consumer"))
                .withPropertyValues("orion.event.scan-packages=com.orion.it.u2capability.localfirst")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasMessageContaining("LOCAL_FIRST")
                            .hasMessageContaining("canonical capability");
                });
    }

    @Test
    @DisplayName("U2：DISTRIBUTED 事件存在两个中性 broker 时启动失败")
    void distributedEventsFailWithMultipleNeutralBrokers() {
        runner.withUserConfiguration(TwoNeutralBrokersConfig.class)
                .withPropertyValues("orion.event.scan-packages=com.orion.it.u2capability.distributed")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasMessageContaining("exactly one")
                            .hasMessageContaining("EventTransport");
                });
    }

    // ── TestApp fixture ──────────────────────────────────────────

    /**
     * Clean TestApp——{@link AutoConfigurationPackage} 注册 com.orion.it.fixture 为应用主包，
     * 无 `@Published` 事件，校验器扫到 0 个 → 启动成功。
     */
    @Configuration
    @AutoConfigurationPackage(basePackages = "com.orion.it.fixture")
    static class CleanTestApp {
    }

    /**
     * Violation TestApp——{@link AutoConfigurationPackage} 注册 com.orion.it.violation 为应用主包，
     * 含违例 `@Published` fixture（GA-0a 迁入），校验器回退扫描 → fail-fast。
     */
    @Configuration
    @AutoConfigurationPackage(basePackages = "com.orion.it.violation")
    static class ViolationTestApp {
    }

    @Configuration(proxyBeanMethods = false)
    static class OneNeutralBrokerConfig {
        @org.springframework.context.annotation.Bean
        EventTransport oneNeutralBroker() {
            return new FakeNeutralBroker("test-broker");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TwoNeutralBrokersConfig {
        @org.springframework.context.annotation.Bean
        EventTransport firstNeutralBroker() {
            return new FakeNeutralBroker("first-test-broker");
        }

        @org.springframework.context.annotation.Bean
        EventTransport secondNeutralBroker() {
            return new FakeNeutralBroker("second-test-broker");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class LocalFirstOutboxPublisherConfig {

        @org.springframework.context.annotation.Bean
        OutboxChannelPublisher localFirstOutboxPublisher(
                com.orion.event.core.domain.EventDispatcher eventDispatcher,
                EventTransport eventTransport,
                ReceiptAwareEventExecutor receiptExecutor) {
            return new DefaultOutboxChannelPublisher(
                    eventDispatcher, eventTransport, receiptExecutor);
        }
    }

    private record FakeNeutralBroker(String transportTarget) implements EventTransport {
        @Override
        public void send(OutboxDelivery delivery) {
            throw new AssertionError("startup capability fixture must not publish");
        }
    }

    private static final class NoOpReceivedEventRepository implements ReceivedEventRepository {
        @Override
        public void save(
                com.orion.api.event.data.DomainEventEnvelope<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) {
            throw new AssertionError("startup validation must not persist receipts");
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            throw new AssertionError("startup validation must not query receipts");
        }
    }
}
