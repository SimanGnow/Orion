# ADR-0008 · 统一事件模型与单一事件总线（2.3）

> 状态：**已接受（Accepted）** · 日期：2026-07-31 · U6-S4b 终态确认：2026-08-18 · U7 终态冻结：2026-08-21 · 阶段：2.3 破坏性窗口
> 驱动设计：[`../../../docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md`](../../../docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md)
> 执行计划：[`../09-execution-plan-2.x-unified-bus.md`](../09-execution-plan-2.x-unified-bus.md)
> 迁移指南：[`../migration/2.3-unified-event-bus-upgrade.md`](../migration/2.3-unified-event-bus-upgrade.md)
> 替代：[ADR-0002](./0002-unified-event-bus-design.md)（Superseded）
> 演进自：[ADR-0001](./0001-event-bus-topology.md) · [ADR-0003](./0003-event-metadata-window.md) · [ADR-0004](./0004-event-type-hierarchy-merge.md) · [ADR-0005](./0005-kafka-event-bus-adapter.md) · [ADR-0006](./0006-cqrs-projection-abstraction.md) · [ADR-0007](./0007-shim-retirement.md)

本 ADR 是 U0 的 owner 裁决。它把 Orion 从 2.0～2.2 的
`DomainEventBus + IntegrationEventBus` 双拓扑收敛为「一个事件模型、一个发布入口、按声明生成
per-channel Outbox 快照」。本 ADR Accepted 后，U1～U7 只能按本文件和执行计划推进；不得恢复
converter、保留 Integration 命名兼容层、在无事务时静默直发，或把 `LOCAL_FIRST` 偷换成顺序编排。

---

## 1. 背景

2.2 终态仍同时维护两套发布与消费抽象：

- `DomainEvent` 经进程内 handler 链派发；
- `IntegrationEvent` / `IntegrationEventData` 经 Outbox 和 Redis/Kafka 派发；
- `EventBus.domain()` / `EventBus.integration()`、两类 committed event、两类 invoker 与两套类型解析并行；
- 相同的类型注册、升级、观测和可靠性能力必须在两侧重复接入。

当前仓内没有生产业务 `IntegrationEvent` 子类或 converter 实现；owner 又确认没有外部
`ReceivedEventRepository` 实现者。2.2 已完成兼容壳与 `@Deprecated` 清零，此时继续保留旧模型只会把迁移成本
推迟到真实业务使用之后。

ADR-0001 在 2.0 可靠性收敛期选择双总线是正确的阶段性决定；它明确允许另起 ADR 复裁。Kafka 技术验证本身
不等于第二 broker 的业务触发信号，但 owner 已主动选择在零业务占用、破坏成本最低的窗口启动统一，而不是
继续等待外部信号。

---

## 2. 裁决

### 2.1 版本与兼容策略

- 2.2 是 SR 退役线终点；统一事件总线在 **2.3 破坏性窗口**交付。
- 2.3 终态不提供 `@Deprecated` shim、兼容子接口、空 converter Bean 或运行时旧路径 fallback。
- U1～U4 曾在分支内短暂保留新旧能力并行；U5 删除 Integration 家族和双总线入口，U6-S4b 已删除
  最后的 `EventBus` 发布 facade、starter bean 与 listener 兼容构造器，生产 `@Deprecated` 清单归零；
  U7 已冻结公共 API/字节码 manifest，并完成双 adapter fidelity 与性能门禁。
- 升级前必须停止旧实例、排空或回填非终态分布式 Outbox 行；扇出唯一键切换后只允许 roll-forward。

### 2.2 单一事件模型

终态业务事件只有 `DomainEvent`：

- 零发布元数据表示 `LOCAL`；
- 跨进程发布必须显式
  `@Published(delivery = DISTRIBUTED | LOCAL_FIRST, topic = "...")`；
- `IntegrationEvent`（api/core）、`IntegrationEventData` 家族、Integration 专属 handler/consumer/invoker、
  topic/type resolver 和 committed event 全部退役；
- 领域事件到集成事件 converter 不复活；事件类自身就是 wire contract；
- 非聚合事件允许 `getArId()` / `getVersion()` 为 `null`。U4/U5 必须把今天由
  `IntegrationEvent` default 方法承载的非聚合语义迁到统一事件模型，不能靠保留旧基类兜底。

