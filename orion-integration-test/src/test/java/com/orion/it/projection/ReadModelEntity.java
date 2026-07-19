package com.orion.it.projection;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** C2 回滚 IT 读模型实体（IN_TRANSACTION 投影在命令事务内写入；回滚则不落库）。 */
@Entity
@Table(name = "rollback_read_model")
public class ReadModelEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String eventId;

    public ReadModelEntity() {
        // JPA no-arg
    }

    public ReadModelEntity(String eventId) {
        this.eventId = eventId;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }
}
