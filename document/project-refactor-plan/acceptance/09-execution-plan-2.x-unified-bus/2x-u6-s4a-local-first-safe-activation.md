# 2.3-U6-S4a LOCAL_FIRST 安全能力与正式开闸验收

> 状态：**✅ 已验收**
> 日期：2026-08-18
> 分支：`refactor/2x-u6-s4a-local-first-activation`
> 基线：`7da6252`
> 主 commit：`9b2d96b feat(2.3-U6): 安全开闸 LOCAL_FIRST 双通道路由`
> 实施计划：[2026-08-12-u6-local-first-safe-activation.md](../../../../docs/superpowers/plans/2026-08-12-u6-local-first-safe-activation.md) §Chunk 2
> 路线图：[09-execution-plan-2.x-unified-bus.md](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md) §U6-S4a

## 1. 任务摘要

本切片用 starter-JPA canonical `LocalFirstDeliveryCapability` 证明完整安全拓扑，同时解除启动扫描与动态发布
两个 LOCAL_FIRST gate。启用后，planner 在调用方事务内生成精确 LOCAL、DISTRIBUTED 两行，并把同一
consumerId 冻结为两行 origin；两条腿继续通过 U6-S3 的共享 receipt 内核按 `(consumerId,eventId)` 仲裁。

本切片不删除 `EventBus` 或四处兼容 `@Deprecated`，不修改 Flyway、迁移 SQL 或 schema；这些兼容面只由
U6-S4b 处理。

## 2. 实现摘要

| 子能力 | 变更 |
| --- | --- |
| fail-closed capability | 新增不可变 capability；精确检查 broker、repository、executor、dispatcher、broker invoker、默认 Outbox publisher 的基数和共享依赖身份 |
| 双 gate 同源 | 启动 validator 与动态 `DurableEventPublisher` 只接受 canonical enabled capability；disabled 动态事件在 planner/writer 前失败 |
| 精确双行 | 默认 planner 生成且 publisher 复核唯一 `{LOCAL,DISTRIBUTED}` 对；eventId、payload/type、aggregate identity、timestamp 和 origin 必须保真 |
| origin fidelity | 两行写入同一 consumerId；JPA、Redis、Kafka wire 与 Kafka 反序列化后的 `ReceivedEventEnvelope` 保留该值 |
| handler 边界 | LOCAL_FIRST 禁止 broker-only `ReceivedEventHandler` 和异步 projection 注册；DISTRIBUTED 行为不变 |
| 装配时序 | receipt invoker 拆为独立后置 auto-configuration；capability、projection、Redis consumer、Kafka consumer 均显式排序到正确锚点之后 |

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| 调用方事务原子写入两行，rollback 两行全撤销 | ✅ | `DistributedDomainEventOutboxIT` |
| 本地先到、broker 先到时同 consumer handler 均只执行一次 | ✅ | `DistributedDomainEventOutboxIT#localFirstWritesBothRowsAndSameConsumerExecutesOnceAcrossLocalAndRedis`、`#brokerFirstArrivalExecutesOnceThenLocalSiblingCompletesIndependently` |
| 本地终态失败不留 receipt，远端仍成功且状态独立 | ✅ | `DistributedDomainEventOutboxIT#localFailureRollsBackReceiptWhileRedisLegSucceedsAndStatesRemainIndependent` |
| 相同 origin 但无 receipt 不跳过；不同 consumerId 各处理一次 | ✅ | `DistributedDomainEventOutboxIT#matchingOriginWithoutReceiptStillExecutesAndSiblingConsumerHasItsOwnReceipt` |
| origin 经数据库、Redis/Kafka wire 和 Kafka receive envelope 保真 | ✅ | `DistributedDomainEventOutboxIT`、`KafkaLocalFirstFidelityIT` |
| 缺失、歧义或身份不一致的拓扑 fail-closed | ✅ | `LocalFirstCapabilityAutoConfigIT` 6 项 topology/context matrix |
| LOCAL_FIRST broker-only binding 在注册期失败 | ✅ | `ReceivedEventHandlerInvokerTest`、`AsyncProjectionRegistrarNeutralTest` |
| 动态未扫描事件在 SQL 前失败并保持零行 | ✅ | `LocalFirstDisabledCapabilityJpaIT` 真 MySQL：LOCAL=0、DISTRIBUTED=0、总行数=0 |
| LOCAL-only 与 DISTRIBUTED projection/consumer 装配不回归 | ✅ | `PublishedEventContractValidatorIT`、`ProjectionAutoConfigOptInTest`、`StarterModulesBoundaryTest` |
| 未进入 S4b 或数据迁移范围 | ✅ | `EventBus`/四处 Deprecated 保留；代码提交无 SQL、Flyway、schema 文件 |

