# P3-1a-2 类型合并 + N1 收口 + handler 链 fail-fast + ArchUnit

> 分支：`refactor/p3-1a-type-hierarchy-merge` · 状态：✅ 已验收（review 已 followup ×2）
> 计划章节：[`../09-execution-plan-p3-1a.md`](../../09-execution-plan-p3-1a.md) §P3-1a-2
> 裁决基线：[`../adr/0004-event-type-hierarchy-merge.md`](../../adr/0004-event-type-hierarchy-merge.md) §2.1（合并边界）/ §2.2（签名口径）/ §2.4（路由收口 2 处）/ §2.6（handler 链边界）
> 前置：[P3-1a-0](./p3-1a-0-adr-0004-type-hierarchy-merge.md)（ADR-0004 Accepted）+ [P3-1a-1](./p3-1a-1-routing-audit.md)（前置路由审计 + 特征化测试）
> 性质：**受控半破坏类型合并** —— P3 链路第一个非 additive 步骤

## 任务摘要

将 `api.event.IntegrationEvent` 从 `api.event.Event` 的 sibling 收敛为 `api.event.DomainEvent` 的子接口（`extends DomainEvent`），为阶段三「单一 `EventBus.publish(E)` 入口」铺路。**只合 api 接口层级、不合 core 抽象基类**（`core.event.integration.IntegrationEvent` 仍非 `core.event.DomainEvent` 子类）。合并带来两类路由破坏，按 ADR-0004 §2.4/§2.6 收口：
- **N1 投影误分类**（站点 #1）：`DomainProjectionRegistrar` 加 `IntegrationEvent.class.isAssignableFrom(paramType)` 优先排除，维持「领域投影仅注册领域事件」语义。
- **#6 handler 链新合法泛型**（`DomainEventHandler<集成事件>`）：`EventHandlerInvoker.registerHandler` 注册期 fail-fast + ArchUnit 构建期守卫，P3-3 单总线前禁止「集成事件走领域 handler 链」。

编译破坏由 `default getArId(){return null;}` / `default getVersion(){return null;}` 兜底（null=非聚合集成事件），外部直接实现者无需改动。`schemaVersion()` 不上提、维持 `@RegisteredEvent` 锚点（ADR-0004 §2.2 裁决）。

## 实现摘要

主 commit：`04e63c1 feat(event): P3-1a-2 类型合并 + N1 收口 + handler 链 fail-fast + ArchUnit`
review followup commits：`cb21a38 fix(arch): P3-1a-2 review followup — ArchUnit 递归解析 + 命令可复现 + 措辞修正`；`6b5b273 docs: P3-1a-2 review followup #2 — 同步 ⑨ 行用例数 24→27`

### 1. api 接口层级合并（`orion-api`）

| 文件 | 变更 |
| --- | --- |
| [`orion-api/.../event/IntegrationEvent.java`](../../../orion-api/src/main/java/com/orion/api/event/IntegrationEvent.java) | `extends Event` → `extends DomainEvent`；新增 `default String getArId(){return null;}` + `default Long getVersion(){return null;}`（null=非聚合集成事件）；类注释补 P3-1a-2 合并边界 + 编译破坏缓解说明 |

### 2. N1 投影误分类收口（站点 #1，`orion-spring`）

| 文件 | 变更 |
| --- | --- |
| [`orion-spring/.../event/domain/DomainProjectionRegistrar.java`](../../../orion-spring/src/main/java/com/orion/spring/event/domain/DomainProjectionRegistrar.java) | `:55-58` 在 `DomainEvent.class.isAssignableFrom(paramType)` 判定后加 `if (IntegrationEvent.class.isAssignableFrom(paramType)) continue;` 优先排除集成事件；类注释补 N1 收口说明 + `import com.orion.api.event.IntegrationEvent` |

### 3. handler 链注册期 fail-fast（站点 #6，`orion-event-core`）

