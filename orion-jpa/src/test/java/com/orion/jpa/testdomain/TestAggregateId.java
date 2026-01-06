package com.orion.jpa.testdomain;

import com.orion.core.domain.EntityId;
import jakarta.persistence.Embeddable;

import java.util.Objects;

@Embeddable
public class TestAggregateId implements EntityId {

    private String value;

    protected TestAggregateId() {
    }

    public TestAggregateId(String value) {
        this.value = value;
    }

    @Override
    public String getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TestAggregateId)) {
            return false;
        }
        TestAggregateId that = (TestAggregateId) o;
        return Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value);
    }
}
