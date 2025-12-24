package com.orion.infrastructure.persistence.jpa.repository;

import com.orion.infrastructure.persistence.jpa.entity.ReceivedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ReceivedEventRepository extends JpaRepository<ReceivedEvent, String> {
}
