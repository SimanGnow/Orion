# 重构后架构评审 · 当前分层与依赖 vs 目标架构（2.1 时点）

> 基线文档：[`project-architecture-analysis.md`](./project-architecture-analysis.md)（重构前）
> 目标文档：[`project-refactor-plan/02-architecture.md`](./project-refactor-plan/02-architecture.md)（2.0 GA 目标 + 2.1 预留）
> 评审时点：2026-07-17，分支 `refactor/2.1-c0-adr-0006-cqrs-projection`（含 K6 Kafka 主线收口 + C0 ADR-0006）

## 1. 结论

**当前架构整体符合 02-architecture 的目标依赖方向**。2.0 GA 规划的分层（api → *-core 端口 → core 实现 → 技术适配 → starter → example）已全部落地，重构前最突出的问题（`orion-infrastructure` 反向耦合 `orion-outbox-jpa`）已消除。存在 **4 处与 02 §3 CI 约束字面不一致的偏差**，其中 3 处为已裁决/已文档化的接受项（见 §5），1 处建议补充口径说明（`orion-jpa` 的持久化聚合角色）。

## 2. 当前模块清单 vs 目标模块清单

> **历史快照边界（2026-07-17）**：本节至 §6 中紧随其后的原有表格、依赖图和偏差判断，
> 记录的是当日 C0 / K6 时点；其中出现的旧 artifact、壳模块或旧守卫名仅作历史证据。
> 各节末尾的“2026-07-29 · 2.2 终态对账”才是当前源码与 reactor 的解释口径，且不改写原快照。

| 目标模块（02 §1） | 当前实际 | 状态 |
| --- | --- | --- |
| orion-bom | orion-bom | ✅ 落地（未见独立 orion-dependencies，版本管理并入 bom/root pom） |
| orion-api | orion-api（零 orion 依赖） | ✅ 落地 |
| orion-event-core / orion-outbox-core / orion-lock-core | 同名模块 | ✅ 落地（outbox-core 额外依赖 event-core，见 §5-D1） |
| orion-core | orion-core → api + 三个 *-core | ✅ 与目标完全一致 |
| orion-event-bus-redis / -inmemory | 同名模块 | ✅ 落地（redis 依赖 orion-core，见 §5-D2） |
| orion-event-bus-kafka（2.1 预留 → 在建） | 已落地 + starter-kafka | ✅ 2.1 Kafka 主线（ADR-0005）K0~K6 完成 |
| orion-outbox-jpa | orion-outbox/orion-outbox-jpa | ✅ 落地（依赖 orion-core，见 §5-D2） |
| orion-persistence-jpa | **未新建**，由旧 `orion-jpa` 承担该角色 | ⚠️ 命名偏差，见 §5-D3 |
| orion-query-jpa / orion-query-mongo | 同名模块，仅依赖 orion-api | ✅ 落地 |
| orion-lock-redis | orion-lock-redis → lock-core | ✅ 落地 |
| orion-spring | orion-spring → api + core + event-core + outbox-core | ✅ 落地 |
| starter-core / starter-jpa / starter-redis / starter（all） | 四个 starter + starter-kafka（2.1 新增） | ✅ 落地，依赖链与目标图一致 |
| orion-test-support | 拆得更细：test-support-core + test-support-jpa | ✅ 落地（比计划更细，方向一致） |
| orion-integration-test | 同名模块（含 ArchUnit 边界守卫套件） | ✅ 落地 |
| orion-example 四拆 | example-domain / -application / -api / -bootstrap | ✅ 落地 |
| orion-projection-core / -jpa（2.1 在建，ADR-0006） | **尚未建模块** | ⏳ 符合进度：C0（ADR）已完成，C1~C6b 待执行 |
| 旧 orion-infrastructure / orion-redis | 保留为 `@Deprecated` 纯转发壳 | ✅ 兼容层，ArchUnit `ShellModulesBoundaryTest` 强制壳形态 |

### 2.1 2026-07-29 · 2.2 终态模块对账

本小节补充而不改写上表。当前 root reactor 已不含已退役的壳模块或 JPA 查询 artifact；下表只列终态
需要辨明的模块与契约归属。