对外事件必须同时满足：

1. 显式、稳定的 `topic`、`event_type`、`schema_version`；
2. schema 演进使用版本号与 `EventUpgrader`；
3. 兄弟服务只可依赖独立版本化的事件契约薄 jar，或按
   `(event_type, schema_version)` 对齐的镜像 DTO；
4. 禁止依赖兄弟服务的 application API、Command、Controller 或内部聚合模型。

只有真实出现「内部模型与 wire schema 必须分离」的需求时，才可另立 ADR 设计
`ExternalContractFilter`；本阶段不得复活旧 converter。

### 2.3 单入口与可靠性等级

`DurableEventPublisher.publish/publishAll` 是唯一显式生产发布入口，并与聚合事件收集路径共享
`DeliveryPlanner`。历史 `EventBus.publish(E)` facade 已在 U6-S4b 删除，不再存在源码、运行时 FQN 或 Spring bean：

- 调用时必须存在活动事务，否则立即失败；
- planner 在调用方事务内解析 `@Published`，生成所有目标通道的不可变 Outbox 快照并整体写入；
- 返回只表示快照已加入当前事务，不表示事务已提交或事件已投递；
- 事务回滚时所有快照一并回滚；
- 提交后由 AFTER_COMMIT happy path 发布，补偿任务兜底，交付等级为 **at-least-once**；
- 禁止无事务时降级即时直发，也禁止隐式开启 `REQUIRES_NEW`。

因此聚合收集与显式 `DurableEventPublisher.publish` 只有触发方式不同，可靠性等级、快照格式和补偿路径完全相同。

### 2.4 路由与 per-channel Outbox

`DurableEventPublisher` 负责事务入口与批次约束，`DeliveryPlanner` 是其内部路由深模块。逻辑通道固定为：

| `Delivery` | 生成通道 |
| --- | --- |
| `LOCAL` 或未标注 | `LOCAL` |
| `DISTRIBUTED` | `DISTRIBUTED` |
| `LOCAL_FIRST` | `LOCAL` + `DISTRIBUTED` |

每个通道独立成行并走完整状态机。快照至少包含：

- `channel`
- `transport_target`
- `topic`
- `partition_key`
- `event_type`
- `schema_version`
- `origin_consumer_id`（U1 预留，U6 启用）

AFTER_COMMIT、补偿与重放只消费快照，绝不重新解析注解、当前 broker 或 TopicResolver。
`transport_target` 是写入时 broker 的不可变审计快照，不是动态路由键。运行时目标与快照不一致必须
fail-loud 并 park，禁止改投当前 broker。切换 Redis/Kafka 前先 drain/reconcile 所有旧目标的非终态行；
2.3 不支持多 broker 同时活跃。

`LOCAL_FIRST` 需要同一 `event_id` 的两行，因此 U1 expand 先增加新列并保留旧键，U2 contract 才把唯一约束
切换到 `(event_id, channel)`。U2 preflight 必须拒绝 NULL/空白 `event_id`，V062 随后以 `NOT NULL` 与永久
nonblank CHECK 固化该 identity；该切换是不可逆点。

### 2.5 Broker 缺失策略

- 应用扫描到任一 `@Published(delivery = DISTRIBUTED | LOCAL_FIRST)`，但没有 broker publisher 时，
  **启动 fail-fast**；
- 只包含 LOCAL 事件的应用可以不装 broker；
- NoOp publisher 仅允许测试环境通过显式 opt-in 使用，生产默认配置不得静默吞消息；
- U2～U6 期间 `LOCAL_FIRST` 即使 broker 在场也必须在写 Outbox 前 fail-fast；U6 安全前置验收后才解除。

### 2.6 消费与 receipt 类型边界

owner 已确认不存在外部 `ReceivedEventRepository` 实现者，故 2.3 直接打开一次公共 SPI 破坏。仓储权威
FQN 是 `com.orion.event.core.receive.ReceivedEventRepository`：

- `ReceivedEventRepository.save(...)` 改为中性契约
  `save(DomainEventEnvelope<? extends DomainEvent>, String consumerId)`；
