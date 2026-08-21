# 02 · 架构、模块与 Starter

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`03-abstractions.md`](./03-abstractions.md) · [`04-data-layer.md`](./04-data-layer.md) · [`08-future-evolution.md`](./08-future-evolution.md)

本文档定义 2.0 GA 的模块清单、依赖方向、CI 强制约束、Starter 拆分细节。
2.1+/2.2+ 的预留模块在末尾"2.1+ 预留模块"小节列出，**不在 2.0 主线构建**。

> **历史目标边界**：§1～§4 保留 2.0 GA 的目标树、目标依赖图与当时的约束措辞，不能被当作
> 2.2 reactor 清单。2026-07-29 的当前解释、已交付投影与已退役模块统一见文末 §5；该补充不回写
> 原图，避免把历史设计证据伪装为现状。

---

## 1. 目标模块结构（2.0 GA）

```text
Orion 2.0
├── orion-bom                       依赖版本声明（业务侧 import）
├── orion-dependencies              内部依赖管理（plugin、processor 版本）
│
├── orion-api                       【纯业务契约层】零基础设施依赖，业务工程仅引用此包
│   ├── command                     Command / CommandHandler 接口、@CommandHandler
│   ├── query                       Query / QueryHandler 接口、@QueryHandler
│   ├── domain                      AggregateRoot 接口、EntityId、DomainEvent、IntegrationEvent
│   ├── messaging                   Message<H,P>、MessageHeaders（POJO，无 Reactor）
│   └── annotation                  注解定义合集（@OnEvent 等）
│
├── orion-event-core                【事件基础设施端口】不归 orion-api
│   ├── EventBus / EventBusImplementation（同步 SPI）
│   ├── EventTypeRegistry / SchemaVersion
│   └── IntegrationEventConverter
│
├── orion-outbox-core               【Outbox 端口】不归 orion-api
│   ├── OutboxRecord / OutboxState
│   ├── OutboxEventStore（含条件更新 + claim + markSucceed / markFailed）
│   └── CompensationExecutor（模板方法抽象，配合调度器扫描 INIT/FAILED）
│
├── orion-lock-core                 【锁端口】不归 orion-api
│   ├── DistributedLock / LockHandle / LockSpec
│   └── （LeaderElection 推迟到 2.1+，不在 2.0 主线）
│
├── orion-core                      【核心实现】依赖 orion-api + 三个 *-core
│   ├── modeling                    AggregateRootSupport（抽象类）、事件挂载、乐观锁
│   ├── mediator                    Mediator、HandlerRegistry、FilterChain
│   ├── filter                      Filter<Exchange> 同步抽象 + 内置 Filter
│   ├── event                       DefaultDomainEventCollector、Dispatcher、in-process 派发
│   ├── outbox                      默认 CompensationExecutor、AFTER_COMMIT 调度模板
│   ├── serialization               EventTypeRegistry 默认实现、JSON 编解码抽象
│   ├── id                          ID 生成（Snowflake、UUID、ULID）
│   └── lock                        本地锁默认实现（不含 LeaderElection，Redisson 锁实现归 orion-lock-redis）
│
├── orion-event-bus-redis           Redis Stream EventBus 实现（手动 ACK、pending retry）
├── orion-event-bus-inmemory        进程内 EventBus（单元测试、轻量场景）
│
├── orion-outbox-jpa                Outbox JPA 适配（条件更新、批量 claim、索引完备）
│
├── orion-persistence-jpa           BaseRepository、DomainEventStore（可选）、ReceivedEvent
│
├── orion-query-jpa                 QueryDSL + JPA 查询 DSL（从 orion-core 剥离）
├── orion-query-mongo               Mongo 查询 DSL（从 orion-infrastructure 剥离；不含 Repository）
│
├── orion-lock-redis                Redisson 分布式锁（修复 isHeldByCurrentThread）
│
├── orion-spring                    与 Spring 框架的适配（独立于 Boot），bean 扫描、注解处理
│
├── orion-spring-boot-starter-core           Mediator + 事件最小集 + inmemory bus
├── orion-spring-boot-starter-jpa            JPA 持久化 + Outbox-JPA
├── orion-spring-boot-starter-redis          Redis Stream + Redis 锁
├── orion-spring-boot-starter              聚合壳 / starter-all 角色（全家桶，保留旧 artifactId 向后兼容；无 -all 后缀 artifact，P1-7）
│
├── orion-test-support              【P0 优先交付】命令/事件 DSL、Outbox 状态断言、Fake EventBus
├── orion-integration-test          【P0 优先交付】Testcontainers + 故障注入测试
│
└── orion-example                   示例应用（拆分为 example-domain / example-application / example-api / example-bootstrap）
```

