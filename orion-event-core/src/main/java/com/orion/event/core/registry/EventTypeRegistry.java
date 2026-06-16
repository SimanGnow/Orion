package com.orion.event.core.registry;

import java.util.Optional;

/**
 * 事件类型注册表——以业务事件类型 {@code (eventType, schemaVersion)} 替代 Java className 做反序列化路由。
 *
 * <p>P2-4 最小闭环：{@link #register} 由业务在 {@code @Configuration} 手工调用或 starter-core 扫描
 * {@link RegisteredEvent} 注解填充；{@link #resolve} 在发布/补偿路径选择反序列化目标类——优先命中已注册的
 * 逻辑类型，未注册时回退把 {@code eventType} 当作 FQCN 加载（受 {@code orion.event.allowed-packages}
 * 白名单约束，规避反序列化漏洞）。{@link #findUpgrader} 由 P2-5 落地——委托 {@link EventUpgraderFactory} 串升级链。</p>
 *
 * <p>本接口定义在 {@code orion-event-core}——纯端口，零 Spring 依赖（Spring 装配在
 * {@code orion-spring-boot-starter-core}）。</p>
 *
 * @see <a href="file:../../../../../../../../doc/project-refactor-plan/03-abstractions.md">03-abstractions §5</a>
 */
public interface EventTypeRegistry {

    /**
     * 注册逻辑事件类型到 Java 类的映射。
     *
     * @param eventType 业务事件类型（如 {@code order.created}）
     * @param version   schema 版本
     * @param javaType  反序列化目标类
     */
    void register(String eventType, int version, Class<?> javaType);

    /**
     * 解析 {@code (eventType, version)} 对应的 Java 类。
     *
     * <p>命中已注册映射则直接返回；否则把 {@code eventType} 视为 FQCN，经白名单校验后 {@code Class.forName} 加载。</p>
     *
     * @throws IllegalArgumentException 类型已注册但版本未知 / FQCN 不在白名单 / 类不存在
     */
    Class<?> resolve(String eventType, int version);

    /**
     * 查找把事件从 {@code fromVersion} 升级到 {@code toVersion} 的<b>完整</b>升级链（复合升级器）。
     *
     * <p>P2-5：委托 {@link EventUpgraderFactory} 串链。无适用升级器（区间内一个都没注册）返回
     * {@link Optional#empty()}（调用方原样使用旧 JSON）；区间内<b>部分缺环</b>则抛
     * {@link IllegalStateException} fail-fast——契约是可靠升级到 {@code toVersion}，不做「尽力升级」。</p>
     *
     * @throws IllegalStateException 升级链缺环（区间内部分版本步无升级器）
     */
    Optional<EventUpgrader> findUpgrader(String eventType, int fromVersion, int toVersion);

    /**
     * 已注册逻辑类型的<b>最新（最大）schema 版本</b>——upgrade-on-read 的目标版本来源（P2-10）。
     *
     * <p>未注册为逻辑类型（如纯 FQCN 事件）返回 {@link Optional#empty()}，调用方据此跳过升级、维持原版本解析。</p>
     *
     * <p><b>default 方法</b>（P2-10 review followup）：保证外部既有自定义 {@code EventTypeRegistry} 实现
     * （仅实现 register/resolve/findUpgrader）源码兼容——不覆盖时返回空，{@link #resolveForRead} 退化为「不升级、
     * 按 storedVersion 解析」。框架内 {@link DefaultEventTypeRegistry} 覆盖之以提供真实最新版本。</p>
     */
    default Optional<Integer> latestVersion(String eventType) {
        return Optional.empty();
    }

    /**
     * upgrade-on-read 编排（P2-10）：读取存储于 {@code storedVersion} 的事件 JSON 时，先按 P2-5 升级链升到
     * <b>最新注册版本</b>（{@link #latestVersion}），再用 P2-4 类型路由（{@link #resolve}）定位目标类。
     *
     * <p>纯接口默认方法（零 Gson）——返回 {@code (目标类, 升级后 JSON)}，由持久化侧调用方各自用其序列化器
     * （如 {@code GsonKit}）完成反序列化。<b>opt-in</b>：仅已注册多版本逻辑类型升级；未注册类型 {@link #latestVersion}
     * 空 → 目标版本回退 {@code storedVersion} → 不升级、按原路解析（向后兼容）。</p>
     *
     * @param eventType     业务事件类型（已注册逻辑类型 or FQCN）
     * @param storedVersion 存储行的 {@code schema_version}
     * @param json          存储行的事件 JSON
     * @return 反序列化目标类 + （必要时升级后的）JSON
     * @throws IllegalStateException 升级链缺环（透传自 {@link #findUpgrader}）
     */
    default ResolvedRead resolveForRead(String eventType, int storedVersion, String json) {
        int target = latestVersion(eventType).orElse(storedVersion);
        String upgraded = target > storedVersion
                ? findUpgrader(eventType, storedVersion, target).map(u -> u.upgrade(json)).orElse(json)
                : json;
        return new ResolvedRead(resolve(eventType, target), upgraded);
    }

    /** {@link #resolveForRead} 结果：反序列化目标类 + （必要时升级后的）事件 JSON 中间态。 */
    record ResolvedRead(Class<?> type, String json) {
    }
}