| 文件 | 变更 |
| --- | --- |
| [`orion-event-core/.../domain/EventHandlerInvoker.java`](../../../orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java) | `registerHandler(Class<?>, DomainEventHandler<?>)` 汇聚点加 `IntegrationEvent.class.isAssignableFrom(eventType)` 检查，命中抛 `IllegalStateException`（含裁决引用 ADR-0004 §2.6 / 09-P3-1a §8 #9）；类注释补 §2.6 守卫说明 + `import com.orion.api.event.IntegrationEvent`。覆盖所有注册路径（`registerHandler(DomainEventHandler<?>)` resolver 路径 + `DomainProjectionRegistrar` 显式 eventType 路径） |

### 4. ArchUnit 构建期守卫（站点 #6，`orion-integration-test`）

| 文件 | 变更 |
| --- | --- |
| [`orion-integration-test/.../arch/DomainEventHandlerTypeGuardTest.java`](../../../orion-integration-test/src/test/java/com/orion/it/arch/DomainEventHandlerTypeGuardTest.java)（新，183 行） | 3 用例：① 本仓 production code 零违例（基线，`IMPORTER.importPackages("com.orion..")` + `DO_NOT_INCLUDE_TESTS`）；② 合成违例 fixture（`DomainEventHandler<ViolatingIntegrationEvent>`）应被规则拒绝；③ 合成合规 fixture（`DomainEventHandler<CompliantDomainEvent>`）应通过。规则实现用 Java 反射读 `Class.getGenericInterfaces()` 的实际类型参数（避开 ArchUnit 泛型 API 版本差异），检查类型参数是否 IS-A `IntegrationEvent` |

### 5. 特征化测试断言更新 + N1 回归 + #6 负向（`orion-integration-test`）

| 文件 | 变更 |
| --- | --- |
| [`orion-integration-test/.../event/DomainProjectionRegistrarClassificationTest.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/DomainProjectionRegistrarClassificationTest.java) | 断言由 sibling 态更新为合并后预期分类：② `DomainEvent.class.isAssignableFrom(PublishedDistributedEvent.class)` 由 `false` 改 `true`（接口层级合并生效）；③ `DomainEvent.class.isAssignableFrom(IntegrationEvent.class)` 由 `false` 改 `true`（api 接口层级已合并）；①④⑤ 不变。类注释从「sibling 态钉死」改为「合并后分类基线」 |
| [`orion-integration-test/.../event/DomainProjectionRegistrarMergeRegressionTest.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/DomainProjectionRegistrarMergeRegressionTest.java)（新，204 行） | 6 用例：N1 回归 3 用例（① `afterSingletonsInstantiated()` 不抛证排除生效；② `on(OrderCreatedEvent)` 被注册触发计数；③ `on(PublishedDistributedEvent)` 不被注册，发集成事件不触发）+ #6 负向 3 用例（④ `registerHandler(IntegrationEvent子类型, ...)` 抛 `IllegalStateException`；⑤ `registerHandler(DomainEventHandler<IntegrationEvent子类型>)` resolver 路径抛；⑥ 正向基线 `registerHandler(DomainEvent子类型, ...)` 正常注册）。合成 `@ProjectionProcess` bean 含 `on(OrderCreatedEvent)` + `on(PublishedDistributedEvent)` 两方法，用 `StaticApplicationContext` 装配 |

