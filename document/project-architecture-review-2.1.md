# 重构后架构评审 · 当前分层与依赖 vs 目标架构（2.1 时点）

> 基线文档：[`project-architecture-analysis.md`](./project-architecture-analysis.md)（重构前）
> 目标文档：[`project-refactor-plan/02-architecture.md`](./project-refactor-plan/02-architecture.md)（2.0 GA 目标 + 2.1 预留）
> 评审时点：2026-07-17，分支 `refactor/2.1-c0-adr-0006-cqrs-projection`（含 K6 Kafka 主线收口 + C0 ADR-0006）

## 1. 结论

**当前架构整体符合 02-architecture 的目标依赖方向**。2.0 GA 规划的分层（api → *-core 端口 → core 实现 → 技术适配 → starter → example）已全部落地，重构前最突出的问题（`orion-infrastructure` 反向耦合 `orion-outbox-jpa`）已消除。存在 **4 处与 02 §3 CI 约束字面不一致的偏差**，其中 3 处为已裁决/已文档化的接受项（见 §5），1 处建议补充口径说明（`orion-jpa` 的持久化聚合角色）。

## 2. 当前模块清单 vs 目标模块清单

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

## 6. 与重构前基线的关键改善

| 重构前问题（project-architecture-analysis §11） | 当前状态 |
| --- | --- |
| orion-infrastructure 反向耦合 orion-outbox-jpa | ✅ 已消除：infrastructure 退化为壳，仅依赖 core + inmemory bus |
| core 抽象与技术实现混杂 | ✅ api / *-core 端口 / core 实现三层分离，enforcer + ArchUnit 双守卫 |
| Redis Stream auto-ack、重试语义弱 | ✅ 手动 ACK + pending recovery + DLT（RedisStreamPendingRecoveryScheduler、DeadLetterPublisher） |
| 单一 starter 全家桶 | ✅ starter-core/jpa/redis/kafka 拆分 + 聚合壳向后兼容 |
| 无架构守卫 | ✅ 15 个 pom enforcer bannedDependencies + 10+ 个 ArchUnit 边界测试 |
| 换 broker 需动核心 | ✅ Kafka adapter（2.1）零 SPI 改动接入，验证了端口收敛设计 |

## 7. 待办建议

1. 回写 `02-architecture.md`：§3 补 D1/D2 例外口径（各一句 + ADR 链接）；§1 标注 orion-jpa ≈ persistence-jpa、test-support 拆分、starter-kafka。
2. 2.1 CQRS 主线（C1+）建 `orion-projection-core/-jpa` 时，按本文 §4 的守卫模式（enforcer include-list + ArchUnit allow-list）同步接入，避免出现新的未裁决 core 泄漏。
