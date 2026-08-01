# P0-6 Redisson 锁释放 `isHeldByCurrentThread` 修复

> 分支：`refactor/p0-6-redis-lock-release` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-6
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) 3.5、[`../../project-optimization-report.md`](../../../project-optimization-report.md) §3.5

## 任务摘要

`RedisDistributedLock.release(Object)` 原实现用 `isLocked()` 判定是否需要 `unlock`，未验证当前线程身份。这会导致两类隐患：

| 场景 | 旧行为 | 修复后 |
| --- | --- | --- |
| 其他线程释放本线程持有的锁 | `isLocked()` = true → `unlock()` 抛 `IllegalMonitorStateException` 静默吞 | 抛 `OrionLockException("锁未被当前线程持有")` |
| 锁已过期 / 已释放后再 release | `isLocked()` = false → 静默跳过 | WARN 日志，不抛（兼容业务侧 finally-release 模板） |

## 实现摘要

主 commit：`5f7b190 fix(redis): P0-6 RedisDistributedLock.release 三态判定修复`

### 核心改动 (`RedisDistributedLock.java`)

```java
@Override
public void release(Object lock) {
    if (lock == null) return;
    if (!(lock instanceof RLock rLock)) {
        throw new OrionLockException("锁类型不匹配");
    }
    if (rLock.isHeldByCurrentThread()) {     // 当前线程持有 → 正常
        rLock.unlock();
        return;
    }
    if (rLock.isLocked()) {                   // 他人持有 → 拒绝误释放
        throw new OrionLockException("锁未被当前线程持有");
    }
    log.warn("锁已过期或已释放，跳过 release: {}", rLock.getName());  // 已过期 → WARN
}
```

类加 `@Slf4j` 用于 WARN 日志输出。

### 测试基础设施

`orion-integration-test/pom.xml` 加 `orion-redis` (test scope)，让 IT 能直接构造 `RedissonClient` + `RedisDistributedLock` 在 Testcontainers Redis 7.2-alpine 上验证（不需要起完整 Spring 上下文）。

## 验收清单（来自 09-execution-plan.md §P0-6）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| 线程 A 加锁、线程 B 调 release → 抛 `OrionLockException("锁未被当前线程持有")` | ✅ | `RedisLockReleaseIT#otherThreadReleaseThrowsOrionLockException`（B 子线程释放捕获异常） |
| 线程 A 加锁、A 自己 release → 正常释放 | ✅ | `RedisLockReleaseIT#ownerThreadReleaseSucceeds`（释放后可重新 acquire 验证状态） |
| 锁过期后再 release → 不抛异常但记录 WARN | ✅ | `RedisLockReleaseIT#expiredLockReleaseDoesNotThrow`（2s lease + sleep 2.5s + release；实测 WARN 日志「锁已过期或已释放，跳过 release」） |

边界补充测试：
- `wrongLockTypeThrowsOrionLockException` — 传非 `RLock` 对象抛 `OrionLockException`
- `nullLockIsNoop` — null 安全 no-op（强转 `Object` 消除与 `release(LockAdapter)` 重载的歧义）

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `RedisLockReleaseIT`（新增） | MySQL+Redis Testcontainers | 5 | ✅ |
| 历史 P0-1 / P0-3 / P0-4 / P0-5 IT | MySQL Testcontainers | 23 | ✅ 持续通过 |
| H2 单测 | H2 | 49 | ✅ 持续通过 |
| **合计** | | **77** | ✅ |

## 已知遗留

1. **`DistributedLock.release(Object)` 接口声明 `throws Exception`**
   - 这是接口本身的设计问题，非 P0-6 范围
   - 影响测试需 `throws Exception` 或 `try-catch`；P0-6 IT 内通过显式 `(Object)` cast 消歧避免触发
   - **触发清理**：未来接口收紧（如 `throws Exception` → `throws OrionLockException` 或不抛）应单独立项

2. **`release(LockAdapter)` 默认方法 + `release(Object)` 重载会让 null 调用产生歧义**
   - IT 内已 cast 解决
   - 生产代码场景几乎不会传 null（业务侧通常传 LockAdapter 或具体 RLock）
   - **保持现状**

3. **Redisson 自身的 `isHeldByCurrentThread`/`isLocked` 在 Redis 网络分区下行为**
   - 极端网络分区场景，Redisson 客户端缓存可能与 Redis 服务端状态不一致；本修复对此不做保证
   - **保持现状**：P0-6 范围内只处理本地线程身份判定；网络分区由 P0-4 lease 机制兜底（leaseTime 过期自动释放）

4. **Mockito self-attaching agent / `.idea`/`graphify-out` / OrionJpaAutoConfigTest** — 见 [README.md](../README.md) §跨任务通用遗留

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 测试位置「`orion-redis/src/test/java/com/orion/redis/lock/RedisDistributedLockReleaseTest.java`」 | 实际放在 `orion-integration-test/src/test/java/com/orion/it/lock/RedisLockReleaseIT.java` | 三个验收场景都需要真实 Redis（特别是「锁过期」需要 lease 计时器），用 Testcontainers Redis 在已有 IT 模块复用基础设施更高效；orion-redis 模块本身无 Testcontainers 依赖 |

## Refs

- 主 commit：`5f7b190`
- 触发的下游任务：
  - P0-9 故障注入套件可复用 RedisLockReleaseIT 的多线程 + lease 过期模式
  - P1-1（Redis 拆分）时 lock 模块独立，本 IT 可平迁
