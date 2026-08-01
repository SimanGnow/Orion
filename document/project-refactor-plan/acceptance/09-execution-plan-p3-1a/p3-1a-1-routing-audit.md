# P3-1a-1 前置路由审计 + 特征化测试（钉死合并前分类）

> 分支：`refactor/p3-1a-type-hierarchy-merge` · 状态：✅ 已验收（sibling 态绿线基线成立）
> 计划章节：[`../09-execution-plan-p3-1a.md`](../../09-execution-plan-p3-1a.md) §P3-1a-1
> 裁决基线：[`../adr/0004-event-type-hierarchy-merge.md`](../../adr/0004-event-type-hierarchy-merge.md)（Accepted，2026-06-28）
> 上游审计：[`../09-execution-plan-p3-1a.md`](../../09-execution-plan-p3-1a.md) §2.2（6 处类型敏感站点）+ §2.3（4 处包装路由）
> 性质：**不改产品码** —— 纯特征化测试 + 审计记录，作为 P3-1a-2 合并的绿线判据

## 任务摘要

在 P3-1a-2 类型合并之前，为 §2.2 的 **6 处类型敏感站点** + §2.3 的 **4 处 `...EventData` 包装路由**（共 10 处）补**特征化测试**（characterization tests），钉死「当前（sibling 态）的分类行为」。审计落本文档，含「合并后预期分类表」——明确需改 2 处（#1 排除集成、#6 fail-fast 禁止）、其余 8 处应行为不变。P3-1a-2 合并后，特征化测试中以 `DomainEvent.class.isAssignableFrom(IntegrationEvent子类)` 为断言的两条用例将转红，触发 N1 收口改动；其余维持绿线即证「行为不变」裁决成立。

> **关键钉死**：sibling 态下 `api.IntegrationEvent NOT IS-A api.DomainEvent`（站点 #1/#6 的破坏判据）。合并后此关系变 `true`，是 N1 投影误分类 + #6 handler 链新合法泛型的共同根因。

## 实现摘要

**0 行产品码改动**。仅新增 2 个特征化测试类（`orion-integration-test` 测试源）+ 本审计文档。

| 文件 | 变更 |
| --- | --- |
| `orion-integration-test/.../it/event/DomainProjectionRegistrarClassificationTest.java`（新） | 站点 #1 特征化测试 · 5 用例钉死 `DomainProjectionRegistrar:49` 的 sibling-态分类 |
| `orion-integration-test/.../it/event/EventTypeRoutingCharacterizationTest.java`（新） | 站点 #2/#3/#4/#5 + 4 包装路由特征化测试 · 4 个 `@Nested` 类共 10 用例 |
| `doc/project-refactor-plan/acceptance/09-execution-plan-p3-1a/p3-1a-1-routing-audit.md`（新） | 本审计文档 · 含合并后预期分类表 + handler 边界裁决依据 |

## 站点审计与合并后预期分类表

### 站点审计基线（来自 [09-P3-1a §2.2/§2.3](../../09-execution-plan-p3-1a.md) + 2026-06-26 代码复核）

| # | 站点 | 当前判定（sibling 态） | 合并后预期 | 处置 |
| --- | --- | --- | --- | --- |
| **1** | `orion-spring/.../event/domain/DomainProjectionRegistrar.java:49` | `DomainEvent.class.isAssignableFrom(paramType)` 决定是否注册为领域投影 handler；sibling 态下集成事件子类**不**被纳入 | **N1 误分类**：集成事件 IS-A DomainEvent → 被误纳入领域投影 | **P3-1a-2 改**：集成事件优先排除 `&& !IntegrationEvent.class.isAssignableFrom(paramType)` |
| **2** | `orion-spring/.../event/integration/TopicRegistry.java:135` | `core.IntegrationEvent.class.isAssignableFrom(clazz)` 决定能否写 `topicToClass` 映射 | 判的是 **core** 层级（非 api），合并 api 层级不改 core 继承 → **行为不变** | **不改**（审计确认） |
| **3** | `TopicRegistry.java:175` | 同 #2（`registerTopicClass()`） | 同 #2 → **行为不变** | **不改** |
| **4** | `TopicRegistry.java:233` | `instance instanceof api.IntegrationEvent` → 取 `getTopic()` | 集成事件仍 IS-A IntegrationEvent，判定不变 → **行为不变** | **不改** |
| **5** | `orion-event-bus-redis/.../RedisEventBus.java:122/141` | `api.IntegrationEvent.class.isAssignableFrom(payloadClass)` 决定走 resolver | 集成事件仍匹配 IntegrationEvent；领域事件不匹配 → **行为不变** | **不改**（发布模型不动） |
| **6** | `orion-spring-boot-starter-core/.../CoreEventConfig.java:105/133`（`EventHandlerRegistrar`）经 `EventHandlerInvoker.registerHandler` + `DomainEventHandlerTypeResolver` | `List<DomainEventHandler<?>>` 全量注册进 domain invoker；sibling 态下 `DomainEventHandler<集成事件子类型>` **编译期不可写**（泛型上界 `E extends DomainEvent` 拒绝 IntegrationEvent 子类型） | **新破坏**：合并后泛型上界接纳集成事件子类型 → `DomainEventHandler<集成事件>` 成合法泛型并被静默注册 | **P3-1a-2 改**：注册期 fail-fast + ArchUnit 守卫（裁决 §8 #9） |
| **包装 ×4** | `OutboxEvent:138` / `CompensationExecutor:118` / `EventPublisherListener:78` / `AsyncEventProcessingStrategy:64` | 均路由于 `DomainEventData` / `IntegrationEventData` **包装类型**（包装类 sibling） | 包装类型 sibling 维持 → **零改动** | **不改** |

