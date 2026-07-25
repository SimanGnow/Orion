package com.orion.it.projection;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** C2/C4 读模型仓储（投影写；QueryHandler 读）。 */
public interface ReadModelRepository extends JpaRepository<ReadModelEntity, Long> {
    Optional<ReadModelEntity> findByEventId(String eventId);
}
