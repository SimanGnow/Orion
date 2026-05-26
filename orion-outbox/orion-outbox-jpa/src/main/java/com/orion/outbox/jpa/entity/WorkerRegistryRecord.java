package com.orion.outbox.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Worker 注册表实体（P0-4）。
 * <p>
 * 每个应用实例启动时 INSERT 一行；正常退出（@PreDestroy）UPDATE {@code exited_at} 为当前时间。
 * 启动期回放扫描本 hostname 下 {@code exited_at IS NULL} 的历史 worker_id，
 * 把它们名下卡住的 outbox_event PROCESSING 行重置为 FAILED。
 * <p>
 * 对齐 {@code doc/project-refactor-plan/04-data-layer.md §2.1 / §2.2}。
 */
@Entity
@Table(name = "worker_registry", indexes = {
        @Index(name = "idx_hostname_exit", columnList = "hostname, exited_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class WorkerRegistryRecord {

    /** worker_id：${HOSTNAME}#${UUID} 形式，与 outbox_event.worker_id 对齐（VARCHAR(255)） */
    @Id
    @Column(name = "worker_id", length = 255, nullable = false)
    private String workerId;

    @Column(name = "hostname", length = 255, nullable = false)
    private String hostname;

    @Column(name = "boot_at", nullable = false)
    private Instant bootAt;

    /** 正常退出时由 @PreDestroy 回调写入；不为 null 表示该实例已优雅退出 */
    @Column(name = "exited_at")
    private Instant exitedAt;
}
