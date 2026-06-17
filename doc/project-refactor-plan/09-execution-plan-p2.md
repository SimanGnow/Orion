# 09-P2 · 实施计划（P2 可执行任务清单）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md) · 同级：[`09-execution-plan.md`](./09-execution-plan.md)（P0/P1）
> 驱动文档：[`03-abstractions.md`](./03-abstractions.md) §2/§3/§5 · [`04-data-layer.md`](./04-data-layer.md) §1 · [`06-issue-mapping.md`](./06-issue-mapping.md) §3.2 · [`10-event-model-comparison.md`](./10-event-model-comparison.md) §7
> 参考实现：[`01-references.md`](./01-references.md) §1（eventuate-tram）· §2（Wow）
>
> **状态：草案 v9（已纳入 P2-6 落地修订）。** 本文是 09 的 P2 续篇。批准后：① 09 Chunk 3 收为「里程碑 + 链接」指向本文；② 补 [`../project-refactor-plan.md`](../project-refactor-plan.md) §1 导航行。
>
> **v4 修订**（相对 v3）：
> - **[P1] Flyway 终裁 + 依赖修正**：`spring-flyway` 修正为 `org.flywaydb:flyway-core` + `flyway-mysql`；口径统一为「runtime 由 starter-jpa 拉入，SQL 由 jpa/outbox-jpa 各自提供，test scope 按需」；补充 `baseline-on-migrate=true` + `baseline-version` 策略与双场景验收。
> - **[P1] Flyway baseline 验收**：P2-4 新增验收标准⑥⑦（后续 v8 调整为默认 opt-in + 既有库升级不重跑/不跳过）。
> - **[P2] P2-8 Gson 归属定死**：`orion-event-core` 只放 `EventJsonCodec` 接口（不引入 Gson）；Gson 实现放 `orion-event-bus-redis`；Spring 装配放 `orion-spring-boot-starter-core`。
> - **[P2] P2-9 依赖补全**：显式写入 P2-4、P2-5、P2-7、P2-8 为依赖（与依赖图对齐）。
> - **[P3] §8 计数修正**：原「6+3」修正为 10 条已定决策 + 5 条修订项。
>
> **v5 修订**（相对 v4）：
> - **[P1] Flyway baseline 策略修正**：`baseline-version` 不能设为「首个 P0 迁移版本」（会重跑 010~040），修正为 `V2_0_0_040`。§5 与 P2-4 验收已同步（后续 v8 调整为默认 opt-in；既有无-history baseline 到 040 后只跑 050+ / 既有有-history 正常迁移）。
> - **[P2] P2-9 依赖正文确认**：P2-8 已在 v4 补入，此处确认文本一致。
> - **[P3] §8 尾部对齐**：「10 条已定决策 + 5 条修订项」，不再有独立 follow-up 小节，两轮 review 调整已融入正文 + 记录为修订项溯源。
>
> **v6 修订**（相对 v5，来自 2026-06-11 计划 vs 代码交叉验证）：
> - **[P1] P2-4 `event_type` 列冲突裁决**：`OutboxEvent` 实体现有 `eventType` 字段（`DOMAIN`/`INTEGRATION` 枚举，Hibernate 默认映射 **同名列 `event_type`**），与计划新增的业务事件类型列冲突，直接 `ADD COLUMN` 会失败。裁决：**现有枚举列改名 `event_kind`**（`V2_0_0_050` 先 `RENAME COLUMN` 再 `ADD COLUMN`），实体字段改 `eventKind`；`OutboxEventEntity.getEventType()` 后续 v8 修正为 `@Deprecated` 抽象兼容主入口，新业务类型列沿用 `event_type` 命名，03/04 文档口径不变。详见 P2-4 范围与 §5 脚本表。
> - **[P1] P2-7 幂等机制裁决**：现表 PK 是 `AUTO_INCREMENT id`（MySQL 直接 DROP PK 因 auto_increment 必须留在某个 key 中而失败），且现有 `idx_event_id` 单列唯一索引会阻塞多 consumer 各消费一次。裁决：**不改主键**——保留代理主键 `id`，新增 `consumer_id` 列 + 复合唯一索引 `uk_received_consumer_event(consumer_id, event_id)`，幂等走 insert-or-fail 唯一约束冲突。复合主键（严格对标 tram）被否：`@IdClass`/`@EmbeddedId` 改造扩散到实体/仓储/调用点，超 1-3 天粒度且 DDL 风险更高。
> - **[P2] P2-7 范围补全**：① `ReceivedEvent` 实体**无 `consumer_id` 字段**，需新增；取值 = `RedisStreamProperties.consumerGroup`（默认 `${spring.application.name}`），由 `IntegrationEventHandlerInvoker` 构造注入；历史行回填 `'__default__'`。② 现实现 `IntegrationEventHandlerInvoker#consume` 已是 insert-catch-`DuplicateKeyException` 模式，本任务将捕获范围对齐 `DataIntegrityViolationException`（`DuplicateKeyException` 为其子类）并把唯一约束从单列升级为复合列。
> - **[P2] P2-8 影响文件补 `orion-jpa`**：`ReceivedEvent` / `DomainEventRecord` / `GenericDomainEventData` 构造器直接调 `GsonKit`，codec 抽象需覆盖 orion-jpa 侧调用点（原影响文件清单漏列）。
> - **[P3] §5 Flyway baseline 配置值修正**：`baseline-version` 配置值应为 **`2.0.0.040`**（Flyway 版本号格式），不是字面文件名 `V2_0_0_040`（带 `V` 前缀与下划线的写法不是合法配置值）。
> - **[P3] §5 列定义口径统一**：`event_type` 列先按 `VARCHAR(128) NULL` 规划，后续 v8 因双写期默认写 FQCN 修正为 `VARCHAR(255) NULL`；`schema_version` 列为 `INT NOT NULL DEFAULT 1`（与 04 §1 对齐；v5 的「NULL/DEFAULT 1」简写易误读为两列均可 NULL）。
>
> **v7 修订**（相对 v6，来自 P2-2 落地 review）：
> - **[P1] P2-2 内置 filter 落地口径收敛**：P2-2 先交付命令/查询同步 Filter 抽象、分类型注册、旧 `PipelineBehavior` 兼容 shim、现有三类 behavior 迁移与排序。`LoggingBehavior` 暂占 `TracingFilter` 的 order 100 槽位；真正 OpenTelemetry/MDC `TracingFilter` 随事件链接入后再独立落地。`CommandIdempotencyFilter` 因当前 `Command` 契约无 `commandId`，不在 P2-2 内硬造；后续需先定义命令幂等键契约。命令/查询 `DispatcherFilter` 以 `Mediator` 终结 lambda 保持实现，具名 `EventDispatcherFilter` 随 P2-3 事件链落地。
> - **[P1] ArchUnit package-cycle baseline refreeze**：P2-2 为 registrar 增加旧/新 `QueryHandler` 双路径扫描，属于 P1 兼容壳同类窗口；按 sanctioned 流程 refreeze，旧 `core.application.annotation.QueryHandler` 删除时随兼容壳一起收窄基线。
>
> **v8 修订**（相对 v7，来自 P2-4 落地 review followup）：
> - **[P1] Flyway 默认策略改为 opt-in**：`starter-jpa` 保留 `flyway-core`/`flyway-mysql` runtime 依赖，但 `OrionFlywayDefaultsEnvironmentPostProcessor` 以最低优先级注入 `spring.flyway.enabled=false`，避免空库首次启动在基础表创建前跑增量 ALTER。业务显式 `spring.flyway.enabled=true` 后，既有库 baseline 默认值继续生效。
> - **[P1] OutboxEventEntity 兼容锚点修正**：`getEventType()` 保留为抽象兼容主入口（`@Deprecated` 引导迁移），新增 `getEventKind()`/`getEventTypeName()`/`getSchemaVersion()` 均为 default 方法，外部旧实现零源码/二进制破坏。
> - **[P2] `event_type` 列宽修正**：2.0 双写期默认写 FQCN，列宽从 `VARCHAR(128)` 调整为 `VARCHAR(255)`，对齐 `event_class`，避免长包名截断/写入失败。

