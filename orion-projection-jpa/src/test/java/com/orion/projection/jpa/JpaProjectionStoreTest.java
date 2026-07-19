package com.orion.projection.jpa;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.mockito.Mockito.verify;

/**
 * {@link JpaProjectionStore} 回归测试（C2 review followup #2）。
 *
 * <p><b>过程偏差如实记录</b>：{@code JpaProjectionStore} 作为生产实现已于 {@code c58d403} 先提交，
 * 本测试为<b>后补回归</b>（非 TDD RED-&gt;GREEN--实现时未先写 RED）。验收文档 {@code acceptance/2.1-c2-*.md}
 * 如实登记此偏差；后续 dispatcher / 三门禁 / 同事务回滚 IT <b>必须按 RED-&gt;GREEN 推进</b>（review followup #2 约定）。</p>
 *
 * <p>本测试锁定契约：{@link JpaProjectionStore#storeInTransaction(Object)} 经 {@link EntityManager#persist}
 * 持久化读模型实体（同库同事务写，ADR-0006 §2.6 {@code LOCAL + IN_TRANSACTION}）。</p>
 */
@DisplayName("JpaProjectionStore 回归（storeInTransaction -> EntityManager.persist）")
class JpaProjectionStoreTest {

    @Test
    @DisplayName("storeInTransaction 经 EntityManager.persist 持久化读模型实体")
    void storeInTransaction_persistsReadModelViaEntityManager() {
        EntityManager entityManager = Mockito.mock(EntityManager.class);
        JpaProjectionStore<Object> store = new JpaProjectionStore<>(entityManager);
        Object readModel = new Object();

        store.storeInTransaction(readModel);

        verify(entityManager).persist(readModel);
    }
}