## 验收清单（来自 [09-P3-1a §P3-1a-2](../../09-execution-plan-p3-1a.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① `IntegrationEvent IS-A DomainEvent` 编译通过 + 外部直接实现者样例仍能编译 | ✅ | `mvn -pl orion-api compile` 通过；全 reactor `mvn -DskipTests install` 通过（含 `orion-core` 抽象基类 sibling 维持）；`DomainEventHandlerTypeGuardTest.ViolatingIntegrationEvent implements IntegrationEvent` 编译通过（合并后 `getArId()/getVersion()` 有 default，仅需实现 `getTopic()/getId()/getRaisedAt()`） |
| ② `DomainProjectionRegistrar` 合并后集成事件不被注册为领域投影（N1 回归用例） | ✅ | `DomainProjectionRegistrarMergeRegressionTest.N1-②/③`：合成 `@ProjectionProcess` bean 的 `on(OrderCreatedEvent)` 被注册触发计数，`on(PublishedDistributedEvent)` 不被注册（发集成事件不触发） |
| ③ `DomainEventHandler<集成事件子类型>` 注册期 fail-fast + ArchUnit 构建期拒绝 | ✅ | 注册期：`DomainProjectionRegistrarMergeRegressionTest.#6-④/⑤`（显式 eventType 路径 + resolver 路径均抛 `IllegalStateException`）；ArchUnit：`DomainEventHandlerTypeGuardTest.①`（本仓 production 零违例）+ `②`（合成违例 fixture 被规则拒绝） |
| ④ P3-1a-1 的 6 站点特征化测试合并后维持预期分类 | ✅ | `DomainProjectionRegistrarClassificationTest` 5 用例（② ③ 由 `false` 改 `true` 证接口层级合并生效，①④⑤ 不变）+ `EventTypeRoutingCharacterizationTest` 10 用例（#2~#5 + 4 包装路由全绿，证行为不变裁决成立） |
| ⑤ core 抽象基类维持 sibling | ✅ | 全 reactor `mvn -DskipTests install` 通过——`core.event.integration.IntegrationEvent` 仍非 `core.event.DomainEvent` 子类（`orion-core` 编译通过即证）；`EventTypeRoutingCharacterizationTest.TopicRegistryCoreIntegrationEventCheck.②`：`core.IntegrationEvent.class.isAssignableFrom(api.IntegrationEvent.class)` == `false`（core sibling 维持） |
| ⑥ 集成事件 `getArId()==null` 时 `partitionKey` 回退 `event_id` | ✅ | **单测**：`MetadataResolver.resolve(Class, String arId, String eventId)` 的 `partitionKey` 口径 = `arId != null && !blank ? arId : eventId`——`arId` 是**外部传入**参数（非 `event.getArId()`），合并后 `IntegrationEvent.getArId()` default 返回 null 不影响 `MetadataResolver`；`MetadataResolverTest.partitionKeyFallsBackToEventId` 10 用例全绿证口径不变。**IT 回归**：`PublishedTopicPublishIT`（2 用例，集成事件 standalone redis 发布）+ `OutboxStateMachineIT`（4 用例，outbox 链路 partitionKey 派生）全绿——证集成事件发布链路 + outbox partitionKey 派生不破坏 |
| ⑦ 发布模型行为不变 | ✅ | **单测**（发布模型回归）：`MetadataResolverTest` 10 + `TopicResolverTest` 11 + `EventTypeRegistryTest` 16 + `EventUpgradeChainTest` 6 + `GsonEventJsonCodecTest` 9 + `IntegrationEventDeserializerCodecTest` 2 全绿——`@Published` 解析 / topic 推断 / partitionKey 派生 / schemaVersion 锚点 / 升级链 / 序列化均不变。**IT 回归**（双总线 + AFTER_COMMIT）：`PublishedTopicPublishIT`（2，集成事件 Redis stream 发布）+ `RedisStreamFidelityIT`（2，双总线 Redis Stream 端到端 typed handler 派发）+ `RedisStreamRecoveryIT`（8，PEL 恢复）+ `RedisVersionedUpgradeIT`（4，版本化 envelope）+ `OutboxStateMachineIT`（4，outbox AFTER_COMMIT 状态机）+ `OutboxConcurrencyIT`（5，并发 claim）全绿——证双总线 + AFTER_COMMIT 发布模型行为不变 |
| ⑧ `orion-api` 纯度 + P1-1/P1-9 ArchUnit/enforcer 全绿 | ✅ | 可复现命令：`mvn -pl orion-integration-test test -Dtest='CoreModulesBoundaryTest,DomainEventHandlerTypeGuardTest,EventTypeShimCompatTest,ExampleModulesBoundaryTest,InfrastructureSplitBoundaryTest,MavenReactorCycleTest,ModuleBoundaryTest,OrionApiBoundaryTest,PublishedEventContractRulesTest,ShellModulesBoundaryTest,ShimInterfaceCompatTest,StarterModulesBoundaryTest' -Dsurefire.failIfNoSpecifiedTests=false` → 53 用例全绿（显式 class list 排除既有失败的 `PackageCycleTest`，见「已知遗留」#1）。含新增 `DomainEventHandlerTypeGuardTest`(6) + 既有 `CoreModulesBoundaryTest` / `ShimInterfaceCompatTest` / `PublishedEventContractRulesTest` 等 |
| ⑨ P0-9 + P2-9 套件全绿 | ✅ | **扣除已登记既有失败后的回归子集通过**。**P0-9 套件**（outbox + redis IT + ArchUnit）：`OutboxStateMachineIT`(4) + `OutboxConcurrencyIT`(5) + `OutboxLeaseRecoveryIT`(4) + `OutboxSchedulerDiscoveryIT`(2) + `OutboxStartupAutoConfigIT`(1) + `RedisStreamRecoveryIT`(8) + `RedisStreamFidelityIT`(2) + `RedisVersionedUpgradeIT`(4) + ArchUnit 53 用例（排除 `PackageCycleTest` 既有失败）全绿。**P2-9 套件**：`RedisReplayIdempotencyIT`(2) + `OutboxConcurrencyIT`(5，与 P0-9 共用）全绿。**既有失败（非本任务引入，已登记跨任务通用遗留）**：`PackageCycleTest`（#8，包循环 core→outbox→spring→core，base 上即红）+ `EventUpgradeIT`(5)（#9，`PublishedEventContractValidator` 被 `MetadataResolverTest` 合成 fixture 污染，`git stash` 切 base commit `0e58e68` 同样 5 errors）。按 Orion 流程 §10 完成判定，既有失败不阻塞本任务；P3-1a 新增 27 用例连跑 5 次零 flaky |

## 测试结果

| 测试套件 | 类型 | 用例数 | 状态 |
| --- | --- | --- | --- |
| `DomainProjectionRegistrarClassificationTest`（站点 #1 类型分类，合并后基线） | JUnit5 反射单测 | 5 | ✅ |
| `EventTypeRoutingCharacterizationTest`（站点 #2~#5 + 4 包装路由，合并后不变） | JUnit5 反射单测 | 10 | ✅ |
| `DomainProjectionRegistrarMergeRegressionTest`（N1 回归 + #6 fail-fast 负向） | JUnit5 单测（`StaticApplicationContext`） | 6 | ✅ |
| `DomainEventHandlerTypeGuardTest`（#6 ArchUnit 构建期守卫，递归解析 + 6 用例） | JUnit5 + ArchUnit | 6 | ✅ |
| `MetadataResolverTest` + `TopicResolverTest` + `EventTypeRegistryTest` + `EventUpgradeChainTest` + `GsonEventJsonCodecTest` + `IntegrationEventDeserializerCodecTest`（发布模型回归） | JUnit5 单测 | 54 | ✅ |
| ArchUnit 套件（orion-api 纯度 + P1-1/P1-9 边界 + P3-2b 契约 + P3-1a-2 守卫，排除 `PackageCycleTest` 既有失败） | JUnit5 + ArchUnit | 53 | ✅ |
| `PackageCycleTest`（包循环 core→outbox→spring→core） | JUnit5 + ArchUnit | 1 | ❌ 既有失败（非本任务引入，跨任务遗留 #8） |

**P3-1a-2 新增 27 用例连跑 5 次**：`mvn -pl orion-integration-test test -Dtest='DomainProjectionRegistrarClassificationTest,EventTypeRoutingCharacterizationTest,DomainProjectionRegistrarMergeRegressionTest,DomainEventHandlerTypeGuardTest' -Dsurefire.failIfNoSpecifiedTests=false` × 5，每次 `Tests run: 27, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，零 flaky。

## 已知遗留

1. **`PackageCycleTest` 包循环 `core→outbox→spring→core`** — 既有失败，**非 P3-1a-2 引入**。`git stash` 切回 base commit（`0e58e68`）跑 `PackageCycleTest` 同样失败。根因：`core.outbox.DefaultWorkerIdGenerator` 依赖 `outbox.core.port`、`outbox.jpa` 依赖 `spring.event`、`spring` 依赖 `core.event` 形成循环。**触发清理**：跨任务通用遗留登记（见 `acceptance/README.md` §跨任务通用遗留 #8），P3 后续模块拆分时收口。
2. **`EventUpgradeIT` 5 用例 ApplicationContext 加载失败** — 既有失败，**非 P3-1a-2 引入**。`git stash` 切回 base commit 跑 `EventUpgradeIT` 同样 5 errors。根因：`EventUpgradeIT` 的 `@SpringBootTest(classes=TestApp, properties="orion.event.scan-packages=com.orion.it.event")` 扫描了 `com.orion.it.event` 包下所有类，包括 `MetadataResolverTest` 的合成 fixture（`DistributedNoTopicEvent` 等带 `@Published(DISTRIBUTED)` 但缺 topic/@RegisteredEvent），触发 `PublishedEventContractValidator` 启动期 fail-fast（7 项违例）。**触发清理**：跨任务通用遗留登记（见 `acceptance/README.md` §跨任务通用遗留 #9），需把 `MetadataResolverTest` 合成 fixture 迁出 `com.orion.it.event` 扫描包或加隔离配置。
3. **#6 负向用例骨架已启用** — P3-1a-1 文档登记的「sibling 态不可写、合并后启用」已落地：`DomainProjectionRegistrarMergeRegressionTest.#6-④/⑤` + `DomainEventHandlerTypeGuardTest.②`。无遗留。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `EventHandlerInvoker.registerHandler` 或 `DomainEventHandlerTypeResolver` 加 fail-fast | 落在 `EventHandlerInvoker.registerHandler(Class<?>, DomainEventHandler<?>)` 汇聚点 | 该方法是所有 handler 注册的汇聚点（`registerHandler(DomainEventHandler<?>)` resolver 路径调用本方法；`DomainProjectionRegistrar` 显式 eventType 路径也调用本方法）——统一守卫覆盖所有路径，避免漏检 |
| ArchUnit 规则可能落 `orion-test-support-core` 导出 | 落 `orion-integration-test/.../arch/` 作为本仓约束 | ADR-0004 §2.6 未要求导出给外部业务仓；外部业务仓有自己的 `IntegrationHandler`，未来需要再提取到 `orion-test-support-core` |
| ArchUnit 用 `JavaClass.getRawInterfaces()` 拿泛型参数 | 改用 Java 反射 `Class.getGenericInterfaces()` | ArchUnit 1.4.0 的 `JavaClass.getRawInterfaces()` 返回类型在不同版本有差异，编译报错；Java 反射稳定且对合成 fixture 同样有效（`JavaClass.reflect()` 拿到 `Class<?>` 后用标准反射） |
| N1 回归用例验证「`DomainProjectionRegistrar` 排除生效」 | 用 `StaticApplicationContext` + 真实 `EventHandlerInvoker` + 行为验证（计数器） | 不引入 Mockito（`orion-integration-test` 无 mockito 依赖）；用真实 invoker 验证「不抛 + 只注册领域事件」更接近生产行为；`on(IntegrationEvent)` 不被注册通过「发集成事件不触发计数」验证 |

## Refs

- 主 commit：`04e63c1 feat(event): P3-1a-2 类型合并 + N1 收口 + handler 链 fail-fast + ArchUnit`
- review followup commits：`3eac0b1 docs: P3-1a-2 验收补强 — ⑥⑦⑨ IT 回归证据`；`cb21a38 fix(arch): P3-1a-2 review followup — ArchUnit 递归解析 + 命令可复现 + 措辞修正`；`6b5b273 docs: P3-1a-2 review followup #2 — 同步 ⑨ 行用例数 24→27`
- 裁决基线：[ADR-0004](../../adr/0004-event-type-hierarchy-merge.md) §2.1（合并边界）/ §2.2（签名口径）/ §2.4（路由收口 2 处）/ §2.6（handler 链边界）
- 前置任务：[P3-1a-0](./p3-1a-0-adr-0004-type-hierarchy-merge.md)（ADR-0004 Accepted）+ [P3-1a-1](./p3-1a-1-routing-audit.md)（前置路由审计 + 特征化测试 + 合并后预期分类表）
- 计划章节：[09-P3-1a §P3-1a-2](../../09-execution-plan-p3-1a.md)
- 后续任务：P3-1a-3（`IntegrationEventConverter/Manager` `@Deprecated` + 全链路回归 IT + 套件门禁连跑 5 次零 flaky + 迁移说明）
