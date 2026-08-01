# P0-9 故障注入集成测试套件

> 分支：`refactor/p0-9-fault-injection-it-suite`（+ followup `refactor/p0-9-it-flaky-fix`） · 状态：✅ 已验收（CI flaky 门禁已坐实）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-9
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) §3.2–3.5, §7.1–7.2

## 任务摘要
在 orion-integration-test 内建立覆盖 P0-3~P0-7 关键失败路径的 end-to-end 测试回归基线。P0-3~P0-7 各任务已在 `orion-integration-test` 中创建了独立 IT 测试（OutboxStateMachineIT、OutboxLeaseRecoveryIT、RedisStreamRecoveryIT 等），P0-9 补全缺失的「真正并发 claim」场景，修复阻塞 CI 的 pre-existing 测试失败，并确认全套 IT 回归套件稳定。

## 实现摘要

主 commit：`ede7abf` feat(it): P0-9 故障注入集成测试套件 — 新增 OutboxConcurrencyIT + 修复 OrionJpaAutoConfigTest

### 1. 新增 OutboxConcurrencyIT（真正的并发 claim 测试）
| 文件 | 变更 |
| --- | --- |
| `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxConcurrencyIT.java` | 新建——4 个并发测试场景 |

### 2. 修复 OrionJpaAutoConfigTest pre-existing 失败
| 文件 | 变更 |
| --- | --- |
| `orion-jpa/src/test/java/com/orion/jpa/config/OrionJpaAutoConfigTest.java` | 修改——排除 OutboxJpaAutoConfig 自动加载 + 修正 domain-repository 属性名 |

## 验收清单（来自 09-execution-plan.md §P0-9）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| 全部 IT 测试稳定通过 | ✅ | **连跑 5 次零 flaky**：clean install 全反应堆 ×1 + IT 套件 ×4，orion-integration-test 81/0/0/0（44 功能 IT + 37 ArchUnit）；见下方「CI flaky 稳定性收口」followup |
| 覆盖 roadmap「可靠性」行：保存聚合 → Outbox INIT → 提交后 SUCCEED；模拟发布失败 → FAILED → 补偿 SUCCEED；Redis stream 消费失败保留 pending | ✅ | OutboxStateMachineIT + OutboxSchedulerDiscoveryIT + RedisStreamRecoveryIT |
| 覆盖 roadmap「可靠性（PROCESSING 恢复）」行：kill -9 → 5s 内重新发布；lease 过期 worker B 接管；lease 内不被抢占 | ✅ | OutboxLeaseRecoveryIT + OutboxStartupAutoConfigIT |
| 覆盖 roadmap「并发」行：两个 worker 不重复发布；分布式锁非持有线程释放抛异常 | ✅ | OutboxConcurrencyIT + RedisLockReleaseIT |
| 性能基线：Outbox 补偿 1 万条 < 5s（H2） | ⏳ | **延后**：H2 性能基线需独立 benchmark 基础设施，不适合放入 CI 回归套件。见 §已知遗留。 |
| 性能基线：命令发起到 AFTER_COMMIT < 50ms | ⏳ | **延后**：需完整命令管道上下文（`orion-spring` + `CommandBus`），P1 阶段 starter 拆分后建立。见 §已知遗留。 |

## 测试结果

### IT 套件（orion-integration-test，Testcontainers MySQL 8.4 + Redis 7.2）
| 测试类 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| ContainerSmokeTest | Testcontainers | 1 | ✅ |
| OutboxStateMachineIT | Testcontainers MySQL | 4 | ✅ |
| OutboxLeaseRecoveryIT | Testcontainers MySQL | 4 | ✅ |
| OutboxSchedulerDiscoveryIT | Testcontainers MySQL | 2 | ✅ |
| OutboxStartupAutoConfigIT | Testcontainers MySQL | 1 | ✅ |
| OutboxConcurrencyIT | Testcontainers MySQL | **4 (新增)** | ✅ |
| OutboxMigrationIT | Testcontainers MySQL | 1 | ✅ |
| OutboxIndexMigrationIT | Testcontainers MySQL | 3 | ✅ |
| OutboxIndexCoverageIT | Testcontainers MySQL | 7 | ✅ |
| RedisStreamRecoveryIT | Testcontainers Redis | 8 | ✅ |
| RedisStreamFidelityIT | Testcontainers Redis | 2 | ✅ |
| RedisLockReleaseIT | Testcontainers Redis | 5 | ✅ |
| **总计** | | **42** | **✅ 全绿** |

