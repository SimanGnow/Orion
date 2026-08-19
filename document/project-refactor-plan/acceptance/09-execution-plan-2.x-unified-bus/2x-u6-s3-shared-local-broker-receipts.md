# 2.3-U6-S3 LOCAL/broker 共享 receipt 执行内核验收

> 状态：**⚠️ 行为验收通过；历史 TDD 门禁未满足**
> 日期：2026-08-17
> 分支：`refactor/2x-u6-s3-shared-receipt-executor`
> 基线：`5312113 docs(2.3-U6): 闭合 U6-S2 review 验收并同步后续计划`
> 主 commit：`40a8c6f feat(2.3-U6): 建立 LOCAL/broker 共享 receipt 执行内核`
> 实施计划：[2026-08-12-u6-local-first-safe-activation.md](../../../../docs/superpowers/plans/2026-08-12-u6-local-first-safe-activation.md) §Chunk 1
> 路线图：[09-execution-plan-2.x-unified-bus.md](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md) §U6-S3

## 1. 任务摘要

本切片抽取 LOCAL 与 broker 共用的 receipt-aware 执行内核，以精确 `(consumerId,eventId)` 执行
`exists -> saveAndFlush -> dispatch`，并把 receipt 与同数据源 handler 副作用放入独立 `REQUIRES_NEW`
事务。broker 继续保持 payload handler 先于 envelope handler；带 origin 的 LOCAL 快照把完整
`EventDispatcher`/filter 链包进同一 receipt 事务。

本切片不打开 LOCAL_FIRST 的启动或动态发布 gate，不写 origin，不创建 S4a capability，也不删除 EventBus
兼容面。

## 2. 实现摘要

主代码提交于 `40a8c6f`：

| 子能力 | 变更 |
| --- | --- |
| 中性契约 | `orion-event-core` 新增单方法 `ReceiptAwareEventExecutor` |
| 事务内核 | `orion-spring` 新增 `TransactionalReceiptAwareEventExecutor`，使用 `REQUIRES_NEW` 与 `rollbackFor=Exception.class` |
| broker 消费 | `ReceivedEventHandlerInvoker` 委托共享 executor，保持 payload -> envelope handler 顺序 |
| Spring 装配 | starter-JPA 注入事务代理；自定义 projection Spring IT 同步使用代理，避免直接构造绕过事务 |
| LOCAL 派发 | `DefaultOutboxChannelPublisher` 仅对 LOCAL + 非空 origin 使用 receipt；普通 LOCAL 与 DISTRIBUTED 保持原路径 |
| 状态机路径 | AFTER_COMMIT 与补偿器继续通过同一 snapshot publisher；失败仍由外层状态机标记 FAILED |

receipt 查询使用 `payload.getId()`，与 `ReceivedEvent` 实际持久化身份一致，保留 legacy envelope ID mismatch
兼容语义。

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| handler 前执行唯一键仲裁，已有 receipt 跳过全部 handler | ✅ | executor 单测、真实 MySQL 并发 IT |
| broker payload/envelope handler 顺序不变 | ✅ | `ReceivedEventHandlerInvokerTest`、Redis 生产链、Kafka projection fidelity |
| LOCAL_FIRST 本地腿包住完整 filter/dispatcher 链 | ✅ | publisher 单测、AFTER_COMMIT、补偿与失败路径 IT |
| handler 失败回滚 receipt 与同库副作用，Outbox 行独立 FAILED | ✅ | `LocalFirstSharedReceiptIT` |
| 并发首次到达只有一个 handler 执行，败者必须是唯一键冲突 | ✅ | 真 MySQL cause 链：`SQLIntegrityConstraintViolationException` / 1062 / SQLState 23000 / `uk_received_consumer_event` |
| 普通 LOCAL、DISTRIBUTED 与 distributed-only 启动语义不变 | ✅ | publisher 单测、`DistributedDomainEventOutboxIT`、`OutboxStartupAutoConfigIT` |
| 启动扫描和动态 publish gate 继续关闭 | ✅ | `PublishedEventContractValidatorIT`、`DistributedDomainEventOutboxIT` |
| 未进入 S4a/S4b | ✅ | planner/origin/capability/兼容面范围扫描 |