> **关于 Mongo**：当前仓库的 `orion-mongo/` 目录已不在父 pom 中、且无源码（仅遗留 `target/`）。
> 2.0 GA **不交付** Mongo 持久化能力，**只**从 `orion-infrastructure` 剥离出 `orion-query-mongo`（即原 `MongoQueryBuilder` 等查询工具）。
> 完整的 `orion-persistence-mongo`（聚合根 Mongo 仓储 + Mongo Outbox）与 `starter-mongo` 推到 2.1+，触发条件为「存在业务方明确使用 Mongo 持久化聚合」。

> **业务模块依赖契约例外（[ADR-0003](./adr/0003-event-metadata-window.md) §2.3 裁决）**：上方「业务工程仅引用 `orion-api`」是**默认场景**——「只发本地事件」的业务模块确实仅需 `orion-api`。但「**对外发布事件**」的业务模块须**同时依赖 `orion-event-core`**（取 `@RegisteredEvent`，schemaVersion 锚点所在）。`@Published` 在 `orion-api`、`@RegisteredEvent` 在 `orion-event-core`，故跨进程发布场景的依赖图含 `业务 → orion-api + orion-event-core` 这条额外边。已裁决不迁 `@RegisteredEvent` 到 `orion-api`（维持 api 纯度，详见 ADR-0003）。下方 §2 依赖方向图的「业务 → API」边在对外发布场景按此例外扩展。

### 1.1 2.1+ 预留模块（不在 2.0 构建）

```text
├── orion-reactive-api              Mono/Flux 版本 SPI（依赖 reactor-core）
├── orion-reactive-event-bus-*      响应式 EventBus 适配
├── orion-compiler                  APT 生成 META-INF/orion-metadata.json
├── orion-aggregate-naming          NamedAggregate + 多租户路由
├── orion-event-stream              完整 DomainEventStream + atomic batch
├── orion-event-bus-kafka           Kafka EventBus（2.1 已落地，见 ADR-0005）
├── orion-event-bus-rabbitmq        RabbitMQ EventBus
├── orion-projection-core           CQRS 投影 SPI：Projection / ProjectionStore / ProjectionCheckpoint / ProjectionCheckpointStore（2.1 已落地，见 ADR-0006）
├── orion-projection-jpa            JPA 投影参考实现 + projection_checkpoint（2.1 已落地，见 ADR-0006）
├── orion-outbox-mongo              Mongo Outbox 适配
├── orion-persistence-mongo         Mongo 聚合仓储 + DomainEventStore（Mongo 版本）
├── orion-spring-boot-starter-mongo Mongo 全家桶 starter
├── orion-outbox-publisher-pipeline 发布管道抽象：OutboxSourceReader / OutboxPublisher / OutboxCursorStore（CDC/Polling 接口位）
├── orion-leader-election           LeaderElection 抽象（多实例发布 / B/C 模式启用）
├── orion-leader-election-redisson  Redisson 实现
├── orion-outbox-cdc-service        独立 CDC 进程（参考实现）
└── orion-compensation-dashboard    补偿可视化前端
```

