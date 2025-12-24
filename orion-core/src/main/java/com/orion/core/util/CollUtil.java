package com.orion.core.util;

import lombok.experimental.UtilityClass;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

@UtilityClass
public class CollUtil {

    /**
     * 将集合中的元素映射为新集合
     *
     * @param collection 原始集合
     * @param mapper     映射函数
     * @param <T>        原始元素类型
     * @param <R>        目标元素类型
     * @return 映射后的 List
     */
    public <T, R> List<R> map(Collection<T> collection, Function<? super T, ? extends R> mapper) {
        if (collection == null || collection.isEmpty()) {
            return new ArrayList<>();
        }
        List<R> result = new ArrayList<>(collection.size());
        for (T t : collection) {
            result.add(mapper.apply(t));
        }
        return result;
    }
}
