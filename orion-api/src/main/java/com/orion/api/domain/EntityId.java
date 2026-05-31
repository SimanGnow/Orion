package com.orion.api.domain;

import java.io.Serializable;

/**
 * 实体标识接口——纯业务契约，零基础设施依赖。
 */
public interface EntityId extends Serializable {
    String getValue();
}