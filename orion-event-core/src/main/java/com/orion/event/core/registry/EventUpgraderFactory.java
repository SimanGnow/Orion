package com.orion.event.core.registry;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 事件升级器工厂（{@code orion-event-core}，纯 Java / 零 Spring）。
 *
 * <p>按 {@code eventType → fromVersion → 升级器列表} 索引；{@link #findUpgrader} 把 {@code from → to} 区间内的
 * 单步升级器（{@link EventUpgrader#fromVersion()} ∈ {@code [from, to)}）按 {@code (version, order)} 顺序串成一条
 * 复合升级链。无任何适用升级器时返回空 Optional（调用方原样使用旧 JSON）。</p>
 *
 * <p>单步升级模型：每个升级器把 {@code fromVersion} 升到 {@code fromVersion + 1}；多级升级 {@code v1→v2→v3}
 * 由两个升级器（{@code fromVersion=1}、{@code fromVersion=2}）链式组成。注册期望在初始化阶段完成
 * （Spring 一次性从 {@code EventUpgrader} bean 构造），之后只读。</p>
 */
@Slf4j
public class EventUpgraderFactory {

    /** eventType -> (fromVersion -> upgraders) */
    private final Map<String, NavigableMap<Integer, List<EventUpgrader>>> index = new ConcurrentHashMap<>();

    public EventUpgraderFactory() {
    }

    public EventUpgraderFactory(Collection<? extends EventUpgrader> upgraders) {
        if (upgraders != null) {
            upgraders.forEach(this::register);
        }
    }

    public void register(EventUpgrader upgrader) {
        if (upgrader == null) {
            throw new IllegalArgumentException("EventUpgrader 不能为空");
        }
        if (upgrader.eventType() == null || upgrader.eventType().isBlank()) {
            throw new IllegalArgumentException("EventUpgrader.eventType() 不能为空");
        }
        index.computeIfAbsent(upgrader.eventType(), k -> new TreeMap<>())
                .computeIfAbsent(upgrader.fromVersion(), k -> new ArrayList<>())
                .add(upgrader);
        log.debug("注册事件升级器 eventType={} fromVersion={} -> {}",
                upgrader.eventType(), upgrader.fromVersion(), upgrader.getClass().getName());
    }

    /**
     * 串联 {@code from → to} 的单步升级器为一条<b>完整</b>升级链。
     *
     * <ul>
     *   <li>{@code from >= to} 或该区间<b>完全没有</b>升级器 → {@link Optional#empty()}（调用方原样使用旧 JSON）；</li>
     *   <li>{@code [from, to)} 每一步都有升级器 → 返回复合链；</li>
     *   <li>区间内<b>部分缺环</b>（有的步骤注册了、有的没有）→ 抛 {@link IllegalStateException}（fail-fast）。
     *       因为 {@code findUpgrader} 的契约是「升级到目标版本 {@code to}」，缺任一步无法可靠到达，
     *       绝不「尽力升级」（避免把 {@code vN→vN+1} 升级器误用到 {@code vM} JSON 造成静默错解）。
     *       某版本步若无需 JSON 变换，应显式注册一个 <b>identity 升级器</b>（{@code upgrade} 原样返回）以声明该步存在。</li>
     * </ul>
     */
    public Optional<EventUpgrader> findUpgrader(String eventType, int fromVersion, int toVersion) {
        if (eventType == null || fromVersion >= toVersion) {
            return Optional.empty();
        }
        NavigableMap<Integer, List<EventUpgrader>> steps = index.get(eventType);
        if (steps == null) {
            return Optional.empty();
        }

        List<EventUpgrader> chain = new ArrayList<>();
        List<Integer> missingSteps = new ArrayList<>();
        // 逐版本检查 [fromVersion, toVersion) 每一步都存在升级器，按 (version 升序, order 升序) 串联
        for (int version = fromVersion; version < toVersion; version++) {
            List<EventUpgrader> atStep = steps.get(version);
            if (atStep == null || atStep.isEmpty()) {
                missingSteps.add(version);
            } else {
                atStep.stream()
                        .sorted(Comparator.comparingInt(EventUpgrader::order))
                        .forEach(chain::add);
            }
        }

        if (chain.isEmpty()) {
            // 区间完全无升级器：视为无需升级，原样返回（acceptance ②）
            return Optional.empty();
        }
        if (!missingSteps.isEmpty()) {
            // 部分缺环：无法可靠升级到 to，fail-fast 而非尽力升级
            throw new IllegalStateException("事件升级链缺环 eventType=" + eventType
                    + " 区间 " + fromVersion + "->" + toVersion
                    + " 缺少版本步升级器: " + missingSteps
                    + "（若该步无需 JSON 变换，请显式注册 identity 升级器声明其存在）");
        }
        return Optional.of(new ChainEventUpgrader(eventType, fromVersion, List.copyOf(chain)));
    }

    /** {@code from → to} 升级链复合体：按序应用各单步升级，只变换 JSON 中间态。 */
    private static final class ChainEventUpgrader implements EventUpgrader {
        private final String eventType;
        private final int fromVersion;
        private final List<EventUpgrader> chain;

        ChainEventUpgrader(String eventType, int fromVersion, List<EventUpgrader> chain) {
            this.eventType = eventType;
            this.fromVersion = fromVersion;
            this.chain = chain;
        }

        @Override
        public String eventType() {
            return eventType;
        }

        @Override
        public int fromVersion() {
            return fromVersion;
        }

        @Override
        public String upgrade(String json) {
            String current = json;
            for (EventUpgrader upgrader : chain) {
                current = upgrader.upgrade(current);
            }
            return current;
        }
    }
}
