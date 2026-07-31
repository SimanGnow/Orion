# ADR-0002 · 统一事件总线设计（Wow × eventuate 融合，路径 B+）

> 状态：**已替代（Superseded by ADR-0008）** · 起草日期：2026-06-11 · 替代日期：2026-07-31
> 前置 ADR：[ADR-0001](./0001-event-bus-topology.md)（P2 维持双总线 + AFTER_COMMIT，**本 ADR 不推翻、不提前**）
> **后续 ADR**：[ADR-0003](./0003-event-metadata-window.md)（**Accepted**，承接 §4 阶段一 additive 部分 + 阶段二，P3 本期窗口期开局）
> **替代 ADR**：[ADR-0008](./0008-unified-event-model-and-bus.md)（**Accepted**，承接 2.3 统一事件模型、可靠性与迁移终裁）
> 预案来源：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4（路径 B 预案，本 ADR 为其融合升级版）
> 相关：[`../03-abstractions.md`](../03-abstractions.md) §1/§4 · [`../08-future-evolution.md`](../08-future-evolution.md) · [`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §8 · [`../09-execution-plan-p3.md`](../09-execution-plan-p3.md)
> 参考代码：Wow（`~/Developer/Java/Wow`）· eventuate-cdc（`~/Developer/Java/eventuate-cdc`）——关键机制已逐文件核实（§3）

本 ADR 记录「统一事件模型 + 单一事件总线」的早期探索：**API 面取 Wow（单对象 + 元数据路由 + LocalFirst），可靠性面取 eventuate（Outbox 表为唯一真相源 + 发布可解耦），接缝是 Orion 自有的 per-channel Outbox 状态机**。2026-07-31 owner 已用 ADR-0008 完成复裁；本文件保留探索、阶段回写和被替代假设，不再作为当前执行权威。

> **2026-07-31 替代说明**：ADR-0008 选择 2.3 破坏性窗口，并进一步裁决：
> `IntegrationEvent`/`IntegrationEventData` 整族退役、对外发布一律 `@Published`、
> `EventBus.publish(E)` 只提供事务内 durable Outbox 语义、无 broker fail-fast、
> repository 改中性 `EventData<? extends DomainEvent>` 边界、LOCAL_FIRST 无跨通道顺序屏障。
> 本文中“保留 IntegrationEvent”“旧接口留一个大版本 Deprecated shim”“repository SPI 文本不动”等
> 假设均已失效；执行以 ADR-0008 和
> [`09-execution-plan-2.x-unified-bus.md`](../09-execution-plan-2.x-unified-bus.md) 为准。

> **2026-06-21 回写**：P3 本期「窗口期 additive 开局」已由 [ADR-0003](./0003-event-metadata-window.md) Accepted 承接 §4 阶段一 additive 部分（topic 迁出 → `TopicResolver`）+ 阶段二（`@Published` + headers + 契约校验）。本 ADR §4 阶段一拆为「additive 部分（ADR-0003）+ 半破坏类型合并（受控步骤 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1）」；§4 阶段三/四维持 Proposed + §5 门禁，保留为门禁后里程碑。本 ADR 整体仍 Proposed——破坏性阶段三/四未裁决前不转 Accepted。

> **2026-06-28 回写**：§4 阶段一·半破坏类型合并已细化 → [ADR-0004](./0004-event-type-hierarchy-merge.md) **Accepted** + [`09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md) 4 任务（P3-1a-0/-1/-2/-3）可落地。§1.2 实证补 2026-06-26 复核：`api.IntegrationEvent` 业务子类 0 个（19 个集成事件全部在测试源）、`IntegrationEventConverter` 实现 0 个、`api.DomainEvent` 业务子类 4 个（Order*）；类型敏感站点 6 处（需改 2 处：#1 `DomainProjectionRegistrar` + #6 `EventHandlerRegistrar`）+ 4 处包装路由（零改动）。本 ADR 整体仍 Proposed——破坏性阶段三/四未裁决前不转 Accepted。

---

## 1. 背景（Context）

### 1.1 痛点（代码证据）

