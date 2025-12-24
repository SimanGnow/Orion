package com.orion.infrastructure.persistence.jpa.repository;

import com.orion.infrastructure.persistence.jpa.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {
}
