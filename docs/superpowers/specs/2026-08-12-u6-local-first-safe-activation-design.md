# U6 LOCAL_FIRST 安全开闸设计

> 状态：**已批准（2026-08-12，方案 A）**
> 基线：U5、U6-S1、U6-S1b、U6-S2 已交付；U2 代码已交付，目标数据库仍须按迁移指南执行 V062
> 权威裁决：[ADR-0008](../../../document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md)
> 上位设计：[统一事件总线 kickoff](./2026-07-30-unified-event-bus-merge-kickoff-design.md)、[U4 中性消费与 receipt](./2026-08-01-u4-neutral-consumption-receipts-design.md)

## 1. 目标与切片

U6 的剩余目标是安全启用 `Delivery.LOCAL_FIRST`，并关闭 U5/U6 的短期 `EventBus` 兼容窗口。工作按方案 A
拆成三个独立验收切片：

1. **U6-S3：共享 receipt 执行内核。** 让 LOCAL_FIRST 的本地腿与 broker 腿复用同一
   `(consumerId,eventId)` check-and-record 算法和同一业务 handler 注册面，但保持启动与运行时 gate 关闭。
2. **U6-S4a：安全能力、身份与开闸。** 只有 broker、repository、consumer identity、共享注册面全部可证明
   时才启用 LOCAL_FIRST，并激活 `origin_consumer_id` 诊断快照。
3. **U6-S4b：兼容窗口终结。** 单独删除 U5 保留的 `EventBus` 接口、bean 与两个旧构造器，恢复生产源码
   零 `@Deprecated`。

U6-S3 与 U6-S4a 不删除兼容 API；U6-S4b 不再改变 LOCAL_FIRST 行为。

## 2. 现状约束

- `ReceivedEventHandlerInvoker` 已按 `exists -> saveAndFlush -> payload handlers -> envelope handlers` 执行 broker
  receipt，但本地 `EventDispatcher` 没有 receipt。
- LOCAL 快照经 `DefaultOutboxChannelPublisher` 进入完整 `EventExchange` filter 链，不能绕过 filter 直接调用
  `EventHandlerRegistry`。
- AFTER_COMMIT listener 与补偿器都捕获单条 delivery 的异常后推进对应 Outbox 行；本地 handler 失败必须回滚
  receipt 和同数据库副作用，同时允许外层把 LOCAL 行标记 FAILED 并继续处理 DISTRIBUTED 行。
- `DefaultDeliveryPlanner` 已能规划 LOCAL_FIRST 双行，但生产 publisher 与启动 validator 仍明确拒绝该声明。
- `origin_consumer_id` 数据库列、Outbox 映射、Redis/Kafka wire 字段和接收 envelope 已存在，目前 planner 写 `null`。
- U5 留有四个 `@Deprecated(forRemoval=true)` 声明：一个 `EventBus` 接口、一个 starter bean、两个 listener
  构造器。

## 3. U6-S3：共享 receipt 执行内核

### 3.1 公共算法

在 `orion-event-core` 定义窄接口 `ReceiptAwareEventExecutor`，在 `orion-spring` 提供事务实现。公共算法固定为：

1. 校验 envelope、payload、consumerId 和 eventId；
2. `repository.exists(consumerId,eventId)` 命中则返回“已处理”，不执行任何 handler；
3. `repository.save(envelope,consumerId)` 并由 JPA `saveAndFlush` 在 handler 前触发唯一键仲裁；
4. 执行调用方提供的派发动作；
5. 成功提交 receipt 与同数据源副作用，异常则整体回滚并原样抛出。

事务实现使用 `REQUIRES_NEW`。原因是 AFTER_COMMIT listener 和补偿调度本身负责 Outbox 状态机，单条 LOCAL
派发必须拥有可独立回滚的 receipt/handler 事务：handler 失败后该事务回滚，外层仍可通过独立状态服务将
LOCAL 行推进为 FAILED，并继续 DISTRIBUTED 行。broker 消费同样通过该执行器，保持“receipt 提交后才 ACK”的
既有语义。