> **2.1 收口口径（M0）**：`orion-event-bus-kafka` 已由 [ADR-0005](./adr/0005-kafka-event-bus-adapter.md) 的 K0–K6 技术验证落地；`orion-projection-core` / `orion-projection-jpa` 已由 [ADR-0006](./adr/0006-cqrs-projection-abstraction.md) 的 C0–C6c additive 主线落地。任务清单分别见 [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md) 与 [`09-execution-plan-2.1-cqrs.md`](./09-execution-plan-2.1-cqrs.md)。二者均不触发 ADR-0002 的破坏性总线合并门禁。

---

## 2. 依赖方向（2.0 主线）

```mermaid
flowchart LR
    API[orion-api]
    EV_C[orion-event-core]
    OB_C[orion-outbox-core]
    LK_C[orion-lock-core]
    CORE[orion-core]
    BUS_R[orion-event-bus-redis]
    BUS_M[orion-event-bus-inmemory]
    OB_JPA[orion-outbox-jpa]
    P_JPA[orion-persistence-jpa]
    Q_JPA[orion-query-jpa]
    Q_MGO[orion-query-mongo]
    LOCK_R[orion-lock-redis]
    SPRING[orion-spring]
    ST_C[starter-core]
    ST_J[starter-jpa]
    ST_R[starter-redis]
    ST_ALL[starter-all]
    TEST[orion-test-support]
    IT[orion-integration-test]
    EX[orion-example]

    EV_C --> API
    OB_C --> API
    LK_C --> API
    CORE --> API
    CORE --> EV_C
    CORE --> OB_C
    CORE --> LK_C

    BUS_R --> EV_C
    BUS_M --> EV_C
    OB_JPA --> OB_C
    P_JPA --> API
    Q_JPA --> API
    Q_MGO --> API
    LOCK_R --> LK_C
    SPRING --> CORE

    ST_C --> SPRING
    ST_C --> CORE
    ST_C --> BUS_M
    ST_J --> ST_C
    ST_J --> P_JPA
    ST_J --> OB_JPA
    ST_J --> Q_JPA
    ST_R --> ST_C
    ST_R --> BUS_R
    ST_R --> LOCK_R
    ST_ALL --> ST_J
    ST_ALL --> ST_R

    TEST --> API
    TEST --> CORE
    TEST --> BUS_M
    IT --> TEST
    IT --> ST_ALL

    EX --> ST_ALL
    EX --> TEST
```

---

## 3. CI 强制约束

下列约束由 ArchUnit + `maven-enforcer-plugin` 校验，违反者编译失败：

- `orion-api` 只含**业务契约**，不依赖任何基础设施抽象（不依赖 `*-core` / Spring / JPA / Redis / QueryDSL / Reactor），仅依赖 JDK + jakarta.validation。
- `orion-event-core` / `orion-outbox-core` / `orion-lock-core` 仅依赖 `orion-api` + Slf4j；**互相之间不依赖**。
- `orion-core` 依赖 `orion-api` + 三个 `*-core`，**不依赖任何具体 broker / 存储**。
- 所有 `event-bus-*` / `outbox-*` / `persistence-*` / `query-*` / `lock-*` 只依赖对应的 `*-core` 或 `orion-api`，**不依赖 `orion-core`**。
- Starter 不能跨层依赖具体技术包以外的内容（如 `starter-redis` 不能依赖 `outbox-jpa`）。
- `orion-infrastructure` 当前角色被拆解：事件链路 → `orion-core/event`，Mongo 查询 → `orion-query-mongo`。
- 任何模块都**不引入 `reactor-core`**；响应式适配统一走 2.1+ 的 `orion-reactive-*`。

---

## 4. Starter 拆分细节