业务方为「跨聚合通信」被迫理解三个概念：领域事件、集成事件、转换器。扩散点：

| 扩散点 | 代码位置 | 现状 |
| --- | --- | --- |
| 总线顶层硬分流 | `orion-event-core/.../bus/EventBus.java` | `domain()` / `integration()` 两通道 |
| 一事件拆两产物 | `orion-outbox-jpa/.../DomainEventBatchProcessor.java`（`EventProcessingResult.fromEvents`） | 每个 DomainEvent 一条 outbox 行；converter 支持时再转出 IntegrationEvent **追加第二条** outbox 行 |
| AFTER_COMMIT 双路由 | `orion-spring/.../EventPublisherListener.java` | 两个 `@TransactionalEventListener` 分别走 `integration().publish()` / `domain().publish(SYNC)` |
| 转换器第三概念 | `orion-core/.../IntegrationEventConverter.java` + `IntegrationEventConversionManager` | 反射解析泛型注册 |

### 1.2 两个关键实证（2026-06-11 复核 · 2026-06-26 二次复核）

1. **痛在 API 面，不在使用面**：全仓 0 个 `IntegrationEvent` 子类、0 个 converter 实现，对照 12 个 `DomainEvent` 子类。**当前是合并阻力最低的窗口期**——一旦业务开始批量使用 converter 模式，迁移成本随用例数线性上涨。
   > **2026-06-26 二次复核**（[ADR-0004](./0004-event-type-hierarchy-merge.md) §1.2 立项基线）：`api.IntegrationEvent` 全仓**业务子类 0 个**（19 个集成事件全部在 `orion-integration-test` 测试源）；`IntegrationEventConverter` **实现 0 个**；`api.DomainEvent` 业务子类 4 个（`orion-example` 的 Order* 事件，ADR-0002 §1.2 早期记录的 12 个为更宽口径，不影响「集成侧 0 子类」这一关键阻力指标）。类型敏感站点 6 处（需改 2 处：#1 `DomainProjectionRegistrar` + #6 `EventHandlerRegistrar`）+ 4 处 `...EventData` 包装路由（零改动）。窗口期仍成立。
2. **Orion 事实上已是「全 Outbox」变体**：`EventPublisherListener.processEvents` 对 domain 事件**同样执行** claim → publish → markSucceed 状态机。存储层早已统一（同一张 `outbox_event` 表 + 同一状态机），分裂只存在于类型、总线接口、转换器三个 API 层。**要合并的是 API 面，不是存储面**——比 10 §7.4 预案预估的更乐观。

---

## 2. 设计（Decision-Draft）

### 2.1 取舍矩阵

| 能力 | 取自 | 落到 Orion | 明确不取 |
| --- | --- | --- | --- |
| 单一事件对象 + 注解声明跨进程意图 | Wow | `@Published(delivery, topic)`，默认 LOCAL 零配置 | Wow 全响应式（Orion 同步 SPI 红线，03 文档头） |
| 元数据路由（header 而非类型分流） | Wow | `DeliveryRouter` 按 metadata 决定通道集合 | `NamedAggregate` 四元组（2.1+） |
| LocalFirst 双投递 + 消费端去重 | Wow | header 标记 + 消费端过滤 + 幂等表兜底（§2.5） | EventStore 先行的 ES 前提（Orion 无 ES） |
| Outbox 为唯一可靠性载体 | eventuate | **已有且更强**（INIT/PROCESSING/SUCCEED/FAILED + lease + worker 抢占 vs eventuate `published` 0/1） | `message` 表 0/1 标记（语义降级，不倒退） |
| 发布器与业务进程可解耦 | eventuate | AFTER_COMMIT 快路径保留为默认；polling-only 为 2.1+ 可选模式（`OutboxPublisherPipeline` + `LeaderElection`） | 独立 CDC 进程 + binlog（运维代价大，2.2+ 触发式） |
| 消费幂等表 `(consumer_id, event_id)` | eventuate | P2-7 已落定（09-p2 v6：代理主键 + 复合唯一索引） | —— |
| 类型名解耦 + Schema 升级 | 两家 | P2-4/P2-5/P2-8 已规划（Registry / Upgrader / Codec） | —— |

