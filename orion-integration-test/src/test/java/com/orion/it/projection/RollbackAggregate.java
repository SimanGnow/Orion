package com.orion.it.projection;

import com.orion.core.domain.AggregateRoot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** C2 回滚 IT 写模型聚合：构造时 raiseEvent(RollbackTestEvent)，collectFrom 收集后在 beforeCommit 派发。 */
@Entity
@Table(name = "rollback_agg")
public class RollbackAggregate extends AggregateRoot<TestAggregateId> {
    @Column(name = "name")
    private String name;

    public RollbackAggregate() {
        // JPA 无参构造器。
    }

    public RollbackAggregate(TestAggregateId id, String name) {
        super(id);
        this.name = name;
        raiseEvent(new RollbackTestEvent());
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
