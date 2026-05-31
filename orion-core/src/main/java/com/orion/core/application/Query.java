package com.orion.core.application;

/**
 * @deprecated 迁移到 {@link com.orion.api.command.Query}（P1-2）。
 *             旧路径保留兼容，P1-9 删除。
 */
@Deprecated
public interface Query<R> extends Request, com.orion.api.command.Query<R> {
}