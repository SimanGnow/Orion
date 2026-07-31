# ADR-0005 · Kafka EventBus 适配器（多 broker 能力验证）

> 状态：**已接受（Accepted）** · 起草日期：2026-07-06 · 阶段：2.1 主线开局
> 前置 ADR：[ADR-0002](./0002-unified-event-bus-design.md)（起草时 Proposed，现由 ADR-0008 替代；§4 末行 2.1+ 项 / §5 门禁为历史输入）· [ADR-0003](./0003-event-metadata-window.md)（窗口期 additive，已落地）· [ADR-0004](./0004-event-type-hierarchy-merge.md)（受控类型合并，只合 api 不合 core）
> 驱动任务：[`../09-execution-plan-2.1.md`](../09-execution-plan-2.1.md) §3 K0~K6
> 相关：[`../02-architecture.md`](../02-architecture.md) §1.1 · [`../05-roadmap.md`](../05-roadmap.md) §1 · [`../08-future-evolution.md`](../08-future-evolution.md) §2.1(5)

> **2026-07-31 后续裁决**：[ADR-0008](./0008-unified-event-model-and-bus.md) 已由 owner 主动启动
> 2.3 单总线，不再要求 Kafka 技术验证满足业务触发信号。本文的单 broker 互斥、adapter fidelity、失败与
> DLT/offset 语义继续有效；U3/U4 将 publisher/consumer 边界中性化，U5 删除 Integration 命名契约。

本 ADR 是 K0 非编码任务，目的：把 2.1 主线「`orion-event-bus-kafka` 适配器」的**additive 定位、门禁触发裁决独立化、复用红线、双 broker 策略、orion-core 泄漏口径**写死，作为 K1~K6 编码任务的范围基线。一旦接受，后续任务不得在未另起 ADR 的情况下扩大到 SPI 改动或破坏性总线合并——后者归 [`ADR-0002`](./0002-unified-event-bus-design.md) §4 阶段三/四 + §5 门禁。

---

## 1. 背景（Context）

### 1.1 2.1 主线裁决（2026-07-06）

2.0.0-GA 已收口（5x 零 flaky 220/0/0，2026-07-01）。2.1 主线经评审裁决为 **A · `orion-event-bus-kafka`**（[`09-execution-plan-2.1.md`](../09-execution-plan-2.1.md) §1 决策矩阵）：就绪度最高（redis adapter 1:1 模板 + SPI 冻结）、风险最低（additive / 零 DB 迁移 / 零 SPI 改动）、战略价值（验证 SPI 收敛 + 建立第二 broker 技术能力）。B/C/D（总线合并 / Polling+Leader / APT）备选见 §7.2。

### 1.2 与 ADR-0002 §4 末行 / §5 门禁的关系

[`ADR-0002`](./0002-unified-event-bus-design.md) §4 末行明确把「Kafka adapter（验证 SPI 收敛收益）」列为 2.1+（触发式）项；§5 门禁触发信号 #1 =「第二个 broker 接入」。本 ADR **承接 §4 末行的 2.1+ 项落地**，但**独立裁决**是否将 Kafka adapter 视为 §5 触发信号——见 §2.2 三阶段解耦。

### 1.3 SPI 收敛论的现实校准

`IntegrationEventBus` 端口（`com.orion.event.bus`）现有实现：`RedisEventBus`（redis）与 `NoOpIntegrationEventBus`（兜底）。Kafka adapter 是该端口的**第二个外部 broker adapter**（Redis 为第一个；Kafka 作为第二个外部 broker，即 [ADR-0002](./0002-unified-event-bus-design.md) §5 门禁信号 #1「第二个 broker 接入」所指——但本 ADR §2.2 裁决当前不足以触发）。`orion-event-bus-inmemory` 的 `InMemoryEventBus` 实现的是 `DomainEventBus`（**不同端口**），非本 adapter 的 1:1 模板；但其仅依赖 `orion-api`+`orion-event-core`、不依赖 `orion-core`，证明 *domain* 总线路径可 orion-core-free（*integration* 消费路径的 orion-core 泄漏另见 §2.7）。

