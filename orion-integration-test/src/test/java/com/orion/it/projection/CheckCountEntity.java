package com.orion.it.projection;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** C3a invoker 同事务闭合 IT 读模型实体（同事务写入，回滚验证）。 */
@Entity
@Table(name = "c3a_check_count")
public class CheckCountEntity {
    @Id
    private String eventId;
    private int count;

    public CheckCountEntity() {}

    public CheckCountEntity(String eventId, int count) {
        this.eventId = eventId;
        this.count = count;
    }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }
}