| 终态关注项 | 当前事实 | 裁决 / 证据 |
| --- | --- | --- |
| JPA 持久化能力 | `orion-jpa` 继续承载 `BaseRepository`、`DomainEventStore`、`ReceivedEvent` 等持久化能力 | **D3 已关闭**：保留既有 artifactId，不新建 `orion-persistence-jpa`；JPA 查询 artifact 已退役，不再参与此依赖图。见 [ADR-0007 §3.6.1](./project-refactor-plan/adr/0007-shim-retirement.md)。 |
| CQRS 投影 SPI | `orion-projection-core` 已交付，直接依赖 `orion-api` 与 `orion-event-core` | `Projection`、`ProjectionStore`、`ProjectionCheckpoint`、`ProjectionCheckpointStore` 的边界由 [ADR-0006 §2.2](./project-refactor-plan/adr/0006-cqrs-projection-abstraction.md) 规定。 |
| JPA 投影实现 | `orion-projection-jpa` 已交付，直接依赖 `orion-projection-core` 和 `spring-boot-starter-data-jpa` | 直接 JPA starter 是该模块自己的编译/运行边界；不经已退役的查询模块传递。见 [ADR-0007 §3.6.1](./project-refactor-plan/adr/0007-shim-retirement.md)。 |
| 合并 checkpoint SPI | `CheckpointedProjectionStore` 已删除，无 rename shim 或兼容别名 | 读模型写入归 `Projection#on(...)`，位点持久化归 `ProjectionCheckpointStore#checkpoint(...)`；同资源 JPA 事务与异构存储的幂等语义不变。见 [ADR-0006 §7](./project-refactor-plan/adr/0006-cqrs-projection-abstraction.md) 与 [ADR-0007 §3.9](./project-refactor-plan/adr/0007-shim-retirement.md)。 |
| 兼容壳 | 两个 SR-2 壳 artifact 均不存在于 root reactor 与生产源码 | 由 `ShellModuleRetirementGuardTest` 持续检查目录、生产源码和构建引用的缺席。 |

## 3. 当前实际依赖图（从各模块 pom 提取，compile scope）

```mermaid
flowchart LR
    API[orion-api]
    EV_C[orion-event-core]
    OB_C[orion-outbox-core]
    LK_C[orion-lock-core]
    CORE[orion-core]
    BUS_M[event-bus-inmemory]
    BUS_R[event-bus-redis]
    BUS_K[event-bus-kafka]
    OB_JPA[orion-outbox-jpa]
    JPA[orion-jpa ≈ persistence-jpa]
    Q_JPA[orion-query-jpa]
    Q_MGO[orion-query-mongo]
    LOCK_R[orion-lock-redis]
    SPRING[orion-spring]
    ST_C[starter-core]
    ST_J[starter-jpa]
    ST_R[starter-redis]
    ST_K[starter-kafka]
    ST_ALL[starter 聚合壳]
    TS_C[test-support-core]
    TS_J[test-support-jpa]
    IT[integration-test]
    EX[example*]
    INFRA[/orion-infrastructure 壳/]
    REDIS[/orion-redis 壳/]

    EV_C --> API
    OB_C --> API
    OB_C -.->|偏差 D1| EV_C
    LK_C --> API
    CORE --> API & EV_C & OB_C & LK_C

    BUS_M --> API & EV_C
    BUS_R --> API & EV_C
    BUS_R -.->|偏差 D2| CORE
    BUS_K --> API & EV_C
    BUS_K -.->|偏差 D2| CORE
    OB_JPA --> OB_C
    OB_JPA -.->|偏差 D2| CORE
    JPA -.->|偏差 D3| CORE
    JPA --> OB_JPA & Q_JPA
    Q_JPA --> API
    Q_MGO --> API
    LOCK_R --> LK_C
    SPRING --> API & CORE & EV_C & OB_C

    ST_C --> CORE & BUS_M & SPRING
    ST_J --> ST_C & JPA & OB_JPA & Q_JPA
    ST_R --> ST_C & BUS_R & LOCK_R
    ST_K --> ST_C & BUS_K
    ST_ALL --> ST_C & ST_J & ST_R

    TS_C --> CORE
    TS_J --> JPA & OB_JPA & TS_C
    IT --> ST_ALL & TS_J
    EX --> ST_C & ST_J & ST_R & CORE

    INFRA -.壳.-> CORE & BUS_M
    REDIS -.壳.-> BUS_R & LOCK_R
```

