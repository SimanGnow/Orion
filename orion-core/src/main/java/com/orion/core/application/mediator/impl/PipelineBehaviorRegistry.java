package com.orion.core.application.mediator.impl;

import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterType;
import com.orion.core.application.mediator.PipelineBehavior;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

/**
 * Filter / legacy PipelineBehavior 注册器。
 */
@Slf4j
public class PipelineBehaviorRegistry {

    private final CopyOnWriteArrayList<Filter<? extends Exchange<?>>> filters;
    private final EnumMap<ExchangeType, List<Filter<? extends Exchange<?>>>> filtersByType;

    public PipelineBehaviorRegistry() {
        this.filters = new CopyOnWriteArrayList<>();
        this.filtersByType = new EnumMap<>(ExchangeType.class);
        log.debug("PipelineBehaviorRegistry initialized");
    }

    public synchronized PipelineBehaviorRegistry addFilter(Filter<? extends Exchange<?>> filter) {
        if (filter == null) {
            throw new IllegalArgumentException("Filter cannot be null");
        }

        filters.add(filter);
        filtersByType.clear();
        log.debug("Registered filter: {} (total: {})",
                filter.getClass().getSimpleName(),
                filters.size());

        return this;
    }

    /**
     * @deprecated P2-2 起迁移到 {@link #addFilter(Filter)}。
     */
    @Deprecated
    public PipelineBehaviorRegistry addBehavior(PipelineBehavior<?, ?> behavior) {
        return addFilter(behavior);
    }

    @SuppressWarnings("unchecked")
    public synchronized <T extends Exchange<?>> List<Filter<T>> getFilters(ExchangeType type) {
        if (type == null) {
            throw new IllegalArgumentException("ExchangeType cannot be null");
        }
        return (List<Filter<T>>) (List<?>) filtersByType.computeIfAbsent(type, this::resolveFilters);
    }

    private List<Filter<? extends Exchange<?>>> resolveFilters(ExchangeType type) {
        return filters.stream()
                .filter(filter -> supports(filter, type))
                .sorted(Comparator.comparingInt(this::resolveOrder))
                .toList();
    }

    private int resolveOrder(Filter<? extends Exchange<?>> filter) {
        int order = filter.order();
        if (order != 0) {
            return order;
        }
        return FilterOrderResolver.getOrder(filter.getClass(), 0);
    }

    private boolean supports(Filter<? extends Exchange<?>> filter, ExchangeType type) {
        FilterType annotation = filter.getClass().getAnnotation(FilterType.class);
        if (annotation != null) {
            return Stream.of(annotation.value()).anyMatch(type::equals);
        }
        if (filter instanceof PipelineBehavior<?, ?>) {
            return type == ExchangeType.COMMAND;
        }
        return true;
    }

    /**
     * @deprecated P2-2 起迁移到 {@link #getFilters(ExchangeType)}。
     */
    @Deprecated
    public List<PipelineBehavior<?, ?>> getBehaviors() {
        List<PipelineBehavior<?, ?>> behaviors = new ArrayList<>();
        for (Filter<? extends Exchange<?>> filter : filters) {
            if (filter instanceof PipelineBehavior<?, ?> behavior) {
                behaviors.add(behavior);
            }
        }
        return Collections.unmodifiableList(behaviors);
    }

    public int size() {
        return filters.size();
    }

    public boolean isEmpty() {
        return filters.isEmpty();
    }
}