> **v9 修订**（相对 v8，来自 P2-6 落地 + review）：
> - **[P2] P2-6 stream_id 派生口径定稿**：写入端实际只能取聚合 ID（`DomainEventData.arId`），无则回退 `event_id`；`aggregateType:aggregateId` 中的 `aggregateType` 在上游 `DomainEventEnvelope`、到 outbox 写入点 `EventData` 已被展平不可达，补类型前缀推迟 2.1+。§P2-6 范围/验收标准 ① 与决策 #9 已同步此口径（避免 P2-9/2.1 按旧 `aggregateType:aggregateId` 理解）。
> - **[P3] `stream_id`/`sequence_no` 列定义**：`stream_id VARCHAR(255)`（对齐 `event_id` fallback）、`sequence_no BIGINT NOT NULL DEFAULT 0`。

---

## 0. 触发条件确认

| 条件 | 状态 | 依据 |
| --- | --- | --- |
| P1 全部完成 | ✅ | `acceptance/README.md` P1-1~P1-9 全 ✅ |
| P0-9 故障注入套件保持绿（连跑 5 次零 flaky） | ✅ | `acceptance/p0-9-fault-injection-it-suite.md`（commit `0c5282a`） |

---

## 1. P2 目标与范围

P2 = **2.0-M2**。**发布模型不变**（裁决 A：维持双总线 + AFTER_COMMIT），P2 只做四件事：

1. **命令/查询/事件统一同步 Filter 链**：`PipelineBehavior`（命令专属）升级为通用 `Filter`，**分类型注册**覆盖三类 `Exchange`；`EventProcessingStrategy` 退化为事件链 `DispatcherFilter` 内部细节。
2. **事件元数据一等化**：`OutboxRecord` 引入 `event_type` / `schema_version` 一等字段，替代反射读 className；`EventTypeRegistry` 驱动反序列化路由 + `allowed-packages` 白名单。
3. **事件 Schema 升级**：`EventUpgrader` 链，历史事件按 `(eventType, fromVersion→toVersion)` 升级后再反序列化。
4. **stream 化预留**：`stream_id` / `sequence_no` 仅落库（write-only reservation，**不提供排序语义**），为 2.1+ batch 发布留位。

收口 [`06-issue-mapping.md`](./06-issue-mapping.md) §3.2(P2)、§6.3、§9.2，并消化 P1-9 登记的 P2+ carve-out（`acceptance/README.md` §跨任务通用遗留 #7）。**不做**：完整 `DomainEventStream`、`NamedAggregate`、APT、Reactor、Kafka（§7）。

---

## 2. 参考项目可借鉴点（带文件出处）

> Wow 提供成熟范本（Filter 链/事件元数据/升级链）；tram 提供工程化细节（拦截器顺序/消费幂等/类型名解耦）。Orion 取两家之长，**保持同步签名 + 双总线**（不抄 Wow Reactor、不抄 tram 全 Outbox/CDC）。

### 2.1 Wow（Kotlin，CQRS+ES）

| 借鉴点 | Wow 载体 | 关键签名/字段 | Orion P2 落点 |
| --- | --- | --- | --- |
| **Filter 链结构** | `wow-core/.../filter/Filter.kt`、`FilterChain.kt`、`FilterChainBuilder.kt` | `fun interface Filter<T>{filter(ctx,next)}`；`EmptyFilterChain`(终结)；`SimpleFilterChain`；`FilterChainBuilder.build()` 反向串链 + `sortedByOrder()` | P2-2 |
| **Filter 适用域** | `FilterChainBuilder.kt` `TypedFilterCondition` + `Filter.kt` `@FilterType(KClass...)` | Filter 声明适用于哪类 Exchange；不声明=全适用 | P2-2 分类型注册矩阵 |
| **事件元数据** | `wow-core/.../event/metadata/EventMetadata.kt`；`wow-api/.../api/event/Revision.kt` | `EventMetadata{eventType:Class, name:String, revision:String}`；`DEFAULT_REVISION="0.0.1"` | P2-4 `event_type`(string)+`schema_version`(int) |
| **事件升级链** | `wow-core/.../event/upgrader/EventUpgrader.kt`、`EventUpgraderFactory.kt` | 接口 `upgrade(DomainEventRecord):DomainEventRecord`；按事件分组、`ServiceLoader` 发现、`sortedByOrder()`，**作用在 JSON 中间态、反序列化之前** | P2-5 |
| **事件包络字段** | `wow-api/.../api/event/DomainEvent.kt` | `aggregateId` + `sequence`(默认1) + `revision` + `isLast` | P2-6 |

**关键取舍**：① Wow `FilterChain.filter(ctx):Mono<Void>` 是响应式；Orion 定为**同步** `void filter(T,FilterChain) throws Exception`。② Wow `revision` 是 semver 串；Orion 用 **`int`**（§8 决策 #4）。③ Wow 升级器作用在 JSON 中间态——**照搬此时序**。

### 2.2 eventuate-tram（Java，多 Broker Outbox）

| 借鉴点 | tram 载体 | 关键签名/字段 | Orion P2 落点 |
| --- | --- | --- | --- |
| **类型名解耦可插拔** | `DomainEventNameMapping.java` + `DefaultDomainEventNameMapping.java` | `eventToExternalEventType()`/`externalEventTypeToEventClassName()`；默认=FQCN，接口可覆写 | P2-4 `EventTypeRegistry` |
| **类型放 header** | `EventMessageHeaders.java`；`Message.java` | `event-type`/`event-aggregate-type`/`event-aggregate-id` | P2-4 更进一步：提升为 `outbox_event` **一等列** |
| **拦截器顺序常量** | `BuiltInMessageHandlerDecoratorOrder.java` | `PRE_POST_RECEIVE=100` / `DUPLICATE_DETECTING=200` / `PRE_POST_HANDLER=300` | P2-2 Filter order 蓝本 |
| **消费幂等表** | `custom-db-mysql-schema.sql`；`SqlTableBasedDuplicateMessageDetector.java` | `received_messages(consumer_id,message_id,PK(...))`；insert-or-fail | P2-7 |

