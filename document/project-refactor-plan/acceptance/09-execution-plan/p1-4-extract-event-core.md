# P1-4 抽出 orion-event-core + event 契约/数据接口上移 orion-api

> 分支：`refactor/p1-4-extract-event-core` · 状态：✅ 已验收（event-core 抽取部分）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-3（event-core 遗留）/ §P1-4
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §1
> 决策依据：[`../10-event-model-comparison.md`](../../10-event-model-comparison.md)

## 任务摘要

打破阻塞 `orion-event-core` 抽取的循环依赖：`EventBus`/`DomainEventBus`/`IntegrationEventBus`（原在 `orion-core`）签名引用 `DomainEventData`/`IntegrationEventData`，后者绑定 `DomainEvent`/`IntegrationEvent` —— 全在 `orion-core` → `orion-core → event-core → orion-core`。手段：把 event **契约 + 数据接口**上移 `orion-api`、总线端口抽到新建 `orion-event-core`，旧路径降级为 `@Deprecated` shim 保兼容。这是 P1-3 遗留 `orion-event-core` 的真正解锁，也是 P1-4「拆解 orion-infrastructure」的前置。

## 实现摘要

主 commit：`1ed4abc` feat(core): P1-4 抽出 orion-event-core + event 契约/数据接口上移 orion-api

### (A) event 契约接口/抽象类拆分（orion-api）

| 文件 | 变更 |
| --- | --- |
| `orion-api/.../api/event/DomainEvent.java` | 新建——纯接口 `extends Event {getArId,getVersion}`（抽象类的超型，复刻 `api.domain.AggregateRoot` 先例）|
| `orion-api/.../api/event/IntegrationEvent.java` | 新建——纯接口 `extends Event {getTopic}`（**保持 sibling，不合并父子**，合并留 P2）|
| `orion-core/.../event/DomainEvent.java` | 抽象类原地，`implements` → `com.orion.api.event.DomainEvent, Event`（~31 个事件子类零改动）|
| `orion-core/.../event/integration/IntegrationEvent.java` | 同上，`implements com.orion.api.event.IntegrationEvent, Event` |

### (B) event 数据接口上移 + dual-extends shim

| 文件 | 变更 |
| --- | --- |
| `orion-api/.../api/event/data/{EventData,DomainEventData,IntegrationEventData}.java` | 新建——数据包装契约（canonical）|
| `orion-core/.../event/data/EventData.java` | 改 `@Deprecated extends api.EventData` |
| `orion-core/.../event/data/DomainEventData.java` | 改 `@Deprecated extends api.DomainEventData<T>, EventData<T>`（**dual-extends 保住 `<: core.EventData` 旧层级**）|
| `orion-core/.../event/data/IntegrationEventData.java` | 同上 dual-extends |

### (C) orion-event-core 新建 + 总线端口

| 文件 | 变更 |
| --- | --- |
| `orion-event-core/pom.xml` | 新建——仅依赖 orion-api + slf4j + lombok + maven-enforcer 白名单（镜像 orion-lock-core）|
| `com.orion.event.bus.{EventBus,DomainEventBus,IntegrationEventBus}` | 新建——canonical 端口，签名仅引用 api 类型（去掉旧 enum 重载）|
| `orion-core/.../event/bus/EventBus.java` | 改 `@Deprecated extends event-core.EventBus`（协变返回窄化 domain()/integration()）|
| `orion-core/.../event/bus/DomainEventBus.java` | 改 `@Deprecated extends event-core.DomainEventBus` + 旧 enum 兼容 default 下沉至此 |
| `orion-core/.../event/bus/IntegrationEventBus.java` | 改 `@Deprecated extends event-core.IntegrationEventBus`（空 shim）|
| 父 `pom.xml` / `orion-bom/pom.xml` / `orion-core/pom.xml` | 注册 orion-event-core 模块 + 版本 + orion-core 依赖 |

### (D) 派发链 + 总线实现迁移到新类型

| 文件 | 变更 |
| --- | --- |
| `orion-core/.../event/EventProcessingStrategy.java` | `handle` 入参 `core.EventData` → `api.EventData` |
| `orion-infrastructure/.../event/process/{Async,Direct}EventProcessingStrategy.java` | 入参/`instanceof` 迁 api |
| `orion-infrastructure/.../event/domain/EventHandlerInvoker.java` | 入参 `api.DomainEventData`；`getPayload()` 下转型回 `core.DomainEvent`（handler bound 不动）|
| `orion-infrastructure/.../event/bus/{InMemoryEventBus,NoOpIntegrationEventBus}.java`、`orion-redis/.../bus/RedisEventBus.java`、`orion-test-support-core/.../eventbus/Fake*EventBus.java` | 入参/字段 `core.*EventData` → `api.*EventData`；**仍 `implements core.event.bus` shim**（shim extends event-core，新旧注入面均匹配，规避 Spring Bean 精确类型不匹配）|

