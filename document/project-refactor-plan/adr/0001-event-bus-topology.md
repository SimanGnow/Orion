# ADR-0001 · 事件总线拓扑与 Filter 覆盖边界（2.0-M2）

> 状态：**已接受（Accepted）** · 日期：2026-06-10 · 阶段：P2（2.0-M2）
> 驱动任务：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-1
> 相关：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §6/§7 · [`../08-future-evolution.md`](../08-future-evolution.md) §1（模式 A）· [`../03-abstractions.md`](../03-abstractions.md) §2 · [`../acceptance/README.md`](../acceptance/README.md) §跨任务通用遗留 #2（Flyway）
> 后续任务冻结：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-2 / §P2-3 / §P2-4

> **2026-07-31 后续裁决**：[ADR-0008](./0008-unified-event-model-and-bus.md) 已在 2.3
> 破坏性窗口解冻并替代本 ADR 的“双总线作为当前发布拓扑”结论。本 ADR 对 2.0 P2 的历史裁决、
> Flyway 终裁和“LOCAL 进 Filter 链、broker 发布不进链”边界仍有效；2.3 的单入口、事务内 durable publish
> 与 per-channel Outbox 以 ADR-0008 为准。

本 ADR 是非编码任务，目的：把「双总线裁决」与「Filter 链对事件的覆盖边界」**写死**，并落定 Flyway 终裁，作为 P2-2/P2-3/P2-4 的范围基线。一旦接受，后续任务不得在未另起 ADR 的情况下重排发布模型或扩大事件链覆盖面。

---

## 1. 背景（Context）

Orion 自 1.x 起维持「双总线」：

- `DomainEvent` → `DomainEventBus` → `EventHandlerInvoker`：**进程内**派发（可选 SYNC/ASYNC/AUTO mode）。
- `IntegrationEvent` → `IntegrationEventBus` → Outbox → Redis Stream：**跨进程**发布（事务提交后 AFTER_COMMIT 钩子触发）。

P1 已完成模块拆分（`orion-api` / `*-core` / starter），事件类型契约按 [`03-abstractions.md`](../03-abstractions.md) §1 落地为**接口/抽象类拆分**，但**保持 sibling、未合并父子，也未重排调度路径**（P1-4 实际落地说明）。