- broker 的 topic、event type、schema version、position 等元数据进入中性
  `ReceivedEventEnvelope<T extends DomainEvent> extends DomainEventEnvelope<T>`，不再依赖
  `IntegrationEventData`；因此同一 envelope 可直接进入 repository，不需要 payload 适配包装；
- 删除 Integration 专属 data/handler/consumer/invoker/positioned-data 契约，不保留 shim；
- `received_event` 表、`(consumer_id, event_id)` 唯一约束、exists/save 的事务与并发仲裁语义保持不变。

这项裁决只覆盖类型边界，不重写 receipt 的持久化模型。它明确取代 ADR-0007 中
“`ReceivedEventRepository` 宿主签名永久红线”的旧约束；ADR-0007 的 SR 历史证据仍保留。

### 2.7 `LOCAL_FIRST` 去重与顺序

2.3 的 `LOCAL_FIRST` 是**双投递、无跨通道顺序屏障**：

- LOCAL 先调度只是 happy-path 偏好，不是远端发布的前置条件；
- 两条腿都按精确 `(consumerId, eventId)` 执行 receipt check-and-record；
- 同一服务的本地与 broker 两腿必须命中同一 handler 注册面并解析出同一 consumerId；
- 先到者处理并记录，后到者跳过；broker 先到、本地先到都正确；
- 兄弟服务使用不同 consumerId，仍会正常消费；
- `origin_consumer_id`/header 只用于观测诊断，不能单独作为 ACK-skip 依据；
- 没有 `ReceivedEventRepository` 时声明 LOCAL_FIRST 必须启动 fail-fast。

这套语义也保留远端兜底：若本地腿终态失败、没有成功 receipt，远端腿仍可处理。

`ReceivedEventHandler` 是 broker-only envelope handler，不属于两腿共享的业务 handler 注册面。现行 receipt
按 `(consumerId,eventId)` 对整组 handler 去重，若允许它绑定 `LOCAL_FIRST`，本地腿先记 receipt 会令 broker
腿的异步投影永久跳过。因此 U6 的额外启动约束是：
**LOCAL_FIRST + broker-only ReceivedEventHandler => U6 startup fail-fast**。支持该组合须另立 ADR 设计
per-binding receipt identity；`DISTRIBUTED` 异步投影不受影响。此项明确覆盖 ADR-0006 §2.6 的旧描述。

若未来需要“本地成功后才允许远端投递”，必须新增独立的
`LOCAL_THEN_DISTRIBUTED` 模式并另立 ADR，设计跨行依赖、失败终态与补偿调度；不得修改
`LOCAL_FIRST` 的现有语义。

### 2.8 ADR 处置

- ADR-0002 标记为 **Superseded by ADR-0008**，保留其探索和历史回写，不整体转 Accepted。
- ADR-0001 的 2.0 双总线裁决保留为历史阶段事实；2.3 发布拓扑由本 ADR 接管。
- ADR-0003/0004 的 `@Published`、metadata、类型层级工作是本次迁移地基；Integration 终态由本 ADR覆盖。
- ADR-0005 的单 broker adapter、fidelity 和失败语义继续有效；publisher/consumer 的 Integration 命名在
  U3～U5 中性化。
- ADR-0006 的投影、checkpoint 与 receipt 事务要求继续有效；双 invoker 绑定改为统一注册面；其 §2.6
  关于 LOCAL_FIRST broker 异步投影的旧描述由本 ADR 的 broker-only 启动限制覆盖。
- ADR-0007 的零 Deprecated 终态继续有效；只有 §2.6 明确打开的 repository 类型边界覆盖其旧红线。

### 2.9 U7 接收 codec 终态

- 内置 Gson 实现归 `orion-event-codec-gson`，其依赖只指向 `orion-event-core`、`orion-api` 与 Gson；
- Redis/Kafka adapter 共同依赖该模块，不再各自解析 canonical root 或持有同名 Gson codec；
- 共享 decoder 以 `parse/decode` 两阶段包围 adapter 的 broker topic/key 校验，adapter 最终只派生
  `BrokerPosition` 并组装中性 envelope；
- 共享实现包与 tree decode 能力均为内部细节；`EventJsonCodec` 是唯一外部扩展 SPI，自定义实现保持
  String fallback；
- 两个旧 adapter codec FQN 直接删除，无 shim、反射 fallback 或 relocation metadata。

---

## 3. 执行序与开闸