### (E) 边界守卫 + shim 守卫测试

| 文件 | 变更 |
| --- | --- |
| `orion-integration-test/.../arch/ArchitectureRules.java` | 新增 `EVENT_CORE_ALLOWED_PACKAGES` + `eventCoreOnlyAllowedDeps()` |
| `orion-integration-test/.../arch/CoreModulesBoundaryTest.java` | 新增 event-core 边界用例（✅）；outbox-core 维持 `@Disabled` |
| `orion-integration-test/.../arch/EventTypeShimCompatTest.java` | 新建——断言 shim 层级（core <: api 且 core.DomainEventData <: core.EventData）+ 真实例经新端口发布 |

## 验收清单（来自 09-execution-plan.md §P1-3 / §P1-4）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| `orion-event-core` 创建且仅依赖 orion-api + slf4j（不依赖其他 *-core / orion-core）| ✅ | enforcer `enforce-event-core-deps passed` + `CoreModulesBoundaryTest#eventCoreOnlyAllowedDeps` |
| event 契约/数据接口入 orion-api 且不破坏 api 纯度 | ✅ | orion-api enforcer + `OrionApiBoundaryTest` 仍绿 |
| 旧路径 shim 兼容既有调用方（零强制改动）| ✅ | 全量 reactor `clean install` 绿 + `EventTypeShimCompatTest` |
| `orion-lock-core` / `orion-event-core` 互不依赖 | ✅ | `dependency:tree` + ArchUnit allow-list |
| P0-9 / 全量 IT 套件通过（兼容性，业务测试无需改）| ✅ | `orion-integration-test` 51 测试全绿（Testcontainers 真链路）|
| `orion-outbox-core` 摘 orion-core（三 *-core 互不依赖）| ⚠️ 顺延 | 受 P1-3 遗留 `WorkerIdGenerator` 接口重复阻塞，见已知遗留 #1 |
| P1-4 `orion-infrastructure` 拆解（query-mongo / mediator / event-process / spring-tx-listener）| ⏸ 未做 | 本分支聚焦 event-core 前置，见已知遗留 #2 |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn clean install -DskipTests`（全量 reactor）| 18 modules compile + enforcer | — | ✅ BUILD SUCCESS |
| `enforce-event-core-deps`（BannedDependencies）| 依赖白名单 | — | ✅ passed |
| `orion-integration-test`（全量）| Testcontainers MySQL 8.4 / Redis 7.2 + H2 + ArchUnit | 51 | ✅（1 skipped = outbox 边界 @Disabled）|
| `EventTypeShimCompatTest` | shim 层级守卫（单测）| 5 | ✅ |
| `CoreModulesBoundaryTest` | ArchUnit（event-core + lock-core）| 2 +1skip | ✅ |
| `InMemoryEventBusTest` / `Fake*EventBusTest` | H2 单测 | 13 | ✅ |

## 已知遗留

1. **`orion-outbox-core` 仍依赖 `orion-core`** —— 摘除受 P1-3 遗留的 `WorkerIdGenerator` 接口重复阻塞：`com.orion.core.outbox.WorkerIdGenerator` 与 `com.orion.outbox.core.port.WorkerIdGenerator` 是**无继承关系的重复接口**，`CompensationExecutor` 切到 port 会级联 11 处用法（outbox-jpa 装配 / `CompensationStartupRecovery` / infra `EventPublisherListener` / starter / 3 个 IT）。**触发清理**：后续「WorkerIdGenerator 统一迁 port」任务（或 P1-9 收口）。已登记到 `README.md` §跨任务通用遗留。
2. **P1-4 `orion-infrastructure` 拆解剩余部分未做** —— `orion-query-mongo` 拆分、`mediator/behavior`→core、`event/process`→core、`EventPublisherListener`+`*TransactionCommittedEvent`→`orion-spring`。**触发清理**：P1-4 后续推进（09-execution-plan §P1-4 已标注拆分）。
3. **`core.event.bus.*` / `core.event.data.*` / `core.event.{DomainEvent,IntegrationEvent}` 旧路径未删** —— 原位保留 `@Deprecated` shim 兼容下游。**触发清理**：P1-9。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `DomainEvent`/`IntegrationEvent` 作为接口迁入 orion-api | 接口/抽象类**拆分**（api 纯接口 + orion-core 抽象类 implements）| 二者是带 Guava/commons-lang3/core.* 的抽象类，整体进 orion-api 会撞 enforcer + 破坏 api 纯度 |
| `event/data/*` → `orion-core/event/data`（09 §P1-4 原文）| event/data **接口**上移 `orion-api`（实现仍在 infra/jpa）| 只有上移到 orion-api 才能让 event-core 端口签名脱离 orion-core，真正独立 |
| 03-abstractions §1：`IntegrationEvent extends DomainEvent`（父子）+ `eventType`/`schemaVersion` | 保持 sibling（均 extends Event）+ 沿用现有 getter 命名 | 父子合并 + 方法重命名是语义变更，按 doc10 留 P2；本轮behavior-preserving |
| P1-4 = 拆解 orion-infrastructure | 本分支只交付 event-core 抽取前置 | 解锁 orion-event-core 是 P1-3 遗留的真正阻塞；infra 拆解顺延 |
| outbox-core 摘 orion-core（plan group D）| 顺延 | WorkerIdGenerator 接口重复（P1-3 遗留），11 文件级联，与 event 解耦正交 |