| Starter | AutoConfiguration 内容 | 默认条件 |
| --- | --- | --- |
| `starter-core` | Mediator、FilterChain、内置 Filter、`orion-event-bus-inmemory`、ID Generator | 总是启用 |
| `starter-jpa` | `BaseRepositoryFactory`、`JpaOutboxEventStore`、Flyway migration（可选）、`DomainEventStore`（可选开关）；C5 投影 registrar 装配缝 | `@ConditionalOnClass(EntityManager.class)` + `orion.jpa.enabled=true`；投影另需显式 `orion-projection-jpa` classpath |
| `starter-redis` | `RedisEventBus`、`RedissonDistributedLock`、Stream Consumer Container | `@ConditionalOnClass(RedisTemplate.class)` + `orion.redis.enabled=true` |
| `starter-all` | 仅作为聚合 jar，依赖 starter-core/jpa/redis；等价当前 `orion-spring-boot-starter` | 向后兼容当前业务 |

> **Mongo 查询**（`orion-query-mongo`）以独立 jar 形式发布，业务工程按需直接依赖；2.0 不提供 starter 包装。
> `orion-spring-boot-starter-mongo`（完整 Mongo 持久化 + Outbox）随 `orion-persistence-mongo` 在 2.1+ 一同立项。

> **C5 投影 opt-in 契约（2.1）**：`starter-jpa` 只持有 `OrionProjectionAutoConfig` 的装配缝，**不传递依赖** `orion-projection-jpa`。业务应用要启用投影，须显式声明 `orion-projection-jpa`，再由 `orion.projection.enabled`（默认 true）控制；未声明该依赖的应用保持既有 JPA/Outbox 行为。聚合 IT 若为这类未 opt-in 应用模拟完整 `@SpringBootApplication` classpath，须在**测试配置**排除两项投影自动配置，不能把测试 classpath 偶然携带的 `projection-jpa` 变成应用隐式能力（M0 #16）。

启动配置示例（**2.0 GA 实际生效的配置 key**，未列出的均为 2.1+ 预案，详见 [`08-future-evolution.md`](./08-future-evolution.md)）：

```yaml
orion:
  event:
    bus:
      type: redis              # 选择 EventBusImplementation（2.0：redis / inmemory）
    serialization:
      allowed-packages:
        - com.acme.event       # EventTypeRegistry 反序列化白名单
  outbox:
    storage: jpa               # 2.0：jpa
    compensation:
      batch-size: 200
      lease-ms: 30000
      max-retries: 10
  lock:
    provider: redisson
    default:
      wait-time-ms: 200
      lease-time-ms: 30000
```

---

## 5. 2026-07-29 · 2.2 终态补充

本节是当前源码与 root reactor 的补充口径，不替换 §1 的 2.0 目标树或 §2 的历史目标图。投影的
additive 边界以 [ADR-0006](./adr/0006-cqrs-projection-abstraction.md) 为准；2.2 破坏性退役、精确
`@Deprecated` manifest 与外部消费者裁决以 [ADR-0007](./adr/0007-shim-retirement.md) 为准。跨文档的
当前对账见[终态架构评审](../project-architecture-review-2.1.md) §2.1～§6.1。

### 5.1 模块与契约终态

| §1 / §1.1 的历史规划项 | 2.2 当前状态 | 终态影响 |
| --- | --- | --- |
| `orion-persistence-jpa` | **未新建**；`orion-jpa` 保持现有持久化 artifact | `BaseRepository`、`DomainEventStore`、`ReceivedEvent` 等能力继续位于 `orion-jpa`；本期不做 relocation。 |
| 2.0 计划中的 JPA 查询 DSL 模块 | 已在 SR-4c 退役，`QuerydslWrapper` 一并删除 | 不提供兼容 jar、迁移 shim 或替代查询抽象；它不再参与 JPA 持久化或投影依赖图。 |
| `orion-query-mongo` | 仍为独立、按需的 Mongo 查询工具模块 | 该保留项不改变 JPA 查询 artifact 的已退役事实。 |
| 两个旧兼容壳 artifact | 已在 SR-2 物理退出 root reactor | 事件/Redis 承载能力由现行 event-bus / lock 模块承担，不能以新壳形式回流。 |
| `orion-projection-core` | 2.1 已交付 | 仅依赖 api 与 event-core，承载 `Projection`、`ProjectionStore`、`ProjectionCheckpoint`、`ProjectionCheckpointStore`。 |
| `orion-projection-jpa` | 2.1 已交付 | JPA 投影参考实现直接拥有 JPA starter；不依赖 starter-JPA 传递或已退役的查询模块。 |
| `CheckpointedProjectionStore` | 2.2 已删除 | `Projection#on(...)` 写入读模型，`ProjectionCheckpointStore#checkpoint(...)` 持久化位点；无 rename shim。 |
| `orion-spring-boot-starter-jpa` | 保持 JPA / Outbox starter，投影仍显式 opt-in | 该 starter 不传递 `orion-projection-jpa`；应用需要投影时仍须显式声明投影实现。 |