**汇总**：6 处类型敏感站点 + 4 处包装路由 = **10 处**审计完成。**需改 2 处**（#1 投影排除、#6 handler 守卫），**不改 8 处**（#2~#5 + 4 包装路由）。

### #6 handler 链边界裁决依据（[ADR-0004 §2.6](../../adr/0004-event-type-hierarchy-merge.md) / [09-P3-1a §8 #9](../../09-execution-plan-p3-1a.md)）

**sibling 态基线**：`DomainEventHandler<E extends DomainEvent>`（[`DomainEventHandler.java`](../../../../orion-event-core/src/main/java/com/orion/event/core/domain/DomainEventHandler.java)）的泛型上界 `E extends DomainEvent` 在 sibling 态下**拒绝** `IntegrationEvent` 子类型——`DomainEventHandler<SomeIntegrationEvent>` 编译期不可写，无需任何运行期守卫。

**合并后风险**：类型合并使 `IntegrationEvent IS-A DomainEvent`（api 层级），泛型上界接纳集成事件子类型 → `DomainEventHandler<SomeIntegrationEvent>` 成合法泛型 → 被 `EventHandlerRegistrar`（[`CoreEventConfig.java:105/133`](../../../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java)，`List<DomainEventHandler<?>>` 注入 → `eventHandlerInvoker::registerHandler`）**自动注册进 domain `EventHandlerInvoker`**。

**裁决**：**P3-3 单总线前禁止** `DomainEventHandler<集成事件子类型>`。理由：「集成事件经领域 handler 链处理」是 P3-3 单一 `EventBus.publish(E)` + 统一 handler 入口的语义，不应作为类型合并的**静默副作用**提前泄漏（当前集成事件经 `IntegrationEventData` 走 `IntegrationEventHandlerInvoker`，domain 链注册此类 handler 要么是死注册、要么 P3-3 后行为突变——两者都是 footgun）。**集成事件 handler 维持 `IntegrationHandler`**。

**P3-1a-1 落地口径**（本步骤）：sibling 态下「`DomainEventHandler<集成事件>` 不可写」是编译期事实，**无需运行期测试**即可钉死。本步骤在审计文档（本文）记录此基线；**负向用例骨架**（验证注册期抛错）**待 P3-1a-2 启用**——P3-1a-2 合并后该泛型变合法，须由 fail-fast 拒绝。

## 特征化测试用例与站点覆盖

### `DomainProjectionRegistrarClassificationTest`（站点 #1 · 5 用例）

