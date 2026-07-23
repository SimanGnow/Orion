package com.orion.projection.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * projection_checkpoint 表 JPA 实体（C3a，ADR-0006 §2.7）。
 *
 * <p>复合唯一键 {@code (projection_name, shard)}；代理主键 id（MySQL AUTO_INCREMENT）。
 * 单调推进守卫由 {@link JpaProjectionCheckpointStore} 承载。</p>
 */
@Entity
@Table(name = "projection_checkpoint", uniqueConstraints = {
        @UniqueConstraint(name = "uk_projection_shard", columnNames = {"projection_name", "shard"})
})
@Getter
@Setter
@NoArgsConstructor
public class ProjectionCheckpointEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "projection_name", nullable = false, length = 255)
    private String projectionName;

    @Column(name = "shard", nullable = false, length = 512)
    private String shard;

    @Column(name = "last_processed_position", nullable = false, length = 255)
    private String lastProcessedPosition;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public ProjectionCheckpointEntity(String projectionName, String shard, String lastProcessedPosition) {
        this.projectionName = projectionName;
        this.shard = shard;
        this.lastProcessedPosition = lastProcessedPosition;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }
}
