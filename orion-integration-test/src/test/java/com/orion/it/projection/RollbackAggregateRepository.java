package com.orion.it.projection;

import org.springframework.data.jpa.repository.JpaRepository;

/** C2 回滚 IT 写模型聚合仓储。 */
public interface RollbackAggregateRepository extends JpaRepository<RollbackAggregate, TestAggregateId> {
}