## P1 / P2 review followup 修复对照

commit：`831c383` fix(core): P1-4 review followup — 双类型条件修正 + 扩展入口 back-off + api.DomainEvent 派发边界

### P2 自动配置条件语义修正 + 扩展入口 back-off
**根因**：`@ConditionalOnMissingBean({Old.class, New.class})` 的数组语义是 AND（全部缺失才 match），而目标是 OR（任一存在就 back off）。正确做法：默认 bean 同时通过 shim 实现 New 类型，条件只检查 `New.class` 即可——旧 bean 同样满足 New 类型（shim extends New），新 bean 也满足。
**修复**：
- `EventBusConfig` / `DomainEventAutoConfig` / `OutboxJpaAutoConfig` / `OrionRedisAutoConfig` 的 `@ConditionalOnMissingBean` / `@ConditionalOnBean` 统一改为只检查新 `com.orion.event.bus.*` 类型
- 内部注入点（`EventPublisherListener` 字段、`CompensationExecutor` import、`JpaEventCompensator` 构造、`OutboxJpaAutoConfig.jpaEventCompensator` 入参）转新类型
- 新增 `EventBusExtensionPointTest`（ApplicationContextRunner）：用户提供新 `com.orion.event.bus.*` bean 时默认实现 back off

### P2 api.DomainEvent 派发边界文档 + 负向约束测试
**根因**：`event.bus.DomainEventBus#publish` 接受 `api.DomainEventData<?>`，但默认 `EventHandlerInvoker` 直接把 payload cast 回 `core.DomainEvent`——纯 api 实现编译通过但 runtime CCE。
**修复**：
- `api.event.DomainEvent` Javadoc 补 2.0 范围限制说明
- `EventTypeShimCompatTest` 新增负向约束：纯 api event payload 经默认 invoker 抛 ClassCastException
- 验收 doc 已知遗留新增该边界

### P3 outbox-core pom / P1-3 doc 口径更正
**根因**：outbox-core pom 注释仍写"完全解耦需等 P1-4 迁移 event/data"，但 P1-4 已清除该 blocker；P1-3 验收 doc #2/#2a 触发清理停留在旧判断。
**修复**：
- outbox-core pom 注释改为：event/data blocker 已清除，当前 blocker = WorkerIdGenerator 重复接口
- P1-3 验收 doc #2/#2a 补 P1-4 更新段落，指向 WorkerIdGenerator port 专项
- 补加 `orion-event-core` 依赖（CompensationExecutor 直接使用）

### review followup #2

commit：`edaef48` fix(core): P1-4 review followup #2 — channel 级扩展入口边界 + EventBusConfig 注入新类型

#### P2 channel 级扩展入口未闭合
**根因**：`eventBus()` 注入旧 `core.IntegrationEventBus` → 用户只提供新 `event.bus.IntegrationEventBus` 时 NoOp back off 但顶层组合找不到旧类型参数 → context 启动失败；`domainEventBus()` 检查顶层 `EventBus` 而非 `DomainEventBus` → 用户只提供新 `DomainEventBus` 不触发 back off。
**修复**：
- `EventBusConfig.eventBus()` 注入新 `com.orion.event.bus.DomainEventBus` + `IntegrationEventBus`，构造 `SimpleEventBusManager` 时下转型回旧类型（默认 shim 满足 old extends new，安全）
- `EventBusConfig` Javadoc 明确 P1-4 只支持替换顶层 `com.orion.event.bus.EventBus`，channel 级替换需 P2 反转 extends 链
- `EventBusExtensionPointTest` 扩充为 5 条守卫：顶层替换 ✅ / 仅 DomainEventBus 不 back off（P2）/ 仅 IntegrationEventBus context 失败（P2）/ 仅顶层 EventBus NoOp fallback

#### P3 验收文档测试数量过期
**根因**：`EventTypeShimCompatTest` 已新增第 5 个负向约束测试，验收 doc 仍写 4。
**修复**：更正为 5。

## Refs

- 主 commit：`1ed4abc` + followup `831c383` + followup #2 `edaef48`
- 依赖任务：P1-2（orion-api）、P1-3（lock-core / outbox-core 平迁 + event-core 遗留）
- 下游任务：P1-4 剩余（orion-infrastructure 拆解）、WorkerIdGenerator 统一迁 port、P1-9（删除 @Deprecated）