与 02 §2 目标图逐边对照：**除虚线标注的 4 条偏差边外，全部边与目标一致，且无目标图禁止的反向边**（starter 不跨层：`starter-kafka → starter-jpa` 仅 test scope；starter-redis 未触碰 outbox-jpa）。

### 3.1 2026-07-29 · 2.2 终态直接依赖图

此图从当前 module POM 的**生产 compile 依赖**重画终态关键拓扑；它不替换上方历史图，也不绘制 test-scope
依赖。已退役的壳与 JPA 查询 artifact 没有节点。每一条边均在紧随其后的表中列出。

```mermaid
flowchart LR
    API["orion-api"]
    EVENT_CORE["orion-event-core"]
    OUTBOX_CORE["orion-outbox-core"]
    LOCK_CORE["orion-lock-core"]
    CORE["orion-core"]
    BUS_MEMORY["orion-event-bus-inmemory"]
    BUS_REDIS["orion-event-bus-redis"]
    BUS_KAFKA["orion-event-bus-kafka"]
    OUTBOX_JPA["orion-outbox-jpa"]
    JPA["orion-jpa"]
    PROJECTION_CORE["orion-projection-core"]
    PROJECTION_JPA["orion-projection-jpa"]
    BOOT_JPA["spring-boot-starter-data-jpa"]
    QUERY_MONGO["orion-query-mongo"]
    LOCK_REDIS["orion-lock-redis"]
    SPRING["orion-spring"]
    STARTER_CORE["orion-spring-boot-starter-core"]
    STARTER_JPA["orion-spring-boot-starter-jpa"]

    EVENT_CORE --> API
    OUTBOX_CORE --> API
    OUTBOX_CORE --> EVENT_CORE
    LOCK_CORE --> API
    CORE --> API
    CORE --> EVENT_CORE
    CORE --> LOCK_CORE

    BUS_MEMORY --> API
    BUS_MEMORY --> EVENT_CORE
    BUS_REDIS --> API
    BUS_REDIS --> EVENT_CORE
    BUS_REDIS --> CORE
    BUS_KAFKA --> API
    BUS_KAFKA --> EVENT_CORE
    BUS_KAFKA --> CORE
    OUTBOX_JPA --> OUTBOX_CORE
    OUTBOX_JPA --> CORE
    OUTBOX_JPA --> BOOT_JPA
    JPA --> CORE
    JPA --> OUTBOX_JPA
    JPA --> BOOT_JPA
    PROJECTION_CORE --> API
    PROJECTION_CORE --> EVENT_CORE
    PROJECTION_JPA --> PROJECTION_CORE
    PROJECTION_JPA --> BOOT_JPA
    QUERY_MONGO --> API
    LOCK_REDIS --> LOCK_CORE
    SPRING --> API
    SPRING --> EVENT_CORE
    SPRING --> OUTBOX_CORE
    SPRING --> CORE
    SPRING --> PROJECTION_CORE
    STARTER_CORE --> CORE
    STARTER_CORE --> SPRING
    STARTER_CORE --> BUS_MEMORY
    STARTER_JPA --> STARTER_CORE
    STARTER_JPA --> JPA
    STARTER_JPA --> OUTBOX_JPA
```

| 图中模块 | 当前生产直接依赖（与图逐边对应） | 终态说明 |
| --- | --- | --- |
| `orion-event-core` / `orion-outbox-core` / `orion-lock-core` | event-core → api；outbox-core → api、event-core；lock-core → api | `outbox-core → event-core` 是仍被接受的 D1 例外。 |
| `orion-core` | core → api、event-core、lock-core | 图按当前 POM 的直接边表达，不把历史目标边误写为已存在边。 |
| event-bus adapters | inmemory → api、event-core；redis / kafka → api、event-core、core | redis / kafka → core 是 ADR-0005 已裁决的 D2 例外。 |
| JPA 写侧 | outbox-jpa → outbox-core、core、JPA starter；orion-jpa → core、outbox-jpa、JPA starter | `orion-jpa` 是现存持久化 artifact；不存在另建的 persistence artifact。 |
| CQRS 投影 | projection-core → api、event-core；projection-jpa → projection-core、JPA starter | **projection-jpa 直接拥有** `spring-boot-starter-data-jpa`，不经查询 artifact 传递。 |
| 其他现行适配层 | query-mongo → api；lock-redis → lock-core；spring → api、event-core、outbox-core、core、projection-core | Mongo 查询、Redis 锁与 Spring 适配仍是独立现行模块。 |
| starter 路径 | starter-core → core、spring、inmemory；starter-jpa → starter-core、orion-jpa、outbox-jpa | starter-jpa 保持投影 opt-in，不传递 projection-jpa。 |