### 5.2 终态相关直接依赖边

下图只重画因投影交付、JPA 归属澄清和退役而需要解释的**当前生产直接依赖**，不是 §2 历史目标图的
替换版。已退役的壳与 JPA 查询 artifact 均不作为终态节点；每条边都在下表逐项列出。

```mermaid
flowchart LR
    API["orion-api"]
    EVENT_CORE["orion-event-core"]
    CORE["orion-core"]
    OUTBOX_JPA["orion-outbox-jpa"]
    JPA["orion-jpa"]
    PROJECTION_CORE["orion-projection-core"]
    PROJECTION_JPA["orion-projection-jpa"]
    BOOT_JPA["spring-boot-starter-data-jpa"]
    SPRING["orion-spring"]
    STARTER_CORE["orion-spring-boot-starter-core"]
    STARTER_JPA["orion-spring-boot-starter-jpa"]

    PROJECTION_CORE --> API
    PROJECTION_CORE --> EVENT_CORE
    PROJECTION_JPA --> PROJECTION_CORE
    PROJECTION_JPA --> BOOT_JPA
    JPA --> CORE
    JPA --> OUTBOX_JPA
    JPA --> BOOT_JPA
    SPRING --> PROJECTION_CORE
    STARTER_CORE --> CORE
    STARTER_CORE --> SPRING
    STARTER_JPA --> STARTER_CORE
    STARTER_JPA --> JPA
    STARTER_JPA --> OUTBOX_JPA
```

| 依赖所有者 | 图中当前直接边 | 为什么是终态边界 |
| --- | --- | --- |
| `orion-projection-core` | → `orion-api`、`orion-event-core` | 投影 SPI 保持 port 层，不依赖 core 实现或 JPA。 |
| `orion-projection-jpa` | → `orion-projection-core`、`spring-boot-starter-data-jpa` | **直接**持有 JPA / Spring Boot 编译与运行期边界。 |
| `orion-jpa` | → `orion-core`、`orion-outbox-jpa`、`spring-boot-starter-data-jpa` | 这是当前持久化 artifact 的实际写侧依赖，不另造同义 artifact。 |
| `orion-spring` | → `orion-projection-core` | Spring 层持有投影 SPI 的注册/装配缝，而非 JPA 投影实现。 |
| `orion-spring-boot-starter-core` | → `orion-core`、`orion-spring` | starter-core 继续提供基础装配路径。 |
| `orion-spring-boot-starter-jpa` | → starter-core、`orion-jpa`、`orion-outbox-jpa` | starter-JPA 保持投影 opt-in，不传递 `orion-projection-jpa`。 |

### 5.3 终态约束的可执行归属

- `CoreModulesBoundaryTest` 与 `AdapterModulesBoundaryTest` 守住 projection core / projection JPA 的依赖边界；
  `QueryJpaModuleRetirementGuardTest` 守住已退役 JPA 查询 artifact 的缺席与 projection-JPA 的直接 JPA starter。
- `ShellModuleRetirementGuardTest` 阻止两个旧壳 artifact 回流；
  `DeprecatedManifestRetirementGuardTest` 的 SR-4b-a 历史基线曾为七项；SR-4d 当前要求生产零项，并验证
  已删除的 checkpoint SPI 与最终 deprecated 契约不复现。
