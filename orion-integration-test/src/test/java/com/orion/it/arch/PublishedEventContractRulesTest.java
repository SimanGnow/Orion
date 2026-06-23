package com.orion.it.arch;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.domain.AggregateRoot;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.example.domain.Order;
import com.orion.example.domain.OrderId;
import com.orion.test.arch.PublishedEventContractRules;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P3-2b 验收①②⑦：`@Published` 事件契约 ArchUnit 规则（复用 {@link PublishedEventContractRules}
 * 导出的可复用规则，验收⑦）。
 *
 * <p>用 {@link ClassFileImporter#importClasses(Class...)} 导入合成 fixture（非 classpath 扫描），
 * 验证三条规则在违例时失败、合规时通过。合成 fixture 放在 test source（非 main），但
 * {@code importClasses} 直接按 .class 导入——不受 {@link ImportOption.Predefined#DO_NOT_INCLUDE_TESTS} 影响
 * （该选项只影响 {@code importPackages}）。
 */
@DisplayName("P3-2b @Published 事件契约 ArchUnit 规则（验收①②⑦）")
class PublishedEventContractRulesTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter();

    // ── 规则①：@Published(≠LOCAL) 必有非空 topic ──────────────────

    @Test
    @DisplayName("① @Published(DISTRIBUTED) 缺 topic → 规则失败")
    void distributedMissingTopicFailsRule() {
        assertThatThrownBy(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC
                        .check(IMPORTER.importClasses(DistributedMissingTopic.class)))
                .hasMessageContaining("必有非空 topic");
    }

    @Test
    @DisplayName("① @Published(DISTRIBUTED, topic=\"   \") 空白 topic → 规则失败")
    void distributedBlankTopicFailsRule() {
        assertThatThrownBy(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC
                        .check(IMPORTER.importClasses(DistributedBlankTopic.class)))
                .hasMessageContaining("必有非空 topic");
    }

    @Test
    @DisplayName("① @Published(DISTRIBUTED, topic=\"ok\") 合规 → 规则通过")
    void distributedWithTopicPassesRule() {
        assertThatCode(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC
                        .check(IMPORTER.importClasses(DistributedWithTopic.class)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("① @Published(LOCAL) 缺 topic → 规则通过（LOCAL 不需要 topic）")
    void localMissingTopicPassesRule() {
        assertThatCode(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC
                        .check(IMPORTER.importClasses(LocalWithoutTopic.class)))
                .doesNotThrowAnyException();
    }

    // ── 规则②：@Published(≠LOCAL) 必带 @RegisteredEvent ────────────

    @Test
    @DisplayName("② @Published(DISTRIBUTED) 缺 @RegisteredEvent → 规则失败")
    void distributedMissingRegisteredEventFailsRule() {
        assertThatThrownBy(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_REGISTERED_EVENT
                        .check(IMPORTER.importClasses(DistributedWithTopic.class)))
                .hasMessageContaining("必带 @RegisteredEvent");
    }

    @Test
    @DisplayName("② @Published(DISTRIBUTED) + @RegisteredEvent → 规则通过")
    void distributedWithRegisteredEventPassesRule() {
        assertThatCode(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_REGISTERED_EVENT
                        .check(IMPORTER.importClasses(DistributedFullValid.class)))
                .doesNotThrowAnyException();
    }

    // ── 规则③：@Published(≠LOCAL) 字段不引用 domain 内部类型 ────────

    @Test
    @DisplayName("③ @Published(DISTRIBUTED) 字段引用 AggregateRoot 子类型（Order extends AggregateRoot）→ 规则失败")
    void distributedFieldReferencesAggregateRootSubtypeFailsRule() {
        assertThatThrownBy(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS
                        .check(IMPORTER.importClasses(DistributedWithOrderField.class)))
                .hasMessageContaining("domain");
    }

    @Test
    @DisplayName("③ @Published(DISTRIBUTED) 字段引用 root-domain 包类型（OrderId in com.orion.example.domain）→ 规则失败")
    void distributedFieldReferencesRootDomainPackageFailsRule() {
        assertThatThrownBy(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS
                        .check(IMPORTER.importClasses(DistributedWithOrderIdField.class)))
                .hasMessageContaining("domain");
    }

    @Test
    @DisplayName("③ @Published(DISTRIBUTED) 字段为 JDK 类型 → 规则通过")
    void distributedFieldJdkTypePassesRule() {
        assertThatCode(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS
                        .check(IMPORTER.importClasses(DistributedFullValid.class)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("③ @Published(LOCAL) 字段引用 AggregateRoot → 规则通过（LOCAL 豁免）")
    void localFieldReferencesAggregateRootPassesRule() {
        assertThatCode(() ->
                PublishedEventContractRules.PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS
                        .check(IMPORTER.importClasses(LocalWithAggregateField.class)))
                .doesNotThrowAnyException();
    }

    // ── 合成 fixture（非 production code，仅供 ArchUnit 规则验证） ────

    @Published(delivery = Delivery.DISTRIBUTED)
    static class DistributedMissingTopic {
        String payload;
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "   ")
    static class DistributedBlankTopic {
        String payload;
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "ok")
    static class DistributedWithTopic {
        String payload;
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "ok")
    @RegisteredEvent(type = "ok", version = 1)
    static class DistributedFullValid {
        String orderId;
        int amount;
    }

    @Published(delivery = Delivery.LOCAL)
    static class LocalWithoutTopic {
        String payload;
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "bad")
    @RegisteredEvent(type = "bad", version = 1)
    static class DistributedWithAggregateField {
        // AggregateRoot 接口字段——违反契约稳定性（10 §7.4.3）
        AggregateRoot<?> aggregate;
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "bad")
    @RegisteredEvent(type = "bad", version = 1)
    static class DistributedWithOrderField {
        // AggregateRoot 子类型字段（Order extends core.AggregateRoot）——违反契约稳定性
        Order order;
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "bad")
    @RegisteredEvent(type = "bad", version = 1)
    static class DistributedWithOrderIdField {
        // root-domain 包类型字段（OrderId in com.orion.example.domain）——违反契约稳定性
        OrderId orderId;
    }

    @Published(delivery = Delivery.LOCAL)
    static class LocalWithAggregateField {
        // LOCAL 事件——AggregateRoot 字段豁免
        AggregateRoot<?> aggregate;
    }
}