### 2.2 业务方视角（概念面 3 → 1）

```java
// 默认：进程内（零元数据，行为等价今日纯 DomainEvent）
public class OrderPaidEvent implements DomainEvent { ... }

// 跨进程：一次显式声明（绝不允许「不写元数据就悄悄走分布式」）
@Published(delivery = LOCAL_FIRST, topic = "order")
public class OrderShippedEvent implements DomainEvent { ... }
```

- `IntegrationEvent extends DomainEvent`（父子合并，03 §1 目标签名兑现）；converter 降级为可选 `ExternalContractFilter`（仅外部 schema ≠ 内部模型时插入）。
- 元数据默认值红线照抄 10 §7.4.2：`delivery` 默认 **LOCAL**；`mode` 默认 `AUTO`；`partitionKey` 默认 `arId`。

### 2.3 发布链路（单入口 + 元数据扇出）

```text
aggregate.raise(event)
  → DomainEventCollector
  → EventBus.publish(event)                          // 单入口；废除 domain()/integration() 分流
  → MetadataResolver（@Published 注解 → headers：delivery/topic/schemaVersion）
  → DeliveryRouter 展开通道集合：
       LOCAL        → [local]
       DISTRIBUTED  → [redis]
       LOCAL_FIRST  → [local, redis]
  → Outbox 写入：每通道一行（channel 列），业务事务内      // eventuate：表为真相源
  → AFTER_COMMIT：逐通道 claim → 投递 → markSucceed      // Orion 现有状态机复用
       local 通道 → EventDispatcherFilter（P2-3 事件链）
       redis 通道 → EventBusImplementation.publish()
  → CompensationScheduler 逐通道独立补偿                 // 部分成功可表达
```

### 2.4 接缝：per-channel Outbox 行（核心裁决点）

10 §7.4.4 第三项「Outbox 多通道投递状态语义」二选一，本 ADR 选定**方案②（per-channel 子记录）**：

```sql
-- 迁移顺序（P3-3，与现有 schema 的三处冲突逐一化解）：

-- 1) 加列（先 NULL，避免大表锁）
ALTER TABLE outbox_event ADD COLUMN channel VARCHAR(16) NULL;

-- 2) 历史行按既有通道语义回填（不能一刀切 DEFAULT 'REDIS'：
--    历史 DOMAIN 行实际走的是进程内派发，误归 REDIS 会让补偿调度
--    把本地事件重投到 Redis）
UPDATE outbox_event SET channel =
  CASE WHEN event_kind = 'INTEGRATION' THEN 'REDIS' ELSE 'LOCAL' END
WHERE channel IS NULL;
-- 注：event_kind 为 P2-4（09-p2 v6 决策 #11）改名后的原 eventType 枚举列；
--    若 P3-3 早于 P2-4 落地（不应发生，见 §4 依赖），此处用 event_type 旧名。

-- 3) 收紧非空
ALTER TABLE outbox_event MODIFY channel VARCHAR(16) NOT NULL;

-- 4) 唯一约束升级：现有 idx_event_id(event_id) UNIQUE（OutboxEvent 实体
--    @Index line 23）会拦住 LOCAL_FIRST 的同 event_id 两行，必须先降级
ALTER TABLE outbox_event
  DROP INDEX idx_event_id,
  ADD UNIQUE KEY uk_outbox_event_channel (event_id, channel);
-- event_id 仍为复合索引前导列，按 event_id 的点查/抢占查询无性能回退

-- LOCAL_FIRST 事件 = 两行：event_id 相同、channel 不同，各自走完整状态机
```

**状态机 API 连带改造**（per-channel 行的必然涟漪）：现有 `OutboxEventService.claim(eventId, workerId)` / `markSucceed` / `markFailed` 以 `eventId` 为键（`EventPublisherListener.processEvents`）——同 `event_id` 两行后该键歧义。P3-3 须把通道纳入键：`claim(eventId, channel, workerId)`（或改按行 `id` 抢占）；`EventPublisherListener` 逐通道循环时天然持有 channel，调用点改造收敛在发布器与补偿调度内，不外溢到业务 API。