**不抄**：`offset_store` + CDC/binlog（Orion 2.0 = AFTER_COMMIT）；tram 无本地通道模型（Orion 保持双总线）。

---

## 3. 任务清单（P2 落地任务 11 个 = P2-1..P2-11 · 范围 / 影响文件 / 验收标准 / 依赖 / 引用，1-3 天粒度）

> 分支 `refactor/p2-{编号}-{kebab}`，验收文档 `acceptance/p2-{编号}-{kebab}.md`，落 commit 即写验收。

### P2-1 双总线裁决落档 + Filter 覆盖边界定义（ADR，非编码）

- **范围**：把「裁决 A：维持双总线」写成 ADR，并**冻结 Filter 链对事件的覆盖边界**：命令/查询接入统一链；**DomainEvent 进程内分发**接入链（`EventExchange`），仅挂 `TracingFilter` + `EventDispatcherFilter`；IntegrationEvent 的 Outbox→Redis 路径不进 Filter 链（不重排发布模型）。明确 B（Wow 单总线）列 P3/P4 演进候选、C（tram 全 Outbox）与 [`08-future-evolution.md`](./08-future-evolution.md) 的 2.0 AFTER_COMMIT 定位冲突、不纳入。**Flyway 终裁：P2-4 正式引入 Flyway 依赖**（P2 脚本以 Flyway 命名约定部署，生产 Flyway 托管迁移，IT 仍用 `ScriptUtils` 做无 Spring 上下的迁移验证）。
- **影响文件**：新增 `doc/project-refactor-plan/adr/0001-event-bus-topology.md`；如影响抽象边界，回写 [`03-abstractions.md`](./03-abstractions.md) §2 与 [`10-event-model-comparison.md`](./10-event-model-comparison.md) §7。
- **验收标准**：①ADR 记录裁决 A + 理由 + 被否选项；②给出 Filter 覆盖边界图（命令/查询/DomainEvent 入链，IntegrationEvent 发布不入链）；③ADR 明确 Flyway 终裁（引入 + 部署策略）；④P2-2/P2-3/P2-4 范围据此冻结。
- **依赖**：无。
- **引用**：10 §6/§7；08 §模式 A；`acceptance/README.md` §遗留 #2（Flyway 依赖）。

### P2-2 命令/查询统一同步 Filter 链（`PipelineBehavior` → `Filter`，分类型注册）

- **范围**：在 `orion-api`（契约）+ `orion-core`（实现）落地 03 §2 的 `Filter<T extends Exchange>`/`FilterChain<T>`/`Exchange<REQ>` 同步抽象；现有命令 `PipelineBehavior`（`CommandLockBehavior`/`LoggingBehavior` 等）迁移为 `Filter`。**核心约束：filter 分类型注册，默认不跨类型复用有副作用 filter**（借 Wow `@FilterType`）。内置 filter 适用域：

  | Filter | order | command | query | event | 说明 |
  | --- | --- | --- | --- | --- | --- |
  | `TracingFilter` | 100 | ✓ | ✓ | ✓ | 只读 span/MDC，无副作用，可跨类型 |
  | `ValidationFilter` | 150 | ✓ | ✓(只读校验) | ✗ | 事件是既成事实，不校验 |
  | `LockFilter` | 200 | ✓ | ✗ | ✗ | 仅命令（聚合加锁） |
  | `CommandIdempotencyFilter` | 250 | ✓ | ✗ | ✗ | **命令请求去重（按 commandId）；与 P2-7 消费端 `received_event` 幂等是两个机制** |
  | `DispatcherFilter` | 300 | ✓ | ✓ | ✓ | **终结派发**：每类型派发目标不同（command→handler / query→queryHandler / event→invoker），非一个 filter 盲适三类 |

  > **v7 落地口径**：P2-2 代码先把现有 `LoggingBehavior` / `ValidationBehavior` / `CommandLockBehavior` 纳入 Filter 链并分别固定 order 100/150/200；查询链只挂 Logging + Validation。`CommandIdempotencyFilter` 延后到命令幂等键契约确定后实现；命令/查询 Dispatcher 仍由 `Mediator` 终结 lambda 表达，P2-3 再引入具名 `EventDispatcherFilter`。

  注册模型：维护 `CommandExchange`/`QueryExchange`/`EventExchange` 三条独立链；filter 通过 `@FilterType` 声明加入哪条；有副作用的 filter（Lock/CommandIdempotency）声明单一类型。
- **影响文件**：`orion-api`（`Filter`/`FilterChain`/`Exchange`/`@FilterType`；`@Order` 复用现有注解）；`orion-core`（`FilterChainBuilder`、内置 filter、`CommandExchange`/`QueryExchange`、`PipelineBehavior` → `@Deprecated` 委托 shim）；`orion-spring`（`ValidationBehavior` 迁移）；`orion-spring-boot-starter-core`（`MediatorAutoConfig` 注册排序）。
- **验收标准**：①命令链行为与 1.x `PipelineBehavior` 等价（H2 对拍）；②查询走同一抽象但只挂只读 filter（无 Lock/CommandIdempotency）；③`@FilterType` 适用域生效（查询不加锁的边界测试）；④order 排序确定性测试；⑤旧 `PipelineBehavior` 仍可用（deprecation warning）。
- **依赖**：P2-1。
- **引用**：03 §2；06 §3.2(P2)；Wow `filter/*.kt`；tram `BuiltInMessageHandlerDecoratorOrder.java`。

### P2-3 事件分发并入 Filter 链 + `EventHandlerInvoker` 迁出 `orion-core`

- **范围**：（a）依 P2-1 边界，把 **DomainEvent 进程内分发**接入 Filter 链——新增 `EventExchange`，`EventProcessingStrategy`（`orion-core/event/process`，SYNC/ASYNC/AUTO）退化为事件链 `DispatcherFilter` 内部派发细节。**事件链默认只挂 `TracingFilter` + `EventDispatcherFilter`**；不复用 `ValidationFilter`（事件是既成事实）。未来需事件校验时另起 `EventGuardFilter`，不复用 command/query validation。IntegrationEvent 的 Outbox→Redis 发布路径不进 Filter 链。（b）消化 P1-9 carve-out：`EventHandlerInvoker` 类型变量提升后迁至 `orion-event-core`，旧位置留 `@Deprecated` shim。
- **影响文件**：`orion-event-core`（`EventExchange`、`DispatcherFilter` 事件分支、`EventHandlerInvoker` 新位置）；`orion-event-bus-inmemory`（`InMemoryEventBus` 改走链，承接 P0-8 mode 派发）；`orion-core`（`EventProcessingStrategy` 收敛 + `EventHandlerInvoker` shim）；`orion-integration-test`（`ShimInterfaceCompatTest` 更新边界用例）；enforcer/ArchUnit 规则收窄 allow-list。
- **验收标准**：①P0-8 的 SYNC/ASYNC/AUTO 在 Filter 链下回归等价；②IntegrationEvent 发布路径（Outbox）不受影响（IT 回归）；③`EventHandlerInvoker` 在 event-core，core 仅留 shim；④`ShimInterfaceCompatTest` + 边界守卫全绿；⑤旧依赖路径编译可用（deprecation warning）。
- **依赖**：P2-1、P2-2。
- **引用**：03 §2；`acceptance/p0-8-inmemory-eventbus-strategy.md`；`acceptance/README.md` §遗留 #7。