### 3.2 两条派发路径

- **Broker 腿：** `ReceivedEventHandlerInvoker` 委托公共执行器；派发动作先调用共享
  `EventHandlerRegistry`，再调用 broker-only `ReceivedEventHandler`。
- **LOCAL_FIRST 本地腿：** `DefaultOutboxChannelPublisher` 只在 LOCAL 快照带非空
  `originConsumerId` 时调用公共执行器，并把完整 `EventDispatcher`/filter 链作为派发动作。
- **普通 LOCAL：** `originConsumerId == null`，保持原有无 receipt 本地派发，不改变零配置语义。
- **DISTRIBUTED：** 继续直接交给 `EventTransport`，接收服务在 broker consumer 边界写 receipt。

`originConsumerId` 在本地 publisher 中只识别“这是 LOCAL_FIRST 的本地快照”；是否跳过仍只由 repository
receipt 决定，禁止比较 origin header 后直接跳过。

### 3.3 S3 交付门

S3 不修改 `PublishedEventContractValidator` 的 U2 gate，也不放宽 `DefaultDurableEventPublisher` 的动态 gate。
因此公共内核虽可被测试直接驱动，生产路径仍不能新增 LOCAL_FIRST 双行。这保证安全能力先落地、激活随后进行。

## 4. U6-S4a：fail-closed capability 与开闸

### 4.1 单一 capability

在 `orion-event-core` 定义不可变 `LocalFirstDeliveryCapability`。它包含 `enabled`、精确 consumerId 和禁用原因；
缺 bean 或 `enabled=false` 一律视为未具备安全能力。starter-JPA 根据实际装配生成 capability：

- 恰有一个 `EventTransport`；
- `ReceivedEventRepository` 在场；
- receipt-aware executor 在场；
- 本地 `EventDispatcher` 与 broker invoker 可证明共享同一个 `EventHandlerRegistry`；
- consumerId 能从既有配置链解析为非空且不等于 `__default__` 的精确值。

普通 DISTRIBUTED 继续允许既有 `__default__` 回退；只有声明或动态发布 LOCAL_FIRST 时才拒绝该值。自定义本地
dispatcher 若无法证明其 handler registry 与 broker 相同，capability 保持 disabled，不做乐观推断。

### 4.2 启动与运行时共用门禁

- `PublishedEventContractValidator` 扫到 LOCAL_FIRST 时要求 capability enabled，并继续要求唯一 broker、topic、
  `@RegisteredEvent` 和 wire 字段合法。
- `DefaultDurableEventPublisher` 对动态/未扫描事件调用同一 capability；disabled 时必须在 planner/write 之前失败。
- publisher 只允许声明为 LOCAL_FIRST 的事件产生精确 `{LOCAL,DISTRIBUTED}` 两行；自定义 planner 不能借双行绕过。
- `DefaultDeliveryPlanner` 仅在 capability enabled 时为两条 LOCAL_FIRST 快照写同一个精确 consumerId。

两处 gate 必须同时解除，不能只改启动扫描；capability 默认 fail-closed，避免缺 starter-JPA 时静默半开闸。

### 4.3 Broker-only handler 固定禁令

`ReceivedEventHandler` 不属于两腿共享业务 handler 面。任何针对 LOCAL_FIRST payload 的 broker-only 注册都在
注册时立即失败；`AsyncProjectionRegistrar` 因而拒绝 LOCAL_FIRST 异步投影。DISTRIBUTED 异步投影不受影响。
该规则不依赖 `SmartInitializingSingleton` 的偶然执行顺序。

### 4.4 origin 语义

planner 把 capability 的 consumerId 写入 LOCAL_FIRST 两条快照，并沿现有 JPA、Redis/Kafka wire 与 receive
envelope 保真。origin 仅用于诊断和识别本地快照类型：