## 4. 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | ---: | --- |
| `LocalFirstDeliveryCapabilityShapeTest` | 纯 Java 契约 | 3 | ✅ 0 failures / 0 errors / 0 skipped |
| `DefaultDurableEventPublisherTest` | publisher 单测 | 8 | ✅ 0 / 0 / 0 |
| `PublishedEventContractValidatorIT` | Spring context | 13 | ✅ 0 / 0 / 0 |
| `LocalFirstCapabilityAutoConfigIT` | auto-configuration topology | 6 | ✅ 0 / 0 / 0 |
| `DistributedDomainEventOutboxIT` | MySQL 8.4 + Redis 7.2 | 9 | ✅ 0 / 0 / 0 |
| `LocalFirstDisabledCapabilityJpaIT` | MySQL 8.4 | 1 | ✅ 0 / 0 / 0 |
| `KafkaLocalFirstFidelityIT` | Kafka 3.8 + MySQL 8.4 | 1 | ✅ 0 / 0 / 0 |
| `JpaAutoConfigurationImportsTest` + `ProjectionAutoConfigOptInTest` + `StarterModulesBoundaryTest` | 装配/架构守卫 | 14 | ✅ 0 / 0 / 0 |
| `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install` | JDK 21 全 Reactor + 真中间件 | 544 | ✅ 0 failures / 0 errors / 0 skipped；exit 0 |

全量命令实际启动 MySQL 8.4、Redis 7.2、Kafka 3.8，并覆盖既有 Mongo fidelity 测试。
`git diff --check` 通过。

## 5. TDD 与证据说明

| 行为/整改 | RED | GREEN |
| --- | --- | --- |
| capability 与完整真实 publisher 拓扑 | topology negative context 在旧实现下仍错误 enabled | `LocalFirstCapabilityAutoConfigIT` 对缺失、自定义和身份不一致逐项 disabled |
| planner 精确 envelope 保真 | 自定义 planner 替换 envelope 时旧 publisher 仍调用 writer | payload/type、timestamp、aggregate identity 三个单变量替换均在 writer 前拒绝 |
| repository/executor 精确基数 | 旧 `findAny()` 对双候选不能 fail-closed | 双 repository、双 executor 均返回带精确原因的 disabled capability |
| receipt invoker 独立装配 | `JpaAutoConfigurationImportsTest` 因独立 invoker auto-configuration 不存在而失败 | 新增 `OrionJpaStarterReceiptInvokerAutoConfig` 后 2/2 通过 |
| 下游排序锚点传播 | `StarterModulesBoundaryTest` 发现 projection/Redis/Kafka 仍引用旧锚点 | 三类 consumer/projection 均改为新 invoker 锚点后 5/5 通过 |

真实 JPA disabled gate 和 Kafka receive-envelope origin 是对既有正确生产行为补强的 fidelity 证据，不倒写为
新的 RED。最终审计要求的三组单变量 envelope 替换、receipt executor/transport 隔离 mismatch context 也属于
已修生产逻辑的证据强化，不伪装成新的 RED。沙箱内出现过 Mockito self-attach 环境失败；同组测试在沙箱外
通过，该环境错误未计为 TDD RED。

## 6. 预提交 review 闭环

| finding | 根因与修复 | 状态 |
| --- | --- | --- |
| S4A-P1-01 实际 LOCAL publisher 路径未被 capability 证明 | capability 增加默认 publisher 及 dispatcher/executor/transport opaque identity 校验 | ✅ CLOSED |
| S4A-P1-02 planner 可替换 envelope | publisher 在任何 writer I/O 前校验精确输入 envelope 与双行契约 | ✅ CLOSED |
| S4A-P1-03 repository/executor 歧义 | 所有关键候选均要求精确基数 1；普通应用仍可带 disabled capability 启动 | ✅ CLOSED |
| S4A-P1-04 真实 JPA disabled gate 证据缺失 | 独立 MySQL IT 验证异常 cause 与三类零行断言 | ✅ CLOSED |
| S4A-P2-01 Kafka origin 只检查 outbound JSON | 在生产 deserializer 后、broker invoker 前捕获并断言 receive envelope origin | ✅ CLOSED |
| AUDIT-P1-01 topology mismatch 证据互相遮蔽 | dispatcher、receipt executor、transport 分别只替换一个变量验证 disabled reason | ✅ CLOSED |
| AUDIT-P1-02 envelope substitution 证据互相遮蔽 | payload/type、timestamp、aggregate identity 各自单变量测试且 writer 调用为零 | ✅ CLOSED |
| AUDIT-P1-03 同一 auto-config 条件求值顺序风险 | receipt invoker 拆入独立后置 auto-configuration，并新增 imports/生产 context 守卫 | ✅ CLOSED |
| AUDIT-P1-04 新排序锚点未传播 | projection、Redis consumer、Kafka consumer 全部改为新锚点，架构守卫冻结 | ✅ CLOSED |

Standards 与 Spec 最终复审均通过，无 P0/P1/P2 遗留。完整账本见
[`2026-08-17-u6-s4a-precommit-review-closure-ledger.md`](../../../../docs/superpowers/validation/2026-08-17-u6-s4a-precommit-review-closure-ledger.md)。

## 7. 已知遗留与后续切片

1. 目标生产数据库启用 LOCAL_FIRST 前仍必须完成 U2/V062 部署前置；Testcontainers 通过不等于生产迁移已执行。
2. `EventBus`、starter compatibility bean、两个旧构造器和四处 `@Deprecated(forRemoval = true)` 保留到 U6-S4b。

## Refs

- 主 commit：`9b2d96b feat(2.3-U6): 安全开闸 LOCAL_FIRST 双通道路由`
- 设计：[2026-08-12-u6-local-first-safe-activation-design.md](../../../../docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md)
- 前置：[2x-u6-s3-shared-local-broker-receipts.md](./2x-u6-s3-shared-local-broker-receipts.md)
- 后续：U6-S4b