执行序固定为：

`U0 → U1 → U3 → U4 → U2 → U5 → U6 → U7`

- U1 先扩表但不改变路由；
- U3/U4 先交付中性发送/接收能力，旧路由仍关闭；
- U2 在旧实例清场和存量快照 preflight 后，只激活 DISTRIBUTED；
- U5 删除 Integration 家族和双总线；
- U6 在共享 receipts、统一注册面和仓储 fail-fast 验收后激活 LOCAL_FIRST，并在 S4b 关闭 EventBus 兼容窗口；
- U7 已完成 fidelity、性能与终态守卫，固定 manifest 与 adapter parity 成为后续变更门禁。

U3 与 U4 可在依赖面允许时并行，但 U2 不得越过两者。每个任务必须独立可编译、通过任务级验收并写
acceptance 记录。

---

## 4. 后果

### 4.1 正向影响

- 业务只定义一个事件对象；是否跨服务由定义处的 `@Published` 显式表达。
- 聚合收集和直发共享同一 planner、Outbox 状态机与可靠性等级。
- Redis/Kafka 共用中性 wire/消费边界，新增 schema、观测或升级能力不再双份维护。
- Redis/Kafka 共用同一 canonical parser 与内置 Gson codec，公共异常 class/message/cause 和升级语义
  由单点实现守卫。
- LOCAL_FIRST 的部分成功由 per-channel 行自然表达，receipt 正确性不依赖到达顺序。
- 2.3 当前终态没有旧 Integration/EventBus 兼容面，生产源码也没有 `@Deprecated` 债务。

### 4.2 代价与风险

- `IntegrationEvent`、`IntegrationEventData`、旧 consumer/handler 和
  `ReceivedEventRepository.save(DomainEventEnvelope, consumerId)` 均源码/二进制不兼容。
- `DurableEventPublisher.publish` 从调用方视角要求活动事务；原本想在事务外直发的调用代码必须建立事务边界。
- `@Published` 事件类成为 wire contract，字段演进必须遵循 schema 兼容纪律。
- 唯一键切换后无法安全回滚到只按 `event_id` 唯一的旧写入模型。
- LOCAL_FIRST 不提供业务编排顺序；误把它当“本地成功后再远端”会产生错误预期。

---

## 5. 不在范围

- Polling / CDC 发布模式；
- 多 broker 并存和动态改投；
- `LOCAL_THEN_DISTRIBUTED` 顺序编排；
- `ExternalContractFilter` 与内部/wire 双模型；
- Projection SPI 重构、event store/rebuild、Reactor 化；
- 兄弟服务 application API/Command 共享。

---

## 6. Owner 决策清单

| 项 | 最终裁决 |
| --- | --- |
| a | owner 主动启动，不等待业务触发信号 |
| b | 2.2 结束 SR；U 线进入 2.3 破坏性窗口 |
| c | LOCAL_FIRST 同一 2.3 窗口交付，U6 才开闸 |
| d | 逻辑 LOCAL/DISTRIBUTED；`transport_target` 不可变；切 broker 前 drain/reconcile |
| e | `IntegrationEvent` 一并退役；对外发布一律 `@Published` |
| f | ADR-0002 → Superseded by ADR-0008 |
| g | 有 DISTRIBUTED/LOCAL_FIRST 声明而无 broker 时启动 fail-fast |
| h | publish 必须在事务内写 per-channel Outbox；提交后 at-least-once |
| i | `@Published(≠LOCAL)` 事件类即 wire contract；禁止依赖兄弟 application API/Command |
| j | LOCAL_FIRST 无跨通道顺序屏障；严格顺序另立模式/ADR |
| k | 彻底删除 Integration 消费契约；repository 改中性 DomainEventEnvelope 边界 |

---

## 7. 验收门

U0 完成的最低条件：

1. 本 ADR Accepted，ADR-0002 标 Superseded；
2. 2.3 兼容策略、任务序、迁移 preflight 与回滚口径进入执行计划和迁移指南；
3. 02/03/05/08/10 与 ADR-0001/0003～0007 不再把旧裁决写成当前终态；
4. 全文检索中保留的旧术语只存在于明确标识的“2.0～2.2 历史/待 U5 删除”上下文；
5. U1 代码仍未启动。
