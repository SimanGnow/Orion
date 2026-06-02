# 验收记录索引

> 上级文档：[`../../project-refactor-plan.md`](../../project-refactor-plan.md) · 实施计划：[`../09-execution-plan.md`](../09-execution-plan.md)

本目录按 P0/P1 任务粒度记录**实际验收结果**与**已知遗留**，每个任务一份，与 `09-execution-plan.md` 中的任务一一对应。

## 维护约定

- **每个 commit 落地后**：开发者补一份对应任务的 `.md`（首次落地）或 append 续记（review followup）。
- **文件命名**：`p{阶段}-{编号}-{kebab-case 简述}.md`，与分支命名一致（如 `refactor/p0-3-outbox-claim-state-machine` → `p0-3-outbox-state-machine.md`）。
- **不在本目录记录**：通用问题（Flyway 是否引入、CI 配置等）落在 `../07-risks.md` 或单独议题。

## 一致模板

```
# {任务编号} {标题}

> 分支：`refactor/...` · 状态：`已验收` / `部分验收` / `已回滚`

## 任务摘要
## 实现摘要（影响文件 + commit）
## 验收清单（来自 09-execution-plan.md 对应章节）
## 测试结果
## 已知遗留
## Refs
```

## 已落地任务

| 任务 | 状态 | 文档 | 主 commit |
| --- | --- | --- | --- |
| P0-1 引入 Testcontainers + IT 模块骨架 | ✅ 已验收 | [p0-1-testcontainers-it.md](./p0-1-testcontainers-it.md) | `ec869d1` |
| P0-2 拆出 test-support-core / test-support-jpa | ✅ 已验收 | [p0-2-test-support.md](./p0-2-test-support.md) | `89000e7` |
| P0-3 Outbox 状态机改造 + worker_id 抢占 | ✅ 已验收（review 已 followup） | [p0-3-outbox-state-machine.md](./p0-3-outbox-state-machine.md) | `745a7a9` + `6ddd65d` |
| P0-4 PROCESSING 卡住的恢复闭环 + worker_registry | ✅ 已验收（review 已 followup） | [p0-4-processing-recovery.md](./p0-4-processing-recovery.md) | `cdee586` + `770a2d7` |
| P0-5 Outbox 索引补齐 + event_record 唯一索引 | ✅ 已验收（review 已 followup） | [p0-5-outbox-indexes.md](./p0-5-outbox-indexes.md) | `2748a72` + `a9df52c` |
| P0-6 Redisson 锁释放 isHeldByCurrentThread 修复 | ✅ 已验收 | [p0-6-redis-lock-release.md](./p0-6-redis-lock-release.md) | `5f7b190` |
| P0-7 Redis Stream 手动 ACK + PEL 恢复 + DLQ | ✅ 已验收（review 已 followup ×3） | [p0-7-redis-stream-ack.md](./p0-7-redis-stream-ack.md) | `d452b71` + `9a18baa` + `545bbd8` + `2e29cf7` |
| P0-8 InMemoryEventBus 按 mode 派发 EventProcessingStrategy | ✅ 已验收 | [p0-8-inmemory-eventbus-strategy.md](./p0-8-inmemory-eventbus-strategy.md) | `5d346a2` |
| P0-9 故障注入集成测试套件 | ⚠️ 部分验收（review 已 followup） | [p0-9-fault-injection-it-suite.md](./p0-9-fault-injection-it-suite.md) | `ede7abf` + `8d2566b` + `d73901e` |
| P1-1 前置边界守卫基线（ArchUnit + maven-enforcer） | ✅ 已验收（review 已 followup ×2） | [p1-1-archunit-baseline.md](./p1-1-archunit-baseline.md) | `033fc27` + `45a4ed7` + `08871cb` |
| P1-2 抽出 orion-api（纯业务契约）+ 新建 orion-spring（registrar） | ✅ 已验收（review 已 followup ×2） | [p1-2-orion-api-spring.md](./p1-2-orion-api-spring.md) | `3f2332e` + `31c7989` + `7bae333` |
| P1-3 抽出 orion-lock-core + 平迁 orion-outbox-core 到根级 | ⚠️ 部分验收（review 已 followup ×5） | [p1-3-extract-core-modules.md](./p1-3-extract-core-modules.md) | `9cc0891` + `9c3e26c` + `85cc8e9` + `12522e9` + `acfde7a` + `7a38c17` |
| P1-4 抽出 orion-event-core + event 契约/数据接口上移 orion-api | ✅ 已验收（review 已 followup ×2）（event-core 抽取部分；infra 拆解顺延） | [p1-4-extract-event-core.md](./p1-4-extract-event-core.md) | `1ed4abc` + `831c383` + `edaef48` |

## 跨任务通用遗留