### OutboxConcurrencyIT 新增场景详情
| 测试方法 | 场景 | 验证点 |
| --- | --- | --- |
| `concurrentClaimOnSameEventExactlyOneWinner` | 8 线程同时 claim 同一 INIT 行 | 仅 1 个线程返回 true；state=PROCESSING，worker_id 对应获胜者 |
| `concurrentClaimOnDifferentEventsAllSucceed` | 8 线程同时 claim 各自独立的 INIT 行 | 全部 8 个返回 true；无行锁误伤 |
| `nonOwningWorkerCannotMutateClaimedRow` | Worker A claim 后 Worker B 尝试 markSucceed/markFailed | 均返回 false；状态不变 |
| `concurrentClaimAndSucceedPerEventProcessedExactlyOnce` | 4 线程随机顺序扫描 20 条 event，claim → markSucceed | 20 条全部 SUCCEED，无重复、无遗漏 |

### 模块级回归
| 模块 | 测试数 | 状态 |
| --- | --- | --- |
| orion-jpa (OrionJpaAutoConfigTest) | 16 | ✅ (P0-9 修复 pre-existing 失败) |
| orion-redis (OrionRedisAutoConfigTest) | 7 | ✅ 已由 P1-6 消除：`orion-redis` 退化为 deprecated 聚合壳，自动配置拆至 `orion-event-bus-redis` / `orion-lock-redis` |
| orion-redis (RedisEventBusTest) | 7 | ✅ 已由 P1-6 消除：生产链路改由 `RedisStreamFidelityIT` / `RedisStreamRecoveryIT` 真容器覆盖 |

## P0-9 修复的 Pre-existing 问题

### P1 OrionJpaAutoConfigTest 全部 16 测试恢复
**根因 1**：`OutboxJpaAutoConfig` 通过 `AutoConfiguration.imports` 自动注册到 classpath，导致 `ApplicationContextRunner` 测试上下文加载了 `CompensationStartupRecovery`（P0-4 引入），而该 Bean 依赖 `EventCompensator` 未在测试中提供。

**根因 2**：`testDomainRepository_shouldUseBaseRepository` 中属性名 `orion.jpa.domain-repository-base-packages` 与 `@ConditionalOnProperty(name = "domain-repository")` 不匹配。`@EnableJpaRepositories(basePackages = "${orion.jpa.domain-repository}")` 也会读取同一属性值作包路径——修正属性名为 `orion.jpa.domain-repository` 后 `DomainRepositoryConfig` 正常激活。

**修复**：
- 新增 `spring.autoconfigure.exclude=com.orion.outbox.jpa.config.OutboxJpaAutoConfig` 排除无关 AutoConfiguration
- 属性名 `orion.jpa.domain-repository-base-packages` → `orion.jpa.domain-repository`

## 已知遗留

1. **性能基线（1 万条 < 5s / AFTER_COMMIT < 50ms）延后**
   - H2 批量补偿需独立 benchmark harness（非 CI 回归范围），AFTER_COMMIT 需要完整 CommandBus 管道（P1 阶段 starter 拆分后）
   - **触发清理**：P1-7 starter 拆分后建立性能基线 CI job

2. ✅ **orion-redis 模块 `OrionRedisAutoConfigTest` 6 个 pre-existing 失败已收口**
   - P1-6 将 `orion-redis` 退化为 `@Deprecated` 聚合壳，原自动配置拆至 `orion-event-bus-redis` / `orion-lock-redis`
   - 原依赖本地 Redis 的 `OrionRedisAutoConfigTest` 已删除；总线 / 锁链路由 `RedisStreamFidelityIT` / `RedisLockReleaseIT` 使用 Testcontainers 真 Redis 覆盖

3. ✅ **orion-redis 模块 `RedisEventBusTest#testPublish` Gson 接口反序列化 pre-existing error 已收口**
   - P1-6 将 Redis EventBus 实现迁至 `orion-event-bus-redis`，原单测删除
   - typed payload 序列化 / 反序列化生产路径由 `RedisStreamFidelityIT` 真容器端到端验证

## P1 / P2 review followup 修复对照

commit：`8d2566b` fix(it): P0-9 review followup — OutboxConcurrencyIT 线程异常传播 + H2 保留字

