package com.orion.jpa.testdomain;

import com.orion.core.domain.AggregateRoot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "test_aggregate")
public class TestAggregate extends AggregateRoot<TestAggregateId> {

    @Column(nullable = false)
    private String name;

    protected TestAggregate() {
    }

    public TestAggregate(TestAggregateId id, String name) {
        super(id);
        this.name = name;
    }

    public String getName() {
        return name;
    }
}
