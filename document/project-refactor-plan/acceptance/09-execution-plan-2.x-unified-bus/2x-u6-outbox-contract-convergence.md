# 2.3-U6-S1b Outbox 契约收敛验收

> 状态：**✅ 已验收**
> 日期：2026-08-05
> 分支：`refactor/2x-u6-domain-event-model-convergence`
> 基线：`415fbb8 docs(2.3-U6): 编写 Outbox 契约收敛实施计划`
> 主 commit：`b021f52 refactor(2.3-U6): 删除 Outbox 死契约`
> 实施计划：[2026-08-05-u6-outbox-contract-convergence.md](../../../../docs/superpowers/plans/2026-08-05-u6-outbox-contract-convergence.md)

## 1. 任务摘要

本独立切片删除 `orion-outbox-core` 中与 canonical `com.orion.core.outbox` 重复的
`OutboxEventEntity` / `OutboxEventFactory`，以及零实现、零调用的 `port.OutboxRepository`。
Outbox 状态机、JPA 映射、快照默认值和运行时投递路径保持不变；`OutboxFindNextRetry` 明确不改名、不迁包。

## 2. 实现摘要

- 删除：
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java`
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventFactory.java`
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxRepository.java`
- 保留 `com.orion.core.outbox.OutboxEventEntity` / `OutboxEventFactory` 作为唯一实体/工厂契约。
- `OutboxSnapshotContractTest` 删除 port 侧双契约 fixture，仅验证 canonical DOMAIN/INTEGRATION 快照默认值。
- `JpaShimAndContractRetirementGuardTest` 增加三个退役源路径、FQN 和 runtime classpath 缺失守卫，保留 canonical
  `getEventKind()` 反射检查。
- `OutboxFindNextRetry`、`JpaOutboxFindNextRetry`、自动配置、补偿器和调用方未修改。

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| 三个 port 源文件不存在 | ✅ | retirement manifest 守卫、路径扫描 |
| 三个 port FQN 不可加载且无活动源码引用 | ✅ | runtime absence guard、精确 FQN 扫描 |
| canonical entity/factory 所有权保持 | ✅ | canonical reflection、Outbox JPA 全套测试 |
| Outbox 状态机/JPA 快照行为不变 | ✅ | `OutboxSnapshotContractTest` 与 `orion-outbox-jpa` 回归 |
| `OutboxFindNextRetry` 全链路保留 | ✅ | 源文件、实现、bean、补偿器调用方扫描及 reactor 编译 |
| 权威全 Reactor 通过 | ✅ | 项目 JDK 21 下 `mvn -q clean install` |

## 4. TDD RED / GREEN 证据

### RED

在三个文件删除前，先更新退役守卫并运行：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-integration-test -am \
  -Dtest=JpaShimAndContractRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

结果：`7 tests / 3 failures / 0 errors / 0 skipped`。失败均为契约断言：三个源路径仍存在、三个 port 类型仍可加载，
以及快照测试仍含旧 port FQN；没有编译或环境错误。

### GREEN

删除三个文件并迁移 fixture 后运行：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-outbox/orion-outbox-jpa,orion-integration-test -am \
  -Dtest=JpaShimAndContractRetirementGuardTest,LockApplicationOutboxShimRetirementGuardTest,OutboxSnapshotContractTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

结果：`15 tests / 0 failures / 0 errors / 0 skipped`。`orion-outbox-jpa` 全套回归为
`56 tests / 0 failures / 0 errors / 0 skipped`。

## 5. 权威回归

使用项目 JDK 21、默认本项目 Maven 本地仓库执行：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q clean install
```

结果：Surefire 汇总 `59 suites / 238 tests / 0 failures / 0 errors / 0 skipped`，进程退出码为 0。
动态 agent、SLF4J provider、Mongo 本地连接和 Flyway 版本提示均为既有环境提示，不构成失败。

## 6. 范围与设计决策

- 不修改 `OutboxFindNextRetry`：其接口名、`service` 包位置、JPA 实现、自动配置和补偿器依赖保留，后续改名另立切片。
- canonical `com.orion.core.outbox` 保留状态机与快照默认行为，避免同名 import 在 port/core 两个位置继续产生歧义。
- 不保留兼容别名；本切片删除的是已确认无生产消费者的公共源码 FQN。
- 不修改数据库 schema/Flyway、delivery/worker port、状态迁移或 EventBus/LOCAL_FIRST 兼容面。

## 7. 已知遗留与后续切片

1. `OutboxFindNextRetry` → `OutboxRetryFinder` 的改名与迁包不属于本切片。
2. U6-S2～S4 的 `DomainEventEnvelope`、LOCAL_FIRST receipt/注册面与兼容窗口终态仍待执行。

## Refs

- 设计：[2026-08-05-u6-outbox-contract-convergence-design.md](../../../../docs/superpowers/specs/2026-08-05-u6-outbox-contract-convergence-design.md)
- 实施计划：[2026-08-05-u6-outbox-contract-convergence.md](../../../../docs/superpowers/plans/2026-08-05-u6-outbox-contract-convergence.md)
- 前置验收：[2x-u6-domain-event-model-convergence.md](./2x-u6-domain-event-model-convergence.md)