### P2 OutboxConcurrencyIT 并发测试可能假阳性
**根因**：`executor.submit()` 创建的 Runnable 中如果 `service.claim()` 抛 RuntimeException，异常被 `Future` 静默吞掉，但 `finally` 仍执行 `doneLatch.countDown()`。主线程只统计 `results` 里的 `true` 数量，极端情况下 1 线程成功 + 其他线程异常，`winners == 1` 也会通过。
**修复**：
- `concurrentClaimOnSameEventExactlyOneWinner`：收集 `Future<?>` 并在 await 后逐个 `get()` 传播异常；新增 `assertThat(results).hasSize(CONCURRENCY)`
- `concurrentClaimOnDifferentEventsAllSucceed`：同上 Future 收集 + `get()`
- `concurrentClaimAndSucceedPerEventProcessedExactlyOnce`：同上 Future 收集 + `get()`

### P2 验收文档稳定性格子未满足计划门禁
**根因**：计划要求「CI 连跑 5 次零 flaky」，当前仅记录 Run #1/#2 均绿。
**修复**：文档首行状态从 `✅ 已验收` 降为 `⚠️ 部分验收（待 CI 稳定性验证）`；验收清单「全部 IT 稳定通过」降为 `⚠️ 部分满足`并注明待 CI 连跑确认。

### P3 OrionJpaAutoConfigTest H2 DDL 保留字错误
**根因**：`TestAggregateId.value` 在 H2 中是保留字，Hibernate 建表时 DDL 报错。P0-9 修复 `OrionJpaAutoConfigTest` 后激活了业务仓储扫描（`DomainRepositoryConfig`），schema 带 DDL 错误创建。16 测试绿但上下文不干净。
**修复**：H2 JDBC URL 追加 `;NON_KEYWORDS=VALUE`，消除保留字冲突。

## CI flaky 稳定性收口（review followup — 坐实「连跑 5 次零 flaky」门禁）

commit：`0c5282a` fix(it): P0-9 收口 CI flaky — IT 上下文隔离 @DirtiesContext + Redis listener destroyMethod=stop

### 背景
上一轮 followup（`d73901e`）将本任务状态从 `✅ 已验收` 降为 `⚠️ 部分验收`，唯一缺口是计划门禁「CI 连跑 5 次零 flaky」(`../09-execution-plan.md` §验收门禁 P0 阶段) 未坐实。

### 根因
surefire 默认 `reuseForks=true`，多个 `@SpringBootTest` IT 类共享同一 forked JVM；Testcontainers `@ServiceConnection` 容器与后台 scheduler / Redis Stream 监听线程在类间泄漏，是偶发 flaky 的来源。

### 修复
- 10 个 IT 类统一加 `@DirtiesContext(classMode = AFTER_CLASS)`：每类跑完销毁 Spring 上下文，隔离容器 / Bean / 线程，杜绝跨类泄漏。
- `RedisStreamConsumerAutoConfig` 的 `StreamMessageListenerContainer` `@Bean` 增加 `destroyMethod = "stop"`：上下文销毁时优雅停止 Redis 监听线程（`@DirtiesContext` 的生产侧配套）。

### 验证
| 轮次 | 命令 | 结果 |
| --- | --- | --- |
| Run #1 | `mvn -pl orion-integration-test -am clean install` | 全反应堆绿（含 orion-jpa 16/0/0、orion-event-bus-redis 等上游） |
| Run #2–#5 | `mvn -pl orion-integration-test test` ×4 | 每次 orion-integration-test **81/0/0/0**（44 功能 IT + 37 ArchUnit），`BUILD SUCCESS` |

合计 **5 次连跑零 flaky**，门禁达成 → 状态恢复 `✅ 已验收`。

### 对 P2 的影响
P2 触发条件「P1 全部完成 + P0-9 测试套件保持绿」(`../09-execution-plan.md` §P2) 至此全部满足，P2 可立项。

## Refs
- 主 commit：`ede7abf`
- review followup：`8d2566b`（线程异常传播 + H2 保留字）、`d73901e`（验收记录降级）、`0c5282a`（CI flaky 收口）
- 依赖任务：P0-3, P0-4, P0-5, P0-6, P0-7（均已验收）
- 下游任务：P1-1 边界守卫骨架；P2 事件元数据 + Filter 链统一（本任务绿灯为其触发条件）