---

## 2. 裁决（Decision）

### 2.1 裁决一 · additive 定位（零破坏红线）

| 红线 | 说明 |
| --- | --- |
| **0 DB 迁移** | 纯新 adapter 模块，零 Flyway、零 schema 变更。`V2_0_0_054` 预留给门禁后 P3-3。 |
| **0 SPI 改动** | `orion-event-core` / `orion-api` SPI 面零改动。Kafka adapter 只实现既有端口（`IntegrationEventBus` / `EventJsonCodec` / `IntegrationEventConsumer` / `TopicResolver` / `IntegrationEventTypeResolver` / `IntegrationEventTopicProvider`）。若落地中发现必须改 SPI = 新泄漏点，回退补 [`03-abstractions.md`](../03-abstractions.md) 再继续。 |
| **0 既有 adapter 行为变更** | redis adapter / 双总线 / AFTER_COMMIT 边界不动。 |
| **opt-in starter** | `orion-spring-boot-starter-kafka` opt-in，2.0-GA 形态不受影响。 |

### 2.2 裁决二 · 门禁触发裁决独立化（三阶段解耦）

Kafka adapter 落地 = **技术上具备第二 broker 接入能力**。但：

1. **Kafka adapter ≠ 真实多 broker 需求**：当前无业务使用框架，adapter 更接近技术验证，不等同于已出现真实多 broker 需求。
2. **是否视为 ADR-0002 §5 触发信号 #1 由本 ADR 独立裁决**：当前认定**不足以触发**——技术验证 ≠ 真实信号。待真实业务采用 Kafka 后另起 ADR 复裁。
3. **即使信号成立 ≠ 自动启动破坏性总线合并**：P3-3/P3-4 仍是破坏性变更，须用户显式裁决 + 走 [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.2 门禁后里程碑 + ADR-0002 §5 三项前置（per-channel 状态语义评审 + 迁移/回滚 IT + 性能基线复测）。

三阶段解耦确保：adapter 落地不滑坡为总线合并。

### 2.3 裁决三 · codec 自持决策

`EventJsonCodec` 接口在 `orion-event-core`（P2-8），Kafka adapter **自持一份 `GsonEventJsonCodec` 实现**（与 Redis 共享接口但独立装配），避免跨 adapter 耦合序列化库版本、避免依赖 starter-redis 引入无关 lettuce/Redisson。镜像 redis adapter 模式。

### 2.4 裁决四 · 幂等 / upgrade-on-read 复用红线

| 能力 | 复用点 | 红线 |
| --- | --- | --- |
| **消费幂等** | `IntegrationEventHandlerInvoker`（类在 `orion-spring`，Bean 由 `starter-jpa` 在 `ReceivedEventRepository` 存在时装配；`(consumer_id, event_id)` 唯一约束，P2-7） | adapter **不自造幂等表、不碰 `received_event`**；只注入 `IntegrationEventConsumer` bean 并 ack-on-success。`starter-kafka` 单独引入 = 仅发布；消费+幂等需同时引入 `starter-jpa`。 |
| **upgrade-on-read** | `EventJsonCodec.decodeToLatest`（P2-11，接口在 event-core） | dual-path deserializer（versioned→升级 / legacy→不升级）**自实现**——redis 的 `IntegrationEventDeserializer` 在 `orion-event-bus-redis` 私有实现、非共享端口，Kafka 须重写同结构 dual-path，并与 redis 对拍固化为契约（K3 验收⑤ / K6 ③），防两份实现漂移。 |
| **topic 解析** | `TopicResolver` / `DefaultTopicResolver`（P3-1b，event-core） | 复用，`ObjectProvider<TopicResolver>` 惰性兜底（镜像 redis）。 |

**幂等事务原子性修复（2.1-K6）**：`IntegrationEventHandlerInvoker.consume`（`@Transactional`）原直接 `save()` 靠 `catch(DataIntegrityViolationException)` 兜幂等--spike 实证在真实事务路径下不成立（IDENTITY 立即 INSERT 冲突标记事务 rollback-only，catch-and-return 提交抛 `UnexpectedRollbackException`，已提交重复消息无限重投/落 DLT；`ReceivedEventIdempotencyIT` 手工 `new` invoker 无代理掩盖此缺陷）。**裁决**：`consume` 加 `exists(consumerId, payload.getId())` 预检（在 `save` 前）作**已提交重复的 fast-path**（事务内无 INSERT -> 干净提交 -> ACK），并发仲裁仍由 `uk_received_consumer_event` 唯一约束承担（既有能力，非本修复新增）。`exists` 已在 `orion-core` `ReceivedEventRepository` 端口（零 SPI 改动）；`payload.getId()` = 持久化 key（`ReceivedEvent` L58），非 envelope `eventId`。invoker 是 orion-spring 共享组件，Redis+Kafka 同受益。`saveAndFlush()` 不采用（不解决 rollback-only）。


### 2.5 裁决五 · 双 broker 默认二选一（classpath fail-fast）

- **默认二选一**：业务选一个 broker starter（`starter-redis` 或 `starter-kafka`）。
- **双 starter 同时在场 = 非法**：`OrionEventBusKafkaAutoConfig` 的 `@Bean` 守卫（`kafkaBrokerExclusivityGuard` 实例化期 throw）`ClassUtils.isPresent("com.orion.eventbus.redis.RedisEventBus")` 命中即 throw `IllegalStateException` 报明确错误（非静默二选一、非依赖两 candidate 出现）。守卫**不带类级 `@ConditionalOnProperty`**——starter-kafka 在场即跑，避免属性未设时漏检双 starter。
- **不引入 `orion.eventbus.broker` 属性**：classpath = 选择器。并存仲裁（property-gated coexistence）若需要，单列后续 ADR 引入（届时 redis 侧同步加 `@ConditionalOnProperty`，属破坏性变更）。
- `kafkaEventBus` bean 用 `@ConditionalOnMissingBean(IntegrationEventBus.class)` + `@AutoConfigureBefore(OrionAutoConfig)` 抢先 `NoOpIntegrationEventBus` 兜底（守卫保证 redis 不在场，唯一竞争者为 NoOp，无竞态）。
- **`orion-spring-boot-starter`（starter-all 聚合壳）传递包含 `starter-redis`**（聚合 starter-core + starter-jpa + starter-redis），故 `starter-all` + `starter-kafka` 同样属非法双 broker classpath——这是使用方最易踩到的入口；fail-fast 守卫同样拦截（`RedisEventBus` class 在场即触发）。迁移说明须显式点明：从 `starter-all` 切到 `starter-kafka` 时须先移除 `starter-all`（或显式排除 `starter-redis` 传递依赖）。

### 2.6 裁决六 · Kafka vs Redis Stream 语义差异

| 维度 | Redis Stream | Kafka |
| --- | --- | --- |
| **顺序** | Stream 内有序 | **分区内有序**，`partitionKey` 默认 `arId`→回退 `event_id`（P2-6 / P3-2a）决定分区；同 partitionKey 保序是状态机正确性前提（K2 / K6 端到端验证） |
| **恢复** | PEL + `RedisStreamPendingRecoveryScheduler` | consumer group offset 未推进 + `DefaultErrorHandler`（重试 N 次→DLT）；PEL 恢复调度器整类无对应物 |
| **ack** | 不 ACK 保留 PEL | `ackMode=MANUAL_IMMEDIATE`，成功 commit offset、失败不 commit |
| **死信** | `.dlq` stream + `DeadLetterPublisher` | 死信 topic + `DeadLetterPublishingRecoverer` |
| **topic 创建** | Redis Stream 自动 | `KafkaAdmin` + `NewTopic`，**默认 `autoCreate=false`**（保守默认；`NewTopic` 经 admin 显式创建 ≠ broker `auto.create.topics.enable`，生产默认建 topic 风险偏高）；Testcontainers / 开发显式 `true` 打开，生产可预创建或显式置 true |

**publisher bootstrap 统一属性源（2.1-K5 收口 K4 跨任务遗留#14）**：publisher（`KafkaEventBus`）注入 Boot `KafkaTemplate`，读 `spring.kafka.bootstrap-servers`（保留 Boot 全部 customizers/observation/事务，主发布链路）；consumer / DLT / admin 读 `orion.kafka.*||spring.kafka.*`（`KafkaEventBusProperties.bootstrapServers` 覆盖，否则 `spring.kafka.*`）。用户只设 `orion.kafka.bootstrap-servers` 时 publisher 落 Boot 默认 `localhost:9092` -> publish/consume 错集群（脚枪）。**裁决**：不「自建 producer」--会重蹈 K4 followup#3 bean 污染覆辙（Orion `KafkaTemplate`/`ProducerFactory` 经 `@ConditionalOnMissingBean` 退让 Boot 主链路 customizers）；改「统一属性源」--`KafkaBootstrapHarmonizer`（`EnvironmentPostProcessor`，`META-INF/spring.factories` 注册，Boot 3.3.6 经 `SpringFactoriesLoader.loadFactoryNames` 读 `spring.factories` 非 `...EnvironmentPostProcessor.imports`）在 Boot 属性绑定前把 `orion.kafka.bootstrap-servers` 复制到 `spring.kafka.bootstrap-servers`（后者缺省时），单一属性源杀脚枪、publisher 仍用 Boot KafkaTemplate、零 bean 污染。两者都设且不同 -> 尊重显式 spring 值（用户显式分叉），不覆盖。

**容器观测面 Path A（2.1-K6 收口 K3/K4 遗留 #3）**：`ConcurrentMessageListenerContainer` 由 `KafkaConsumerEndpointRegistrar` `new` 出、未注册进 `KafkaListenerEndpointRegistry`--容器事件、micrometer listener 指标未挂接。**裁决 = Path A 本任务修复**（不重写 `KafkaListenerEndpointRegistry`，不扩架构范围）：registrar 改 `ApplicationContextAware`+`ApplicationEventPublisherAware`，每个容器 start 前调 `setApplicationEventPublisher`（容器事件流向 context）+ `setApplicationContext`（**使容器经 `getApplicationContext().getBeanProvider(ObservationRegistry.class)` 取 registry**，字节码核验；否则 NOOP）+ `ContainerProperties.setObservationEnabled(true)`。observation 固定单一接线：TestApp `SimpleMeterRegistry`（micrometer-core，orion-bom 受管 1.13.7）+ `ObservationRegistry.create()`（复用 spring-kafka 传递的 micrometer-observation 1.13.7）+ 显式 `DefaultMeterObservationHandler`，断言真实 `spring.kafka.listener` timer。**actuator 健康口径修正**：Orion 全仓无 `spring-boot-actuator` 依赖，Boot 3.3.6 无 Kafka listener-container 健康指示器（仅 broker `KafkaHealthIndicator`，registry 无关），故 K3/K4 原述「actuator 健康」对 Orion 既不可用也无对应物；listener 运行态信号由 observation 指标 + 容器事件承载，listener 专属健康指示器登记 README §跨任务通用遗留 #15（业务接入 actuator 后单独立任务）。

### 2.7 裁决七 · orion-core 依赖泄漏口径

`orion-event-bus-kafka` 依赖 `orion-core`（与 redis adapter 口径一致），因 `IntegrationEventHandlerInvoker` 将 payload 下转为 `core.IntegrationEvent`（`IntegrationHandler<E extends core.IntegrationEvent>` 类型绑定）。此为**既有泄漏点**：

- **P3-1a 明确保留 core 抽象基类不变**（[`09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md) §2.1.1 / §8#10：「只合并 API 层级、不合并 core 抽象基类」，`core.IntegrationEvent` 维持 sibling），**当前无可执行排期**——非「已在 P3-1a 排期」。
- 泄漏的解决属门禁后 P3-3 范畴，P3-1a 未就泄漏本身立项。
- 本 adapter 沿用 redis 既有模式，**不引入新泄漏**；不因该泄漏降级 SPI 收敛结论（inmemory 已证 domain 路径可 orion-core-free）。

---

## 3. 与 ADR-0002 的关系（回写要点）

本 ADR 接受后，[`ADR-0002`](./0002-unified-event-bus-design.md) 按以下方式回写（维持 Proposed）：

- **§4 末行**「2.1+（触发式）| Kafka adapter（验证 SPI 收敛收益）」→ 标注「**由 ADR-0005 Accepted 承接，K0~K6 落地**」。
- **§5 门禁**：保留给阶段三/四（P3-3 / P3-4）。本 ADR §2.2 裁决「Kafka adapter 当前不足以触发信号 #1」回写为门禁状态备注；待真实业务采用 Kafka 后另起 ADR 复裁。

---

## 4. 与现有文档的关系（同步要点）

| 文档 | 同步点 |
| --- | --- |
| [`02-architecture.md`](../02-architecture.md) §1.1 | `orion-event-bus-kafka` 从「预留」转「2.1 在建（ADR-0005 Accepted）」。 |
| [`05-roadmap.md`](../05-roadmap.md) §1 | gantt「2.1+ 演进」`orion-event-bus-kafka` 条目补本文链接。 |
| [`08-future-evolution.md`](../08-future-evolution.md) §2.1(5) | 标注立项（ADR-0005 承接）。 |
| [`../../project-refactor-plan.md`](../../project-refactor-plan.md) §1 | 导航行补 2.1 指针（`09-execution-plan-2.1`）。 |
| [`09-execution-plan.md`](../09-execution-plan.md) | 章节指针补 2.1 链接。 |

---

## 5. 后续任务冻结

本 ADR 接受后，以下任务**范围基线**冻结（[`09-execution-plan-2.1.md`](../09-execution-plan-2.1.md) §3）：

- **K1**（模块骨架 + 版本/依赖/边界守卫）：`spring-kafka.version` 显式 pin 于 orion-bom（BOM 未 import `spring-boot-dependencies`，无 curated 版本可复用）；`enforce-event-bus-kafka-deps` + ArchUnit 边界镜像 redis。
- **K2**（`KafkaEventBus` 发布路径）：`ObjectProvider<TopicResolver>` 惰性 + `@RegisteredEvent` version header + `partitionKey`（`arId`→`event_id`）保序。
- **K3**（消费容器 + deserializer + 幂等）：dual-path 自实现 + 与 redis 对拍；幂等注入 `IntegrationEventConsumer`。
- **K4**（DLT + 恢复）：`DefaultErrorHandler` + `DeadLetterPublishingRecoverer` + `KafkaAdmin` / `NewTopic`（`autoCreate=false` 默认）。
- **K5**（starter-kafka 聚合壳）：双 starter `@Bean` fail-fast 守卫（`@PostConstruct` 实测不触发，改 `@Bean` 载体）；`@ConditionalOnMissingBean` 抢先 NoOp；裁剪 lock-redis（与 starter-redis 三项依赖的差异）；publisher bootstrap 统一属性源 `KafkaBootstrapHarmonizer`（`META-INF/spring.factories` 注册）收口遗留#14。
- **K6**（Fidelity IT + 5x 门禁）：先过独立 brainstorming/design 批准与 TDD 门禁；完整 Kafka 自动装配 Fidelity IT 因 K5 双 broker 守卫放在 Redis-free 的 `orion-spring-boot-starter-kafka`，经 `orion-spring-boot-starter-jpa` 真实事务 `IntegrationEventHandlerInvoker`（Spring bean，`@Transactional` 生效）+ 真实 `ReceivedEventRepository` + Testcontainers MySQL 复合唯一约束验证幂等；**`IntegrationEventHandlerInvoker.consume` 加 `exists(payload.getId())` 预检修复已提交重复消息在真实事务路径下 `UnexpectedRollbackException`/rollback-only 缺陷**（spike 实证 RED；invoker 是 orion-spring 共享组件，Redis+Kafka 同受益；`exists` 已在 `orion-core` `ReceivedEventRepository` 端口，零 SPI 改动）；**`OrionJpaStarterAutoConfig` 加 `after=OrionJpaAutoConfig` 修复 `integrationEventHandlerInvoker` 的 `@ConditionalOnBean(ReceivedEventRepository)` 时序**（生产自动发现路径下 OrionJpaAutoConfig 未先求值致 invoker 不装配，Fidelity IT 暴露；被既有手工 `new` invoker 的 IT 掩盖）；`orion-integration-test` 独立并发事务 IT（barrier + 真 MySQL + 代理 invoker）验证唯一约束仲裁（handler 仅一次）+ loser 二次 `exists` 命中，不声称 Kafka ACK；并保留不加载双 bus auto-config 的 Kafka/Redis deserializer 契约对拍，对拍前修复 Redis legacy resolver unchecked cast 误标；**K3/K4 容器观测面 Path A 本任务修复**（registrar `setApplicationContext`+`setApplicationEventPublisher`+`ContainerProperties.setObservationEnabled`，固定单一方案，字节码核验容器经 `getApplicationContext().getBeanProvider(ObservationRegistry.class)` 取 registry）+ actuator 健康口径修正（Orion 全仓无 actuator，Boot 3.3.6 无 Kafka listener-container 健康指示器，listener 专属健康指示器登记 README §跨任务通用遗留 #15）；micrometer-core 经 orion-bom 受管（`micrometer.version`=1.13.7，复用 spring-kafka 3.2.5 传递的 `micrometer-observation` 1.13.7，core 1.13.7 在 spring-kafka 为 optional 不传递）。Testcontainers 真容器覆盖发布/消费、幂等、upgrade-on-read、失败重投、DLT 与 partitionKey 保序；独立 benchmark profile（`combine.self="override"` 三集互斥）记录 p99 < 500ms sanity（非 CI 硬门禁且不进入 5x）；回归集合并入 5x 零 flaky。

任务实施中若发现「现有架构表达不出需求」，应先回写本 ADR 或 [`ADR-0002`](./0002-unified-event-bus-design.md)，**不得**绕过 ADR 层硬塞实现。

---

## 6. Refs

- 上游裁决：[ADR-0002](./0002-unified-event-bus-design.md)（§4 末行 / §5 门禁）· [ADR-0003](./0003-event-metadata-window.md)（窗口期 additive）· [ADR-0004](./0004-event-type-hierarchy-merge.md)（类型合并，core sibling 保留）
- 驱动任务：[`../09-execution-plan-2.1.md`](../09-execution-plan-2.1.md) §3 K0~K6
- 参考模板：`orion-event-bus-redis`（1:1 镜像）· `orion-event-bus-inmemory`（最小 SPI 模板，`DomainEventBus` 端口）
- 复用点：`IntegrationEventHandlerInvoker`（orion-spring，P2-7 幂等）· `EventJsonCodec.decodeToLatest`（P2-11 upgrade-on-read）· `TopicResolver`（P3-1b）
- 路线图：[`../05-roadmap.md`](../05-roadmap.md) §1 · 演进附录：[`../08-future-evolution.md`](../08-future-evolution.md) §2.1
