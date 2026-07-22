package com.orion.it.projection;

import org.springframework.data.jpa.repository.JpaRepository;

/** C3a invoker 同事务闭合 IT checkpoint 仓储。 */
public interface TestCheckpointRepository extends JpaRepository<TestCheckpointEntity, Long> {}