**选②否①（「本地派发不进 Outbox」）的理由**：§1.2 实证——现状 domain 事件**本来就走** claim/markSucceed 状态机享受补偿，方案①是语义降级；且 per-channel 行让 `LOCAL_FIRST` 下「本地成功、Redis 失败」精确表达为两行各自状态，`OutboxAdmin` / 对账 / 补偿调度天然按通道可见，不打散 P0-3/P0-4 收敛的状态机。

**轻量谱系开关**：`orion.event.local.durable=true|false`（默认 `true`，沿袭现状语义）。关闭后 LOCAL 腿退化为 Wow 式纯内存派发（不写 outbox 行、无补偿），DISTRIBUTED 腿不受影响——把「Wow 轻量」与「eventuate 持久」做成同一框架内的配置谱系而非二选一。

### 2.5 消费链路（双层去重）

```text
redis 通道消息到达
  → 第一层（快路径，取自 Wow）：header.local_handled == true 且本进程已本地消费 → ACK 跳过
       （Wow LocalFirstMessageBus.kt：send 时 withLocalFirst 标记，receive 端 filterThenAck { !isLocalHandled() }）
  → 第二层（兜底，取自 eventuate / P2-7）：(consumer_id, event_id) insert-or-fail，冲突即跳过
  → @OnEvent handler（与本地消费同一注册表，订阅端无双轨）
```

### 2.6 两家短板的互补关系

| 短板 | 被谁补 |
| --- | --- |
| Wow：丢「误发 MQ」编译期防护 | 默认 LOCAL + 跨进程必须显式 `@Published` + ArchUnit/启动扫描校验对外事件字段契约稳定性（10 §7.4.3） |
| Wow：LocalFirst 本地失败仅靠远端兜底，无本地持久重试 | per-channel Outbox 行：local 通道 FAILED → CompensationScheduler 本地重试 |
| eventuate：本地消费也走 broker 往返，延迟高 | LOCAL/LOCAL_FIRST 通道进程内直接派发，保持「命令到 AFTER_COMMIT < 50ms」基线（05 §2） |
| eventuate：独立 relay 进程 + leader election 运维代价 | 默认保留模式 A（AFTER_COMMIT 同进程 + scheduler 兜底）；polling-only 仅 2.1+ 可选 |
| Orion：三概念、双套基础设施 | Wow 单对象 + 元数据路由；converter 降可选 Filter |

---

## 3. 参考实现核实记录（2026-06-11，逐文件）

| 机制 | 文件 | 核实结论 |
| --- | --- | --- |
| Wow LocalFirst 路由 | `wow-core/.../messaging/LocalFirstMessageBus.kt` | `local_first` header + `MetadataSearcher.isLocal()`；send 本地+分布式**都发**（本地失败置 flag=false 让远端兜底）；receive 端 `filterThenAck { !isLocalHandled() }` 去重 |
| Wow 总线形态 | `wow-core/.../event/DomainEventBus.kt` / `LocalFirstDomainEventBus.kt` | 单一 `DomainEventStream`，Local/Distributed/LocalFirst 仅形态差异，无类型分流 |
| Wow 可靠性兜底 | `wow-core/.../modeling/command/CommandAggregate.kt:77` + `messaging/compensation/EventCompensator.kt` | EventStore 先行（`eventStore.append` → 再 send）+ Compensator 重发；**ES 前提不可照搬，header 去重机制可平移** |
| eventuate 消息表 | `eventuate-local-java-cdc-connector-test-util/.../recreate_message_table.mysql.sql` | 单表 `message(id, destination, headers, payload, published, message_partition, creation_time)`，无 domain/integration 之分 |
| eventuate polling | `eventuate-local-java-cdc-connector-polling/.../PollingDao.java:173-222` | `SELECT ... WHERE published = 0 ORDER BY id LIMIT` → 发 broker → `UPDATE SET published = 1` |
| eventuate 多实例协调 | `eventuate-local-java-cdc-connector-common/.../BinlogEntryReaderLeadership.java` | LeaderSelector 单 leader 读；印证独立 relay 的运维代价（ADR-0001 否决 C 的理由仍成立） |

