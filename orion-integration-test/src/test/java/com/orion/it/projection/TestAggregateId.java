package com.orion.it.projection;

import com.orion.core.domain.EntityId;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** C2 回滚 IT 测试聚合 ID（@Embeddable，@EmbeddedId 用）。 */
@Embeddable
public record TestAggregateId(@Column(name = "agg_id") String value) implements EntityId {
    @Override
    public String getValue() {
        return value;
    }
}