### P2-4 `OutboxRecord` `event_type`/`schema_version` 一等字段 + `EventTypeRegistry`（最小闭环）+ Flyway 引入

- **范围（明确边界——元数据落库 + registry 最小闭环 + Flyway 依赖引入）**：
  - **前置：`event_type` 列冲突让位（v6/v8 裁决）**。`OutboxEvent` 实体现有 `eventType`（`DOMAIN`/`INTEGRATION` 枚举）映射列名即 `event_type`，与本任务新增的业务事件类型列同名冲突。`V2_0_0_050` **先** `RENAME COLUMN event_type TO event_kind`（MySQL 8 INPLACE），**再** ADD 新列；实体字段 `eventType` → `eventKind`（`@Column(name = "event_kind")`）。`OutboxEventEntity.getEventType()` 保留为**抽象兼容主入口**（`@Deprecated`，旧实现零破坏），新增 `getEventKind()`/`getEventTypeName()`/`getSchemaVersion()` 均为 default 方法，下一大版本再删除旧入口。
  - **In-scope**：`OutboxRecord.eventType()`/`schemaVersion()`（03 §3 接口已含）；JPA 实体映射 + 写入填充；Flyway `V2_0_0_050__outbox_event_type.sql`（outbox_event：`event_type`→`event_kind` 改名 + 加新列）+ `V2_0_0_051__event_record_event_type.sql`（**event_record 在 `orion-jpa`**，04 §1；该表无同名冲突，直接加列）；`EventTypeRegistry` 的 `register(type,version,class)`/`resolve(type,version)` 接口 + 纯 Java 默认实现在 `orion-event-core`；Spring 扫描注册（`BeanPostProcessor`/`@Configuration`）在 `orion-spring-boot-starter-core`；`event_class`→`event_type` 双写 + 读优先回退；`orion.event.allowed-packages` 白名单；**正式引入 Flyway 依赖但默认 opt-in**（坐实 `acceptance/README.md` §遗留 #2，业务显式 `spring.flyway.enabled=true` 后启用迁移）。
  - **Out-of-scope（明确留给后续）**：`findUpgrader` 升级链实现 → P2-5（P2-4 仅保留接口签名，可先返回空 Optional）；序列化 **codec 抽象** → P2-8（P2-4 复用现有序列化路径，不动 Gson 耦合）；`stream_id`/`sequence_no` → P2-6。
- **影响文件**：`orion-outbox-core`（`OutboxRecord` 接口）；`orion-core`（`OutboxEventEntity` 接口：新增 default 元数据方法 + `getEventType()` 抽象兼容锚点）；`orion-outbox/orion-outbox-jpa`（实体 `eventKind` 改名 + 新 `eventType`/`schemaVersion` 字段 + 双写 + `V2_0_0_050`）；`orion-jpa`（`entity/DomainEventRecord` 加列 + `V2_0_0_051`）；`orion-event-core`（`EventTypeRegistry` 接口 + 默认实现 + 注解）；`orion-spring-boot-starter-core`（`EventTypeRegistryAutoConfiguration` / `EventTypeRegistryBeanPostProcessor` Spring 扫描注册）；`orion-spring-boot-starter-jpa`（Flyway runtime 依赖 + 默认 opt-in 属性）。
- **验收标准**：①新事件 `event_type`/`schema_version` 正确落库；②历史 `event_class` 数据按回退路径仍能反序列化（IT）；③`resolve(type,version)` 命中正确类；④非白名单包加载被拒，且包名前缀兄弟路径不被误放行；⑤`OutboxMigrationIT` / `OutboxIndexMigrationIT` 风格验证（ScriptUtils 真容器）——**含 `event_kind` 改名路径：老库带 `DOMAIN`/`INTEGRATION` 数据执行 050 后值无损、新老列并存正确**；⑥Flyway runtime 依赖引入但默认 `spring.flyway.enabled=false`，业务可显式 opt-in；⑦P1 既有库（已通过 ScriptUtils 或手工应用 010~040，但无 `flyway_schema_history`）在 opt-in 后升级到 P2：`baseline-on-migrate=true`，`baseline-version=2.0.0.040`（已应用的最后一个 pre-P2 版本），Flyway 只跑 050+；已有 `flyway_schema_history` 的库按正常迁移；空库纯 Flyway 全量推迟；⑧ArchUnit 验证 `orion-event-core` 不依赖 Spring；⑨`getEventType()` 保持 `@Deprecated` 抽象兼容主入口，新增 default 方法行为等价且旧实现编译可用。
- **依赖**：无（与 P2-7 并行）；与 P2-6 共享 `outbox_event` 迁移窗口（脚本编号串行）。
- **引用**：03 §3/§5；04 §1/§4；06 §6.3/§9.2；`acceptance/README.md` §遗留 #2；Wow `EventMetadata.kt`；tram `DomainEventNameMapping.java`。

### P2-5 `EventUpgrader` + 事件 Schema 升级链（API + 纯 Java 默认 + fake codec 测试）

- **范围（明确边界——只做 upgrader API + registry 查找 + fake codec 测试，不改生产序列化路径）**：`EventUpgrader` 接口在 `orion-event-core`（按 `(eventType, fromVersion)` 注册，`@Order` 排序）；`EventTypeRegistry.findUpgrader(type, from, to)` 返回升级链（P2-4 签名返回空 Optional 的部分在此实现）；反序列化时序——**先按 `schema_version` 升级旧 JSON，再 `resolve` 反序列化**（照搬 Wow `EventUpgraderFactory.upgrade(DomainEventRecord)`）。`EventUpgraderFactory`（纯 Java，`ConcurrentHashMap` 分组，`@Order` 排序）在 `orion-event-core`；Spring 注册（`@Configuration`）在 `orion-spring-boot-starter-core`。**测试**：用 fake codec（简单 JSON→Map）验证升级链端到端。**真实 Redis/Outbox 反序列化接入迭代到 P2-8 完成**（P2-8 接管真正 codec 后，替换 fake codec 为生产 codec，联测跑通）。
- **影响文件**：`orion-event-core`（`EventUpgrader` 接口 + `EventUpgraderFactory` 默认实现 + 升级链应用点）；`orion-spring-boot-starter-core`（`EventUpgraderAutoConfiguration` Spring 注册）；`orion-test-support-core`（升级断言 DSL + fake codec）。
- **验收标准**：①`v1` 旧 JSON 经升级器变为 `v2` 后 fake codec 成功解析（单元/集成测试）；②无升级器时原样返回；③多级升级（v1→v2→v3）按 order 顺序应用；④升级只作用 JSON 中间态，不触碰 typed 对象；⑤ArchUnit 验证 `orion-event-core` 不依赖 Spring。
- **依赖**：P2-4（registry 的 `findUpgrader` 签名）。
- **引用**：03 §5；Wow `event/upgrader/*.kt`。

### P2-6 `stream_id`/`sequence_no` 落库（write-only reservation）

