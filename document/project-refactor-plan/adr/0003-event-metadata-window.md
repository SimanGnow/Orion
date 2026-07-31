# ADR-0003 · 事件元数据载体 + topic 解析收口（窗口期 additive）

> 状态：**已接受（Accepted）** · 起草日期：2026-06-21 · 阶段：P3 本期（2.x 后置主线的窗口期开局）
> 前置 ADR：[ADR-0001](./0001-event-bus-topology.md)（双总线 + AFTER_COMMIT 边界冻结，P3-3 前不推翻）· [ADR-0002](./0002-unified-event-bus-design.md)（起草时 Proposed，现由 ADR-0008 替代）
> 驱动任务：[`../09-execution-plan-p3.md`](../09-execution-plan-p3.md) §P3-0 / §P3-1b / §P3-2a / §P3-2b
> 相关：[`../03-abstractions.md`](../03-abstractions.md) §1 · [`../10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.2 / §7.4.3 / §7.4.6 · [`../02-architecture.md`](../02-architecture.md) §1 · [`../05-roadmap.md`](../05-roadmap.md) §1

> **2026-07-31 后续裁决**：[ADR-0008](./0008-unified-event-model-and-bus.md) 已接受并将
> `@Published` 接入 2.3 单一总线。本文的默认 LOCAL、DISTRIBUTED 显式 topic、metadata 与契约校验继续有效；
> “只声明不接扇出”和 legacy `IntegrationEvent` 兼容路径仅是 P3 窗口期历史，U2/U5 分别激活与删除。

本 ADR 是非编码任务，目的：把 P3 本期「窗口期 additive 开局」的**三条裁决**与**范围红线**写死，作为 P3-1b / P3-2a / P3-2b 三个编码任务的范围基线。一旦接受，后续任务不得在未另起 ADR 的情况下扩大到类型合并或发布扇出——这两类破坏性改动分别归 [`ADR-0002`](./0002-unified-event-bus-design.md) §4 阶段一的半破坏子步（[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1）与阶段三/四门禁后里程碑（§7.2）。

---

## 1. 背景（Context）

### 1.1 P3 本期定位（用户裁决 Plan B，2026-06-20）

总线合并为 **2.x 后置**主线，遵循 [`ADR-0002`](./0002-unified-event-bus-design.md)「非 2.0 交付」定位。2.0-GA 仍按双总线收尾发布；原路线图 P3「2.0 GA 收尾」作为**独立里程碑**不并入本期（见 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.3）。

本期 = **总线合并的「窗口期 additive 开局」**，只做不改任何现有行为、对业务零强制的铺垫：

1. **topic 解析收口**（P3-1b）：把 topic 推断从 `IntegrationEvent` 构造函数迁出为 `TopicResolver`，并把发布路径的 topic 消费点切到 resolver/headers（`getTopic()` 降级 legacy fallback）。
2. **元数据载体**（P3-2a）：`@Published` 注解 + 最小事件 headers 载体（routing 元数据）+ 默认值红线。仅声明 + 解析为 headers，**不接发布扇出**。
3. **对外契约校验**（P3-2b）：ArchUnit + 启动扫描，兑现 [`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.3「不靠类型、靠声明 + 静态/启动校验」，补回路径 B 丢失的「误发到 MQ」防护。

### 1.2 为何单独立 ADR-0003（而非改 ADR-0002 为局部 Accepted）

评审 round1-P2-④ 裁决：**单状态字段语义歧义**——ADR-0002 §4 阶段一内含两类改动（topic 迁出 additive + 类型父子合并半破坏），若把 ADR-0002 标「局部 Accepted」会混淆「哪一段已裁决可落地、哪一段仍 Proposed」。改为：

- **ADR-0003 新增、Accepted**：承接本期三任务的 additive 裁决 + 范围红线。
- **ADR-0002 维持 Proposed**：§4 阶段一在回写中拆为「additive 部分（本期 ADR-0003）+ 半破坏类型合并（受控步骤 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1）」；§5 门禁保留给阶段三/四。

### 1.3 窗口期实证（2026-06-19 复核仍成立）

全仓 **0 个 `IntegrationEvent` 业务子类、0 个 `IntegrationEventConverter` 实现**，对照 [`ADR-0002`](./0002-unified-event-bus-design.md) §1.2 记录的 12 个 `DomainEvent` 子类。当前是合并阻力最低的窗口期——一旦业务批量使用 converter / 集成事件，迁移成本随用例数线性上涨。**但「阻力低」不等于「非破坏」**：类型合并仍会破坏已发布 api 契约的外部直接实现者 + 改变 `isAssignableFrom` 路由（[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1 N1/N3），故移出窗口期受控进行。

---

## 2. 裁决（Decision）

### 2.1 裁决一 · 默认值红线（10 §7.4.2 + P2-6 口径）

`@Published` 注解的元数据默认值：

| 字段 | 默认值 | 取不到时 |
| --- | --- | --- |
| `delivery` | `LOCAL`（零元数据事件 = 进程内派发，行为等价今日纯 `DomainEvent`） | —— |
| `mode` | `AUTO`（复用 `api.event.EventProcessingMode`） | —— |
| `partitionKey` | `arId` | **回退 `event_id`**（对齐 P2-6 `stream_id` 派生口径，化解集成事件无 `arId` 的 null 污染） |
| `topic` | `delivery≠LOCAL` 时**必显式 `@Published.topic`**、不回退 `@Subscribe`/类名（10 §7.4.2 红线，缺失 fail-fast 交 P3-2b）；`delivery=LOCAL` 时不需要 | —— |

**红线（评审 round7 收紧）**：**新模型 / 新业务事件**跨进程发布必显式 `@Published(topic)`，绝不允许「不写元数据就悄悄走分布式」（默认 LOCAL 已由 P3-2a 保证，P3-2b 加校验兜底）；**legacy `IntegrationEvent`（无 `@Published`）走 `getTopic()` 的分布式兼容路径是显式例外、仅保留一个大版本**（随 `generateTopic()` / 旧 `domain()`/`integration()` 同步 `@Deprecated` 退役），P3-2b 验收时不得据红线判其违规。

### 2.2 裁决二 · topic 发布路径消费点切换（接生产调用点）

P3-1b 把 [`RedisEventBus`](../../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java) 发布路径的 topic 消费点从 `event.getPayload().getTopic()` 切换为**优先 `TopicResolver` 解析**，`getTopic()` 降级为 legacy fallback（旧子类构造器仍写 `topic` 字段，resolver 取不到时回退）。**关键**：不做此切换则 resolver 成死代码（评审 round1-P1-② 证伪）。

**模块边界（评审 round2-① → round5/6/7 修订）**：

- `TopicResolver` 接口 + 纯 Java 默认实现落 [`orion-event-core`](../../../orion-event-core)，仅依赖 `orion-api` + slf4j + lombok（过 event-core enforcer）。
- **P3-1b 默认实现只读 `api.@Subscribe` + `getTopic()` fallback**（legacy `core.@Subscribe`→类名，类名最内层、绝不先于 legacy，评审 round6-② 修正 v5 类名抢先缺陷）；**`@Published.topic` 不在 P3-1b**——`@Published` 由 P3-2a 引入，届时 P3-2a 扩展同一 `TopicResolver` 把 `@Published.topic` 接为最高优先级（经同一 resolver 参与 Redis stream topic 决策、非仅 metadata header），避免 P3-1b 反向编译依赖未存在注解。
- **不复用** `TopicRegistry`（在 `orion-spring`、含 `ApplicationListener` + 旧 core 兼容接口，event-core 引它即越界 + 触发 enforcer）与形态不符的 `IntegrationEventTopicProvider.getTopics()`（topic 枚举、非 per-event 解析）；legacy `core.application.annotation.@Subscribe` 由 spring/starter-core 以适配器装饰 event-core 默认 resolver。

**topic 解析规则（评审 round4-② → round5-① → round6-② 修正，分两支非单链）**：

1. **`@Published` 事件**：topic = `@Published.topic`；`delivery≠LOCAL` 必非空、否则 fail-fast（P3-2b），**不回退** `@Subscribe`/类名（遵 10 §7.4.2「跨进程必显式 topic」红线，杜绝「不写 topic 就按类名悄悄走分布式」）。
2. **legacy 非 `@Published` 事件**：topic = `getTopic()`（api `@Subscribe`→legacy `core.@Subscribe`→类名，[`IntegrationEvent#getTopic`](../../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)），维持现状；**类名最内层、绝不先于 legacy `@Subscribe`**（否则 standalone redis legacy 自定义 topic 被类名覆盖）。

**装配（评审 round3-① → round4-① → round5-① 修正 ordering 缺陷）**：

- redis auto-config [`OrionEventBusRedisAutoConfig`](../../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java) `@AutoConfigureBefore(OrionAutoConfig)`（第 36 行）会抢先于 starter-core——若注册 `@ConditionalOnMissingBean(TopicResolver.class)` 默认 bean，会令 starter-core 的 legacy/`TopicRegistry` 装饰 resolver 退让、starter-redis 只剩默认 resolver。**改为**：redis auto-config **不注册** TopicResolver bean；`RedisEventBus` 新增带 **`ObjectProvider<TopicResolver>`** 的构造器，**publish 时惰性** `getIfAvailable(DefaultTopicResolver::new)`（非构造期解析——确保 starter-core 后注册的装饰 resolver 在 publish 时可见），再无则 `getTopic()` fallback。
- **保留旧 3 参构造器**（`redisStreamService`/`properties`/`codec`，内部委托空 provider → `DefaultTopicResolver`/`getTopic()`，public 签名零破坏，评审 round6-③）；auto-config 用新 4 参构造器。既保仅加载 redis auto-config 也能启动发布，又保 starter-redis 下仍用装饰 resolver。

### 2.3 裁决三 · schemaVersion 校验锚点（评审 P2-③ + round2-③）

契约校验要求 `@Published(delivery≠LOCAL)` **必带 `@RegisteredEvent`**（version 来源），**不把版本元数据上提 `orion-api`**（避免 event-core→api 移动 + 维持 api 纯度）。`@Published` 自身无 version 字段，版本来自 [`RegisteredEvent`](../../../orion-event-core/src/main/java/com/orion/event/core/registry/RegisteredEvent.java)（`orion-event-core`，非 api）的 `version()`。

**业务依赖契约（评审 round2-③，用户 2026-06-20 裁决维持现状）**：

- `@Published` 在 `orion-api`、`@RegisteredEvent` 在 `orion-event-core`——故「只发本地事件」业务模块仅需 `orion-api`，「对外发布事件」业务模块须**同时依赖 `orion-event-core`**（取 `@RegisteredEvent`）。
- 本期**显式登记此依赖契约**（[`02-architecture.md`](../02-architecture.md) §1「业务仅引用 api」在对外发布场景的例外）。
- **已裁决不迁 `@RegisteredEvent` 到 `orion-api`**（避免 event-core→api 标记迁移 + shim，符合 ADR-0002 §4 N6）。api-only 方案不再作为 P3 待评估项，仅在未来出现强诉求时另行立项。
- `schemaVersion()` 上提事件契约的方案与类型合并一并评估（受控步骤 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1 N3），窗口期不动。

### 2.4 范围红线（本期真正零破坏）

| 红线 | 说明 |
| --- | --- |
| **0 DB 迁移** | 本期纯类型解析 + 元数据载体 additive 改造，零 Flyway 迁移、零 DB schema 变更。下一个迁移脚本编号 `V2_0_0_054` 预留给门禁后 P3-3 的 `channel` 列（per-channel Outbox），本期不创建。 |
| **0 类型层级变更** | `IntegrationEvent` 仍 sibling，不合并父子。破坏面集中到受控步骤 §7.1，不触发外部 api 实现者破坏。 |
| **业务零强制改动** | `@Published` / `delivery` 枚举 / headers 全 additive + opt-in，未标注事件维持今日纯 `DomainEvent` 行为。 |
| **不动发布模型** | 双总线 + AFTER_COMMIT 维持，[`ADR-0001`](./0001-event-bus-topology.md) 边界在 P3-3 前不推翻。`@Published` 仅声明 + 解析为 headers，**本期不接发布扇出**（扇出 = 门禁后 P3-3 的 `DeliveryRouter`）。 |
| **不动 `DomainEventBatchProcessor` 双产物逻辑** | 类型合并 + 扇出收敛归 §7.1/§7.2。 |
| **legacy 路径 `@Deprecated` 兼容** | `generateTopic()` 构造器路径 `@Deprecated` 编译可用；`getTopic()` / 旧 `domain()`/`integration()` 保留一个大版本。 |

---

## 3. 与 ADR-0002 的关系（回写要点）

本 ADR 接受后，[`ADR-0002`](./0002-unified-event-bus-design.md) 按以下方式回写（维持 Proposed）：

- **§4 阶段一拆分**：「P3-1 类型收敛」原含 topic 迁出（additive）+ 类型父子合并（半破坏）两类改动，拆为：
  - **additive 部分**（topic 迁出 → `TopicResolver` + 发布路径消费点切换）→ **本期 ADR-0003 承接、P3-1b 落地**。
  - **半破坏类型合并**（`IntegrationEvent extends DomainEvent` + invoker/`isAssignableFrom` 收口）→ **移出窗口期为受控步骤**（[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1），重标严重度 + 列 N1（`isAssignableFrom` 误分类）/N3（签名口径）为前置。
- **§4 阶段二**（`@Published` + headers + 契约校验）→ **本期 ADR-0003 承接、P3-2a/P3-2b 落地**（additive 部分）。
- **§4 阶段三/四**（单总线 + per-channel Outbox / LocalFirst + 双层去重）→ **维持 Proposed + §5 门禁**，保留为门禁后里程碑（[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.2），触发信号成立后单独立项细化。
- **§5 门禁**：保留给阶段三/四（per-channel 状态语义评审 + 迁移脚本 + 回滚预案 + 性能基线复测）。

---

## 4. 与现有文档的关系（同步要点）

| 文档 | 同步点 |
| --- | --- |
| [`02-architecture.md`](../02-architecture.md) §1 | 补「对外发布事件模块依赖 `orion-event-core`」例外，纠正「业务工程仅引用 `orion-api`」旧表述/依赖图（依赖契约见 §2.3）。 |
| [`03-abstractions.md`](../03-abstractions.md) §1 | 父子签名（`IntegrationEvent extends DomainEvent`）标注「延后到受控步骤，本期不动类型层级」。 |
| [`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.6 | 步骤 1「元数据载体 + 单一事件类型」标注 additive 半边（topic 解析 + 元数据载体）进行中，类型合并延到受控步骤。 |
| [`05-roadmap.md`](../05-roadmap.md) §1 | P3 槽位补「总线合并窗口期 additive 开局」条目（保留原「GA 收尾」独立里程碑不动）。 |
| [`../../project-refactor-plan.md`](../../project-refactor-plan.md) §1 | 导航行补 09-p3 指针。 |
| [`09-execution-plan.md`](../09-execution-plan.md) Chunk 3 | P3 槽位补「总线合并里程碑 + 链接」指针（保留原「GA 收尾」条目不动）。 |

---

## 5. 后续任务冻结

本 ADR 接受后，以下任务的**范围基线**冻结：

- **P3-1b**（topic 迁出 → `TopicResolver` 接生产点）：按 §2.2 装配 + 解析规则落地，验收 9 项（[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §P3-1b）。
- **P3-2a**（`@Published` 注解 + headers 载体 + 默认值红线）：按 §2.1 默认值红线 + §2.2 `@Published.topic` 接入 `TopicResolver` 落地，验收 6 项。
- **P3-2b**（对外契约校验 ArchUnit + 启动扫描）：按 §2.1 红线 + §2.3 `@RegisteredEvent` 锚点落地，验收 7 项。

任务实施中若发现「现有架构表达不出需求」，应先回写本 ADR 或 [`ADR-0002`](./0002-unified-event-bus-design.md)，**不得**绕过 ADR 层硬塞实现。

---

## 6. Refs

- 上游裁决：[ADR-0001](./0001-event-bus-topology.md)（双总线边界冻结）· [ADR-0002](./0002-unified-event-bus-design.md)（统一事件总线设计，维持 Proposed）
- 驱动任务：[`../09-execution-plan-p3.md`](../09-execution-plan-p3.md) §P3-0 / §P3-1b / §P3-2a / §P3-2b
- 元数据模型：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.2（默认值红线）/ §7.4.3（编译期防护等价补偿）/ §7.4.6（落地顺序）
- 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §1（父子签名）/ §4（EventBus SPI）
- 依赖契约：[`../02-architecture.md`](../02-architecture.md) §1（业务模块依赖方向）
- P2 地基：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) P2-4（`@RegisteredEvent`）/ P2-6（`stream_id` 派生口径）
- 路线图：[`../05-roadmap.md`](../05-roadmap.md) §1