## 4. 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | ---: | --- |
| `TransactionalReceiptAwareEventExecutorTest` + `ReceivedEventHandlerInvokerTest` | 单测 | 14 | ✅ 0 failures / 0 errors / 0 skipped |
| `DefaultOutboxChannelPublisherTest` | 单测 | 7 | ✅ 0 failures / 0 errors / 0 skipped |
| `LocalFirstSharedReceiptIT` + `OutboxDeliveryAfterCommitListenerIT` | MySQL Testcontainers | 6 | ✅ 0 failures / 0 errors / 0 skipped |
| `CompensationExecutorSnapshotTest` | 单测 | 5 | ✅ 0 failures / 0 errors / 0 skipped |
| `PublishedEventContractValidatorIT` + `OutboxStartupAutoConfigIT` | context / MySQL | 12 | ✅ 0 failures / 0 errors / 0 skipped |
| `DistributedDomainEventOutboxIT` | MySQL + Redis Testcontainers | 6 | ✅ 0 failures / 0 errors / 0 skipped |
| `AsyncProjectionOrderingIT` + `AsyncProjectionMongoIT` | Kafka + MySQL + MongoDB Testcontainers | 4 | ✅ 0 failures / 0 errors / 0 skipped |
| `KafkaReceiveShapeTest` | adapter contract | 2 | ✅ 0 failures / 0 errors / 0 skipped |
| U4/U5/U6 architecture guards | source / reflection guards | 28 | ✅ 0 failures / 0 errors / 0 skipped |
| `LocalFirstSharedReceiptIT` P2 cause 复验 | MySQL 8.4 Testcontainers | 3 | ✅ 0 failures / 0 errors / 0 skipped；日志与断言均为 1062 / 23000 / `uk_received_consumer_event` |
| `mvn -q -DskipTests install` | 全 Reactor 编译安装 | - | ✅ exit 0 |

## 5. TDD 证据

| 验收项 | RED | GREEN |
| --- | --- | --- |
| 共享 executor 契约 | reflection shape test 因 `ClassNotFoundException` 产生断言级 RED | 接口与实现可加载，单方法形态通过 |
| receipt 公共算法 | 最小空实现使 ordering、skip、输入校验与异常传播四类行为断言失败 | executor 聚焦测试全部通过 |
| 独立事务边界 | 未加事务边界时真实 MySQL 中 receipt=1、handler side effect=1、outer marker=1，不满足回滚语义 | 加入 `REQUIRES_NEW` 后 receipt=0、handler side effect=0、outer marker=1 |
| broker 委托 | 新构造器缺失，且 invoker 未把完整 payload/envelope 派发动作交给共享 executor | 委托 trace 为 `execute -> payload -> envelope` |
| LOCAL receipt 包裹 | origin 包裹、已有 receipt 跳过、缺 executor fail-closed、blank origin 四项断言失败 | publisher 7 项行为全部通过 |

## 6. 过程偏差记录

| 计划描述 | 实际证据 | 处理 |
| --- | --- | --- |
| Task 4 曾写为“Add RED” | LOCAL Outbox 全路径失败与真实 MySQL 并发用例是在对应生产行为实现后加入，首次运行即 GREEN | 不倒写为 RED；只作为后置验收覆盖，实施计划已如实修正 |
| gate 与既有路径增强断言 | 被测关闭行为与既有路径在加断言前已经成立 | 作为 characterization / 回归证据，不声称 RED |

上述偏差不覆盖公共 executor、事务边界、broker 委托或 LOCAL publisher 的有效 RED/GREEN 证据。
但两项后置验收行为没有事先获批的 TDD 例外，因此本切片不能标记为完整“已验收”。2026-08-17
经用户明确批准，以现有行为验收作为 U6-S4a 的技术前置；该裁决不倒写或补造历史 RED。

## 7. 已知遗留与后续切片

1. U6-S4a 才组装 `LocalFirstDeliveryCapability`、写入 origin 并同时解除启动与动态发布 gate。
2. U6-S4b 才删除 EventBus 兼容 API；S3 保持兼容窗口不变。

## Refs