- 完整的当前守卫类清单、15 个模块级 Enforcer 配置和 D3 结论见
  [终态架构评审 §4.1 / §5.1](../project-architecture-review-2.1.md)。

### 5.4 SR-4d 当前事件契约（2026-07-29）

SR-4d 将生产 Deprecated 预算从 SR-4b-a 的历史七项收敛为零。事件数据包装的唯一公开层级是
api.event.data；core 的同名包装壳、converter/manager 和 ReceivedEventRepository 的旧单参入口均不存在。
DeprecatedManifestRetirementGuardTest 将这些缺席与零注解作为可执行约束。

DomainEventBatchProcessor 现在只创建领域数据包装、持久化 DOMAIN Outbox 行并发布领域事务事件。直接集成事件的
发布和补偿链仍在各自端口中工作；本次没有形成自动转换的替代实现、ExternalContractFilter、数据库迁移或新的
模块边。

## 6. 2026-07-31 · 2.3 统一事件总线目标

> 权威：[ADR-0008](./adr/0008-unified-event-model-and-bus.md) ·
> 计划：[`09-execution-plan-2.x-unified-bus.md`](./09-execution-plan-2.x-unified-bus.md)

§5.4 是 SR-4d 后、U 线前的 2.2 事实快照。2.3 终态变更为：

- `orion-api` 只保留统一 `DomainEvent` 业务事件模型；api/core `IntegrationEvent` 和
  `IntegrationEventData` 家族在 U5 删除；
- `orion-event-core` 的 `EventBus` 是单一门面，`DeliveryPlanner` 在活动事务内生成
  LOCAL/DISTRIBUTED per-channel Outbox 快照；
- Redis/Kafka 实现中性 `EventBusImplementation.publish(OutboxDelivery)`，不再绑定 Integration payload；
- broker 消费使用实现 `DomainEventEnvelope<T>` 的中性 `ReceivedEventEnvelope<T extends DomainEvent>`，
  本地与远端命中统一 handler 注册面；
- `ReceivedEventRepository` 仍是 JPA receipt 端口，但 save 入参改为
  `DomainEventEnvelope<? extends DomainEvent>`；表和 `(consumer_id,event_id)` 唯一语义不变；
- `orion-spring` 的双 committed-event/listener 合为单路径；无 broker、无事务和 LOCAL_FIRST 缺 receipt
  均 fail-fast；
- Projection SPI、checkpoint、Redis/Kafka 失败闭环与单 broker 互斥不因总线合并改变。

U0 只冻结上述边界，尚未改变 §5.2 所画的当前 2.2 依赖图。实际模块边由 U3～U5 逐步替换，并由 U7
终态守卫重新冻结。

### 6.1 U7 终态 codec 所有权与接收流

U7 新增 `orion-event-codec-gson`，依赖方向固定为：

```text
orion-event-bus-redis ─┐
                       ├─> orion-event-codec-gson ─> orion-event-core
orion-event-bus-kafka ─┘                         ├─> orion-api
                                                 └─> Gson
```

`orion-event-core` 仍保持零 Gson；Redis/Kafka adapter 不再各自持有 Gson codec 或 canonical 根字段
解析器。共享 decoder 的两阶段 API 是 `parse -> decode`：先解析并校验 canonical metadata 与 payload
shape，adapter 在两阶段之间校验 broker topic/key，随后共享层完成 typed decode/origin 校验，adapter
只派生 `BrokerPosition` 并组装 `ReceivedEventEnvelope`。该顺序保持 payload shape、broker mismatch、typed
decode、origin 的既有错误优先级。

`com.orion.event.codec.gson` 是 Orion 内置实现包，不是新增扩展面；`TreeEventJsonCodec` 也是 package-private
性能能力。外部扩展唯一 SPI 仍是 `orion-event-core` 的 `EventJsonCodec`，自定义实现自动走 String fallback。
终态 manifest、模块 Enforcer 与 ArchUnit 守卫共同禁止 adapter-specific codec 回流。
