package com.orion.projection.jpa;

import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Comparator;
import java.util.Optional;

/**
 * JPA {@link ProjectionCheckpointStore} 实现（C3a）。
 *
 * <p>承载 {@code projection_checkpoint} 表的 checkpoint 写入 + 单调推进守卫。
 * 本 store 写入与 {@code received_event} 同属 invoker {@code @Transactional} 的 JPA 事务。</p>
 *
 * <p><b>事务边界（C3a / C3b）</b>：
 * <ul>
 *   <li><b>同一 JPA 读模型路径（C3a 强一致）</b>：投影读模型若写同一 JPA 数据源，
 *       则 received_event + 读模型 + checkpoint 同事务原子；checkpoint 失败三者一并回滚。</li>
 *   <li><b>Mongo（或其它异构读模型）路径（C3b 最终一致）</b>：异构写<b>不</b>参与本 JPA 事务。
 *       checkpoint 失败时 received_event/checkpoint 回滚，Mongo 等文档可能已落库（可残留），
 *       须由投影幂等 upsert + 重投收敛。不得宣称 checkpoint 与 Mongo 读模型「同事务」。</li>
 * </ul>
 * </p>
 *
 * <p><b>单调推进守卫</b>（ADR-0006 §2.7）：按 shard scheme 前缀选择 comparator：
 * <ul>
 *   <li>{@code kafka:} -> long offset 数值比较（新位点 ≤ 已记录位点时拒绝）</li>
 *   <li>{@code redis:} -> RecordId 毫秒-序号比较（解析 {@code <ms>-<seq>} 逐段比较）</li>
 * </ul>
 * 回退写（新 ≤ 已记录）抛 {@link IllegalStateException} -> 事务回滚。</p>
 *
 * @since 2.1-C3a
 */
@Slf4j
@RequiredArgsConstructor
public class JpaProjectionCheckpointStore implements ProjectionCheckpointStore {

    private final EntityManager entityManager;

    @Override
    public void checkpoint(ProjectionCheckpoint checkpoint) {
        String projectionName = checkpoint.getProjectionName();
        String shard = checkpoint.getShard();
        String newPosition = checkpoint.getLastProcessedPosition();

        Optional<ProjectionCheckpointEntity> existing = findByProjectionNameAndShard(projectionName, shard);

        if (existing.isPresent()) {
            ProjectionCheckpointEntity entity = existing.get();
            String oldPosition = entity.getLastProcessedPosition();

            // 单调推进守卫
            if (!isMonotonicAdvance(shard, oldPosition, newPosition)) {
                throw new IllegalStateException(
                        "checkpoint 位点回退（单调推进守卫）：projection=" + projectionName
                                + " shard=" + shard + " old=" + oldPosition + " new=" + newPosition
                                + "（新位点 ≤ 已记录位点，拒绝）");
            }

            entity.setLastProcessedPosition(newPosition);
            entity.setUpdatedAt(java.time.Instant.now());
            entityManager.merge(entity);
            log.debug("checkpoint 更新: projection={} shard={} old={} new={}", projectionName, shard, oldPosition, newPosition);
        } else {
            ProjectionCheckpointEntity entity = new ProjectionCheckpointEntity(projectionName, shard, newPosition);
            entityManager.persist(entity);
            log.debug("checkpoint 新建: projection={} shard={} position={}", projectionName, shard, newPosition);
        }
    }

    /**
     * 按 shard scheme 前缀选择 comparator，判断 new > old（严格递增）。
     */
    private boolean isMonotonicAdvance(String shard, String oldPosition, String newPosition) {
        if (shard == null || shard.startsWith("kafka:")) {
            return compareAsLong(newPosition) > compareAsLong(oldPosition);
        } else if (shard.startsWith("redis:")) {
            return compareAsRedisRecordId(newPosition, oldPosition) > 0;
        }
        // 未知 scheme：字符串比较（保守，可能误拒；调用方应确保 shard 带正确前缀）
        return newPosition.compareTo(oldPosition) > 0;
    }

    private long compareAsLong(String position) {
        try {
            return Long.parseLong(position);
        } catch (NumberFormatException e) {
            // 非 long（如 Redis RecordId 误用于 kafka scheme）-> 最小值（保守拒绝）
            return Long.MIN_VALUE;
        }
    }

    /**
     * Redis RecordId 比较：{@code <unix-毫秒>-<序号>}。
     * 逐段比较（先毫秒，再序号）。Redis 7+ 任意字符串 id 用字符串比较 fallback。
     */
    private int compareAsRedisRecordId(String newId, String oldId) {
        String[] newParts = newId.split("-", 2);
        String[] oldParts = oldId.split("-", 2);
        if (newParts.length == 2 && oldParts.length == 2) {
            try {
                long newMs = Long.parseLong(newParts[0]);
                long oldMs = Long.parseLong(oldParts[0]);
                if (newMs != oldMs) return Long.compare(newMs, oldMs);
                long newSeq = Long.parseLong(newParts[1]);
                long oldSeq = Long.parseLong(oldParts[1]);
                return Long.compare(newSeq, oldSeq);
            } catch (NumberFormatException e) {
                // fall through to string compare
            }
        }
        return newId.compareTo(oldId);
    }

    private Optional<ProjectionCheckpointEntity> findByProjectionNameAndShard(String projectionName, String shard) {
        TypedQuery<ProjectionCheckpointEntity> query = entityManager.createQuery(
                "SELECT e FROM ProjectionCheckpointEntity e WHERE e.projectionName = :name AND e.shard = :shard",
                ProjectionCheckpointEntity.class);
        query.setParameter("name", projectionName);
        query.setParameter("shard", shard);
        try {
            return Optional.of(query.getSingleResult());
        } catch (PersistenceException e) {
            return Optional.empty();
        }
    }
}
