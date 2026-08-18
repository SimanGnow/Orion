# 2.3-U6-S4b EventBus 兼容窗口终结验收

> 状态：**✅ 已验收**
> 日期：2026-08-18
> 分支：`refactor/2x-u6-s4b-eventbus-retirement`
> 基线：`9b20632`
> 代码 commit：`695dd0e refactor(2.3-U6): 退役 EventBus 兼容发布面`
> 实施计划：[2026-08-12-u6-local-first-safe-activation.md](../../../../docs/superpowers/plans/2026-08-12-u6-local-first-safe-activation.md) §Chunk 3
> 路线图：[09-execution-plan-2.x-unified-bus.md](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md) §U6-S4b

## 1. 任务摘要

本切片关闭 U5/U6 的最后兼容窗口，删除 `EventBus` 源码与运行时 FQN、starter facade bean，以及
`EventPublisherListener` 两个接受 `EventBus` 的兼容构造器。显式生产发布端口终态只保留
`DurableEventPublisher`，生产源码 `@Deprecated` 清单恢复为空。

本切片没有修改 LOCAL_FIRST capability、receipt/origin 语义、Outbox schema 或 Redis/Kafka adapter；
`EventDispatcher`、`InMemoryEventBus` 和 `orion-event-bus-*` 模块/类名继续保留。

## 2. 实现摘要

| 子能力 | 变更 |
| --- | --- |
| 发布端口退役 | 删除 `com.orion.event.bus.EventBus`，旧 FQN 不再可加载 |
| Spring 兼容面退役 | 删除 `EventBusConfig.eventBus()` bean 和两个 listener 兼容构造器 |
| 终态守卫 | 守卫要求源/FQN/import/bean/构造器全部不存在，并将生产 Deprecated manifest 置空 |
| starter 契约 | starter-core 明确断言唯一 `EventDispatcher` 存在且旧 `eventBus` bean 不存在 |
| 权威术语 | ADR、抽象目录与迁移指南统一为 `DurableEventPublisher` 唯一显式生产发布端口 |

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| 旧 EventBus 源文件、运行时 FQN 与生产引用归零 | ✅ | `EventBusRetirementGuardTest` |
| starter facade bean 与两个 listener 兼容构造器不存在 | ✅ | `EventBusRetirementGuardTest`、`StarterCoreAutoConfigurationTest` |
| 生产源码 `@Deprecated` 清单为空 | ✅ | `DeprecatedManifestRetirementGuardTest` |
| U4/U5/U6 架构守卫不回归 | ✅ | 8 组架构守卫共 44 项 |
| LOCAL_FIRST、receipt、origin 与 adapter 行为不变 | ✅ | S3/S4a 聚焦 6 套件共 33 项，真实 MySQL/Redis/Kafka |
| 全 Reactor 在 JDK 21 下通过 | ✅ | `clean install`：544 / 0 / 0 / 0 |
| 生产部署前置未被测试结果替代 | ✅ | 迁移指南继续要求目标库完成 U2/V062 preflight 与 roll-forward |

## 4. 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | ---: | --- |
| `EventBusRetirementGuardTest` + `DeprecatedManifestRetirementGuardTest` | S4b 终态守卫 | 15 | ✅ 0 failures / 0 errors / 0 skipped |
| U4/U5/U6 架构守卫集合 | 架构/退役守卫 | 44 | ✅ 0 / 0 / 0 |
| `StarterCoreAutoConfigurationTest` + `OutboxDeliveryTransactionCommittedEventTest` | starter/listener 回归 | 11 | ✅ 0 / 0 / 0 |
| `LocalFirstCapabilityAutoConfigIT` + `PublishedEventContractValidatorIT` + `LocalFirstSharedReceiptIT` + `DistributedDomainEventOutboxIT` + `LocalFirstDisabledCapabilityJpaIT` + `KafkaLocalFirstFidelityIT` | Spring + MySQL 8.4 + Redis 7.2 + Kafka 3.8 | 33 | ✅ 0 / 0 / 0 |
| `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install` | JDK 21 全 Reactor + 真中间件 | 544 | ✅ 0 failures / 0 errors / 0 skipped；exit 0 |

全量命令还覆盖 Mongo fidelity 与 Flyway V062 迁移测试。`git diff --check`、生产 FQN 扫描和生产
`@Deprecated` 扫描均通过。

## 5. TDD 证据

守卫接缝已在批准方案中固定为：旧源/运行时 FQN、生产引用、starter bean、listener 构造器和生产
Deprecated manifest。

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
-pl orion-integration-test -am \
-Dtest=EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
-Dsurefire.failIfNoSpecifiedTests=false test
```

| 阶段 | 结果 |
| --- | --- |
| RED | 15 项运行，3 个断言失败：`EventBus.java` 仍存在；生产配置/listener 仍引用旧 FQN；Deprecated manifest 仍包含四个兼容声明 |
| GREEN | 删除兼容面后以完全相同命令重跑，15 / 0 / 0 / 0，exit 0 |

starter-core 的 bean 名断言是受影响测试的终态同步，没有引入新的生产行为；它由同一 facade 退役 RED
覆盖，不另行伪造 TDD 周期。沙箱内一次 Mockito self-attach 失败属于环境错误；同组测试在沙箱外和最终
全 Reactor 中通过，该错误未计为 RED。

## 6. 预提交双轴评审

| 轴 | 结果 |
| --- | --- |
| Standards | 无硬违规；一个“把 reader/publisher 改为构造期非空”的可选判断项因会改变失败时点、超出 S4b 行为不变边界而不采纳 |
| Spec | 无缺失、无范围蔓延、无实现错误；文档按约定留在独立验收 commit |

## 7. 已知遗留

1. 目标生产数据库启用 LOCAL_FIRST 前仍必须完成 U2/V062 的 preflight、drain-or-backfill 与
   roll-forward；本次 Testcontainers/Flyway 验证不能替代生产执行记录。
2. U7 仍负责最终公共 API/字节码 manifest、全 adapter fidelity 与性能门，不重新引入 EventBus shim。

## Refs

- 代码 commit：`695dd0e refactor(2.3-U6): 退役 EventBus 兼容发布面`
- 设计：[2026-08-12-u6-local-first-safe-activation-design.md](../../../../docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md) §6
- 前置：[2x-u6-s4a-local-first-safe-activation.md](./2x-u6-s4a-local-first-safe-activation.md)
- 后续：U7

## review followup — 验收文档措辞回归

> 日期：2026-08-18 · 修复 commit：`43311e7`

S4b 验收 docs commit `9bdafc6` 把 2.3 迁移指南状态行改写为“U1～U6 已交付”，丢失
`U4DecisionConsistencyGuardTest` 断言的“U4 中性消费能力已交付”措辞，U6 里程碑复核时该守卫转红。
已在状态行恢复该措辞并保留 U6 交付表述；守卫 3/0/0/0 转绿，反向 falseActivation 断言未被触发。