## 4. CI 强制约束落地情况（对照 02 §3）

| 02 §3 约束 | 落地机制 | 状态 |
| --- | --- | --- |
| orion-api 仅 JDK + jakarta.validation | `ArchitectureRules.API_ALLOWED_PACKAGES` + api pom enforcer | ✅ |
| *-core 仅依赖 orion-api + Slf4j，互不依赖 | ArchUnit + enforcer；**outbox-core 例外允许 event-core**（规则文案已如此写死） | ✅ 按修订口径 |
| orion-core 不依赖具体 broker/存储 | `ModuleBoundaryTest`（禁 Spring Data/JPA/QueryDSL 新增依赖） | ✅ |
| 适配模块不依赖 orion-core | **未按字面执行**：bus-redis/kafka、outbox-jpa 允许依赖 core（白名单集成事件基类，见 §5-D2） | ⚠️ 按裁决口径 |
| starter 不跨层 | 各 starter pom `maven-enforcer bannedDependencies`（15 个 pom 配置） + `StarterModulesBoundaryTest` | ✅ |
| orion-infrastructure 拆解 | 事件链路已入 core/event-bus，残留 3 个类 + `@Deprecated` 壳守卫（`InfrastructureSplitBoundaryTest`、`ShellModulesBoundaryTest`） | ✅ |
| 全仓不引 reactor-core | enforcer 白名单（各模块 include-list 均不含 reactor） | ✅ |
| 循环依赖 | `PackageCycleTest`（slices free of cycles）+ `MavenReactorCycleTest`（pom 级） | ✅（超出计划的加固） |

### 4.1 2026-07-29 · 2.2 终态守卫清单

当前 `orion-integration-test/src/test/java/com/orion/it/arch` 有 **17 个 `*Test.java`**；
`ArchitectureRules.java` 是规则辅助类，不计作测试。下表以当前源码类名替代历史快照中的旧守卫称谓，
并与 15 个启用的模块级 Maven Enforcer 配置共同构成终态约束。

| 终态守卫组 | 实际测试类 | 覆盖的当前边界 |
| --- | --- | --- |
| 分层与模块 allow-list | `OrionApiBoundaryTest`、`CoreModulesBoundaryTest`、`ModuleBoundaryTest`、`AdapterModulesBoundaryTest`、`StarterModulesBoundaryTest`、`ExampleModulesBoundaryTest` | api / core / adapter / starter / example 的依赖禁带与 allow-list；其中 core/projection SPI 边界由 `CoreModulesBoundaryTest` 覆盖。 |
| 拓扑与事件契约 | `PackageCycleTest`、`MavenReactorCycleTest`、`DomainEventHandlerTypeGuardTest`、`PublishedEventContractRulesTest` | 包与 reactor 无环、事件 handler 类型约束、`@Published` 契约。 |
| SR-1、SR-3a、SR-3b 退役 | `ShimImportMigrationGuardTest`、`EventBusShimRetirementGuardTest`、`LockApplicationOutboxShimRetirementGuardTest` | 已删 import、event/bus、lock/application/outbox 兼容面不得回流。 |
| SR-2、SR-4a、SR-4c 退役 | `ShellModuleRetirementGuardTest`、`JpaShimAndContractRetirementGuardTest`、`QueryJpaModuleRetirementGuardTest` | 壳 artifact、JPA 旧契约及 JPA 查询 artifact 均不得回流；最后一项同时验证 projection-JPA 的直接 JPA starter 所有权。 |
| SR-4b-a 历史 manifest / SR-4d 当前终态 | `DeprecatedManifestRetirementGuardTest` | SR-4b-a 的 AST 精确七项历史 manifest；SR-4d 的生产零项、五个类型与两个旧 SPI 签名缺席。两者都继续验证 `CheckpointedProjectionStore` 与 `OutboxRowFixtures.preparedRow(String)` 不复现。 |

`ArchitectureRules.java` 继续集中维护允许包、禁带与规则工厂；它不能被当成第 18 个测试类。Maven Enforcer
的 15 个启用模块配置不把根聚合 POM 计入，避免把历史的模块计数误当成终态事实。

## 5. 偏差清单

