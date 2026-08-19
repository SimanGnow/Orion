# U6 Outbox 契约收敛设计

> 状态：已实施并验收（`b021f52`，2026-08-05）
> 日期：2026-08-05
> 基线：`refactor/2x-u6-domain-event-model-convergence` @ `d6638dc`
> 验收记录：[2x-u6-outbox-contract-convergence.md](../../../document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-outbox-contract-convergence.md)

## 目标

删除 `orion-outbox-core` 中与 `com.orion.core.outbox` 逐字节重复的
`OutboxEventEntity` / `OutboxEventFactory` 死副本，并删除零实现、零调用的
`outbox.core.port.OutboxRepository`。Outbox 状态机、工厂行为和活跃调用路径保持不变，减少
同名 import 误选。

本切片明确不修改 `OutboxFindNextRetry`：其接口名、`service` 包位置、JPA 实现、自动配置和补偿器
依赖均保留，后续若要改名另立切片。

## 现状证据

- 运行时代码和生产适配器使用 `com.orion.core.outbox.OutboxEventEntity` / `OutboxEventFactory`。
- `com.orion.outbox.core.port.OutboxEventEntity` / `OutboxEventFactory` 没有生产调用者，剩余触达来自
  `JpaShimAndContractRetirementGuardTest` 与 `OutboxSnapshotContractTest` 的历史双契约检查。
- `com.orion.outbox.core.port.OutboxRepository` 没有实现和调用者；JPA 使用自己的
  `OutboxEventRepository`，不是该端口。
- 其他 `com.orion.outbox.core.port` 端口（delivery reader/writer、channel publisher、worker id）不在
  本切片删除范围内。

## 方案比较

### 方案 A：删除副本并强化 canonical 守卫（采用）

保留 `com.orion.core.outbox` 为唯一契约；删除两个 `port` 副本和 `port.OutboxRepository`，把
`OutboxSnapshotContractTest` 的 fixture 与反射检查收敛到 canonical 类型，更新
`JpaShimAndContractRetirementGuardTest` 的源文件清单、FQN 检查和事件种类断言，并增加对删除路径/FQN
不可恢复的断言。

优点是物理上消除歧义，同时守卫能阻止同名副本复活；缺点是已有直接依赖 port 副本的源码会在本次破坏性
窗口中一次性暴露并必须迁移。当前仓内已知依赖只有测试 fixture 与守卫。

### 方案 B：只删除文件并修复编译引用

删除文件，修复 `OutboxSnapshotContractTest`，把已有守卫的双契约断言删掉。

优点是改动最小；缺点是没有持久化的“canonical 唯一、port 不可恢复”证据，后续重复副本可以无声回归。

### 方案 C：保留 port 侧兼容别名

将 port 类型改成继承或委托 canonical 类型，并保留原 FQN。

不采用：这会继续保留两个可导入名字，且接口中的嵌套 enum、默认方法和实现边界会重新引入类型歧义，
与本次删除死副本的目标相反。

## 设计

### 契约所有权

`orion-core` 的 `com.orion.core.outbox.OutboxEventEntity` 继续拥有状态机和快照默认行为，
`OutboxEventFactory` 继续拥有从 `EventData<?>` 创建实体的工厂端口。`orion-outbox-core` 只保留其
仍有实际消费者的发送/读取/worker 端口，以及补偿器服务。

### 迁移面

- 删除：
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java`
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventFactory.java`
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxRepository.java`
- 修改：
  - `JpaShimAndContractRetirementGuardTest`：只检查 canonical `OutboxEventEntity`，并将 port 文件/FQN
    纳入删除 manifest；移除对不存在文件的读取。
  - `OutboxSnapshotContractTest`：删除 port fixture 与双契约分支，只保留 canonical 状态/快照默认值验证。
- 保持不变：`OutboxFindNextRetry`、`JpaOutboxFindNextRetry`、`CompensationExecutor`、
  `JpaEventCompensator`、`OutboxJpaAutoConfig` 的 retry finder 装配。

### 行为与兼容

不改变 `INIT → PROCESSING → SUCCEED/FAILED/PARKED` 状态转移、重试字段、快照默认值、JPA 实体映射、
数据库 schema 或 Maven 运行时路径。删除的是仓内已确认无活跃消费者的公共源码 FQN，属于 2.3 破坏性窗口；
不添加 `@Deprecated` 兼容别名。

### 验证策略

1. RED：在删除前运行新增/调整后的守卫，断言 port 三个路径/FQN 仍存在，证明守卫捕获待清理状态；该
   失败应是契约断言失败，不接受编译错误作为 RED。
2. GREEN：删除文件、迁移 fixture 和守卫，运行 Outbox snapshot、JPA entity/mapper/service、状态机
   相关聚焦测试；守卫应证明 canonical 契约存在、port 契约不存在，且 `OutboxFindNextRetry` 仍可装配。
3. 回归：使用项目 JDK 21 运行 `mvn -q clean install`，再执行 `git diff --check`、精确旧 FQN 扫描和
   `OutboxFindNextRetry` 保留扫描。

## 验收边界

- `com.orion.core.outbox.OutboxEventEntity` / `OutboxEventFactory` 仍可加载且只有一份源文件。
- `com.orion.outbox.core.port.OutboxEventEntity` / `OutboxEventFactory` / `OutboxRepository` 的源文件
  与 FQN 均不存在。
- 所有 Outbox 聚焦测试和全量 reactor 通过。
- `OutboxFindNextRetry` 源文件、实现、配置 bean 与调用方均未被本切片重命名或迁移。
