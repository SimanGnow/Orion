# 2.3-U6-S1 DomainEvent 模型收敛验收

> 状态：**✅ 已验收**
> 日期：2026-08-04
> 分支：`refactor/2x-u6-domain-event-model-convergence`
> 基线：`a472c90 merge: integrate U5 EventBus retirement`
> 主 commit：`2b03c0d refactor(2.3-U6): 收敛 DomainEvent 事件模型`
> 实施计划：[09-execution-plan-2.x-unified-bus.md](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md)

## 1. 任务摘要

本切片将运行时事件模型收敛为唯一的 `DomainEvent` 与过渡数据包装 `EventData<T extends DomainEvent>`。
`Event`、`DomainEventData` 两个历史 API 被删除，Projection SPI、事件分发、JPA、Outbox、receipt 和测试夹具
同步迁移。聚合批次另命名为 `DomainEventBatch`，为后续单事件 `DomainEventEnvelope` 收敛保留清晰边界。

本切片不启用 `LOCAL_FIRST`，不启用 `origin_consumer_id`，不实现共享 receipt，不修改数据库 schema/Flyway，
也不提前删除 U5 仍登记的 EventBus 兼容声明。

## 2. 实现摘要

主代码改动包含：

- `DomainEvent` 直接声明 `getId()` / `getRaisedAt()`；`EventData` 收紧为 `T extends DomainEvent` 并抽象声明 `getArId()`。
- `DomainEventDataSnapshot`、JPA `GenericDomainEventData`、Outbox 恢复快照和所有 receipt/发送夹具实现显式 `getArId()`。
- `ReceivedEventEnvelope.getArId()` 返回冻结的 `partitionKey`；异步分片策略直接使用 `EventData.getArId()`。
- Projection SPI 与 Spring 注册器统一改用 `DomainEvent` 上界。
- 删除 `orion-core` 重复的 `GenericDomainEventData`，保留 JPA 版的 `fromRecord` 反序列化能力。
- 聚合事件批次 `DomainEventEnvelope` 重命名为 `DomainEventBatch`。
- 新增 `DomainEventModelConvergenceGuardTest`，同时保留并验证 U5 退役守卫。

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| `Event` / `DomainEventData` 不可加载，`DomainEvent` 直接声明身份与时间 | ✅ | `DomainEventModelConvergenceGuardTest` |
| `EventData` 仅承载 `DomainEvent`，并拥有抽象 `getArId()` | ✅ | 收敛守卫、全 Reactor 编译 |
| Projection SPI 泛型上界统一为 `DomainEvent` | ✅ | 收敛守卫、Projection/Spring 测试 |
| JPA 只保留带 `fromRecord` 能力的 `GenericDomainEventData` | ✅ | `JpaReceivedEventRepositoryTest`、upgrade-on-read IT |
| 快照 arId 冻结、接收 partition key 与发送侧分区语义对称 | ✅ | `ReceivedEventEnvelopeTest`、snapshot contract 测试 |
| U5 Integration/EventBus/Deprecated manifest 守卫保持通过 | ✅ | U5 guard 组合命令 |
| 全 Reactor 在项目 JDK 21 下通过 | ✅ | `mvn -q clean install` |

## 4. 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | ---: | --- |
| 全 Reactor `mvn -q clean install` | 单测 + Testcontainers IT | 490 | ✅ 0 failures / 0 errors / 0 skipped |
| 收敛守卫 + U5 三项守卫组合 | Arch/source guard | 22 | ✅ 0 failures / 0 errors / 0 skipped |
| `git diff --check` | 工作树检查 | - | ✅ |

权威全量命令使用项目 JDK 21，未指定其他项目的 Maven 本地仓库：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q clean install
```

守卫组合命令：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest,U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

## 5. TDD 证据

| 验收项 | RED | GREEN |
| --- | --- | --- |
| 模型收敛边界 | 初始守卫观察到旧 `Event` / `DomainEventData` 可加载，且 `EventData` 没有 `getArId()`；这是预期的契约缺失，而非编译/环境错误。 | 删除两个 API、迁移全部消费者后，同一收敛守卫通过。 |
| `EventData.getArId()` 传播 | 新增抽象方法后未迁移夹具首先产生编译失败；最后缺口为 Kafka `TestEventData`，补齐后全量编译通过。 | 项目 JDK 21 下全 Reactor `490 / 0 / 0 / 0`。 |

## 6. 设计决策与偏差

- `EventData.getArId()` 使用抽象方法而非 default 委托 payload：`DomainEventDataSnapshot` 的 arId 是冻结值，
  不能被 payload 元数据静默覆盖。
- `ReceivedEventEnvelope.getArId()` 返回冻结的 `partitionKey`，与发送侧从 arId 规划分区键的语义对称。
- `com.orion.jpa.GenericDomainEventData` 是唯一实现，因为 `fromRecord(record, registry)` 依赖 JPA 持久化和
  `EventTypeRegistry` 解码；该能力不下移到 `orion-core`。
- 计划中的删除顺序已调整为先迁移 Projection 与全部消费者，再在 Task 10 同步删除 `Event.java` 和
  `DomainEventData.java`，保证每个实现检查点可编译。验证命令改为项目 JDK 21 且不复用 EAAS 仓库。

## 7. 已知遗留与后续切片

1. `EventData` 仍是过渡名称；U6-S2 引入正式的单事件 `DomainEventEnvelope` 并迁移调用方。
2. U6 主任务的 LOCAL_FIRST 双腿共享 receipt、统一注册面、`origin_consumer_id` 启用和缺仓储启动失败仍待 U6-S3/S4。
3. Mockito/Byte Buddy 自附加、Testcontainers reuse 未开启、Flyway 对 MySQL 8.4 的版本提示均为环境/工具提示，
   本切片未引入失败。

## Refs

- 基线：`a472c90`
- 主 commit：`2b03c0d`
- U5 验收：[2x-u5-integration-bus-retirement.md](./2x-u5-integration-bus-retirement.md)
- 后续：U6-S2、U6-S3、U6-S4、U7
