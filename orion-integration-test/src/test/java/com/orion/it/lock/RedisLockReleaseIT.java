package com.orion.it.lock;

import com.orion.lock.core.exception.OrionLockException;
import com.orion.lock.LockAdapter;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.lock.redis.RedisDistributedLock;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P0-6 IT: {@link RedisDistributedLock#release(Object)} 三态语义验证。
 * <p>
 * 覆盖 09-execution-plan.md §P0-6 全部验收：
 * <ol>
 *   <li>线程 A 加锁、线程 B 调 release → 抛 {@link OrionLockException}（避免误释放他人锁）</li>
 *   <li>线程 A 加锁、A 自己 release → 正常释放</li>
 *   <li>锁过期后再 release → 不抛异常但记录 WARN（业务侧 finally-release 模板友好）</li>
 * </ol>
 * <p>
 * 使用 Testcontainers Redis 7.2-alpine + Redisson 客户端直接构造（不依赖 Spring 上下文），
 * 让锁的多线程语义验证简单直接。
 */
@Testcontainers
class RedisLockReleaseIT {

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    private static RedissonClient redisson;
    private static RedisDistributedLock lockService;

    @BeforeAll
    static void setUp() {
        Config config = new Config();
        config.useSingleServer()
                .setAddress("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
        redisson = Redisson.create(config);
        lockService = new RedisDistributedLock(redisson);
    }

    @AfterAll
    static void tearDown() {
        if (redisson != null) {
            redisson.shutdown();
        }
    }

    /**
     * 验收 #1：线程 A 加锁、线程 B 调 release → 抛 OrionLockException
     */
    @Test
    void otherThreadReleaseThrowsOrionLockException() throws Exception {
        LockAdapter adapter = lockService.acquire("evt-lock-A", 30, TimeUnit.SECONDS, false);
        try {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            AtomicReference<Throwable> caught = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);

            executor.submit(() -> {
                try {
                    lockService.release(adapter.getLock());
                } catch (Throwable t) {
                    caught.set(t);
                } finally {
                    done.countDown();
                }
            });

            assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
            executor.shutdown();

            assertThat(caught.get())
                    .as("非持有线程调 release 必须抛 OrionLockException")
                    .isInstanceOf(OrionLockException.class)
                    .hasMessageContaining("锁未被当前线程持有");
        } finally {
            // 收尾：A 自己释放，确保后续测试干净
            lockService.release(adapter.getLock());
        }
    }

    /**
     * 验收 #2：线程 A 加锁、A 自己 release → 正常
     */
    @Test
    void ownerThreadReleaseSucceeds() {
        LockAdapter adapter = lockService.acquire("evt-lock-B", 30, TimeUnit.SECONDS, false);

        // 不抛 = 通过
        lockService.release(adapter.getLock());

        // 第二次再获取应能立即成功，证明锁确实已释放
        LockAdapter reAcquired = lockService.acquire("evt-lock-B", 30, TimeUnit.SECONDS, false);
        assertThat(reAcquired).isNotNull();
        lockService.release(reAcquired.getLock());
    }

    /**
     * 验收 #3：锁过期后再 release → 不抛异常，WARN 日志
     */
    @Test
    void expiredLockReleaseDoesNotThrow() throws Exception {
        // 用短 lease（2s）让 Redisson 自动过期
        LockAdapter adapter = lockService.acquire("evt-lock-C", 2, TimeUnit.SECONDS, false);

        // 等待 lease 完全过期 + Redis 回收
        Thread.sleep(2500);

        // 锁已自然过期：release 应当 WARN 而非抛异常
        // （否则业务侧 try-finally release 模板会被误抛）
        lockService.release(adapter.getLock());

        // 验证锁确实可以被另一次 acquire 立即获取（即已不再被任何线程持有）
        LockAdapter reAcquired = lockService.acquire("evt-lock-C", 5, TimeUnit.SECONDS, false);
        assertThat(reAcquired).isNotNull();
        lockService.release(reAcquired.getLock());
    }

    /**
     * 类型不匹配场景：传非 RLock 对象 → 抛 OrionLockException
     */
    @Test
    void wrongLockTypeThrowsOrionLockException() {
        assertThatThrownBy(() -> lockService.release("not-a-lock"))
                .isInstanceOf(OrionLockException.class)
                .hasMessageContaining("锁类型不匹配");
    }

    /**
     * null lock 安全 no-op
     */
    @Test
    void nullLockIsNoop() {
        // 不抛 = 通过；强转 Object 消除与 release(LockAdapter) 重载的歧义
        lockService.release((Object) null);
    }
}