- **范围**：`outbox_event` 增 `stream_id`/`sequence_no`，**write-only reservation，2.0 不消费、不提供排序语义**。
  - **派生来源（明确，v9 落地修订）**：写入时取**聚合 ID**（`DomainEventData` 的 `arId`，即 `DomainEvent.arId`）；拿不到时一律 **fallback `event_id`**；历史数据回填也用 `event_id`。**`aggregateType` 前缀推迟 2.1+**——`aggregateType` 仅在上游 `DomainEventEnvelope`，到 outbox 写入点（`EventData`）已被展平不可达，补前缀需贯穿 collector→batch-processor→factory（反向扩大数据模型，超本任务粒度）。不反向扩大数据模型——不新增字段到 payload，只在写入端从已有元数据派生。`sequence_no` 初期**固定 0**；文档明确「2.0 不保证 stream 内顺序」，2.1+ 启用时才单调递增。
  - Flyway `V2_0_0_052__outbox_stream_meta.sql`（orion-outbox-jpa）：ADD COLUMN(stream_id NULL / sequence_no NOT NULL DEFAULT 0) → 回填 `UPDATE ... SET stream_id=event_id WHERE stream_id IS NULL` → `idx_outbox_stream(stream_id, sequence_no)`（先回填后加索引）。
  - 此派生规则**细化/修订**了 03 §3 与 04 §1 行 31 的旧默认（commandId → 聚合 `arId`，类型前缀 2.1+），落地同 PR 更新 03 §3 / 04 §1。
- **影响文件**：`orion-outbox-core`（`OutboxRecord.streamId()/sequenceNo()`，03 §3 已含）；`orion-outbox/orion-outbox-jpa`（实体 + 写入填充逻辑 + `V2_0_0_052`）。
- **验收标准**：①新记录按派生规则填充（有聚合 ID 时用 `arId`，无时用 `event_id`；`aggregateType` 前缀推迟 2.1+——v9 修订）；②历史行回填后无 NULL；③`idx_outbox_stream` 建成；④发布端仍逐条投递（语义不变，IT 回归）；⑤验收文档显式声明「不提供排序语义」。
- **依赖**：与 P2-4 共享 `outbox_event` 迁移（`V2_0_0_052` 紧随 `050`，串行 ALTER）。
- **引用**：03 §3 变化点 1；04 §1/§4；Wow `DomainEvent.kt`（aggregateId/sequence）。

### P2-7 `received_event` 消费幂等升级（consumer_id + 复合唯一索引）

- **范围（v6 裁决：不改主键，复合唯一索引实现幂等）**：`received_event`（**实体/仓储在 `orion-jpa`**：`entity/ReceivedEvent`、`repository/JpaReceivedEventRepository`）幂等粒度从「全局 event_id 一次」升级为「每 consumer 一次」。**机制**：保留代理主键 `AUTO_INCREMENT id` 不动（MySQL 直接 DROP PK 因 auto_increment 必须留在 key 中而失败，复合主键还需 `@IdClass` 改造扩散，被否），新增 `consumer_id` 列 + 复合唯一索引 `uk_received_consumer_event(consumer_id, event_id)` 替换现有单列唯一索引 `idx_event_id`（单列唯一会阻塞多 consumer 各消费一次）。迁移脚本：加列（历史行回填 `'__default__'`）→ 按 `(consumer_id, event_id)` 去重保留最小 `id` → `DROP INDEX idx_event_id` + 建复合唯一索引。**consumer_id 取值**：`RedisStreamProperties.consumerGroup`（默认 `${spring.application.name}`），由 `IntegrationEventHandlerInvoker` 注入并写入 `ReceivedEvent`。**幂等语义**：现实现已是 insert-catch（`IntegrationEventHandlerInvoker#consume` 捕获 `DuplicateKeyException` 跳过），本任务把捕获对齐 `DataIntegrityViolationException` 并扩展实体/仓储签名携带 consumerId。语义上仍对标 tram `received_messages` 的 insert-or-fail，仅存储形态用「代理主键 + 唯一约束」代替复合主键。**与 P2-2 `CommandIdempotencyFilter`（命令请求去重）正交——后者是命令侧请求去重，本任务是消费端事件幂等。**
- **影响文件**：`orion-jpa`（`entity/ReceivedEvent` 加 `consumerId` 字段 + 索引注解更新；`repository/ReceivedEventJpaRepository`/`JpaReceivedEventRepository` 签名扩展；`V2_0_0_053__received_event_consumer_idempotency.sql`，含回填 + 去重 + 换索引 + undo）；端口 `ReceivedEventRepository`（`orion-core/event/integration`）签名扩展（旧签名留 `@Deprecated` default 委托）；`orion-spring`（`IntegrationEventHandlerInvoker` 注入 consumerId + 捕获对齐 `DataIntegrityViolationException`）。
- **验收标准**：①同一 `(consumer_id, event_id)` 第二次消费被幂等跳过（IT，真 MySQL）；②不同 `consumer_id` 消费同一 `event_id` 各自成功（多 consumer 场景不再被单列唯一索引阻塞）；③老表有重复 `event_id`（含历史 `'__default__'` 回填后重复）时去重脚本保留最小 `id` 一条、脚本不报错；④与 P0-7 Redis 手动 ACK 协同（重投不重复处理）；⑤旧 `ReceivedEventRepository` 单参签名编译可用（deprecation warning）。
- **依赖**：无（独立表，与 P2-4 并行）。
- **引用**：04 §1；01 §1；tram `SqlTableBasedDuplicateMessageDetector.java`。

### P2-8 `EventJsonCodec` 抽象（event-bus-redis 自持序列化）+ 生产反序列化接入 upgrader

- **范围**：消化 P1-9 carve-out（§遗留 #7）——抽象 `EventJsonCodec`（事件 JSON 编解码端口）在 `orion-event-core`（**纯接口，不引入 Gson**）；`orion-event-bus-redis` 自持 Gson 实现（`GsonEventJsonCodec`）；`Deserializer`/`ReceivedIntegrationEventData` 随之归位；必要的 Spring 装配放 `orion-spring-boot-starter-core`。**生产反序列化接入 upgrader**：codec 的 `decode(byte[], eventType, version)` 在反序列化前调用 P2-5 的 `EventUpgraderFactory.upgrade()` 链（JSON 中间态升级）+ P2-4 的 `EventTypeRegistry.resolve()`（类型路由），迭代完成 P2-5 留的 fake codec 替换为真实 codec。
- **影响文件**：`orion-event-core`（`EventJsonCodec` 接口 + 纯 Java DTO/registry 引用）；`orion-event-bus-redis`（`GsonEventJsonCodec` 实现 + codec 组装）；`orion-spring-boot-starter-core`（`EventJsonCodec` Spring 装配 / `@Bean` 注册）；`orion-core`（摘 Gson，shim 委托）；**`orion-jpa`（v6 补：`ReceivedEvent` / `DomainEventRecord` / `GenericDomainEventData` 构造器直接调 `GsonKit`，需改走 codec 注入路径）**；ArchUnit allow-list 收窄。
- **验收标准**：①`orion-core` 不再依赖 Gson（ArchUnit/enforcer 验证）；②`RedisStreamFidelityIT` typed payload 端到端仍绿（含 upgrader 联测——v1 旧 JSON 经升级链变 v2 后 codec 成功解析）；③ArchUnit 验证 `orion-event-core` 不依赖 Spring；④`orion-jpa` 实体侧序列化改走 codec 后，outbox/event_record/received_event 写入 JSON 与既有数据格式兼容（IT 回归）。
- **依赖**：P2-4（registry）；P2-5（upgrader 链接入点）。
- **引用**：`acceptance/README.md` §遗留 #7；`acceptance/p1-9-boundary-hardening.md`。

