package com.orion.it.arch;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.Instant;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P3-1a-2 站点 #6 ArchUnit 守卫：禁止 {@code DomainEventHandler<集成事件子类型>}。
 *
 * <p>裁决基线：[ADR-0004 §2.6](../doc/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md) /
 * [09-P3-1a §8 #9](../doc/project-refactor-plan/09-execution-plan-p3-1a.md)——P3-3 单总线前禁止
 * 「集成事件走领域 handler 链」，集成事件 handler 仍用 {@code IntegrationHandler}。
 *
 * <p>类型合并后 {@code DomainEventHandler<E extends DomainEvent>} 上界接纳集成事件子类型，
 * {@code DomainEventHandler<集成事件>} 成合法泛型——本规则在构建期拒绝此类声明（运行期注册 fail-fast
 * 由 {@link com.orion.event.core.domain.EventHandlerInvoker#registerHandler} 兜底）。
 *
 * <p>实现：用 Java 反射读 {@code DomainEventHandler<X>} 接口的实际类型参数 X（避开 ArchUnit 泛型 API
 * 版本差异），检查 X 是否 IS-A {@link IntegrationEvent}。本仓 production 实现均为直接
 * {@code implements DomainEventHandler<X>}，{@code Class.getGenericInterfaces()} 覆盖足够。</p>
 *
 * <p>三组用例：① 本仓 production code 零违例（基线）；② 合成违例 fixture 应被规则拒绝；③ 合成合规 fixture 应通过。</p>
 */
@DisplayName("P3-1a-2 站点 #6 ArchUnit：禁止 DomainEventHandler<集成事件子类型>")
class DomainEventHandlerTypeGuardTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    /**
     * 规则：{@code DomainEventHandler<T>} 的 T 不得 IS-A {@link IntegrationEvent}。
     */
    private static final ArchRule DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG =
            classes()
                    .that().resideInAnyPackage("com.orion..")
                    .should(notHaveIntegrationEventTypeArg())
                    .as("P3-1a-2 站点 #6 ArchUnit：禁止 DomainEventHandler<集成事件子类型>"
                            + "（P3-3 单总线前禁止，ADR-0004 §2.6 / 09-P3-1a §8 #9）");

    private static ArchCondition<JavaClass> notHaveIntegrationEventTypeArg() {
        return new ArchCondition<JavaClass>("not have IntegrationEvent type arg in DomainEventHandler") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                Class<?> reflected = javaClass.reflect();
                for (Type genericIf : reflected.getGenericInterfaces()) {
                    if (!(genericIf instanceof ParameterizedType)) continue;
                    ParameterizedType pt = (ParameterizedType) genericIf;
                    if (!(pt.getRawType() instanceof Class) || !DomainEventHandler.class.equals(pt.getRawType())) continue;
                    Type[] typeArgs = pt.getActualTypeArguments();
                    if (typeArgs.length != 1) continue;
                    Class<?> erasedTypeArg = erase(typeArgs[0]);
                    if (erasedTypeArg != null && IntegrationEvent.class.isAssignableFrom(erasedTypeArg)) {
                        events.add(SimpleConditionEvent.violated(javaClass,
                                javaClass.getSimpleName() + " implements DomainEventHandler<"
                                        + erasedTypeArg.getSimpleName() + "> which IS-A IntegrationEvent "
                                        + "(P3-1a-2 站点 #6 禁止：P3-3 单总线前 DomainEventHandler<集成事件子类型> 不允许)"));
                    }
                }
            }
        };
    }

    private static Class<?> erase(Type type) {
        if (type instanceof Class) return (Class<?>) type;
        if (type instanceof ParameterizedType) {
            Type raw = ((ParameterizedType) type).getRawType();
            return raw instanceof Class ? (Class<?>) raw : null;
        }
        return null;
    }

    // ── ① 本仓 production code 零违例（基线）──────────────────

    @Test
    @DisplayName("① 本仓 production code 零违例（sibling 合并后基线）")
    void productionCodeZeroViolation() {
        assertThatCode(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(IMPORTER.importPackages("com.orion..")))
                .as("本仓 production code 不应存在 DomainEventHandler<集成事件子类型>")
                .doesNotThrowAnyException();
    }

    // ── ② 合成违例 fixture：DomainEventHandler<集成事件子类型> → 规则拒绝 ────

    @Test
    @DisplayName("② 合成违例：DomainEventHandler<IntegrationEvent子类型> → 规则失败")
    void violationWithIntegrationEventTypeArgFails() {
        assertThatThrownBy(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(ViolatingHandler.class)))
                .hasMessageContaining("DomainEventHandler<")
                .hasMessageContaining("IntegrationEvent");
    }

    // ── ③ 合成合规 fixture：DomainEventHandler<DomainEvent子类型> → 规则通过 ──

    @Test
    @DisplayName("③ 合成合规：DomainEventHandler<DomainEvent子类型> → 规则通过")
    void compliantHandlerWithDomainEventTypeArgPasses() {
        assertThatCode(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(CompliantHandler.class)))
                .as("DomainEventHandler<DomainEvent子类型> 应通过规则")
                .doesNotThrowAnyException();
    }

    // ── 合成 fixture（非 production code，仅供 ArchUnit 规则验证）──────────

    /** 违例 fixture：DomainEventHandler<集成事件子类型>——合并后合法泛型，但被规则拒绝。 */
    static final class ViolatingHandler implements DomainEventHandler<ViolatingIntegrationEvent> {
        @Override
        public void handle(ViolatingIntegrationEvent domainEvent) {
            // no-op
        }
    }

    /** 合规 fixture：DomainEventHandler<DomainEvent子类型>——规则通过。 */
    static final class CompliantHandler implements DomainEventHandler<CompliantDomainEvent> {
        @Override
        public void handle(CompliantDomainEvent domainEvent) {
            // no-op
        }
    }

    /** 违例 fixture 用：IntegrationEvent 子类型。 */
    static final class ViolatingIntegrationEvent implements IntegrationEvent {
        @Override
        public String getTopic() {
            return "violation";
        }

        @Override
        public String getId() {
            return "evt-violation";
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.now();
        }
    }

    /** 合规 fixture 用：DomainEvent 子类型（非 IntegrationEvent）。 */
    static final class CompliantDomainEvent implements DomainEvent {
        @Override
        public String getId() {
            return "evt-compliant";
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.now();
        }

        @Override
        public String getArId() {
            return "ar-1";
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }
}