### D1 · orion-outbox-core → orion-event-core（低风险，已固化）
02 §3 写"三个 *-core 互相之间不依赖"，实际 outbox-core 依赖 event-core，且 ArchUnit 规则文案已按"orion-api + orion-event-core + slf4j"编写——即该偏差已被守卫体系接受为新口径。**建议**：回写 02 §3 一句话，消除文档与守卫的字面矛盾。

### D2 · event-bus-redis / event-bus-kafka / outbox-jpa → orion-core（已裁决的已知泄漏）
02 §3 要求适配模块"不依赖 orion-core"。实际泄漏点：`IntegrationEventHandlerInvoker` 将 payload 下转 `core.IntegrationEvent`（`IntegrationHandler` 类型绑定），outbox-jpa 依赖 `core.outbox.OutboxEventEntity/OutboxEventFactory`。**已由 [ADR-0005 §2.7](./project-refactor-plan/adr/0005-kafka-event-bus-adapter.md) 裁决为既有泄漏、暂接受**（inmemory 已证 domain 总线路径可 core-free；integration 路径收敛依赖 P3-1a 保留的 core 抽象基类，当前无排期）。edge 有 enforcer include-list + ArchUnit 白名单（仅允许集成事件基类包）双守卫，泄漏面受控。**无需行动**，仅需在 02 §3 补一条指向 ADR-0005 §2.7 的例外注记。

### D3 · orion-persistence-jpa 未新建，orion-jpa 身兼两角（建议补口径）
目标清单有 `orion-persistence-jpa`（BaseRepository、DomainEventStore、ReceivedEvent），实际这些能力仍留在旧 artifactId `orion-jpa` 中，且混有若干 `@Deprecated` 转发壳（ReadDb、QueryDslHelper 已迁 query-jpa）。功能归属正确、依赖方向可用（jpa → core + outbox-jpa + query-jpa，与目标图 persistence-jpa 的位置等价），但：① artifactId 与目标不一致；② 目标图中 `P_JPA --> API` 的最小依赖未达成（实际还依赖 core 与 outbox-jpa）。**建议**：要么回写 02 §1 说明"orion-jpa 即 persistence-jpa（保留旧坐标向后兼容）"，要么在后续版本做 relocation。

### D4 · 文档滞后项（非代码问题）
- 02 §1 目标树未反映 test-support 拆分为 core/jpa 两模块与 starter-kafka 的加入（后者 §1.1 注记已提及在建，但 §2 依赖图未画）。
- `orion-dependencies` 模块未建（版本管理由 root pom + bom 承担），02 §1 可删除或标注。

### 5.1 2026-07-29 · 2.2 终态偏差裁决

| 历史偏差 | 终态结论 | 当前依据 |
| --- | --- | --- |
| D1：outbox-core → event-core | 已接受并冻结为现行 core-port 例外 | 当前 POM、`CoreModulesBoundaryTest` 与 §3.1 的直接边一致；不把 2.0 的理想文字误写成源码事实。 |
| D2a：Redis / Kafka → core | 仍为 ADR-0005 已裁决的受控例外 | §3.1 明示这些直接边；`AdapterModulesBoundaryTest` 和模块 Enforcer allow-list 限制 Redis / Kafka 边的扩散。 |
| D2b：Outbox JPA → core | 已记录的现行保留直接边；本表不将其归因于 ADR-0005 | §3.1 明示该边；[`2.x 计划 §0.1`](./project-refactor-plan/09-execution-plan-2.x-shim-retirement.md) 将 `core.outbox.OutboxEventEntity` / `OutboxEventFactory` 记录为 P3-1a 保留的 outbox-JPA 实体契约。该行不声称 `AdapterModulesBoundaryTest` 或模块 Enforcer 覆盖此边。 |
| D3：持久化 artifact 归属 | **已关闭：`orion-jpa` remains the persistence artifact; query-JPA no longer participates.** | 不创建 `orion-persistence-jpa`，也不以 relocation 伪造本期工作；`orion-jpa`、`orion-outbox-jpa` 与各自直接的 JPA starter 依赖是唯一现行 JPA 写侧边。见 [ADR-0007 §3.6.1](./project-refactor-plan/adr/0007-shim-retirement.md)。 |
| D4：文档时点滞后 | 已转化为历史/终态双层记录规则 | 02 的 2.0 目标图保持历史，2.2 终态由该文 §2.1～§6.1 与 [02 的终态补充](./project-refactor-plan/02-architecture.md) 表达；不回写旧图。 |
| 投影 checkpoint 合并 SPI | 已按 2.2 契约删除，无兼容入口 | [ADR-0006 §7](./project-refactor-plan/adr/0006-cqrs-projection-abstraction.md) 与 [ADR-0007 §3.9](./project-refactor-plan/adr/0007-shim-retirement.md) 将职责固定为 `Projection#on(...)` + `ProjectionCheckpointStore#checkpoint(...)`。 |