### P2-9 P2 集成测试加固（升级装配链 / 消费幂等 / 并发抢占）

- **范围**：在 `orion-integration-test` 补 roadmap p25 三类：①**事件 Schema 升级装配链端到端**（真实 Spring `registry`/`factory`/`codec`/`upgrader`；**非消息流读写链路**）——starter-core 扫描真实 `@RegisteredEvent` v1/v2/v3 + 装配真实 `EventUpgrader`/`EventUpgraderFactory`/`EventTypeRegistry`，再用真实 `GsonEventJsonCodec.decodeWithUpgrade()` 验证 v1 JSON → 升级链 → 目标版本 typed 对象（多级、缺环 fail-fast、无升级器原样）；②消费幂等（重投同一 event_id 不重复处理）——**收口 P2-7 验收 ④**：带真实 Redis listener + JPA `received_event` 的重投幂等端到端（P2-7 已交付每 consumer 一次机制 ①②③，本项补 Redis 重投协同）；③并发抢占在新元数据下回归（扩展 P0-9 `OutboxConcurrencyIT`）。Testcontainers（MySQL 8.4 + Redis 7.2）+ `@DirtiesContext` 隔离（P0-9 flaky 收口范式）。
  - **不做（边界）**：真实消息流 upgrade-on-read（Redis 版本化 envelope、outbox read-path upgrade、`EventTypeRegistry.latestVersion()`）——属生产链路改造，另立。① 仅验证装配链（真实 bean 装配 + 生产 codec），不接入真实消息读写流。**后续**：持久化读路径（`latestVersion` + outbox/event_record upgrade-on-read）已由 **§P2-10** 落地；真实消息流 Redis 在途 envelope 另列 **§P2-11**。
- **影响文件**：`orion-integration-test/.../it/event/EventUpgradeIT.java`（①，`@SpringBootTest` 无容器）、`.../it/event/RedisReplayIdempotencyIT.java`（②，MySQL+Redis）、扩展 `.../it/outbox/OutboxConcurrencyIT.java`（③）；`orion-integration-test/pom.xml` 加 `orion-spring-boot-starter-core`（test scope，① 跨模块装配交汇点）。
- **验收标准**：①三类 IT 全绿；②并入 P0-9 套件后连跑 5 次零 flaky；③禁止 mock Redis/MySQL（用真容器）。
- **依赖**：P2-4（registry）、P2-5（upgrader 链接入点）、P2-7（消费幂等联测）、P2-8（生产 codec `decodeWithUpgrade` 装配链集成验证）。
- **引用**：05 roadmap §1 p25；`acceptance/p0-9-fault-injection-it-suite.md`。

### P2-10 持久化读路径 upgrade-on-read（event_record 加载 + outbox 补偿读）