---

## 4. 分阶段落地（每步独立可交付、可回滚）

> **2026-06-21 回写**：阶段一拆为「additive 部分（[ADR-0003](./0003-event-metadata-window.md) Accepted 承接，P3-1b 落地）+ 半破坏类型合并（受控步骤 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1）」；阶段二由 ADR-0003 承接（P3-2a/P3-2b 落地）；阶段三/四维持 Proposed + §5 门禁。

> **2026-06-28 回写**：阶段一·半破坏类型合并已细化 → [ADR-0004](./0004-event-type-hierarchy-merge.md) **Accepted** + [`09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md) 4 任务（P3-1a-0/-1/-2/-3）可落地。本 ADR 整体仍 Proposed——破坏性阶段三/四未裁决前不转 Accepted。

> **2026-07-06 回写**：§4 末行「2.1+ Kafka adapter（验证 SPI 收敛收益）」由 [ADR-0005](./0005-kafka-event-bus-adapter.md) **Accepted** 承接（[`09-execution-plan-2.1.md`](../09-execution-plan-2.1.md) K0~K6 落地中）；§5 门禁信号 #1「第二个 broker 接入」经 ADR-0005 §2.2 裁决**当前不足以触发**（Kafka adapter 为技术验证 ≠ 真实多 broker 需求），待真实业务采用 Kafka 后另起 ADR 复裁。本 ADR 仍维持 Proposed。

| 阶段 | 内容 | 依赖 / 关系 |
| --- | --- | --- |
| **P2（不动）** | Filter 链 / event_type / Registry / Upgrader / Codec / 消费幂等——全部是本设计地基 | ADR-0001 冻结有效 |
| **P3-1 类型收敛**（**拆分**） | **additive 部分**（[ADR-0003](./0003-event-metadata-window.md) 承接，✅ P3-1b 落地）：topic 迁出构造函数 → `TopicResolver` + 发布路径消费点切换；**半破坏部分**（[ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted，P3-1a-0/-1/-2/-3 落地中）：`IntegrationEvent extends DomainEvent` api 父子合并（**只合 api 不合 core**）+ `default` 兜底 + `DomainProjectionRegistrar`/`EventHandlerRegistrar` 路由收口 + converter 标 `@Deprecated` 降可选；前置审计 N1（`isAssignableFrom` 误分类）/N3（签名口径）已由 ADR-0004 固化裁决 | additive 部分：P2-3 invoker 迁移是天然衔接位；半破坏部分：阶段三单总线的前置，不必等 §7.2 触发信号，可在窗口期之后择机进行 |
| **P3-2 元数据载体**（[ADR-0003](./0003-event-metadata-window.md) 承接） | `@Published` 注解 + headers 载体；ArchUnit 对外事件契约校验；P3-2a/P3-2b 落地 | 10 §7.4.2/7.4.3 默认值红线；P3-1b（`TopicResolver` 复用） |
| **P3-3 单总线 + per-channel Outbox** | `EventBus.publish(E)` 单入口；`DeliveryRouter`；`channel` 列迁移（按 §2.4 四步：加列 → 按 `event_kind` 回填 → 收紧非空 → `idx_event_id` 唯一索引降级为 `uk_outbox_event_channel`）；`OutboxEventService` 状态机 API 键扩展 `(eventId, channel)`；`DomainEventBatchProcessor` 不再按类型拆产物；旧 `domain()/integration()` 留 `@Deprecated` shim 一个大版本 | **依赖 P2-4**（`event_kind` 改名已完成，回填 CASE 才有判别列）+ **[ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted（类型合并）**；§2.4 裁决在此阶段正式 Accept（届时本 ADR 转 Accepted 或拆子 ADR） |
| **P3-4 LocalFirst + 双层去重** | header 快路径 + `(consumer_id, event_id)` 兜底；`orion.event.local.durable` 开关 | P3-3 + P2-7 |
| **2.1+（触发式）** | `OutboxPublisherPipeline` + `LeaderElection`（polling-only 模式）；Kafka adapter（验证 SPI 收敛收益） | 02 §1.1 预留模块表已占位 |

全程回归基线：P0-9 故障注入套件 + P2-9 加固套件。

---

## 5. 触发条件与评审门禁

> **2026-06-21 回写**：本门禁**保留给阶段三/四**（P3-3/P3-4，门禁后里程碑 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.2）。阶段一 additive 部分 + 阶段二已由 [ADR-0003](./0003-event-metadata-window.md) Accepted 承接，无需本门禁；阶段一半破坏类型合并（受控步骤 §7.1）单独立项时定其前置清单。

> **2026-06-28 回写**：阶段一·半破坏类型合并已由 [ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted 承接，其前置清单（N1 路由收口 + N3 签名口径 + 破坏面缓解）由 ADR-0004 §2 固化，无需本 §5 门禁。本门禁仍**只保留给阶段三/四**。

- 维持 10 §7.3 四信号：第二个 broker / 大量「本地+对外」双发 / Schema 演进压力 / 转微服务。
- **新增论据**：0 集成事件用例是窗口期；若 P2 完成后仍无业务信号，**P3-1（仅类型收敛）可独立先行**——它本身不动发布模型、不违反 ADR-0001 精神，且是后续所有步骤的公共前置。
- 本 ADR 转 Accepted 前必须：① P2 全部任务 ✅；② P3-3 的 per-channel 状态语义经评审确认（含迁移脚本与回滚预案——特别是 `idx_event_id` 唯一索引降级与历史行 channel 回填的 IT 验证：老库带 DOMAIN/INTEGRATION 混合数据迁移后通道归类正确、LOCAL_FIRST 双行可插入）；③ 性能基线复测（AFTER_COMMIT < 50ms 不退化，`uk_outbox_event_channel` 前导列点查无回退）。

## 6. Refs

- 上游裁决：[ADR-0001](./0001-event-bus-topology.md)（P2 边界冻结）
- **后续 ADR**：[ADR-0003](./0003-event-metadata-window.md)（Accepted，承接 §4 阶段一 additive 部分 + 阶段二，P3 本期窗口期开局）· [ADR-0004](./0004-event-type-hierarchy-merge.md)（Accepted，承接 §4 阶段一·半破坏类型合并，P3-1a 受控步骤）
- 路径 B 预案：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §6/§7.4
- 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §1（父子签名）/ §4（EventBus SPI）
- 演进定位：[`../08-future-evolution.md`](../08-future-evolution.md) §1（模式 A/B/C）
- P2 地基：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md)（Filter 链 / 元数据 / Registry / Upgrader / Codec / 消费幂等）
- P3 本期执行计划：[`../09-execution-plan-p3.md`](../09-execution-plan-p3.md)（窗口期 additive 三任务 + 受控步骤 §7.1 + 门禁后里程碑 §7.2）
- P3-1a 受控步骤执行计划：[`../09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md)（4 任务 P3-1a-0/-1/-2/-3）

## 7. SR-4d 对转换器历史描述的覆盖（2026-07-29）

本 ADR 中把 converter 标为可选兼容物的段落，是 P3-1a-3 当时的历史记录，不能再被理解为当前发布路径。
SR-4d 已在用户确认零下游调用/实现后删除 IntegrationEventConverter、IntegrationEventConversionManager、
CoreEventConfig 的 manager Bean 以及 DomainEventBatchProcessor 的自动转换分支。

当前批处理链只生成领域事件数据包装、DOMAIN Outbox 行并发布领域事务事件；直接发布的集成事件及其既有补偿
路径不受影响。不存在领域事件自动派生 INTEGRATION Outbox 行的活动实现。

ExternalContractFilter 仍只是 P3-3 发生真实外部 schema 映射需求时应单独设计的发布边界能力；它不是 converter 的
改名、兼容 shim 或恢复条件。P3-3 触发门禁和单总线决策不因本次删除而提前完成。
