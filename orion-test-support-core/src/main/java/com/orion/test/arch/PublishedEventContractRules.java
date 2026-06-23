package com.orion.test.arch;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.event.core.registry.RegisteredEvent;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

/**
 * 可复用 `@Published` 事件契约 `ArchRule`（P3-2b）。
 *
 * <p>导出给外部业务仓自接入构建期校验。本仓 `orion-integration-test` 的 `PublishedEventContractRulesTest`
 * 也复用本类规则（验收⑦）。规则对应 09-execution-plan-p3.md §P3-2b 验收①②：
 * <ol>
 *   <li>{@link #PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC}：`@Published(delivery≠LOCAL)` 必有非空 `topic`
 *       （不回退 @Subscribe/类名，10 §7.4.2 红线）。</li>
 *   <li>{@link #PUBLISHED_NON_LOCAL_MUST_HAVE_REGISTERED_EVENT}：`@Published(delivery≠LOCAL)` 必带 `@RegisteredEvent`
 *       （schemaVersion 锚点，ADR-0003 §2.3 裁决三）。</li>
 *   <li>{@link #PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS}：`@Published(delivery≠LOCAL)` 事件字段类型
 *       不得引用聚合/领域内部类型（10 §7.4.3 契约稳定性）。</li>
 * </ol>
 *
 * <p>用法：
 * <pre>{@code
 * import com.orion.test.arch.PublishedEventContractRules;
 * import com.tngtech.archunit.core.importer.ClassFileImporter;
 *
 * PublishedEventContractRules.PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC
 *     .check(new ClassFileImporter().importPackages("com.mybiz.event"));
 * }</pre>
 *
 * <p>legacy `IntegrationEvent`（无 `@Published`）走 `getTopic()` 的分布式兼容路径是显式例外
 * （ADR-0003 §2.1 红线），本规则只校验 `@Published` 事件，不判 legacy 违规。
 *
 * @since P3-2b
 */
public final class PublishedEventContractRules {

    private PublishedEventContractRules() {
    }

    /**
     * 规则①：`@Published(delivery≠LOCAL)` 必有非空 `@Published.topic`（不回退 @Subscribe/类名，10 §7.4.2 红线）。
     */
    public static final ArchRule PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC =
            classes()
                    .that().areAnnotatedWith(Published.class)
                    .should(haveValidContract((javaClass, published) ->
                            published.delivery() == Delivery.LOCAL || !published.topic().isBlank(),
                            "@Published(delivery!=LOCAL) 必有非空 topic"))
                    .as("@Published(delivery!=LOCAL) 必有非空 @Published.topic（10 §7.4.2 红线）");

    /**
     * 规则②：`@Published(delivery≠LOCAL)` 必带 `@RegisteredEvent`（schemaVersion 锚点，ADR-0003 §2.3）。
     */
    public static final ArchRule PUBLISHED_NON_LOCAL_MUST_HAVE_REGISTERED_EVENT =
            classes()
                    .that().areAnnotatedWith(Published.class)
                    .should(haveValidContract((javaClass, published) ->
                            published.delivery() == Delivery.LOCAL
                                    || javaClass.reflect().isAnnotationPresent(RegisteredEvent.class),
                            "@Published(delivery!=LOCAL) 必带 @RegisteredEvent"))
                    .as("@Published(delivery!=LOCAL) 必带 @RegisteredEvent（ADR-0003 §2.3 schemaVersion 锚点）");

    /**
     * 规则③：`@Published(delivery≠LOCAL)` 事件字段类型不得引用聚合/领域内部类型。
     *
     * <p>具体规则：字段类型不得在 `*.domain..` 包、不得是 `AggregateRoot` 子类型。须为值对象/DTO/JDK 类型。
     * JPA 实体校验由启动扫描器反射覆盖（ArchUnit 包名匹配做构建期兜底）。
     */
    public static final ArchRule PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS =
            noFields()
                    .that().areDeclaredInClassesThat().areAnnotatedWith(Published.class)
                    .should().haveRawType("..domain..")
                    .orShould().haveRawType("com.orion.api.domain.AggregateRoot")
                    .as("@Published(delivery!=LOCAL) 事件字段不得引用 *.domain.. / AggregateRoot（10 §7.4.3 契约稳定性）");

    // ── 工具方法 ──────────────────────────────────────────────────

    @FunctionalInterface
    private interface ContractPredicate {
        boolean test(JavaClass javaClass, Published published);
    }

    private static ArchCondition<JavaClass> haveValidContract(ContractPredicate predicate,
                                                              String conditionDescription) {
        return new ArchCondition<JavaClass>(conditionDescription) {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                Published published = javaClass.reflect().getAnnotation(Published.class);
                if (published == null) {
                    return;
                }
                if (!predicate.test(javaClass, published)) {
                    events.add(SimpleConditionEvent.violated(
                            javaClass,
                            javaClass.getName() + " 违反: " + conditionDescription));
                }
            }
        };
    }
}