下列问题与具体任务无强绑定，记于此处避免在各任务文档中重复出现。每条标注**触发清理动作的最早任务**。

1. ✅ **`orion-jpa` `OrionJpaAutoConfigTest` 预存在失败** — 已由 P0-9 修复。
   - 根因：`OutboxJpaAutoConfig` 通过 `AutoConfiguration.imports` 泄露到 JPA 模块测试上下文（引入 `EventCompensator` 缺失）+ 属性名 `orion.jpa.domain-repository-base-packages` 与 `@ConditionalOnProperty` 不匹配。
   - 修复：`spring.autoconfigure.exclude=OutboxJpaAutoConfig` + 属性名修正为 `orion.jpa.domain-repository`。
   - 16/16 测试全部通过。

1a. **`orion-redis` `OrionRedisAutoConfigTest` 6 个测试预存在失败**（依赖本地 Redis on `localhost:6379`）
   - 用 `ApplicationContextRunner` + `RedissonAutoConfigurationV2`，无本地 Redis 时上下文起不来（2 failures + 4 errors）
   - 与 P0-7 无关（P0-7 在 `orion-integration-test` 用 Testcontainers 真 Redis 验证）
   - **触发清理**：P1-6（拆 orion-redis）或单独治理 PR，将 ApplicationContextRunner 迁移到 Testcontainers

1b. **`orion-redis` `RedisEventBusTest#testPublish_shouldPublishEventSuccessfully` 触发 Gson 接口反序列化 bug**
   - 该测试 `GsonKit.fromJson(json, IntegrationEventData.class)` 抛 `JsonIOException: Interfaces can't be instantiated`
   - P0-7 已通过新增 `ReceivedIntegrationEventData` 修复生产 listener / scheduler 路径，但该测试断言模式独立，需单改测试用此具体类反序列化
   - **触发清理**：单独修该测试

2. **Flyway 依赖尚未引入**
   - P0-3 SQL 文件 (`V2_0_0_010__outbox_processing_state.sql`) 路径就位，`OutboxMigrationIT` 已通过 `ScriptUtils` 验证脚本可执行 + 效果正确。
   - 部署侧自行启用 Flyway 即可拾取该脚本，生效 PREPARED→PROCESSING 自动迁移。
   - **触发清理**：P0-5 索引补齐任务（V2_0_0_030）或 P0-4 worker_registry 表迁移（V2_0_0_020）任一引入新迁移时同步引入依赖。

3. **`orion-example/pom.xml` 未提交的 2 行清理**（移除 `mysql.version` 局部覆盖）
   - 与 P0 系列任务无关，自始至终保留 dirty 状态。
   - **触发清理**：业务侧或 P1-8（example 拆分）时一并处理。

4. **Mockito self-attaching agent 警告**（JDK 21 + Mockito 5.x 已知 deprecation 信息）
   - 出现在 `JpaOutboxEventServiceTest` / `OutboxAssertionsTest` 等测试日志末尾，不影响通过判定。
   - **触发清理**：P0-9 故障注入套件接入 CI 时考虑统一 `-javaagent:byte-buddy-agent.jar` 配置。

5. **`.idea/` / `graphify-out/` 未入 `.gitignore`**
   - 一直出现在 `git status` 噪声中。
   - **触发清理**：可与上述任一任务一并补 `.gitignore`，本身工作量 <5 分钟。

6. **`WorkerIdGenerator` 接口在 orion-core 与 orion-outbox-core 重复**（P1-3 遗留，P1-4 暴露）
   - `com.orion.core.outbox.WorkerIdGenerator`（+ `DefaultWorkerIdGenerator`）与 `com.orion.outbox.core.port.WorkerIdGenerator`（+ port `DefaultWorkerIdGenerator`）是**无继承关系的重复接口**；当前 outbox 全链共 11 处（`CompensationExecutor` / `JpaEventCompensator` / `OutboxJpaAutoConfig` / `CompensationStartupRecovery` / infra `EventPublisherListener` / starter `DomainEventAutoConfig` / `OutboxSchedulerDiscoveryIT` / `OutboxLeaseRecoveryIT` / `OutboxStartupAutoConfigIT` 等）统一引用 core 旧路径。
   - 与当前任务的关系：P1-4 发现——`orion-outbox-core` 摘 orion-core 被它阻塞（`CompensationExecutor` 切 port 会级联 11 文件），与 event 解耦正交，故 P1-4 未动。
   - **触发清理**：把 11 处 `WorkerIdGenerator` 用法统一迁到 `com.orion.outbox.core.port.WorkerIdGenerator`（最早可在「orion-outbox-core 摘 orion-core」专项任务，或 P1-9 收口）。届时 outbox-core 即可摘 orion-core 并解禁 `CoreModulesBoundaryTest#outboxCoreOnlyAllowedDeps`。
