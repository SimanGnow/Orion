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
