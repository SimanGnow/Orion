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
     * 串联 {@code from → to} 的单步升级器为一条升级链；无任何适用升级器时返回 {@link Optional#empty()}。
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
        // 收集 [fromVersion, toVersion) 各步升级器，按 (version 升序, order 升序) 串联
        for (Map.Entry<Integer, List<EventUpgrader>> step
                : steps.subMap(fromVersion, true, toVersion, false).entrySet()) {
            step.getValue().stream()
                    .sorted(Comparator.comparingInt(EventUpgrader::order))
                    .forEach(chain::add);
        }
        if (chain.isEmpty()) {
            return Optional.empty();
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
