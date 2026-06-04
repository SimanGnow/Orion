package com.orion.jpa.extension;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @deprecated 已迁至 {@link com.orion.query.jpa.QueryDslHelper}。本类为兼容旧 import 的
 * {@code @Deprecated} 转发壳：自 P1-5 起不再自动注册为 Spring Bean。请更新 import。
 */
@Deprecated
public class QueryDslHelper extends com.orion.query.jpa.QueryDslHelper {

    private static final Logger log = LoggerFactory.getLogger(QueryDslHelper.class);

    static {
        log.warn("com.orion.jpa.extension.QueryDslHelper 已迁至 com.orion.query.jpa.QueryDslHelper，请更新 import。");
    }
}