| # | 用例 | 断言 | 合并后预期 |
| --- | --- | --- | --- |
| ① | `domainEventSubclassIsAssignableFromDomainEvent` | `DomainEvent.class.isAssignableFrom(OrderCreatedEvent.class)` == `true` | 维持 `true`（领域事件子类注册为领域投影，不变） |
| ② | `integrationEventSubclassIsNotAssignableFromDomainEventInSiblingState` | `DomainEvent.class.isAssignableFrom(PublishedDistributedEvent.class)` == `false`（**关键钉死**） | **转红**（合并后变 `true` → N1 误分类）→ P3-1a-2 加排除后回归 `false`（断言相应更新） |
| ③ | `siblingStateIntegrationEventIsNotDomainEvent` | `DomainEvent.class.isAssignableFrom(IntegrationEvent.class)` == `false`（接口级钉死） | **转红**（合并后变 `true`）→ P3-1a-2 后断言改为 `true`（接口层级已合并） |
| ④ | `integrationEventSubclassIsAssignableFromIntegrationEvent` | `IntegrationEvent.class.isAssignableFrom(PublishedDistributedEvent.class)` == `true` | 维持 `true`（站点 #4/#5 判定不变） |
| ⑤ | `domainEventSubclassIsNotIntegrationEvent` | `IntegrationEvent.class.isAssignableFrom(OrderCreatedEvent.class)` == `false` | 维持 `false`（领域事件不发 Redis stream，发布模型不动） |

### `EventTypeRoutingCharacterizationTest`（站点 #2/#3/#4/#5 + 4 包装路由 · 10 用例）

| 嵌套类 | 用例 | 站点 | 合并后预期 |
| --- | --- | --- | --- |
| `TopicRegistryCoreIntegrationEventCheck` | ① `coreIntegrationEventSubclassMatchesCoreCheck`：`core.IntegrationEvent.class.isAssignableFrom(PublishedDistributedEvent.class)` == `true` | #2/#3 | 维持 `true`（判 core 层级，合并 api 不改 core 继承） |
| | ② `apiIntegrationEventInterfaceNotMatchCoreCheck`：`core.IntegrationEvent.class.isAssignableFrom(api.IntegrationEvent.class)` == `false` | #2/#3 | 维持 `false`（api 接口不是 core 子类型，core sibling 维持） |
| | ③ `domainEventSubclassNotMatchCoreCheck`：`core.IntegrationEvent.class.isAssignableFrom(OrderCreatedEvent.class)` == `false` | #2/#3 | 维持 `false`（领域事件非集成事件） |
| `TopicRegistryInstanceofApiIntegrationEvent` | ① `integrationEventInstanceMatchesApiCheck`：`instance instanceof api.IntegrationEvent` == `true` | #4 | 维持 `true`（集成事件仍 IS-A IntegrationEvent） |
| | ② `domainEventInstanceNotMatchApiCheck`：`OrderCreatedEvent 实例 instanceof api.IntegrationEvent` == `false` | #4 | 维持 `false`（领域事件不取 `getTopic()`） |
| `RedisEventBusApiIntegrationEventCheck` | ① `integrationEventPayloadMatchesApiCheck`：`api.IntegrationEvent.class.isAssignableFrom(PublishedDistributedEvent.class)` == `true` | #5 | 维持 `true`（集成事件走 resolver） |
| | ② `domainEventPayloadNotMatchApiCheck`：`api.IntegrationEvent.class.isAssignableFrom(OrderCreatedEvent.class)` == `false` | #5 | 维持 `false`（领域事件不进 Redis bus resolver 分支） |
| `EventDataWrapperRouting` | ① `domainEventDataNotAssignableFromIntegrationEventData`：`IntegrationEventData.class.isAssignableFrom(DomainEventData.class)` == `false` | 包装 ×4 | 维持 `false`（包装类型 sibling，合并 api 事件层级不改包装层级） |
| | ② `integrationEventDataNotAssignableFromDomainEventData`：`DomainEventData.class.isAssignableFrom(IntegrationEventData.class)` == `false` | 包装 ×4 | 维持 `false`（反向亦不成立） |
| | ③ `wrapperRoutingSitesClassificationSnapshot`：两个 `isAssignableFrom` 均 `false`（互斥快照） | 包装 ×4 | 维持互斥（4 处包装路由零改动） |

### 测试 fixture（既有样本，零新增产品码）

| Fixture | 类型 | 来源 | 用途 |
| --- | --- | --- | --- |
| `OrderCreatedEvent` | `core.DomainEvent` 子类（领域事件） | `orion-example/example-domain/.../event/OrderCreatedEvent.java` | 站点 #1①⑤、#2③、#4②、#5② 的「领域事件样本」 |
| `PublishedDistributedEvent` | `core.IntegrationEvent` 子类（`@Published(DISTRIBUTED, topic="order.published")`） | `orion-integration-test/.../event/PublishedDistributedEvent.java` | 站点 #1②④、#2①、#4①、#5① 的「集成事件样本」 |
| `api.IntegrationEvent`（接口本身） | api 契约 | `orion-api/.../event/IntegrationEvent.java` | 站点 #1③、#2② 的「api 层级反射样本」 |
| `DomainEventData` / `IntegrationEventData`（接口本身） | api 包装契约 | `orion-api/.../event/data/*.java` | 4 包装路由站点的「包装类型反射样本」 |

