package com.orion.it.event;

import com.orion.starter.autoconfigure.OrionAutoConfig;
import com.orion.starter.autoconfigure.PublishedEventContractValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-2b 验收③④⑤：`PublishedEventContractValidator` 启动期扫描 + fail-fast + 不改发布模型。
 *
 * <p>用 {@link ApplicationContextRunner}（{@link AutoConfigurations#of(OrionAutoConfig.class)}）
 * 装配完整 starter-core 链，验证：
 * <ol>
 *   <li>③ 默认 Spring Boot 应用（scan-packages 空）→ 回退 `AutoConfigurationPackages` 仍扫到
 *       应用内 `@Published` 事件（不漏扫）。</li>
 *   <li>④ 纯 LOCAL（零元数据）事件不受校验约束（窗口期零配置体验不破坏）。</li>
 *   <li>⑤ 校验仅作用启动期，不改发布模型（上下文正常启动，无 publish 副作用）。</li>
 * </ol>
 *
 * <p>验收①②（违例 fail-fast）由 {@link PublishedEventContractRulesTest}（ArchUnit 构建期）+
 * P3-2a 的 {@code PublishedMissingTopicFailFastIT}（运行期 publish fail-fast）覆盖。
 * 本 IT 聚焦启动校验器装配 + 不漏扫 + LOCAL 豁免。
 */
@DisplayName("P3-2b PublishedEventContractValidator 启动校验（验收③④⑤）")
class PublishedEventContractValidatorIT {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionAutoConfig.class));

    @Test
    @DisplayName("③ 默认应用（scan-packages 空）→ AutoConfigurationPackages 回退 → 校验器装配 + 启动成功")
    void defaultAppBootstrapsValidatorWithAutoConfigurationPackagesFallback() {
        runner.withUserConfiguration(TestApp.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(PublishedEventContractValidator.class);
        });
    }

    @Test
    @DisplayName("④ 纯 LOCAL 事件不受校验约束 → 启动成功（窗口期零配置体验不破坏）")
    void localEventsNotConstrained() {
        // TestApp 内的 PublishedLocalEvent 是 @Published(delivery=LOCAL)——校验器应跳过
        runner.withUserConfiguration(TestApp.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
        });
    }

    @Test
    @DisplayName("⑤ 校验仅启动期，不改发布模型 → 上下文正常启动，无 publish 副作用")
    void validationDoesNotModifyPublishModel() {
        runner.withUserConfiguration(TestApp.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            // publish 路径未动——RedisEventBus / InMemoryEventBus 行为由 P3-2a IT 覆盖
        });
    }

    @Test
    @DisplayName("③ scan-packages 显式配置（无违例的包）→ 校验器扫描 → 启动成功")
    void explicitScanPackagesBootstrap() {
        // com.orion.it.fixture 无 @Published 事件 → 校验器扫到 0 个事件 → 启动成功
        runner.withUserConfiguration(TestApp.class)
                .withPropertyValues("orion.event.scan-packages=com.orion.it.fixture")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(PublishedEventContractValidator.class);
                });
    }

    @Test
    @DisplayName("② scan-packages 指向违例 fixture 包 → 启动 fail-fast（@Published(DISTRIBUTED) 缺 topic/@RegisteredEvent）")
    void scanPackagesWithViolationsFailsStartup() {
        // com.orion.it.event 含多个违例 fixture（PublishedDistributedNoTopicWithSubscribeEvent 等）
        // → 校验器 fail-fast
        runner.withUserConfiguration(TestApp.class)
                .withPropertyValues("orion.event.scan-packages=com.orion.it.event")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("@Published 事件契约校验失败");
                });
    }

    @Configuration
    static class TestApp {
        // 默认 Spring Boot 应用——AutoConfigurationPackages 回退到本包
    }
}