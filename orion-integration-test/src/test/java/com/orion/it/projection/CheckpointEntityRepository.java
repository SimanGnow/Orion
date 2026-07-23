package com.orion.it.projection;

import com.orion.projection.jpa.ProjectionCheckpointEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** C3a checkpoint monotonic guard IT 仓储（顶层接口，被 @EnableJpaRepositories 扫描）。 */
public interface CheckpointEntityRepository extends JpaRepository<ProjectionCheckpointEntity, Long> {
    ProjectionCheckpointEntity findByProjectionNameAndShard(String projectionName, String shard);
}