## 合并后预期分类表（P3-1a-2 绿线判据）

| 站点 | sibling 态分类（本步骤钉死） | 合并后预期分类 | P3-1a-2 动作 | 特征化测试断言更新 |
| --- | --- | --- | --- | --- |
| **#1** `DomainProjectionRegistrar:49` | `DomainEvent.class.isAssignableFrom(集成事件子类)` = `false` → 集成事件**不**进领域投影 | `false`（**N1 收口后**维持不进） | 加 `&& !IntegrationEvent.class.isAssignableFrom(paramType)` | 用例②断言由 `false`（sibling 态）转 N1 回归用例：合并后**未加排除**时 `true`（红，证 N1 存在），**加排除**后回归 `false`（绿） |
| **#1** 接口层级 | `DomainEvent.class.isAssignableFrom(api.IntegrationEvent)` = `false` | `true`（api 层级已合并） | —— | 用例③断言由 `false` 改为 `true`（接口层级合并生效） |
| **#2** `TopicRegistry:135` | `core.IntegrationEvent.class.isAssignableFrom(api.IntegrationEvent)` = `false` | `false`（core sibling 维持） | 不改 | 用例②维持 `false` |
| **#3** `TopicRegistry:175` | 同 #2 | 同 #2 | 不改 | 同 #2 |
| **#4** `TopicRegistry:233` | `instance instanceof api.IntegrationEvent` = `true`（集成事件）/ `false`（领域事件） | 同 sibling 态 | 不改 | 用例①②维持 |
| **#5** `RedisEventBus:122/141` | `api.IntegrationEvent.class.isAssignableFrom(集成事件子类)` = `true` / `false`（领域事件） | 同 sibling 态 | 不改 | 用例①②维持 |
| **#6** `EventHandlerRegistrar` | `DomainEventHandler<集成事件>` **编译期不可写**（泛型上界拒绝） | **合法泛型，须 fail-fast 拒绝** | 注册期 fail-fast + ArchUnit 守卫 | **负向用例骨架启用**：注册 `DomainEventHandler<集成事件>` → 期 `IllegalStateException`（注册期）+ ArchUnit 构建期拒绝 |
| **包装 ×4** | `DomainEventData` / `IntegrationEventData` 互斥 sibling | 同 sibling 态 | 不改 | 用例①②③维持 |

> **绿线判据**：P3-1a-2 合并 + 收口后，特征化测试按上表「合并后预期分类」断言全绿即证裁决成立——#1 N1 收口 + 接口层级合并 + #6 fail-fast + #2~#5 + 4 包装路由行为不变。

## 验收清单（来自 [09-P3-1a §P3-1a-1](../../09-execution-plan-p3-1a.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① 6 处站点（#6 记为「sibling 态不可写、合并后禁止」）+ 4 处包装路由的 sibling-态分类被测试/审计钉死 | ✅ | `DomainProjectionRegistrarClassificationTest`（5 用例）覆盖 #1；`EventTypeRoutingCharacterizationTest`（10 用例）覆盖 #2/#3/#4/#5 + 4 包装路由；#6 sibling 态基线 = 「泛型上界编译期拒绝」记录于本文「#6 handler 链边界裁决依据」段（无需运行期测试，编译期事实） |
| ② 审计文档列出「合并后预期分类表」，明确需改 2 处（#1 排除集成、#6 fail-fast 禁止）、其余应行为不变 | ✅ | 见本文「合并后预期分类表」段——10 处逐条列出 sibling 态分类 / 合并后预期 / P3-1a-2 动作 / 测试断言更新 |
| ③ 特征化测试**当前**（sibling 态）全绿，作为 P3-1a-2 的回归基线 | ✅ | `mvn -pl orion-integration-test -am test -Dtest='DomainProjectionRegistrarClassificationTest,EventTypeRoutingCharacterizationTest' -Dsurefire.failIfNoSpecifiedTests=false` 全绿（`-am` 让上游模块继承 `-Dtest`，须加 `-Dsurefire.failIfNoSpecifiedTests=false` 避免 orion-api 等无匹配测试模块报错；见「测试结果」段） |
| ④ 并入既有 IT 套件不引入 flaky | ✅ | 两个测试类均为**纯反射判定**（`Class.isAssignableFrom` / `instanceof`），无 Spring 上下文、无 Testcontainers、无 IO——零 flaky 因素 |