> 由 P2-9 ① 边界裁决拆出（用户裁决）：P2-8 交付 `EventJsonCodec.decodeWithUpgrade`、P2-9 ① 验证装配链，但**无生产读路径调用**。P2-10 把 upgrade-on-read 接入**携带 `schema_version` 的两条持久化读路径**；Redis 在途版本化 envelope 另列 [§P2-11](#p2-11-redis-在途版本化-envelope生产链路-backlog)。

- **范围**：① `EventTypeRegistry` 加 `latestVersion(type)`（目标版本来源）+ default `resolveForRead(type, storedVersion, json)`（升级编排：`latestVersion`→`findUpgrader`(P2-5)→`resolve`(P2-4)，纯接口零 Gson，返回 `(目标类, 升级后 JSON)`）；② `JpaOutboxEventMapper`（补偿读）与 `GenericDomainEventData.fromRecord`/`JpaDomainEventStore`（事件溯源加载）经 `resolveForRead` + `GsonKit` 反序列化。**opt-in**：仅已注册多版本逻辑类型升级；未注册 FQCN 事件 `latestVersion` 空 → 不升级、维持 className 解析（向后兼容）。不依赖 event-bus-redis 的 codec（jpa 侧 registry + GsonKit 自持）。
- **影响文件**：`orion-event-core`（`EventTypeRegistry` + `DefaultEventTypeRegistry`）；`orion-outbox-jpa`（`JpaOutboxEventMapper`）；`orion-jpa`（`GenericDomainEventData` + `JpaDomainEventStore` + `OrionJpaAutoConfig` 注入可选 registry）；`orion-integration-test`（`UpgradeOnReadIT` + `EventTypeRegistryTest`）。
- **验收标准**：①存储 `schema_version=1` 的 outbox_event / event_record 行读取时升级到最新版本类（真 MySQL IT）；②未注册 FQCN 事件不升级（向后兼容）；③`latestVersion`/`resolveForRead` 单测（多级、无升级器、未注册回退、缺环 fail-fast 透传）；④ArchUnit：event-core 仍零 Spring/Gson，jpa 读路径不新依赖 event-bus-redis。
- **依赖**：P2-4（registry）、P2-5（升级链）、P2-8（codec 抽象，复用其 `decodeWithUpgrade` 同构编排）。
- **引用**：`acceptance/p2-10-upgrade-on-read.md`；收口 P2-8/P2-9 「升级链生产接入」遗留（持久化侧）。

### P2-11 Redis 在途版本化 envelope（消费路径 upgrade-on-read）

> 承接 P2-10 defer：持久化读路径已升级，但 Redis 在途消费仍版本无关。P2-11 让在途消费也能升级——additive 版本化 envelope + 消费侧 dual-path，完全向后兼容（用户裁决 Approach A）。

- **范围**：① 发布侧 `RedisEventBus` 对 `@RegisteredEvent` 事件在 envelope 根注入 `eventType`/`schemaVersion`（未注解 → 原样 legacy envelope）；② `EventJsonCodec.decodeToLatest(json, eventType, fromVersion)`（`GsonEventJsonCodec` 经 P2-10 `registry.resolveForRead` 升到最新版本）；③ `IntegrationEventDeserializer` dual-path——versioned envelope → `decodeToLatest`，legacy/未注解/旧在途 → 原 `topic→TypeResolver→decode` 不变；versioned 失败（registry 缺失等）不退化 legacy，payload 留 null 并保留 PEL 进入 recovery/DLQ。
- **影响文件**：`orion-event-core`（`EventJsonCodec.decodeToLatest`）；`orion-event-bus-redis`（`GsonEventJsonCodec` / `RedisEventBus` 发布注入 / `IntegrationEventDeserializer` dual-path）；`orion-integration-test`（`RedisVersionedUpgradeIT` + `GsonEventJsonCodecTest`）。
- **验收标准**：① `@RegisteredEvent` v1 事件经 publish→真 Redis→consume 升级到最新版本类（含升级字段）；② 未注解事件不注入版本、走 legacy；③ P2-11 前的无版本 envelope 仍可消费（向后兼容）；④ `decodeToLatest` 单测（升级 / 已最新不升 / registry 缺失抛错）；⑤ ArchUnit/PackageCycleTest 绿。
- **依赖**：P2-8（codec）、P2-10（`resolveForRead`/`latestVersion`）。
- **引用**：`acceptance/p2-11-redis-versioned-envelope.md`；收口 P2-8/P2-10 「Redis 在途升级」遗留。

---

## 4. 任务依赖与并行机会

```mermaid
flowchart TD
    P21[P2-1 双总线 ADR + Filter 边界 + Flyway 终裁]
    P22[P2-2 命令/查询 Filter 链]
    P23[P2-3 事件并入 Filter + Invoker 迁出]
    P24[P2-4 event_type/schema_version + Registry + Flyway 引入]
    P25[P2-5 EventUpgrader API + 纯 Java + fake codec 测试]
    P26[P2-6 stream_id/sequence_no 落库]
    P27[P2-7 received_event 消费幂等<br/>consumer_id + 复合唯一索引]
    P28[P2-8 EventJsonCodec 抽象 + 生产 codec 接入 upgrader]
    P29[P2-9 集成测试加固]

    P21 --> P22
    P21 --> P23
    P22 --> P23
    P24 --> P25
    P24 --> P28
    P25 --> P28
    P24 -. 共享 outbox_event 迁移 .-> P26
    P24 --> P29
    P25 --> P29
    P27 --> P29
    P28 --> P29
```

**并行机会：** ①数据层 P2-4/P2-6/P2-7 与拦截器线 P2-2（待 P2-1）可并行；②P2-4 与 P2-7 改不同表可并行；P2-6 紧随 P2-4 的 Flyway 窗口（同表串行编号）；③P2-5 完成后 P2-8 才接真正产线codec，P2-9 联测收口。
**关键路径：** `P2-1→P2-2→P2-3` 与 `P2-4→P2-5→P2-8→P2-9`，两线在 P2-9 汇合。
**P2-10 / P2-11 不单列入上图**：二者均已落地，非 P2-1..P2-9 关键路径故不画入上图——P2-10（持久化读路径 upgrade-on-read）依赖 P2-4/P2-5/P2-8；P2-11（Redis 在途版本化 envelope）依赖 P2-8/P2-10。两者由 P2-9 ① 边界裁决拆出。

---

## 5. 数据迁移与兼容（Flyway）

> **终裁已定：P2-4 正式引入 Flyway 依赖**（坐实 `acceptance/README.md` §遗留 #2）。P2 开始引入事件 schema 演进（P2-5），有序版本化迁移价值上升，继续 ScriptUtils-only 会让迁移生命周期管理复杂化。

**编号已扫描确认**：现有 `classpath:db/migration` max = `V2_0_0_040__event_record_unique.sql`（orion-jpa）；outbox-jpa 至 `030`。**P2 脚本从 `050` 起**，落地前再扫一次确认无新增冲突。

| 脚本（模块） | 内容 | 任务 |
| --- | --- | --- |
| `V2_0_0_050__outbox_event_type.sql`（orion-outbox-jpa） | **先** `RENAME COLUMN event_type TO event_kind`（现有 DOMAIN/INTEGRATION 枚举列让位，v6/v8 裁决）→ **再** `outbox_event` 加 `event_type`（`VARCHAR(255) NULL`）/`schema_version`（`INT NOT NULL DEFAULT 1`） | P2-4 |
| `V2_0_0_051__event_record_event_type.sql`（orion-jpa） | `event_record` 加 `event_type`（`VARCHAR(255) NULL`）/`schema_version`（`INT NOT NULL DEFAULT 1`）（无同名冲突，直接加列） | P2-4 |
| `V2_0_0_052__outbox_stream_meta.sql`（orion-outbox-jpa） | `outbox_event` 加 `stream_id`/`sequence_no` → 回填 → `idx_outbox_stream` | P2-6 |
| `V2_0_0_053__received_event_consumer_idempotency.sql`（orion-jpa） | `received_event` 加 `consumer_id`（回填 `'__default__'`）→ 去重 → `DROP INDEX idx_event_id` + `ADD UNIQUE KEY uk_received_consumer_event(consumer_id, event_id)`（**不动主键**，v6 裁决） | P2-7 |

- **`event_class`→`event_type` 双写生命周期**（04 §4）：2.0 双写 + 读优先回退；2.1 移除 event_class 读取；2.2 删列。
- 每脚本配 undo；MySQL `ALGORITHM=INPLACE, LOCK=NONE`，先 ADD NULL 列 → 回填 → 加索引。
- **Flyway 引入方式**：运行时依赖由 `orion-spring-boot-starter-jpa` 拉入（`org.flywaydb:flyway-core` + MySQL 场景的 `org.flywaydb:flyway-mysql`，版本由 `orion-bom` 统管）；迁移 SQL 脚本仍由 `orion-jpa` / `orion-outbox-jpa` 各自提供（放在各自 `resources/db/migration/` 下）；实现模块测试需要 Flyway 时加 `test` scope。starter-jpa 默认注入 `spring.flyway.enabled=false`，避免空库首次启动在基础表创建前执行增量 ALTER。业务显式 `spring.flyway.enabled=true` 后，`spring.flyway.baseline-on-migrate=true`、`spring.flyway.baseline-version=2.0.0.040`（配置值用 Flyway 版本号格式、不带 `V` 前缀）生效，确保既有无-history 库只跑 050+，不重跑 010~040；已有 `flyway_schema_history` 的库按正常迁移；空库纯 Flyway 全量推迟到补 baseline CREATE 脚本后单独立项。

---

## 6. P2 阶段验收门禁

| 检查项 | 要求 |
| --- | --- |
| 测试通过 | P0-9 套件 + P2 新增 IT 全绿；连跑 5 次零 flaky |
| 依赖方向 | P1-1/P1-9 ArchUnit + enforcer 不被破坏；P2-3/P2-8 收窄 allow-list 后更严 |
| Spring 隔离 | `orion-event-core` 不依赖 Spring（ArchUnit 验证）；Spring 注册器在 `orion-spring-boot-starter-core` |
| 兼容性 | `event_class` 旧数据可反序列化；旧 `PipelineBehavior`/旧依赖路径编译可用（deprecation warning）；业务零改动升级 |
| 迁移可回滚 | 每个 `V2_0_0_05x` 有 undo；2.0-M2 保留可回滚窗口 |
| 文档同步 | 改动 03/04 接口/SQL 须同 PR 更新；每任务落 commit 即写 `acceptance/p2-x-*.md` + 更新索引 |

---

## 7. 不在 P2 范围（推迟 2.1+，见 [`08-future-evolution.md`](./08-future-evolution.md)）

完整 `DomainEventStream` + batch 发布；`NamedAggregate` 四元组 + 多租户；`orion-compiler`（APT）；Reactor 适配；Kafka/RabbitMQ + CDC/Polling + Offset/Cursor。

---

## 8. 决策记录（review round 3 + 代码交叉验证 round 4 已定）

**已定决策（round 1 + round 2）：**

1. **双总线裁决 = A（维持双总线）**。P2 不改发布模型；B 列 P3/P4 演进候选；C 与 08 定位冲突，不纳入。
2. **文档形态 = 独立 `09-execution-plan-p2.md`**。09 Chunk 3 收为「里程碑 + 链接」。
3. **任务粒度 = 11 个落地任务（P2-1..P2-11）**。P2-9 EventHandlerInvoker 迁出并入 P2-3；P2-6 stream 元数据保留独立。**P2-10（持久化读路径 upgrade-on-read）+ P2-11（Redis 在途版本化 envelope）由 P2-9 ① 边界裁决（2026-06）拆出并落地**——升级链在持久化读 + Redis 在途消费两侧均生产生效。
4. **`schema_version` 类型 = `int`**（`INT NOT NULL DEFAULT 1`，Java `int`）。升级链需稳定全序 + 索引紧凑。
5. **Flyway 终裁 = 正式引入 Flyway 依赖但默认 opt-in**（P2-4 坐实 `acceptance/README.md` §遗留 #2）。starter-jpa 拉入 runtime 依赖并默认 `spring.flyway.enabled=false`；生产需要 Flyway 托管迁移时显式开启；IT 用 ScriptUtils/Flyway API 验证。
6. **模块边界**：`orion-event-core` 只放接口、纯 Java 默认实现、注解（无 Spring 依赖）；Spring 扫描器（`BeanPostProcessor`/`@Configuration`/AutoConfiguration）归 `orion-spring-boot-starter-core`，ArchUnit 验证。
7. **Filter 适用域对齐**：事件链默认只挂 `TracingFilter` + `EventDispatcherFilter`；不复用 `ValidationFilter`。未来事件校验另起 `EventGuardFilter`。
8. **P2-5/P2-8 序列化链分层**：P2-5 只做 upgrader API + registry 查找 + fake codec 测试（纯 Java，不改生产序列化路径）；P2-8 接管真实 Redis/Outbox codec 并接入 upgrader。`EventJsonCodec` 接口放 `orion-event-core`（纯接口，不引入 Gson）；Gson 实放 `orion-event-bus-redis`；Spring 装配放 `orion-spring-boot-starter-core`。
9. **stream_id 派生来源**（v9 落地修订）：取聚合 ID（`DomainEventData.arId`），拿不到一律 fallback `event_id`；历史回填用 `event_id`。**`aggregateType` 前缀推迟 2.1+**——`aggregateType` 仅在上游 `DomainEventEnvelope`，到 outbox 写入点 `EventData` 已展平不可达，补前缀超本任务粒度。不反向扩大数据模型。
10. **Flyway 引入策略**：运行时依赖由 `orion-spring-boot-starter-jpa` 拉入（`flyway-core` + `flyway-mysql`，版本由 `orion-bom` 管理）；迁移 SQL 由 `orion-jpa` / `orion-outbox-jpa` 各自提供；默认 `spring.flyway.enabled=false`，业务显式开启后 `baseline-on-migrate=true` + `baseline-version=2.0.0.040`（pre-P2 最后一个已有脚本，配置值用版本号格式）确保既有无-history 库只跑 050+；空库纯 Flyway 全量推迟到 baseline CREATE 脚本单独立项。

**round 4 新增决策（2026-06-11 代码交叉验证）：**

11. **`event_type` 列冲突 = 旧列改名 `event_kind`**。`OutboxEvent` 现有 `eventType`（DOMAIN/INTEGRATION 枚举）映射列与 P2-4 新列同名。裁决：`V2_0_0_050` 先 `RENAME COLUMN event_type TO event_kind` 再加新列；实体字段改 `eventKind`；`OutboxEventEntity.getEventType()` 保留为 `@Deprecated` 抽象兼容主入口，新增 `getEventKind()` default 委托它。被否选项「新列改名 `event_name`」：需全量改写 03/04/09-p2 文档口径且偏离 tram/Wow 的 `event-type` 习惯命名。
12. **`received_event` 幂等 = 代理主键 + 复合唯一索引**（修订原「复合主键」方案）。保留 `AUTO_INCREMENT id`，新增 `consumer_id` 列 + `uk_received_consumer_event(consumer_id, event_id)` 替换单列 `idx_event_id`；幂等靠 insert-or-fail 唯一约束冲突（捕获 `DataIntegrityViolationException`）。被否选项「复合主键严格对标 tram」：MySQL DROP PK 受 auto_increment 约束阻塞、JPA `@IdClass` 改造扩散，超 1-3 天任务粒度。`consumer_id` 取值 = `RedisStreamProperties.consumerGroup`（默认 `${spring.application.name}`），历史行回填 `'__default__'`。

**修订项（round 2~4 相对前轮的调整，已融入正文，此处仅记录差异溯源）：**

- R2-① Flyway 终裁：从「推荐/待终裁」提升为 P2-4 正式引入，补充 baseline 策略与双场景验收。
- R2-② Flyway 依赖描述：`spring-flyway` 修正为 `org.flywaydb:flyway-core` + `flyway-mysql`，口径统一为「runtime 由 starter-jpa 拉入，SQL 由 jpa/outbox-jpa 各自提供」。
- R2-③ P2-8 Gson 归属：定死 `orion-event-core` 只放接口不引入 Gson，Gson 实现放 `orion-event-bus-redis`，Spring 装配放 `orion-spring-boot-starter-core`。消除「视 ArchUnit 边界定」的不确定性。
- R2-④ P2-9 依赖：补写 P2-8 为显式依赖。
- R2-⑤ §8 尾部：原「6 条已定决策 + 3 条 follow-up」修正为实际口径——10 条已定决策 + 5 条修订项（无独立 follow-up 小节，两轮 review 产生的调整已融入正文 + 记录为修订项溯源）。
- R3-① Flyway baseline 策略修正：`baseline-version` 不能设为「首个 P0 迁移版本」（会重跑 010~040），修正为 `V2_0_0_040`（pre-P2 最后一个已有脚本）。验收从两场景扩展为三场景（空库全量 / 既有无-history baseline / 既有有-history 正常迁移）。
- R3-② P2-9 依赖正文补全 P2-8 + 修正 `consum幂等` 拼写为「消费幂等」。
- R4-①（v6）P2-4 `event_type` 列冲突：交叉验证发现实体现有 `eventType` 枚举列同名冲突，原计划「直接 ADD COLUMN」会失败；裁决见 §8 决策 #11。
- R4-②（v6）P2-7 机制修订：原「MODIFY PRIMARY KEY」非合法 MySQL 语法且受 auto_increment 约束阻塞，现表亦无 `consumer_id` 列；改为「代理主键 + 复合唯一索引」，裁决见 §8 决策 #12。
- R4-③（v6）P2-8 影响文件补 `orion-jpa`（实体构造器直调 `GsonKit` 的三处调用点）。
- R4-④（v6）`baseline-version` 配置值格式修正：`V2_0_0_040` → `2.0.0.040`。