P2（2.0-M2）要做四件事（见 [`09-execution-plan-p2.md`](../09-execution-plan-p2.md) §1）：① 命令/查询/事件统一同步 Filter 链；② 事件元数据一等化（`event_type`/`schema_version` + `EventTypeRegistry`）；③ 事件 Schema 升级链；④ stream 化预留（write-only）。其中 ① 把「Filter 链是否覆盖、覆盖到哪一层事件」这一抽象边界问题摆到了台前——[`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.2 早已指出「P2 Filter 链统一是双总线评审的天然承载位」。

因此在 P2 编码前，必须先裁决两件事：

1. **发布模型拓扑**：双总线维持，还是合并为单总线 / 全 Outbox？
2. **Filter 链对事件的覆盖边界**：事件的哪一段路径进 Filter 链？

并顺带落定长期悬置的 **Flyway 终裁**（[`acceptance/README.md`](../acceptance/README.md) §遗留 #2）——因为 P2-4 引入事件 schema 演进后，有序版本化迁移的价值上升，继续 ScriptUtils-only 会让迁移生命周期管理复杂化。

---

## 2. 裁决（Decision）

### 2.1 裁决 A —— 维持双总线 + AFTER_COMMIT（2.0 唯一发布模型）

**P2 不改发布模型**：

- `DomainEvent` 与 `IntegrationEvent` **类型关系维持 P1-4 实际落地的 sibling**（`api.IntegrationEvent extends Event`，与 `api.DomainEvent` 并列；见 [`03-abstractions.md`](../03-abstractions.md) §1 P1-4 落地说明）——[`03-abstractions.md`](../03-abstractions.md) §1 的父子目标签名（`IntegrationEvent extends DomainEvent`）是**受控步骤 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1 才兑现的演进目标**（[ADR-0002](./0002-unified-event-bus-design.md) §4 阶段一拆分；[ADR-0003](./0003-event-metadata-window.md) §2.4 范围红线），**P2/P3 本期均不做类型合并**；**调度路径仍分离**：`DomainEventBus`（进程内）独立于 `IntegrationEvent` 的 Outbox→Redis 发布路径。（2026-06-11 勘误：原文「维持父子类型关系」与代码现状 sibling 不符，会误导 P2-3/P2-4 实现范围，见文末勘误记录。）
- 发布触发模型仍为 **AFTER_COMMIT 同进程发布**（[`08-future-evolution.md`](../08-future-evolution.md) §1.1 模式 A），`CompensationScheduler` 兜底重试。**不引入** Polling（模式 B）/ CDC（模式 C）的任何接口或配置 key。

**理由：**

1. **可靠性收敛优先**。P0 收敛了 Outbox 状态机 / Redis ACK / Lock；P1 收敛了模块边界。把双总线退化为单总线属于**重大语义变更**，会污染 2.0 GA「可靠性收敛」这一主目标（[`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.1）。
2. **强类型隔离仍有真实价值**。`DomainEvent`（内部业务事实）与 `IntegrationEvent`（对外契约）的编译期区分，提供了「误发到 MQ」的天然防护（[`10-event-model-comparison.md`](../10-event-model-comparison.md) §6 路径 A）。
3. **当前零集成事件用例，合并阻力虽低但收益也低**。全仓 0 个 `IntegrationEvent` 子类、0 个 `IntegrationEventConverter` 实现 vs 12 个 `DomainEvent` 子类（[`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.1）——此刻合并既不解决现实痛点，又要承担发布模型重排风险。
4. **P2 的统一只到「同步 Filter 链」为止**。Filter 链统一覆盖命令/查询/**事件进程内分发**即可拿到「统一拦截位」收益（metrics/tracing/校验单点接入），无需触碰发布模型。

### 2.2 Filter 链对事件的覆盖边界（**冻结**）

**核心边界：Filter 链只覆盖「进程内分发」，不覆盖「跨进程发布」。**

| 路径 | 是否进 Filter 链 | 链上挂载 |
| --- | --- | --- |
| 命令（Command） | ✅ 进 `CommandExchange` 链 | Tracing → Validation → Lock → CommandIdempotency → Dispatcher |
| 查询（Query） | ✅ 进 `QueryExchange` 链 | Tracing → Validation(只读) → Dispatcher |
| **DomainEvent 进程内分发** | ✅ 进 `EventExchange` 链 | **仅** Tracing → EventDispatcher |
| **IntegrationEvent 的 Outbox→Redis 发布** | ❌ **不进 Filter 链** | 维持 AFTER_COMMIT → `EventBusImplementation.publish()` 原路径 |

**关键约束：**

- **事件链默认只挂 `TracingFilter` + `EventDispatcherFilter`**，**不复用 `ValidationFilter`**——事件是**既成事实**，无需校验（[`09-execution-plan-p2.md`](../09-execution-plan-p2.md) §8 决策 #7）。未来若需事件校验，**另起 `EventGuardFilter`**，不复用 command/query 的 validation。
- **有副作用的 filter（`LockFilter` / `CommandIdempotencyFilter`）只声明单一类型**（命令专属），通过 `@FilterType` 绑定，**默认不跨类型复用**（借 Wow `@FilterType` 思想）。
- `EventProcessingStrategy`（SYNC/ASYNC/AUTO）**退化为事件链 `EventDispatcherFilter` 内部的派发细节**，不再是顶层概念。
- **IntegrationEvent 的发布路径完全不动**：Outbox 写入 + AFTER_COMMIT + Redis Stream 投递维持现状，**不重排发布模型**，IT 回归保证语义不变。

```mermaid
flowchart TD
    subgraph InProcess["进程内分发（进 Filter 链）"]
        CMD[Command] --> CEX[CommandExchange 链<br/>Tracing→Validation→Lock→CmdIdempotency→Dispatcher]
        QRY[Query] --> QEX[QueryExchange 链<br/>Tracing→Validation只读→Dispatcher]
        DEV[DomainEvent] --> EEX[EventExchange 链<br/>Tracing→EventDispatcher]
        CEX --> CH[CommandHandler]
        QEX --> QH[QueryHandler]
        EEX --> INV[EventHandlerInvoker<br/>SYNC/ASYNC/AUTO 内部细节]
    end

    subgraph CrossProcess["跨进程发布（不进 Filter 链）"]
        IEV[IntegrationEvent] -->|AFTER_COMMIT| OBX[Outbox 写入]
        OBX --> EBI[EventBusImplementation.publish]
        EBI --> RS[Redis Stream]
    end

    classDef chain fill:#e6f2ff,stroke:#3b82f6;
    classDef nochain fill:#fff0e6,stroke:#f97316;
    class CEX,QEX,EEX chain;
    class OBX,EBI,RS nochain;
```

> 图例：蓝 = 进 Filter 链（进程内分发）；橙 = 不进 Filter 链（跨进程发布，维持 AFTER_COMMIT）。

### 2.3 Flyway 终裁（**正式引入**）

**P2-4 正式引入 Flyway 依赖**，坐实 [`acceptance/README.md`](../acceptance/README.md) §遗留 #2。

**引入方式（部署策略）：**

- **运行时依赖**：由 `orion-spring-boot-starter-jpa` 拉入 `org.flywaydb:flyway-core` + `org.flywaydb:flyway-mysql`（MySQL 场景），版本由 `orion-bom` 统管。
- **迁移 SQL 归属**：脚本仍由 `orion-jpa` / `orion-outbox-jpa` **各自提供**，放在各自 `resources/db/migration/` 下。实现模块测试需要 Flyway 时加 `test` scope。
- **生产**：Flyway 托管迁移（启动自动迁移）。
- **IT**：仍用 `ScriptUtils` 在无 Spring 上下文做迁移脚本验证（脚本含 MySQL 方言时只跑得通 ScriptUtils + 真 MySQL，不能用 H2 跑 Flyway）。
- **baseline 策略**：`flyway.baseline-on-migrate=true`，`flyway.baseline-version=2.0.0.040`（对应脚本文件 `V2_0_0_040`——配置值用 Flyway 版本号格式、不带 `V` 前缀，2026-06-11 勘误，见文末）。覆盖三场景：
  1. **空库首次启动**：不 baseline，执行 `010`~`053` 全量迁移。
  2. **P1 既有库（无 `flyway_schema_history`）升级**：baseline 到 `2.0.0.040`，Flyway 只跑 `050+`，**不重跑 010~040**。
  3. **P1 既有库（已有 `flyway_schema_history`）升级**：按正常迁移流程。

> 终裁理由：`baseline-version` 若误设为「首个 P0 迁移版本」会导致重跑 010~040（R3 修订项 R3-①），故定死为 pre-P2 最后一个已有脚本 `V2_0_0_040`（配置值 `2.0.0.040`）。

---

## 3. 被否选项（Rejected Options）

裁决记录三条演进路径（[`10-event-model-comparison.md`](../10-event-model-comparison.md) §6 的 A/B/C），P2 选 A，否决 B/C：

### 3.1 选项 B —— 统一 `EventBus<E>` + 多 Impl（Wow 风格）→ **列 P3/P4 演进候选**

- **描述**：顶层只剩 `EventBus<E extends DomainEvent>`，按 metadata 决定走 Local / Distributed / LocalFirst；业务只定义一个事件对象，本地/分布式/topic 转换由元数据 + 路由策略决定。
- **否决理由（针对 P2）**：① 失去「误发到 MQ」的编译期防护；② 需先修 invoker 边界下转型、定义通道级幂等语义、裁决 Outbox 多通道投递的状态语义（`LOCAL_FIRST` 部分成功表达），这三项前置改造会打散 P0-3/P0-4 刚收敛的状态机（[`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.4）；③ 当前零集成事件用例，合并是「为未来付现在的账」。
- **去向**：作为 Orion **2.x 终态愿景**列 **P3/P4 演进候选**，预案见 [`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4，由 §7.3 触发信号（第二个 broker / 大量「本地+对外」双发 / Schema 演进压力 / 转向微服务）驱动立项，立项时另起独立 ADR。

### 3.2 选项 C —— 全走 Outbox（tram 风格）→ **不纳入**

- **描述**：删除 `DomainEventBus`，所有领域事件入 Outbox → broker，本地消费者也从 broker 订阅。
- **否决理由**：与 [`08-future-evolution.md`](../08-future-evolution.md) §1.1 的「2.0 仅交付模式 A（AFTER_COMMIT）」定位**直接冲突**——C 等价于强制走 broker 往返，对低延迟进程内监听不友好，且 Outbox 表压力上升；只在「已/即将拆微服务、本地消费比例低」时才合理。**当前不成立，不纳入任何阶段的既定路线**，仅在「Orion 全面拥抱微服务」信号成立后由 §7.3 重新评估。

---

## 4. 影响与后续任务范围冻结（Consequences）

本 ADR 接受后，下列任务范围据此**冻结**：

| 任务 | 冻结边界 |
| --- | --- |
| **P2-2**（命令/查询 Filter 链） | 落地 `Filter`/`FilterChain`/`Exchange`/`@FilterType` 同步抽象；命令/查询**分类型注册**；有副作用 filter（Lock/CommandIdempotency）单一类型；旧 `PipelineBehavior` 降级为 `@Deprecated` 委托 shim。**不触碰发布模型。** |
| **P2-3**（事件并入 Filter 链） | 新增 `EventExchange`，事件链**默认仅挂 `TracingFilter` + `EventDispatcherFilter`**；`EventProcessingStrategy` 退化为 `EventDispatcherFilter` 内部细节；**IntegrationEvent 的 Outbox→Redis 路径不进链**；`EventHandlerInvoker` 迁至 `orion-event-core`，旧位置留 shim。 |
| **P2-4**（元数据一等化 + Flyway 引入） | 按 §2.3 引入 Flyway（starter-jpa 拉运行时依赖、jpa/outbox-jpa 各自提供 SQL、baseline-version=`2.0.0.040`、三场景验收）。**发布模型不变。** |

**正向影响：**

- 「统一拦截位」收益落地（命令/查询/事件进程内分发的 tracing/metrics/校验单点接入），同时**保留双总线的强类型隔离**与**AFTER_COMMIT 的低延迟**。
- Flyway 长期悬置项收口，事件 schema 演进（P2-5）获得有序版本化迁移地基。

**承担的代价（已知、可接受）：**

- 双总线两套基础设施继续并行维护；新增能力（如 metrics）在事件发布侧仍需单独接入（不经 Filter 链）。
- 路径 B 的「单一事件对象 + 元数据扇出」收益推迟到 P3/P4。

**回写动作（本 ADR 同任务执行）：**

- [`03-abstractions.md`](../03-abstractions.md) §2：补一行指向本 ADR，说明事件链覆盖边界已冻结（事件链仅挂 Tracing+EventDispatcher，发布路径不进链）。
- [`10-event-model-comparison.md`](../10-event-model-comparison.md) §7：把对「P2-1 ADR」的文字引用改为指向本文件的相对链接。

---

## 5. 勘误记录（Errata）

> ADR 已 Accepted，勘误不改裁决本身，仅修正表述错误；原文已就地修正并标注，此处记录差异溯源。

| # | 日期 | 位置 | 勘误内容 |
| --- | --- | --- | --- |
| E1 | 2026-06-11 | §2.3（4 处） | `flyway.baseline-version` 配置值 `V2_0_0_040` → **`2.0.0.040`**：带 `V` 前缀与下划线的写法是脚本文件名而非合法 Flyway 配置值，按文档落配置会启动失败。与 [`09-execution-plan-p2.md`](../09-execution-plan-p2.md) v6（R4-④）对齐。同样的旧值存在于 [`acceptance/README.md`](../acceptance/README.md) §遗留 #2 与 [`acceptance/p2-1-event-bus-topology-adr.md`](../acceptance/p2-1-event-bus-topology-adr.md) 验收项③，已同步修正。 |
| E2 | 2026-06-11 | §2.1 第一条 | 原文「维持**父子类型关系**」与代码现状不符：`api.IntegrationEvent extends Event`，与 `api.DomainEvent` 为 **sibling**（P1-4 实际落地，见 [`03-abstractions.md`](../03-abstractions.md) §1 落地说明）。父子签名是 P3-1 才兑现的演进目标（[ADR-0002](./0002-unified-event-bus-design.md) §4）。**P2 裁决实质不变**（不改发布模型、调度分离），但 P2-3/P2-4 实现范围以 sibling 现状为准，不得顺手做类型合并。 |

---

## 6. Refs

- 计划任务：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-1 / §8 决策 #1·#5·#7·#10
- 事件模型对比与三路径：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §6（A/B/C）· §7（推荐 + P3/P4 预案）
- 发布模式 A 定位：[`../08-future-evolution.md`](../08-future-evolution.md) §1.1
- Filter 抽象与元数据：[`../03-abstractions.md`](../03-abstractions.md) §2 / §3 / §5
- Flyway 遗留来源：[`../acceptance/README.md`](../acceptance/README.md) §跨任务通用遗留 #2
- 验收记录：[`../acceptance/p2-1-event-bus-topology-adr.md`](../acceptance/p2-1-event-bus-topology-adr.md)
