# 2.3-U6-S2 DomainEventEnvelope 契约收敛验收

> 状态：**✅ 已验收**
> 日期：2026-08-06
> 分支：`refactor/2x-u6-domain-event-model-convergence`
> 主 commit：`3df46a2 refactor(2.3-U6): 收敛 EventData 为 DomainEventEnvelope`
> 实施计划：[2026-08-06-u6-domain-event-envelope-convergence.md](../../../../docs/superpowers/plans/2026-08-06-u6-domain-event-envelope-convergence.md)
> 路线图：[09-execution-plan-2.x-unified-bus.md](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md) §U6-S2

## 1. 任务摘要

本切片将 U6-S1 留下的过渡 `EventData<T extends DomainEvent>` 正式收敛为
`DomainEventEnvelope<T extends DomainEvent>`。`orion-api` 旧契约被删除，生产代码、测试、JPA、Outbox、
Spring、in-memory EventBus、receipt 与投影相关边界统一迁移到新契约。

本切片只做 API/源码命名收敛，不改变 wire 字段、数据库 schema、Outbox 状态机、`OutboxFindNextRetry`、
`LOCAL_FIRST`、receipt 激活或 U5 EventBus 兼容窗口行为。

## 2. 设计与实现摘要

- 新增纯 API 接口 `DomainEventEnvelope<T extends DomainEvent>`，声明 `getEventId()`、`getPayload()`、
  `getTimestamp()` 和抽象 `getArId()`。
- 删除 `orion-api/src/main/java/com/orion/api/event/data/EventData.java`，旧 FQN
  `com.orion.api.event.data.EventData` 不再可加载。
- 全 Reactor 的发送、消费、事件溯源、Outbox、receipt、Projection 与测试夹具改用
  `DomainEventEnvelope`；`DomainEventDataSnapshot` 的冻结 `arId` 语义保持不变。
- `ReceivedEventEnvelope#getArId()` 继续返回冻结的 `partitionKey`，与发送侧从 arId 规划分区键的语义对称。
- `DomainEventDataSnapshot`、`GenericDomainEventData`、`ReceivedEventEnvelope` 类名及运行时行为保留。
  `PublishedEventEnvelope` 有意不实现该接口，因为它是没有 `arId` 的独立 wire record。
- `OutboxFindNextRetry` 未重命名、迁移或修改。

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| `DomainEventEnvelope<T>` 直接绑定 `DomainEvent` 并声明四个方法 | ✅ | `DomainEventModelConvergenceGuardTest` |
| `EventData.java` 与旧 API FQN 不存在 | ✅ | 收敛守卫、源路径检查、精确旧 FQN 扫描 |
| 全 Reactor 的生产/测试/JPA/Outbox/Spring/EventBus 边界完成迁移 | ✅ | 全 Reactor 编译与回归测试 |
| 快照 `arId`、接收 `partitionKey` 冻结语义保持 | ✅ | receipt、snapshot、wire envelope 合同测试 |
| U5/U6 退役守卫保持通过 | ✅ | 27 项架构守卫组合 |
| 未修改 schema、retry finder、LOCAL_FIRST 或 receipt 激活 | ✅ | 变更范围审计、`git diff --name-only` |

## 4. 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | ---: | --- |
| `mvn -q clean install` | 全 Reactor 单测 + Testcontainers IT | 492 | ✅ 0 failures / 0 errors / 0 skipped |
| U6 收敛 + U5 退役守卫组合 | Arch/source guard | 27 | ✅ 0 failures / 0 errors / 0 skipped |
| `mvn -q -DskipTests package` | 全 Reactor 编译 | - | ✅ |
| `git diff --check` | 工作树检查 | - | ✅ |

权威全量验证使用项目 JDK 21 和默认 Maven 本地仓库，未指定其他项目的 repository：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q clean install
```

守卫组合使用：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest,U4DecisionConsistencyGuardTest,\
U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

精确旧契约扫描：

```bash
rg -n 'com\.orion\.api\.event\.data\.EventData' \
  --glob '*.java' --glob '!**/target/**' \
  --glob '!orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java'
test ! -e orion-api/src/main/java/com/orion/api/event/data/EventData.java
```

扫描无活动旧 API FQN；`DeprecatedManifestRetirementGuardTest` 中的
`com.orion.core.event.data.EventData` 是另一批历史退役契约的守卫素材，不是本切片的 `orion-api` API 引用。

## 5. TDD 证据

| 验收项 | RED | GREEN |
| --- | --- | --- |
| 新 envelope 契约存在且直接绑定 `DomainEvent` | 收敛守卫在新接口尚未创建时，`Class.forName("com.orion.api.event.data.DomainEventEnvelope")` 断言失败；失败是预期契约缺失，不是编译或环境错误。 | 同一守卫命令通过，接口可加载、类型变量边界和四个方法均符合断言。 |
| 全链路从 `EventData` 迁移到 `DomainEventEnvelope` | 删除旧契约前保留迁移桥接；逐模块迁移后，未迁移 fixture 的编译失败暴露剩余边界，补齐后聚焦测试通过。 | 全 Reactor `492 / 0 / 0 / 0`，且旧 API 文件/FQN 扫描为空。 |

## 6. 设计取舍与偏差

- `getArId()` 保持抽象方法，不使用 default 委托 payload，避免快照冻结值被静默绕过。
- `ReceivedEventEnvelope#getArId()` 返回 `partitionKey`，保持接收侧冻结值与发送侧分区规划的一致性。
- 本切片只做命名/API 收敛，不把 `DomainEventDataSnapshot`、`GenericDomainEventData` 改名，也不抽取
  `ReceivedEventEnvelope` 与 `PublishedEventEnvelope` 的 transport 基类；这些结构调整留给后续独立切片。
- `GenericDomainEventData` 保留在 `orion-jpa`，因为 `fromRecord` 的版本升级与反序列化入口仍属于 JPA 读取边界。

## 7. 已知遗留与后续切片

1. `DomainEventDataSnapshot`、`GenericDomainEventData` 的类名历史包袱及 transport envelope 基类抽取，登记为后续独立重构，不阻塞本切片。
2. U6-S3/S4 保留给 `LOCAL_FIRST` 双腿 receipt、安全开闸、统一注册面和 `origin_consumer_id` 激活。
3. Mockito/Byte Buddy 自附加、Testcontainers reuse 未开启、Flyway 对 MySQL 8.4 的版本提示属于环境/工具提示，未形成测试失败。

## Refs

- 设计：[2026-08-06-u6-domain-event-envelope-convergence-design.md](../../../../docs/superpowers/specs/2026-08-06-u6-domain-event-envelope-convergence-design.md)
- 实施计划：[2026-08-06-u6-domain-event-envelope-convergence.md](../../../../docs/superpowers/plans/2026-08-06-u6-domain-event-envelope-convergence.md)
- 前置：[2x-u6-domain-event-model-convergence.md](./2x-u6-domain-event-model-convergence.md)
- 前置：[2x-u6-outbox-contract-convergence.md](./2x-u6-outbox-contract-convergence.md)