- 主 commit：`40a8c6f feat(2.3-U6): 建立 LOCAL/broker 共享 receipt 执行内核`
- 设计：[2026-08-12-u6-local-first-safe-activation-design.md](../../../../docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md)
- 前置：[2x-u6-domain-event-envelope-convergence.md](./2x-u6-domain-event-envelope-convergence.md)
- Review 闭环账本：[2026-08-17-u6-s3-review-closure-ledger.md](../../../../docs/superpowers/validation/2026-08-17-u6-s3-review-closure-ledger.md)
- 后续：U6-S4a、U6-S4b

## P2 review followup 修复对照

### P2 并发败者异常证据过宽

**反馈**：并发用例曾把任意 `DataIntegrityViolationException` 都归类为 receipt 唯一键竞争败者，其他完整性错误可能造成假绿。

**根因**：测试只检查 Spring 顶层异常，没有沿 cause 链验证数据库异常类型、MySQL vendor code、SQLState 和目标约束。

**修复**：`40a8c6f` 中的 `LocalFirstSharedReceiptIT` 先要求 cause 链包含
`SQLIntegrityConstraintViolationException`，再断言 1062、SQLState 23000 与
`uk_received_consumer_event`；任一条件不满足都会使测试失败，不能返回 `LOST_UNIQUE_RACE`。

**验证**：2026-08-17 使用 MySQL 8.4 Testcontainers 重跑 `LocalFirstSharedReceiptIT`，3 / 0 / 0 / 0，
Surefire 证据同时记录 `SQL Error: 1062, SQLState: 23000` 与
`received_event.uk_received_consumer_event`。本项只强化已有正确行为的测试证据，没有生产行为修改，也不倒写为新的 TDD RED。

## P1 review followup #2：repository 构造器事务路径

### `U6S3-TX-P1-01` public compatibility path

**基线与反馈**：U6 总体验收在 `9bdafc6` 发现，public repository 构造器直接
`new TransactionalReceiptAwareEventExecutor(repository)`。自定义 Spring `@Bean` 若选择该构造器，内部 executor
不经过事务代理，handler 失败前 `saveAndFlush` 可先提交 receipt，使重投被跳过。

**assertion-level RED**：先只新增 `RepositoryConstructorReceiptTransactionIT`，使用 Spring 管理的 invoker、真实
`JpaReceivedEventRepository`、同一 MySQL 8.4 datasource 的 JDBC 副作用和失败 handler。handler 异常对象、消息与
cause 均原样传播；随后断言得到 `1 / 1 / 0 / 0`：失败后 receipt=`true`、副作用=`1`，同 envelope retry 后
handler 调用仍为 `1`，精确证明了提前提交和重试跳过。

**修复**：代码 commit `72cdfb4` 保留两个 public 构造器，并在 Spring 管理的 `consume` 入口增加 compatibility
safety net：`REQUIRES_NEW` + `rollbackFor=Exception.class`。repository 构造器路径由该入口事务包住 receipt 与
handler；starter 规范路径仍由注入的代理 `ReceiptAwareEventExecutor` 掌握共享事务所有权，外层安全网不改变
receipt identity、handler 顺序或 ACK 语义。

**identical GREEN**：测试不作修改，重跑相同 MySQL 命令后为 `1 / 0 / 0 / 0`；首次失败的 receipt 与副作用均
回滚，retry 第二次执行 handler 并提交一条 receipt 和一条副作用。invoker/executor 与相关 MySQL 聚焦回归为
`22 / 0 / 0 / 0`，限定 U4/U5/U6 架构守卫为 `32 / 0 / 0 / 0`，全 Reactor `-DskipTests install` exit 0。

RED 与 identical GREEN 使用同一条命令，生产修复前后结果分别为 `1 / 1 / 0 / 0`（exit 1）与
`1 / 0 / 0 / 0`（exit 0）：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=RepositoryConstructorReceiptTransactionIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

聚焦事务回归 `22 / 0 / 0 / 0`：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=ReceivedEventHandlerInvokerTest,TransactionalReceiptAwareEventExecutorTest,RepositoryConstructorReceiptTransactionIT,LocalFirstSharedReceiptIT,OutboxDeliveryAfterCommitListenerIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

限定架构守卫 `32 / 0 / 0 / 0`：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest,U5IntegrationRetirementGuardTest,NeutralReceiveBoundaryGuardTest,EventBusRetirementGuardTest,EventBusShimRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

