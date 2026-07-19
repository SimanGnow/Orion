package com.orion.it.projection;

import org.springframework.data.jpa.repository.JpaRepository;

/** C2 回滚 IT 读模型仓储。 */
public interface ReadModelRepository extends JpaRepository<ReadModelEntity, Long> {
}
