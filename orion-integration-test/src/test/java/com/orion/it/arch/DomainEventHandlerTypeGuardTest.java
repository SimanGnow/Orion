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
import java.util.HashSet;
import java.util.Set;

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
 * <p><b>规则实现</b>：对齐 {@link com.orion.event.core.domain.DomainEventHandlerTypeResolver}
 * 的递归解析逻辑——遍历 {@code type.getGenericInterfaces()} + {@code type.getGenericSuperclass()}
 * + superclass 链，遇到 {@code ParameterizedType} 且 rawType IS-A {@link DomainEventHandler} 时
 * 取第一个实际类型参数，检查是否 IS-A {@link IntegrationEvent}。覆盖四类声明方式：
 * <ol>
 *   <li>直接 {@code implements DomainEventHandler<X>}</li>
 *   <li>通过业务子接口继承 {@code interface Sub extends DomainEventHandler<X>} + {@code implements Sub}</li>
 *   <li>通过抽象基类继承 {@code abstract class Base implements DomainEventHandler<X>} + {@code extends Base}</li>
 *   <li>多层继承链（子接口→子接口→DomainEventHandler / 抽象类→抽象类→DomainEventHandler）</li>
 * </ol>
 *
 * <p>六组用例：① 本仓 production code 零违例（基线）；② 直接实现违例；③ 子接口间接违例；
 * ④ 抽象基类间接违例；⑤ 直接实现合规；⑥ 抽象基类合规。</p>
 */
