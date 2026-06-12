package com.orion.core.application.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * @deprecated 迁移到 {@link com.orion.api.annotation.QueryHandler}（P2-2）。
 *             旧路径保留兼容，下一大版本删除。
 */
@Deprecated
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface QueryHandler {
}