全 Reactor 编译安装：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -DskipTests install
```

**历史记录与范围**：本 followup 是新的有效 RED -> GREEN，不改写 §5 的原 U6-S3 TDD 表，也不覆盖 §6 已显式
接受的历史偏差。U6-S3 状态仍为“行为验收通过；历史 TDD 门禁未满足”；已知无关的
`U4DecisionConsistencyGuardTest` 迁移文案 finding 和 U6-S1b 状态 finding 不在本修复范围内。

## P1 review followup #2 — 类级 @Transactional 触发 JDK 代理破坏 LOCAL_FIRST 装配

> 日期：2026-08-18 · 修复 commit：`43311e7 fix(2.3-U6): U6 里程碑复核 followup — 固定类代理并恢复 U4 守卫措辞`

**反馈来源**：U6 里程碑复核在 tip `7daf50a` 重跑全 Reactor，`LocalFirstCapabilityAutoConfigIT` ×2 与
`PublishedEventContractValidatorIT#localFirstEventsStartWithCanonicalCapability` 失败
（`jdk.proxy2.$Proxy cannot be cast to ReceivedEventHandlerInvoker`）。

**根因**：followup #1（`72cdfb4`）按已批准 Option A 在 `ReceivedEventHandlerInvoker.consume` 加类级
`@Transactional`。`OrionAutoConfig` 的裸 `@EnableTransactionManagement` 默认 `proxyTargetClass = false`，
在无 Boot AOP 默认的最小上下文中该 bean 变成 JDK 接口代理，不再可按具体类注入/查找，
S4a 的 LOCAL_FIRST 拓扑装配（identity 校验、consumerId 读取、`registerHandler` 注册面）全部失效。
真实 Boot 应用因 `TransactionAutoConfiguration` 默认 CGLIB 未受影响，followup #1 的聚焦测试因此漏网。

**修复**：`OrionAutoConfig` 固定 `@EnableTransactionManagement(proxyTargetClass = true)`，与 Boot 默认
代理策略一致；不回退 Option A 事务安全网。

**验证**（RED = 全 Reactor 复核失败原样，GREEN = 同命令）：
`LocalFirstCapabilityAutoConfigIT` 6/0/0/0、`PublishedEventContractValidatorIT` 13/0/0/0、
`RepositoryConstructorReceiptTransactionIT` 1/0/0/0（CGLIB 下事务安全网仍成立）；
全 Reactor JDK21 clean install 545/0/0/0。

## 2026-08-19 重验收勘误与代理决策传播

上节是 2026-08-18 留存的历史验收原文，其中“类级 `@Transactional`”是术语错误，按 append-only 规则不
倒写。实际代码始终是在 `ReceivedEventHandlerInvoker.consume()` 上声明**方法级** `@Transactional`；
`ReceivedEventHandlerInvoker` 类本身没有类级事务注解。此前记录按 `HISTORICAL_WITH_FOLLOWUP` 解释。

`@EnableTransactionManagement(proxyTargetClass = true)` 是用户批准并再次确认的 proxy-remediation Option A，
与 repository transaction-safety Option A（保留构造器并为 `consume()` 添加事务安全网）不是同一个决策。
该设置选择 Orion 应用上下文的 class-based Spring AOP 代理策略，影响需要代理的事务、`@Async` 等 bean，
不只影响 invoker。兼容代价是被代理类必须可继承、被增强方法不得为 `final`/`private`，且扩展代码不得假设
bean 是 JDK dynamic proxy；收益是现有按 `ReceivedEventHandlerInvoker` 具体类注入、查找和注册的架构在最小
Spring 上下文与完整 Boot 应用中保持一致。

此代理决策不改变双层事务所有权：repository 构造器路径由方法级 `consume()` 的 `REQUIRES_NEW` 包住 receipt
与 handler；canonical starter 路径由被代理的 `TransactionalReceiptAwareEventExecutor.execute()` 开启权威
内层 `REQUIRES_NEW`，并挂起 invoker 外层兼容事务。重验收结果及传播闭环见
[2026-08-19-u6-milestone-reacceptance-closure-ledger.md](../../../../docs/superpowers/validation/2026-08-19-u6-milestone-reacceptance-closure-ledger.md)。
