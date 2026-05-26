package com.orion.outbox.jpa.repository;

import com.orion.outbox.jpa.entity.WorkerRegistryRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * {@link WorkerRegistryRecord} 的 Spring Data JPA Repository。
 * <p>
 * 内部使用：供 {@code CompensationStartupRecovery} 在启动期 / 退出期维护实例生命周期。
 */
public interface WorkerRegistryRepository extends JpaRepository<WorkerRegistryRecord, String> {

    /**
     * 查询本 hostname 下未优雅退出且不是当前实例自己的历史 worker_id。
     * 它们的 PROCESSING 行需要在启动期被回放。
     */
    List<WorkerRegistryRecord> findByHostnameAndExitedAtIsNullAndWorkerIdNot(String hostname, String workerId);

    /**
     * 标记指定 worker 已优雅退出（@PreDestroy 回调写入）。
     *
     * @return 影响行数，1 表示成功
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE WorkerRegistryRecord w
            SET w.exitedAt = :exitedAt
            WHERE w.workerId = :workerId
              AND w.exitedAt IS NULL
            """)
    int markExited(@Param("workerId") String workerId, @Param("exitedAt") Instant exitedAt);
}