## 6. 与重构前基线的关键改善

| 重构前问题（project-architecture-analysis §11） | 当前状态 |
| --- | --- |
| orion-infrastructure 反向耦合 orion-outbox-jpa | ✅ 已消除：infrastructure 退化为壳，仅依赖 core + inmemory bus |
| core 抽象与技术实现混杂 | ✅ api / *-core 端口 / core 实现三层分离，enforcer + ArchUnit 双守卫 |
| Redis Stream auto-ack、重试语义弱 | ✅ 手动 ACK + pending recovery + DLT（RedisStreamPendingRecoveryScheduler、DeadLetterPublisher） |
| 单一 starter 全家桶 | ✅ starter-core/jpa/redis/kafka 拆分 + 聚合壳向后兼容 |
| 无架构守卫 | ✅ 15 个 pom enforcer bannedDependencies + 10+ 个 ArchUnit 边界测试 |
| 换 broker 需动核心 | ✅ Kafka adapter（2.1）零 SPI 改动接入，验证了端口收敛设计 |

### 6.1 2026-07-29 · 2.2 终态改善

| 终态改善 | 当前状态 |
| --- | --- |
| 兼容层退出 | 原先仅退化为转发层的两个壳 artifact 已物理退出 reactor；`ShellModuleRetirementGuardTest` 使其不能以目录、生产源码或 POM 引用形式回流。 |
| JPA 查询依赖收口 | 已删的 JPA 查询 artifact 与 `QuerydslWrapper` 不再占据模块图；投影 JPA 所需的 Spring Boot JPA 类路径改为自身直接声明，不引入替代查询抽象。 |
| CQRS 投影交付 | `orion-projection-core` / `orion-projection-jpa` 已在 [ADR-0006](./project-refactor-plan/adr/0006-cqrs-projection-abstraction.md) 的 additive 边界内落地；starter-JPA 仍是 opt-in，不会把投影实现隐式带入应用。 |
| 终态兼容 API 预算 | SR-4b-a 曾将生产 `@Deprecated` 预算锁为七项；SR-4d 已收敛为零，同时拒绝已裁决删除的 checkpoint SPI、fixture 转发方法和最终 deprecated 契约回流。 |
| 可执行架构证据 | 17 个当前 guard 类与 15 个启用的模块 Enforcer 配置使模块、依赖、退役和循环约束可执行；本节不把后续 SR-4b-b 的 5 次稳定性门禁提前宣称为已完成。 |

## 7. 待办建议

1. 回写 `02-architecture.md`：§3 补 D1/D2 例外口径（各一句 + ADR 链接）；§1 标注 orion-jpa ≈ persistence-jpa、test-support 拆分、starter-kafka。
2. 2.1 CQRS 主线（C1+）建 `orion-projection-core/-jpa` 时，按本文 §4 的守卫模式（enforcer include-list + ArchUnit allow-list）同步接入，避免出现新的未裁决 core 泄漏。

## 8. SR-4d 终态续记（2026-07-29）

本续记覆盖本文 §4.1 与 §6.1 中 SR-4b-a 七项 Deprecated manifest 的“当前”表述，但不改写其历史测试、
SHA 或 SR-4b-b 冻结候选。当前 DeprecatedManifestRetirementGuardTest 要求生产源码零 Deprecated，并验证
三项 core event-data 包装、converter/manager 及两个旧 ReceivedEventRepository 单参方法均缺席。

事件数据调用方已直接依赖 api.event.data。DomainEventBatchProcessor 只生成领域 Outbox 和领域事务事件；
自动 domain-to-integration 转换不再存在。直接集成事件消费、consumerId + eventId 幂等、Outbox schema 和
补偿状态机保持不变。未来外部 schema 映射必须作为 P3-3 的独立设计，不能恢复 converter 兼容链。
