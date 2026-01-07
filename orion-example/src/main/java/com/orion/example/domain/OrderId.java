package com.orion.example.domain;

import com.orion.core.domain.EntityId;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record OrderId(@Column(name = "order_id") String value) implements EntityId {
    @Override
    public String getValue() {
        return value;
    }
}