## 测试结果

| 测试套件 | 类型 | 用例数 | 状态 |
| --- | --- | --- | --- |
| `DomainProjectionRegistrarClassificationTest`（站点 #1 特征化） | JUnit5 反射单测 | 5 | ✅ |
| `EventTypeRoutingCharacterizationTest`（站点 #2/#3/#4/#5 + 4 包装路由特征化） | JUnit5 反射单测 | 10 | ✅ |

两个测试类**纯逻辑反射**（`Class.isAssignableFrom` / `instanceof` / `getDeclaredConstructor().newInstance()`），无 Spring 上下文 / 无 Testcontainers / 无 IO —— `mvn -pl orion-integration-test test -Dtest='...'` 连跑 5 次，每次 `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，零 flaky（与 `PublishedEventContractRulesTest` 同类形态，参考 [P3-2b 测试结果](../09-execution-plan-p3/p3-2b-contract-validation.md#测试结果)）。

## 已知遗留 / 后续

1. **#6 负向用例骨架**：sibling 态下 `DomainEventHandler<集成事件>` 编译期不可写，无法构造违例样本。P3-1a-2 合并后该泛型变合法，须启用负向用例——验证 `EventHandlerInvoker.registerHandler` / `DomainEventHandlerTypeResolver` 注册期 fail-fast + ArchUnit 守卫。**触发**：P3-1a-2。
2. **#1 N1 回归用例**：sibling 态下集成事件本就不进领域投影（用例②断言 `false`），无需专项回归。P3-1a-2 合并后用例②断言先转红（证 N1 存在），加排除后回归 `false`（证 N1 收口）。**触发**：P3-1a-2。
3. **运行时站点行为回归**：本步骤特征化测试只覆盖**类型分类判定**（`isAssignableFrom` / `instanceof`）。运行时全链路行为（`DomainProjectionRegistrar` 实际注册 / `TopicRegistry` 实际写映射 / `RedisEventBus` 实际走 resolver）由 P3-1a-3 全链路回归 IT 复用既有 `RedisStreamFidelityIT` / `PublishedTopicPublishIT` 等覆盖。**触发**：P3-1a-3。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 用现有 example/IT 的领域事件 + 集成事件作样本 | `OrderCreatedEvent`（example-domain）+ `PublishedDistributedEvent`（IT 测试源）+ `api.IntegrationEvent` 接口本身 + `DomainEventData`/`IntegrationEventData` 接口本身 | 与计划一致——零新增产品码 fixture，全部复用既有样本 |
| #6 备一个**仅在合并分支启用**的负向用例骨架 | sibling 态下不可写（编译期事实），骨架推迟到 P3-1a-2 | sibling 态下 `DomainEventHandler<集成事件>` 编译失败，无法构造违例样本——P3-1a-1 仅在审计文档记录此基线，骨架由 P3-1a-2 合并后启用 |
| 6 处站点 + 4 处包装路由的特征化测试 | 2 个测试类共 15 用例覆盖 10 处站点 | 站点 #2/#3 同判定（`core.IntegrationEvent.class.isAssignableFrom`）合并为一组；4 包装路由站点同判定（包装类型 sibling）合并为一组——避免冗余 |

## Refs

- 上游裁决：[ADR-0004](../../adr/0004-event-type-hierarchy-merge.md) §2.1（合并边界）/ §2.4（路由收口 2 处）/ §2.6（handler 链边界）
- 上游审计：[09-P3-1a §2.2](../../09-execution-plan-p3-1a.md)（6 处类型敏感站点）/ §2.3（4 处包装路由）
- 受控步骤定性：[09-P3 §7.1](../../09-execution-plan-p3.md) / §8 #12（前置审计义务）
- 测试样本来源：[P3-2b](../09-execution-plan-p3/p3-2b-contract-validation.md)（`PublishedEventContractRulesTest` 反射范式参考）/ [P3-1b](../09-execution-plan-p3/p3-1b-topic-resolver-publish-path.md)（`PublishedDistributedEvent` fixture 引入）/ `orion-example/example-domain`（`OrderCreatedEvent`）
- 后续任务：[P3-1a-2](../../09-execution-plan-p3-1a.md)（类型合并 + 路由收口 + handler 守卫）/ [P3-1a-3](../../09-execution-plan-p3-1a.md)（converter 降级 + 全链路回归）
