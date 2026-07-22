package com.orion.it.projection;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** C3a invoker 同事务闭合 IT checkpoint 实体（真实 DB 写入 + 回滚验证）。 */
@Entity
@Table(name = "c3a_test_checkpoint")
public class TestCheckpointEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String projectionName;
    private String shard;
    private String lastProcessedPosition;

    public TestCheckpointEntity() {}

    public TestCheckpointEntity(String projectionName, String shard, String lastProcessedPosition) {
        this.projectionName = projectionName;
        this.shard = shard;
        this.lastProcessedPosition = lastProcessedPosition;
    }

    public Long getId() { return id; }
    public String getProjectionName() { return projectionName; }
    public String getShard() { return shard; }
    public String getLastProcessedPosition() { return lastProcessedPosition; }
}