@DisplayName("P3-1a-2 站点 #6 ArchUnit：禁止 DomainEventHandler<集成事件子类型>")
class DomainEventHandlerTypeGuardTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    /**
     * 规则：{@code DomainEventHandler<T>} 的 T 不得 IS-A {@link IntegrationEvent}。
     *
     * <p>实现对齐 {@link DomainEventHandlerTypeResolver} 的递归解析：遍历超类/超接口链，
     * 找到 {@code DomainEventHandler<X>} 的实际类型参数 X，检查 X IS-A {@link IntegrationEvent}。
     * 用 {@link Set} 防止多继承场景下重复扫描 + 循环引用。</p>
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
                Class<?> eventTypeArg = resolveDomainHandlerEventTypeArg(reflected, new HashSet<>());
                if (eventTypeArg != null && IntegrationEvent.class.isAssignableFrom(eventTypeArg)) {
                    events.add(SimpleConditionEvent.violated(javaClass,
                            javaClass.getSimpleName() + " resolves to DomainEventHandler<"
                                    + eventTypeArg.getSimpleName() + "> which IS-A IntegrationEvent "
                                    + "(P3-1a-2 站点 #6 禁止：P3-3 单总线前 DomainEventHandler<集成事件子类型> 不允许)"));
                }
            }
        };
    }

    /**
     * 递归解析 {@code DomainEventHandler<X>} 的实际类型参数 X。
     *
     * <p>对齐 {@link DomainEventHandlerTypeResolver#resolve(Class)} 的遍历策略：
     * 先扫 {@code getGenericInterfaces()}，再 {@code getGenericSuperclass()}，最后 superclass 链。
     * 遇到 {@code ParameterizedType} 且 rawType IS-A {@link DomainEventHandler} 时取第一个类型参数。
     * 用 visited 集合防止菱形继承/循环引用导致的无限递归。</p>
     *
     * @param type    待解析的类
     * @param visited 已访问类型集合（防循环）
     * @return 解析到的事件类型；未找到返回 null
     */
    private static Class<?> resolveDomainHandlerEventTypeArg(Class<?> type, Set<Class<?>> visited) {
        if (type == null || !visited.add(type)) {
            return null;
        }

        // ① 扫泛型接口
        for (Type genericInterface : type.getGenericInterfaces()) {
            Class<?> resolved = resolveDomainHandlerEventTypeArg(genericInterface, visited);
            if (resolved != null) {
                return resolved;
            }
        }

        // ② 扫泛型父类
        Type genericSuperclass = type.getGenericSuperclass();
        if (genericSuperclass != null) {
            Class<?> resolved = resolveDomainHandlerEventTypeArg(genericSuperclass, visited);
            if (resolved != null) {
                return resolved;
            }
        }

        // ③ 扫原始父类（非泛型父类链）
        Class<?> superclass = type.getSuperclass();
        if (superclass != null && superclass != Object.class) {
            return resolveDomainHandlerEventTypeArg(superclass, visited);
        }
        return null;
    }

    private static Class<?> resolveDomainHandlerEventTypeArg(Type type, Set<Class<?>> visited) {
        if (type instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) type;
            Type raw = pt.getRawType();
            if (raw instanceof Class<?>) {
                Class<?> rawClass = (Class<?>) raw;
                if (DomainEventHandler.class.isAssignableFrom(rawClass)) {
                    // 命中 DomainEventHandler<X>（或其子接口），取第一个类型参数
                    return erase(pt.getActualTypeArguments()[0]);
                }
                // rawClass 不是 DomainEventHandler 但可能是其子接口/抽象类——继续递归
                return resolveDomainHandlerEventTypeArg(rawClass, visited);
            }
        }
        if (type instanceof Class<?>) {
            return resolveDomainHandlerEventTypeArg((Class<?>) type, visited);
        }
        return null;
    }

    private static Class<?> erase(Type type) {
        if (type instanceof Class<?>) {
            return (Class<?>) type;
        }
        if (type instanceof ParameterizedType) {
            Type raw = ((ParameterizedType) type).getRawType();
            return raw instanceof Class<?> ? (Class<?>) raw : null;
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

    // ── ② 直接实现违例：DomainEventHandler<集成事件子类型> ────────────

    @Test
    @DisplayName("② 直接实现违例：DomainEventHandler<IntegrationEvent子类型> → 规则失败")
    void directImplementationViolationFails() {
        assertThatThrownBy(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(DirectViolationHandler.class)))
                .hasMessageContaining("DomainEventHandler<")
                .hasMessageContaining("IntegrationEvent");
    }

    // ── ③ 子接口间接违例：interface Sub extends DomainEventHandler<集成事件> ──

    @Test
    @DisplayName("③ 子接口间接违例：implements SubHandler(extends DomainEventHandler<集成事件>) → 规则失败")
    void indirectSubinterfaceViolationFails() {
        assertThatThrownBy(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(
                                IndirectSubinterfaceHandler.class,
                                IntegrationEventSubinterfaceHandler.class)))
                .hasMessageContaining("DomainEventHandler<")
                .hasMessageContaining("IntegrationEvent");
    }

    // ── ④ 抽象基类间接违例：abstract Base implements DomainEventHandler<集成事件> ──

    @Test
    @DisplayName("④ 抽象基类间接违例：extends AbstractBase(implements DomainEventHandler<集成事件>) → 规则失败")
    void abstractBaseClassViolationFails() {
        assertThatThrownBy(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(
                                ConcreteExtendingAbstractHandler.class,
                                AbstractIntegrationEventBaseHandler.class)))
                .hasMessageContaining("DomainEventHandler<")
                .hasMessageContaining("IntegrationEvent");
    }

    // ── ⑤ 直接实现合规：DomainEventHandler<DomainEvent子类型> ──────────

    @Test
    @DisplayName("⑤ 直接实现合规：DomainEventHandler<DomainEvent子类型> → 规则通过")
    void directImplementationCompliantPasses() {
        assertThatCode(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(CompliantHandler.class)))
                .as("DomainEventHandler<DomainEvent子类型> 应通过规则")
                .doesNotThrowAnyException();
    }

    // ── ⑥ 抽象基类合规：extends AbstractBase(implements DomainEventHandler<DomainEvent>) ──

    @Test
    @DisplayName("⑥ 抽象基类合规：extends AbstractDomainEventBaseHandler(implements DomainEventHandler<DomainEvent>) → 规则通过")
    void abstractBaseClassCompliantPasses() {
        assertThatCode(() ->
                DOMAIN_HANDLER_MUST_NOT_HAVE_INTEGRATION_EVENT_TYPE_ARG
                        .check(new ClassFileImporter().importClasses(
                                ConcreteExtendingAbstractCompliantHandler.class,
                                AbstractDomainEventBaseHandler.class)))
                .as("DomainEventHandler<DomainEvent子类型> 经抽象基类继承应通过规则")
                .doesNotThrowAnyException();
    }

    // ── 合成 fixture（非 production code，仅供 ArchUnit 规则验证）──────────

    /** ② 直接实现违例。 */
    static final class DirectViolationHandler implements DomainEventHandler<ViolatingIntegrationEvent> {
        @Override
        public void handle(ViolatingIntegrationEvent domainEvent) {
            // no-op
        }
    }

    /** ③ 子接口间接违例：业务子接口继承 DomainEventHandler<集成事件>。 */
    interface IntegrationEventSubinterfaceHandler extends DomainEventHandler<ViolatingIntegrationEvent> {
    }

    /** ③ 子接口间接违例：实现业务子接口（不直接 mention DomainEventHandler）。 */
    static final class IndirectSubinterfaceHandler implements IntegrationEventSubinterfaceHandler {
        @Override
        public void handle(ViolatingIntegrationEvent domainEvent) {
            // no-op
        }
    }

    /** ④ 抽象基类间接违例：抽象类直接实现 DomainEventHandler<集成事件>。 */
    abstract static class AbstractIntegrationEventBaseHandler
            implements DomainEventHandler<ViolatingIntegrationEvent> {
    }

    /** ④ 抽象基类间接违例：继承抽象基类（不直接 mention DomainEventHandler）。 */
    static final class ConcreteExtendingAbstractHandler extends AbstractIntegrationEventBaseHandler {
        @Override
        public void handle(ViolatingIntegrationEvent domainEvent) {
            // no-op
        }
    }

    /** ⑤ 直接实现合规。 */
    static final class CompliantHandler implements DomainEventHandler<CompliantDomainEvent> {
        @Override
        public void handle(CompliantDomainEvent domainEvent) {
            // no-op
        }
    }

    /** ⑥ 抽象基类合规：抽象类直接实现 DomainEventHandler<DomainEvent>。 */
    abstract static class AbstractDomainEventBaseHandler
            implements DomainEventHandler<CompliantDomainEvent> {
    }

    /** ⑥ 抽象基类合规：继承抽象基类。 */
    static final class ConcreteExtendingAbstractCompliantHandler extends AbstractDomainEventBaseHandler {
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