- 不以 origin 相等作为 receipt 命中；
- 不以 origin 不等阻止兄弟 consumer；
- 不在补偿时按当前配置重算历史 origin；
- 同一服务的实际去重 identity 始终是执行时配置的精确 consumerId 和持久化 receipt。

## 5. 失败与顺序语义

- LOCAL_FIRST 是两个独立 Outbox 行，没有父子状态、等待屏障或“本地成功后才远端”语义。
- happy path 可以先处理 LOCAL，但正确性不得依赖顺序。
- 本地 handler 失败：receipt/业务副作用回滚，LOCAL 行 FAILED；DISTRIBUTED 行仍可发布，远端按自己的
  consumerId 处理。
- broker 先到：broker receipt 成功后，同服务 LOCAL 腿按 receipt 跳过并可标记 SUCCEED。
- 本地先到：本地 receipt 成功后，同服务 broker 腿跳过并 ACK；不同 consumerId 的兄弟服务仍处理一次。
- 并发首次到达由 `(consumer_id,event_id)` 唯一键仲裁；败者在 handler 前失败并等待重投，重投后命中 receipt。

## 6. U6-S4b：终态兼容面

终态发布端口是 `DurableEventPublisher`。U6-S4b 删除：

- `orion-event-core/.../event/bus/EventBus.java`；
- `EventBusConfig.eventBus()`；
- `EventPublisherListener` 两个接受 `EventBus` 的兼容构造器。

同步修改退役守卫：旧 FQN 和源文件不可加载/不存在，生产源码不得出现 `EventBus` import，生产
`@Deprecated` 白名单恢复为空。模块名 `orion-event-bus-*` 和 `InMemoryEventBus` 类名不在此切片改名。

同一切片必须回写 ADR-0008 §2.3、03-abstractions 与 2.3 迁移指南：将已退役的
`EventBus.publish(E)` 历史表述改为当前唯一生产发布端口 `DurableEventPublisher`，并保留
“调用方事务内生成 Outbox 快照、AFTER_COMMIT/补偿 at-least-once”的可靠性约束。该回写只同步
权威术语和入口名称，不重新打开 U6 的发布语义或引入兼容 shim。

## 7. 验证策略

- **纯逻辑测试：** 公共执行器顺序、已存在跳过、handler 异常传播；capability 缺项矩阵；planner 双行/origin；
  runtime 双行防绕过；broker-only 注册拒绝。
- **MySQL Testcontainers：** receipt 与 handler 同事务、唯一键并发、LOCAL 失败回滚、双行整体写入/回滚、
  两行状态独立。
- **Redis/Kafka Testcontainers：** 本地先到、broker 先到、本地失败远端兜底、不同 consumerId、origin wire
  保真、只有 origin 没有 receipt 时仍处理。
- **启动组合：** 缺 broker、repository、有效 consumerId、共享注册面或存在 broker-only 绑定均失败；LOCAL-only
  无 broker 与 DISTRIBUTED 异步投影保持成功。
- **终态守卫：** EventBus 源/FQN/引用和四个 deprecated 声明归零；U4/U5/U6 守卫与全 Reactor 通过。

所有行为按 Orion TDD 工作流逐项保留断言级 RED/GREEN。编译错误、Docker 不可用或 Mockito agent 错误不得记为 RED。

## 8. 前置与非范围

- 实施前先完成 U6-S2 review Gate 0：补强收敛守卫，并如实登记历史 TDD 证据偏差；不得伪造过去的 RED。
- 目标数据库启用 LOCAL_FIRST 前必须已经执行 U2/V062；代码测试通过不等于生产迁移已完成。
- 不新增 Flyway、不改变 `(consumer_id,event_id)` 或 `(event_id,channel)` schema。
- 不设计 per-binding receipt identity，不支持 LOCAL_FIRST broker-only handler。
- 不新增 `LOCAL_THEN_DISTRIBUTED`，不实现严格跨通道顺序。
- 不抽取共享 Gson receive codec、不处理 U7 性能和最终 API 冻结。
