# 09-2.1 · 实施计划（2.1 版本立项 · 主线已确认 · 触发式演进开局）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md) · 同级：[`09-execution-plan.md`](./09-execution-plan.md)（P0/P1）· [`09-execution-plan-p2.md`](./09-execution-plan-p2.md)（P2）· [`09-execution-plan-p3.md`](./09-execution-plan-p3.md)（P3 窗口期）· [`09-execution-plan-p3-1a.md`](./09-execution-plan-p3-1a.md)（受控类型合并）
> 驱动文档：[`08-future-evolution.md`](./08-future-evolution.md) §2.1 · [`05-roadmap.md`](./05-roadmap.md) §1（2.1+ 演进）· [`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md) §4（末行 2.1+ 触发式）/ §5（门禁）· [`02-architecture.md`](./02-architecture.md) §1.1（2.1+ 预留模块）
>
> **状态：主线已确认（A · `orion-event-bus-kafka`），K0 起执行。** 2.0.0-GA 已全部收口（见 §0）；2.1 主线经评审裁决为 Kafka adapter（就绪度最高/风险最低/战略价值最高，见 §1.1）。本文 §3 起 K0→K6 任务级展开，B/C/D 备选见 §1/§7.2。
>
> **落地前动作（主线已确认，由 K0 承接）**：① `../project-refactor-plan.md` §1 导航行补 2.1 指针；② [`05-roadmap.md`](./05-roadmap.md) §1 gantt「2.1+ 演进」段落补本文链接；③ 本文接入 [`09-execution-plan.md`](./09-execution-plan.md) 章节指针。三项均归 K0 影响文件（见 §3 K0），随 K0 落地。

---

## 0. 触发条件确认（2.0-GA 已收口）

| 条件 | 状态 | 依据 |
| --- | --- | --- |
| P0/P1/P2/P3/P3-1a 全部 ✅ 已验收 | ✅ | [`acceptance/README.md`](./acceptance/README.md) 全表 ✅ |
| GA-0a~GA-4 全部 ✅，版本 bump `1.0-SNAPSHOT`→`2.0.0` | ✅ | [`migration/2.0-ga-release.md`](./migration/2.0-ga-release.md) §② |
| 5x 零 flaky 门禁通过（连跑 5 次全 220/0/0） | ✅ | GA-4 验收（2026-07-01） |
| 总线合并主线（P3-3/P3-4）维持 ADR-0002 §5 门禁、2.x 后置 | ✅ 门禁保留 | [`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md) §5 |

> **关键定位**：2.0-GA 是「正式支持形态、非过渡」（release §门禁声明）。2.1 主线必须是**由真实需求驱动的独立立项**（08 §2.1「由真实需求驱动单独立项」），且**不得违反 ADR-0002 §5 门禁**——破坏性总线合并只在四触发信号之一成立后启动。

---

## 1. 2.1 主线决策矩阵（已裁决：A · `orion-event-bus-kafka`，2026-07-06）

08 §2.1 列出 8 项 2.1 演进候选（其中 6/8 标注「前置条件」，Saga/CQRS 两项无前置条件）。按「就绪度 × 风险 × 战略价值」筛出 4 个可立即立项的主线：

> **平行主线补注（2026-07-16）**：无前置条件的 **CQRS 投影**（08 §2.1(8)）已作为**与本文 Kafka adapter 平行的 2.1 additive 主线**独立立项——[ADR-0006](./adr/0006-cqrs-projection-abstraction.md) Accepted + [`09-execution-plan-2.1-cqrs.md`](./09-execution-plan-2.1-cqrs.md)（C0~C6b + backlog **C6c** Redis 异步 Fidelity，各自独立 ADR + 执行计划，沿袭分文件惯例）。两条主线不冲突：Kafka adapter 走发布/消费 SPI 第二 broker 验证，CQRS 投影走读模型投影抽象验证；下表决策矩阵仅就「破坏性 vs additive、就绪度」比较，CQRS 投影同属 additive 低风险象限。

| 候选主线 | 出处 | 性质 | 就绪度 | 风险 | 战略价值 |
| --- | --- | --- | --- | --- | --- |
| **A. `orion-event-bus-kafka`** ⭐ 推荐 | 08 §2.1(5) · 02 §1.1 · ADR-0002 §4 末行 | additive（新 adapter 模块） | **高**（SPI 已冻结稳定，redis adapter 是 1:1 模板） | **低**（不改双总线、不动 schema、opt-in starter） | **高**——验证 EventBus SPI 收敛收益 + **建立第二 broker 技术能力**，ADR-0005 独立裁决是否触发 ADR-0002 §5 门禁信号 #1 |
| B. 总线合并主线 P3-3/P3-4 | 09-p3 §7.2 · ADR-0002 §4 阶段三/四 | **破坏性**（`channel` 列迁移 / 废 `domain()`/`integration()` / 状态机键扩展） | 最高（ADR-0002 §2.4 迁移四步 + 回滚预案已备） | **高**（DB 迁移 + public API 破坏 + 双层去重复杂度） | 高，但**被 §5 门禁锁住**——无触发信号时启动违反 ADR-0002 定位 |
| C. Polling 发布 + Leader 选举 | 08 §1.2 / §2.1(前置) | additive（`orion-outbox-publisher-pipeline` + `orion-leader-election`） | 中（接口草案已在 08 §1.2 定稿） | 中（Leader 选举 + 多实例协调新语义） | 中——解决 AFTER_COMMIT「业务部署窗口无发布能力」短板，前置为「需水平扩发布实例」的真实诉求 |
| D. APT 编译期契约 `orion-compiler` | 08 §2.1(1) | additive（annotation processor） | 中（前置「EventTypeRegistry 稳定」已满足） | 中（APT 构建期集成、IDE 增量编译兼容） | 中——把 P3-2b 启动期契约校验提前到编译期 + 零反射启动 |

### 1.1 为何推荐 A（Kafka 适配器）

1. **就绪度最高、风险最低**：`orion-event-bus-redis` 是逐类对齐的现成模板（§2）；SPI 面（`IntegrationEventBus` / `EventJsonCodec` / `IntegrationEventConsumer` / `TopicResolver` / `IntegrationEventTypeResolver` / `IntegrationEventTopicProvider`）自 P1/P2 冻结后稳定，Kafka adapter 只实现同一组端口，**零 `orion-event-core`/`orion-api` SPI 改动、零 DB 迁移、零核心行为变更**。暂接受 `orion-event-bus-kafka` 依赖 `orion-core`（与 Redis adapter 口径一致，因 `IntegrationEventHandlerInvoker` 仍将 payload 下转 `core.IntegrationEvent`）——此为已知泄漏点，P3-1a 明确保留 core 抽象基类不变（见 09-p3-1a §2.1.1/§8#10），当前无可执行排期，非本 adapter 引入的新问题。
2. **战略上解锁后续**：ADR-0002 §5 门禁**触发信号 #1 = 「第二个 broker 接入」（如 Kafka）**。Kafka adapter 落地后由 ADR-0005 **独立裁决**是否将该 adapter 视为触发信号——当前无业务使用框架，Kafka adapter 更接近技术验证，不等同于已出现真实多 broker 需求。即使裁决成立，是否顺势启动破坏性总线合并（B）也转为**用户可控的显式裁决**，而非现在无触发信号硬上。ADR-0002 §4 末行明确把「Kafka adapter（验证 SPI 收敛收益）」列为 2.1+ 项。
3. **验证 SPI 收敛论**：整个 P1-P3 的模块切分/端口抽象，其收益假设就是「换 broker 只写 adapter、不动核心 API 与 SPI」。Kafka adapter 是这一论断的**第二个外部 broker adapter 验证**（Redis 为第一个；Kafka 作为第二个外部 broker，即 ADR-0002 §5 门禁信号 #1「第二个 broker 接入」所指——但 ADR-0005 §2.2 裁决当前不足以触发）（注：`orion-event-bus-inmemory` 的 `InMemoryEventBus` 实现的是 `DomainEventBus` 端口、非 `IntegrationEventBus`，仅依赖 `orion-api`+`orion-event-core`、不依赖 `orion-core`——证明 *domain* 总线路径可 orion-core-free；但 *integration* 消费路径的 orion-core 泄漏在 `IntegrationEventHandlerInvoker`，inmemory 未覆盖，故非本 adapter 的 1:1 模板，见 §2）；若能 1:1 复刻 redis adapter 结构而不新增 `orion-event-core` / `orion-api` SPI 改动，SPI 设计即被进一步验证；已知的 `orion-core` 依赖（`IntegrationHandler` 类型绑定到 `core.IntegrationEvent`）为既有泄漏点，P3-1a 明确保留 core 抽象基类，当前无可执行排期，不因本 adapter 降级验证结论。

> **主线已确认 = A**：本文 §3 起按 A 展开 K0~K6（[ADR-0005](./adr/0005-kafka-event-bus-adapter.md) Accepted 承接）。B/C/D 若改选，各自需单独立 ADR + 执行计划文件（沿袭 09-p2/p3 分文件惯例）。

---

## 2. 参考模板与 SPI 契约面（Kafka adapter 落点）

> `orion-event-bus-kafka` = **redis adapter 的 1:1 镜像**，package `com.orion.eventbus.kafka`。下表为必须实现/消费的 SPI 端口（全部以 `orion-api` 契约类型表达，adapter 不碰 `orion-event-core` 内部实现）。

**模板选择说明**：redis adapter 是 Kafka 的 1:1 模板——两者都实现 `IntegrationEventBus` 端口（`com.orion.event.bus`），共享 broker 特有能力（发布/消费/手动 ack/DLT/重试/topic 管理）。`orion-event-bus-inmemory` 的 `InMemoryEventBus` 实现的是 `DomainEventBus`（**不同端口**），进程内同步派发、不建模 broker 能力（无 DLT/重试/幂等表/consumer-group offset），**非本 adapter 的 1:1 模板**；但其仅依赖 `orion-api`+`orion-event-core`、不依赖 `orion-core`，证明 *domain* 总线路径可 orion-core-free（*integration* 消费路径的 orion-core 泄漏在 `IntegrationEventHandlerInvoker`，inmemory 未覆盖，见 §1.1#3 / §5④）。

| SPI 端口 | 包 | Kafka adapter 关系 |
| --- | --- | --- |
| `IntegrationEventBus.publish(IntegrationEventData<?>) : CompletableFuture<String>` | `com.orion.event.bus` | **实现**（`KafkaEventBus`，发布路径） |
| `EventJsonCodec`（`encode` / `decode` / `decodeWithUpgrade` / `decodeToLatest`） | `com.orion.event.core.codec` | **自持**（Kafka adapter 自持一份 `GsonEventJsonCodec` 实现，与 Redis adapter 模式一致：接口在 `orion-event-core`，实现由各 adapter 自提供——避免跨 adapter 耦合序列化库版本） |
| `IntegrationEventConsumer.consume(IntegrationEventData<?>)` | `com.orion.event.core.integration` | **注入消费**（不实现——委托 `IntegrationEventHandlerInvoker`（类在 `orion-spring`，Bean 由 `starter-jpa` 在 `ReceivedEventRepository` 存在时装配）的幂等逻辑） |
| `IntegrationEventTypeResolver.resolveType(topic)` | `com.orion.event.core.integration` | 消费端按 topic 取 typed payload class |
| `IntegrationEventTopicProvider.getTopics()` | `com.orion.event.core.integration` | 决定订阅/注册哪些 topic |
| `TopicResolver.resolveTopic(eventClass)` | `com.orion.event.core.integration` | 发布路径解析目标 topic（`@Published.topic` → `@Subscribe` → null） |

**redis 模板类 → Kafka 对应物**：

| redis（`com.orion.eventbus.redis`） | kafka（`com.orion.eventbus.kafka`，新建） | 说明 |
| --- | --- | --- |
| `RedisEventBus implements IntegrationEventBus` | `KafkaEventBus implements IntegrationEventBus` | `KafkaTemplate.send(topic, key, payload)` 替 `RedisStreamService.sendMessage` |
| `RedisStreamService` | （内联 `KafkaTemplate`） | Kafka 客户端已封装 broker ops，无需薄封装层 |
| `RedisStreamListener implements StreamListener` | `KafkaIntegrationEventListener`（手动 `ConcurrentMessageListenerContainer`） | 手动 ack-on-success 委托 `IntegrationEventConsumer` |
| `codec/GsonEventJsonCodec` | `codec/GsonEventJsonCodec`（**自持一份**，同接口不同实现 bean） | Kafka adapter 自持 GsonEventJsonCodec，与 Redis 版本共享 `EventJsonCodec` 接口但独立装配——避免依赖 starter-redis 引入无关 lettuce/Redisson 依赖 |
| `codec/IntegrationEventDeserializer` | `codec/KafkaIntegrationEventDeserializer` | 复刻 `decodeToLatest` upgrade-on-read 调用 |
| `codec/ReceivedIntegrationEventData` | `codec/KafkaReceivedIntegrationEventData`（或上提共享） | 每消息 typed 信封 DTO |
| `DeadLetterPublisher`（`.dlq` stream） | Kafka **死信 topic** + `DefaultErrorHandler` | Kafka 形态用 DLT，非 PEL |
| `RedisStreamPendingRecoveryScheduler`（PEL 恢复） | **N/A**（Kafka consumer group offset + `DefaultErrorHandler` 重试内建） | PEL/XCLAIM 是 Redis Stream 特有，Kafka 由 offset + retry topic 替代 |
| `config/OrionEventBusRedisAutoConfig` | `config/OrionEventBusKafkaAutoConfig` | `@AutoConfigureBefore(name="...OrionAutoConfig")` + `@ConditionalOnMissingBean(IntegrationEventBus)` |
| `config/RedisStreamConsumerAutoConfig` | `config/KafkaConsumerAutoConfig` | 按 `topicProvider.getTopics()` 注册 listener |
| `config/properties/RedisStreamProperties` | `config/properties/KafkaEventBusProperties` | `prefix="orion.kafka"` |

**幂等 + upgrade-on-read 继承点（零改动复用）**：消费幂等由 `IntegrationEventHandlerInvoker`（类在 `orion-spring`，Bean 由 `starter-jpa` 在 `ReceivedEventRepository` 存在时装配；`(consumer_id, event_id)` 唯一约束，P2-7）集中承载，adapter 只注入 `IntegrationEventConsumer` bean 并 ack-on-success；upgrade-on-read 由 codec 的 `decodeToLatest`（P2-11）承载。**adapter 不自造幂等表、不碰 `received_event`**。

**Kafka 与 Redis Stream 的语义差异（须在 ADR 记录）**：① 顺序性——Kafka 分区内有序，`partitionKey` 默认 `arId`→回退 `event_id`（对齐 P2-6 / P3-2a 口径）决定分区；② 恢复——Kafka 无 PEL，用 consumer group offset + `DefaultErrorHandler`（重试 N 次 → DLT），恢复调度器整类删除；③ 手动 ack——`ackMode=MANUAL_IMMEDIATE`，消费成功才 commit offset，失败不 commit（等价 redis「不 ACK 保留 PEL」）。

---

## 3. 任务清单（2.1-K 系列 · 推荐主线 Kafka adapter · 范围/影响文件/验收标准/依赖/引用，1-3 天粒度）

> 分支 `refactor/2.1-k{编号}-{kebab}`，验收文档 `acceptance/2.1-k{编号}-{kebab}.md`，落 commit 即写验收。全程回归基线：P0-9 故障注入 + P2-9 加固 + GA 兼容 IT 套件保持绿。

### 2.1-K0 立 ADR-0005（Kafka adapter = SPI 收敛验证 + 第二 broker 技术能力验证）+ 回写 02/05/08（ADR，非编码）

- **范围**：新增 **ADR-0005「Kafka EventBus 适配器（多 broker 能力验证）」Accepted**，固化：① 本模块 additive 定位（不改双总线、不动 schema、opt-in starter，与 2.0-GA 形态并存）；② **Kafka adapter 仅证明技术上具备第二 broker 接入能力**——ADR-0005 独立裁决是否将此视为 ADR-0002 §5 门禁触发信号 #1；即使视为成立，也**不自动启动破坏性总线合并（P3-3/P3-4）**，仅开启后续显式裁决；③ Kafka vs Redis Stream 语义差异记录（顺序/恢复/ack，见 §2）；④ codec 自持决策（Kafka adapter 自持 `GsonEventJsonCodec` 实现，与 Redis 共享 `EventJsonCodec` 接口但独立装配，见 §2）；幂等复用红线（不自造幂等表、注入 `IntegrationEventConsumer` bean）。**回写** [`02-architecture.md`](./02-architecture.md) §1.1（`orion-event-bus-kafka` 从「预留」转「2.1 在建」）、[`05-roadmap.md`](./05-roadmap.md) §1（2.1+ gantt 补本文）、[`08-future-evolution.md`](./08-future-evolution.md) §2.1(5)（标注立项）。
- **影响文件**：新增 [`adr/0005-kafka-event-bus-adapter.md`](./adr/0005-kafka-event-bus-adapter.md)；改 `02-architecture.md` §1.1、`05-roadmap.md` §1、`08-future-evolution.md` §2.1；`project-refactor-plan.md` §1 导航行 + 本文 §3 起接入。
- **验收标准**：①ADR-0005 Accepted，additive 定位 + 门禁触发裁决独立化 + 语义差异 + codec 自持决策 + 复用红线五条写清；②明确「Kafka adapter ≠ 真实多 broker 需求 ≠ 自动启动总线合并」，三阶段解耦；③02/05/08 口径同步，无悬挂引用。
- **依赖**：无（2.0-GA 已收口）。
- **引用**：ADR-0002 §4 末行 / §5；08 §2.1；02 §1.1。

### 2.1-K1 新建 `orion-event-bus-kafka` 模块骨架 + 版本/依赖/边界守卫接线

- **范围**：新建 `orion-event-bus-kafka` Maven 模块（package `com.orion.eventbus.kafka`），接入构建与**双层边界守卫**。① root `pom.xml` `<modules>` 补 `orion-event-bus-kafka`；② `orion-bom` `<dependencyManagement>` 补 `orion-event-bus-kafka`（+ 后续 starter）内部模块坐标，并**显式 pin `spring-kafka.version`**（Orion BOM 未 import `spring-boot-dependencies`，Spring Boot 制品均逐项显式管理，`spring-kafka` 全仓零命中——故无 curated 版本可复用，须按 redisson/lettuce 风格新增 `<dependency>` 条目）；③ 模块 `pom.xml` 依赖 = `orion-event-core` + `orion-core` + `orion-api` + `gson` + `spring-kafka` + lombok(provided)，并配 `enforce-event-bus-kafka-deps` maven-enforcer `bannedDependencies`（`searchTransitive=false`、`excludes=*:*:*:*:*` + kafka include-list，镜像 redis）；**`orion-core` 依赖说明**：与 Redis adapter 口径一致，因 `IntegrationEventHandlerInvoker` 仍将 payload 下转 `core.IntegrationEvent`（`IntegrationHandler` 类型变量绑定到 `core`）——此为已知泄漏点，P3-1a 明确保留 core 抽象基类不变，当前无可执行排期，非本 adapter 引入；④ `KafkaEventBusProperties`（`@ConfigurationProperties(prefix="orion.kafka")`：`bootstrapServers` / `consumerGroup` / `topicPrefix` / `topic.autoCreate`（**默认 `false`**，保守默认；Testcontainers/开发样例显式 `true` 打开） / `topic.partitions` / `topic.replicationFactor` / `dlt` 后缀 / 重试次数 / `ackMode` 等，对齐 `RedisStreamProperties` 字段面）。**本任务只落骨架 + 空 `KafkaEventBus` 存根编译通过，不实现发布/消费逻辑**（分 K2/K3）。
- **影响文件**：`pom.xml`（root modules）；`orion-bom/pom.xml`（dependencyManagement + spring-kafka 版本）；新增 `orion-event-bus-kafka/pom.xml`（依赖 + enforcer）；`orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/properties/KafkaEventBusProperties.java`；`orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`（新增 `EVENT_BUS_KAFKA_ALLOWED_PACKAGES` 常量 + `eventBusKafkaOnlyAllowedDeps()` 工厂，镜像 `EVENT_BUS_REDIS_ALLOWED_PACKAGES`）；`orion-integration-test/src/test/java/com/orion/it/arch/InfrastructureSplitBoundaryTest.java`（新增 `@Test` import `com.orion.eventbus.kafka`）。
- **验收标准**：①`mvn -pl orion-event-bus-kafka -am install` 通过；②`enforce-event-bus-kafka-deps` 生效——引入 kafka 白名单外依赖即 fail；③`InfrastructureSplitBoundaryTest` 新增 kafka 边界用例绿，`com.orion.eventbus.kafka` 不触碰 `orion-core` 内部实现/非白名单包（白名单允许 `com.orion.core.event.integration.IntegrationEvent` 等集成事件基类，镜像 redis 边界规则）；④`spring-kafka` 版本经 BOM 统一管理（无局部覆盖）；⑤`KafkaEventBusProperties` 绑定 `orion.kafka.*` 通过切片测试，含 topic 创建策略字段（`autoCreate` / `partitions` / `replicationFactor`）。
- **依赖**：2.1-K0。
- **引用**：02 §2 依赖方向；P1-9 边界守卫；redis 模块 `pom.xml` + `ArchitectureRules` 模板。

### 2.1-K2 `KafkaEventBus implements IntegrationEventBus`（发布路径）

- **范围**：实现发布侧 `KafkaEventBus implements com.orion.event.bus.IntegrationEventBus`：`publish(IntegrationEventData<?>)` → 经 **`ObjectProvider<TopicResolver>` 惰性解析 topic**（`getIfAvailable(DefaultTopicResolver::new)`，复刻 redis 惰性兜底避免 `@AutoConfigureBefore` 抢占 starter-core 装饰 resolver，见 09-p3 §8 #15/#16）→ **envelope 元数据注入**（`@RegisteredEvent` 标注的事件经 `EventTypeRegistry` 写入 `eventType`/`schemaVersion` 到 record header，复刻 redis `IntegrationEventSerializer` 的 versioned 分支——未经注解事件走 legacy topic resolver 路径、不写 version header）→ `EventJsonCodec.encode` 序列化 → `KafkaTemplate.send(topic, partitionKey, payload)`，返回 `CompletableFuture<String>`（Kafka `SendResult` → recordMetadata offset/partition 映射为返回 id）。**`partitionKey` 默认 `arId`→回退 `event_id`**（对齐 P2-6 / P3-2a；Kafka 同分区保序——`partitionKey` 非 null 是状态机正确性前提，K2 验收⑤ + K6 端到端保序验证补齐）。构造器兼容红线同 redis（§8 #17 精神）：保留无 resolver-provider 的构造器委托空 provider。**保持同步签名语义**（`CompletableFuture` 为 SPI 既有返回型，非引入 Reactor）。
- **影响文件**：`orion-event-bus-kafka/.../KafkaEventBus.java`；新增 `orion-event-bus-kafka/.../codec/GsonEventJsonCodec.java`（Kafka adapter 自持——与 Redis 的 `GsonEventJsonCodec` 共享 `EventJsonCodec` 接口但独立装配，避免跨 adapter 耦合序列化库版本）；`orion-event-bus-kafka/.../config/OrionEventBusKafkaAutoConfig.java`（`kafkaEventBus` bean 骨架，K5 补全条件装配）。
- **验收标准**：①注入打桩 `TopicResolver` 改变 topic → `KafkaTemplate.send` 目标 topic 随之变（证明非死代码，对拍 redis 验收②）；②`@Published.topic` / `@Subscribe` / 类名兜底解析与 redis 路径等价（对拍单测）；③`@RegisteredEvent` 事件 record header 含 `eventType`/`schemaVersion`，未注解事件不含（header 验证）；④`partitionKey` 有 `arId` 用 `arId`、集成事件无 `arId` 回退 `event_id`（非 null）——Kafka 同分区保序，partitionKey 是状态机正确性前提；⑤序列化经 `EventJsonCodec`，payload 与 redis 路径字节等价（同 codec）；⑥同步签名、无 Reactor 依赖引入。
- **依赖**：2.1-K1。
- **引用**：redis `RedisEventBus`；`TopicResolver` / `DefaultTopicResolver`（P3-1b）；`EventJsonCodec`（P2-8）；P2-6 `partitionKey` 口径。

### 2.1-K3 Kafka 消费容器 + `KafkaIntegrationEventDeserializer`（upgrade-on-read）+ 手动 ack 委托幂等

- **范围**：实现消费侧：① `KafkaIntegrationEventDeserializer`（**复刻** redis `IntegrationEventDeserializer`——该类在 `orion-event-bus-redis` 私有实现中，Kafka 须自行重写 versioned/legacy dual-path，非共享端口）：`deserialize(record, IntegrationEventTypeResolver)` 走 versioned 分支（header 含 `eventType`/`schemaVersion` → `EventJsonCodec.decodeToLatest` 升级，P2-11）或 legacy 分支（无 header → `topic→TypeResolver→decode`，不升级），产出 typed `KafkaReceivedIntegrationEventData`（`implements IntegrationEventData<IntegrationEvent>`）；**dual-path 漂移风险**：两份 versioned/legacy 实现长期保持同步是正确性敏感点，K3 验收 + K6 对拍测试固化为契约；② **手动 `ConcurrentMessageListenerContainer`**（非 `@KafkaListener` 注解）按 `topicProvider.getTopics()` 动态注册 listener endpoint——`EndpointRegistrar + MessageListener` 模式实现 `ackMode=MANUAL_IMMEDIATE`，`deserialize → eventConsumer.consume(...) → 成功 commit offset`，payload 反序列化失败或 `consume` 抛异常则**不 commit**（交 K4 错误处理器）；③ **消费幂等零改动继承**——注入的 `IntegrationEventConsumer` 即 `IntegrationEventHandlerInvoker`（类在 `orion-spring`，Bean 由 `starter-jpa` 在 `ReceivedEventRepository` 存在时装配；`(consumer_id, event_id)` 唯一约束，P2-7），adapter 不碰 `received_event`。
- **影响文件**：`orion-event-bus-kafka/.../KafkaIntegrationEventListener.java`；`orion-event-bus-kafka/.../codec/KafkaIntegrationEventDeserializer.java`；`orion-event-bus-kafka/.../codec/KafkaReceivedIntegrationEventData.java`；`orion-event-bus-kafka/.../config/KafkaConsumerAutoConfig.java`（container factory + per-topic listener 注册骨架）。
- **验收标准**：①旧 schemaVersion 事件消费经 `decodeToLatest` 升级到最新再 typed 派发（upgrade-on-read 回归，对拍 P2-11）；②消费成功 commit offset、`consume` 抛异常不 commit（Testcontainers Kafka 验证 offset 未推进 → 重投）；③同一 `(consumer_id, event_id)` 重复投递仅生效一次（幂等继承 `IntegrationEventHandlerInvoker`，需 starter-jpa + `ReceivedEventRepository`）；④typed handler 派发与 redis `RedisStreamFidelityIT` 语义等价；⑤**dual-path 对拍**：同一 versioned 事件经 Kafka 与 Redis 两 deserializer 得到等价 typed payload（版本升级 + legacy 两分支各 1 条）；⑥adapter 未引入 `received_event` 直接依赖（边界守卫绿）。
- **依赖**：2.1-K2。
- **引用**：redis `RedisStreamListener` / `IntegrationEventDeserializer`；P2-7 幂等；P2-11 upgrade-on-read；`IntegrationEventHandlerInvoker`（starter-jpa 装配）。

### 2.1-K4 失败语义闭环：DLT 死信 topic + `DefaultErrorHandler` 重试恢复

- **范围**：落地 Kafka 形态的失败闭环（对齐 redis DLQ + PEL 恢复的**能力等价、机制不同**）：① `DefaultErrorHandler` 配 `FixedBackOff`（重试次数取 `KafkaEventBusProperties`，对齐 `maxDeliveryCount=5` 语义）；② 超重试上限 → `DeadLetterPublishingRecoverer` 投递到**死信 topic**（`{topic}{dltSuffix}`，对齐 redis `.dlq`）；③ 死信 topic payload 保留原始 record + 失败上下文 header（对齐 redis DLQ 记录）。④ **Topic 创建策略**：`KafkaConsumerAutoConfig` 内配 `KafkaAdmin` bean + `NewTopic` 按 `KafkaEventBusProperties`（`topic.autoCreate` / `topic.partitions` / `topic.replicationFactor`）自动创建业务 topic 与 DLT topic；**默认 `autoCreate=false`**（保守默认，`NewTopic` 经 admin 显式创建不等同 broker `auto.create.topics.enable`，生产默认建 topic 风险偏高）；Testcontainers/开发样例显式 `orion.kafka.topic.autoCreate=true` 打开；生产可预创建 topic 或显式置 true（ADR-0005 与 properties Javadoc 均声明此语义）。**Redis PEL 恢复调度器（`RedisStreamPendingRecoveryScheduler`）整类无对应物**——Kafka 由 consumer group offset 未推进天然「保留待处理」，恢复即重投，ADR-0005 记录此差异。
- **影响文件**：`orion-event-bus-kafka/.../config/KafkaConsumerAutoConfig.java`（`DefaultErrorHandler` + `DeadLetterPublishingRecoverer` + `KafkaAdmin` + `NewTopic` bean）；`orion-event-bus-kafka/.../config/properties/KafkaEventBusProperties.java`（重试/DLT 字段 + topic 创建策略字段，若 K1 未含则补）。
- **验收标准**：①消费持续失败达重试上限 → record 落死信 topic（Testcontainers 验证死信 topic 收到消息）；②未达上限 → offset 不推进、重投（不丢不重复超上限）；③死信消息保留原 payload + 失败原因 header；④正常消费不触发 DLT；⑤`autoCreate=false`（默认）时不创建 topic、仅在已存在 topic 上订阅（切片测试）；`autoCreate=true` 显式打开时业务 topic 与 DLT topic 自动创建（Testcontainers 验证 topic 存在）；⑥与 K3 手动 ack 协同（error handler 接管未 commit 的失败）。
- **依赖**：2.1-K3。
- **引用**：redis `DeadLetterPublisher` / `RedisStreamPendingRecoveryScheduler`（能力对照）；P0-7 Redis DLQ 闭环（能力等价基线）。

### 2.1-K5 `orion-spring-boot-starter-kafka` 聚合壳 + 自动装配兜让

> **状态：✅ 已验收**（`165d910`，[验收](./acceptance/2.1-k5-starter-kafka-shell.md)）。**实现偏差**：守卫载体由 `@PostConstruct` 改 `@Bean` 哨兵（`@PostConstruct` 在经 `AutoConfigurations.of()` 注册的 `@AutoConfiguration` 上不触发，实测）；守卫语义不变。**K4 跨任务遗留#14 收口**：publisher bootstrap 选「统一属性源」`KafkaBootstrapHarmonizer`（EnvironmentPostProcessor），ADR-0005 §2.6 补记。

- **范围**：新建 `orion-spring-boot-starter-kafka` **纯聚合壳**（无 `src/main`，参考 starter-redis 聚合壳模式但裁剪 lock-redis——Kafka 无锁职责；消费幂等按需由业务侧引入 starter-jpa），依赖 `orion-spring-boot-starter-core` + `orion-event-bus-kafka`（**不含 lock-redis / starter-jpa**）。配 `enforce-starter-kafka-deps` enforcer 白名单（仅这两项）。**消费能力边界**（ADR-0005 写明）：① `starter-kafka` 单独引入 = 仅支持发布（`KafkaEventBus` 注册为 `IntegrationEventBus`，消费侧 `@ConditionalOnBean(IntegrationEventConsumer.class)` 因无 starter-jpa 不激活）；② 消费 + 幂等需同时引入 `starter-jpa`（提供 `IntegrationEventConsumer` / `ReceivedEventRepository` bean）。**双 broker 默认二选一（§5①）**：classpath 单 starter 即选择；`starter-redis` + `starter-kafka` 同时在场 = 非法，由 `OrionEventBusKafkaAutoConfig` 的 `@Bean` 守卫（`kafkaBrokerExclusivityGuard` 实例化期 throw；原计划 `@PostConstruct` 实测在 `AutoConfigurations.of()` 注册的 auto-config 上不触发，改 `@Bean` 载体，语义不变）检测 `ClassUtils.isPresent("com.orion.eventbus.redis.RedisEventBus")` 命中即 throw `IllegalStateException` 报明确错误（非静默二选一、非依赖两 candidate 出现），ADR-0005 记录此裁决。守卫**不带类级 `@ConditionalOnProperty`**——starter-kafka 在场即跑，避免属性未设时漏检双 starter。**不引入 `orion.eventbus.broker` 属性**：并存仲裁若需要，由 ADR-0005 单列引入（届时 redis 侧同步加 `@ConditionalOnProperty`，属那时的破坏性变更）。`META-INF/spring/...AutoConfiguration.imports` **已在 2.1-K4 review followup#2 创建**（注册 `OrionEventBusKafkaAutoConfig` + `KafkaConsumerAutoConfig` + `KafkaTopicAdminAutoConfig` 三者--K5 须含 `KafkaTopicAdminAutoConfig`，否则 publisher-only 的自动建 topic 仍不可用；K5 验证 imports 完整性 + 装配顺序）；`OrionEventBusKafkaAutoConfig` 配 `@AutoConfigureBefore(name="com.orion.starter.autoconfigure.OrionAutoConfig")`（抢先于 starter-core `NoOpIntegrationEventBus` 兜底）+ `kafkaEventBus` bean `@ConditionalOnMissingBean(com.orion.event.bus.IntegrationEventBus.class)`（守卫已保证 redis 不在场，唯一竞争者为 NoOp，`@AutoConfigureBefore` 使 kafka 必先注册）；consumer bean `@ConditionalOnBean(IntegrationEventConsumer.class)`。root `pom.xml` `<modules>` + `orion-bom` dependencyManagement 补 starter-kafka。
- **影响文件**：新增 `orion-spring-boot-starter-kafka/pom.xml`；`orion-event-bus-kafka/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`；`orion-event-bus-kafka/.../config/OrionEventBusKafkaAutoConfig.java`（条件装配补全）；`pom.xml`（root modules）；`orion-bom/pom.xml`；`orion-integration-test/.../arch/StarterModulesBoundaryTest.java`（starter-kafka 串层 import 禁令用例）。
- **验收标准**：①`starter-kafka` 聚合壳启动应用，`KafkaEventBus` 注册为 `IntegrationEventBus`（抢先 NoOp，切片测试 + Testcontainers）；②`starter-kafka` enforcer 白名单仅 starter-core + event-bus-kafka；③`StarterModulesBoundaryTest` 绿——starter-kafka 不 import 其他 starter 内部；④`@AutoConfigureBefore(OrionAutoConfig)` + `@ConditionalOnMissingBean(IntegrationEventBus)` 使 kafka bus 抢先 NoOp 注册（守卫已保证 redis 不在场，无竞态）；⑤**双 starter fail-fast**：classpath 同时存在 `starter-redis` + `starter-kafka` 即启动报明确错误（`@Bean` 守卫 `kafkaBrokerExclusivityGuard` 实例化期 throw；原计划 `@PostConstruct` 实测不触发改 `@Bean` 载体，非静默二选一、非依赖两 candidate 出现），切片测试覆盖。
- **依赖**：2.1-K2、2.1-K3、2.1-K4。
- **引用**：redis `OrionEventBusRedisAutoConfig` / starter-redis pom；P1-7 starter 拆分；starter-core `NoOpIntegrationEventBus` 兜底语义。

### 2.1-K6 Kafka Fidelity IT（Testcontainers 真容器端到端）+ 并入 5x 零 flaky 门禁

- **范围**：**实现前置门禁**：先完成 K6 brainstorming，形成并经用户批准的独立 design（执行计划/ADR 冻结范围不代替设计批准），覆盖测试模块边界、真实幂等持久化、失败/重投/DLT 时序、容器观测面与 benchmark 隔离；随后按 TDD 逐项取得可复核 RED。完整 Kafka 自动装配 Fidelity IT 放在 Redis-free 的 `orion-spring-boot-starter-kafka`（K5 双 broker `@Bean` 守卫使同时含 Redis/Kafka adapter 的 `orion-integration-test` 无法启动 Kafka `@SpringBootTest`，此为 K5 已验证的强制落点）：`KafkaEventBusFidelityIT` 使用 `@SpringBootTest` + Testcontainers Kafka/MySQL 双容器，通过生产 `AutoConfiguration.imports` 装配 Boot `KafkaTemplate`、Kafka consumer/DLT/admin 与 `orion-spring-boot-starter-jpa` 的 `IntegrationEventHandlerInvoker`/真实 `ReceivedEventRepository`，由真 MySQL 承载 `(consumer_id,event_id)` 复合唯一约束（禁止 H2 或内存 fake 代替幂等数据库语义），端到端验证 ①发布 → 消费 typed handler 派发；②同一 `(consumer_id, event_id)` 重复投递仅生效一次；③upgrade-on-read；④失败不提交且发生重投；⑤超重试上限落 DLT；⑥同一 `partitionKey` 保序。跨 adapter dual-path 对拍继续留在 `orion-integration-test` 的纯反序列化契约测试，不加载两套 bus auto-config；对拍前按 README 遗留 #11 修复 Redis legacy resolver unchecked cast/CCE 误标（先写回归 RED，Kafka/Redis 对非法 resolver 类型给出等价诊断）。K3/K4 遗留的手工 listener container 观测面在 design 中必须裁决并闭环：若能在不改 endpoint 模型下补齐 Spring application event/observation 接线，则纳入 K6 生产码 + TDD；若需重写为 `KafkaListenerEndpointRegistry` 等扩大架构范围，则在 design 中说明证据、取得用户批准并登记明确后续任务，不得继续以隐式遗留结束 K6。禁止 mock Kafka client/offset/DLT/MySQL 唯一约束语义。
- **影响文件**：新增 `docs/superpowers/specs/YYYY-MM-DD-kafka-fidelity-design.md`；新增 `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaEventBusFidelityIT.java`（+ TestApp/fixture）与 `KafkaPublishConsumeLatencyBenchmark.java`；`orion-spring-boot-starter-kafka/pom.xml`（test-scope `orion-spring-boot-starter-jpa`、MySQL driver、`testcontainers-mysql`/`testcontainers-kafka`、`micrometer-core`，enforcer 测试依赖白名单，`testcontainers-it` 与独立 `benchmark` profile）；`orion-bom/pom.xml`（`micrometer.version`=1.13.7 + `micrometer-core` 受管，与 spring-kafka 3.2.5 传递的 `micrometer-observation` 1.13.7 同链；dep:tree 实证 core 1.13.7 在 spring-kafka 为 optional 不传递）；`orion-spring/.../event/integration/IntegrationEventHandlerInvoker.java`（`consume` 加 `exists(payload.getId())` 预检，修复已提交重复消息在真实事务路径下 `UnexpectedRollbackException`/rollback-only 缺陷，spike 实证）+ orion-spring 单测；`orion-spring-boot-starter-jpa/.../OrionJpaStarterAutoConfig.java`（`@AutoConfiguration(after={OrionAutoConfig, OrionJpaAutoConfig})` 修复 `integrationEventHandlerInvoker` 的 `@ConditionalOnBean(ReceivedEventRepository)` 时序--生产自动发现路径下 OrionJpaAutoConfig 未先求值致 invoker 不装配，Fidelity IT 暴露；被既有手工 `new` invoker 的 IT 掩盖）；`orion-integration-test/.../event/ReceivedEventIdempotencyTransactionIT.java`（独立并发事务 IT：真 MySQL + Spring 代理 invoker + barrier，验证 loser 首次 URE + 二次 `exists` 命中正常返回，不声称 Kafka ACK；Kafka 顺序重复 ACK 由 Fidelity 场景②验证）；`orion-event-bus-redis/.../codec/IntegrationEventDeserializer.java` + `orion-integration-test/.../kafka/KafkaRedisDeserializerParityTest.java`（遗留 #11 回归 + versioned/legacy 对拍）；观测面 Path A 本任务修复（固定单一方案，无后置）：`orion-event-bus-kafka/.../config/KafkaConsumerEndpointRegistrar.java`（`setApplicationContext`+`setApplicationEventPublisher`+`ContainerProperties.setObservationEnabled`）+ `KafkaConsumerAutoConfig.java` 及对应测试；K3/K4 遗留 #3 actuator 健康口径修正（acceptance `2.1-k3`/`2.1-k4` + README §跨任务通用遗留 #15）；新增 `acceptance/2.1-k6-kafka-fidelity.md` 并更新 acceptance 索引。
- **验收标准**：①经批准的 K6 design 无 TBD，且每项新增/修复行为均有断言式 RED → GREEN 证据；②Kafka-only `@SpringBootTest` 通过生产自动发现机制完成发布→真 broker→真 listener→typed handler 全链路，未手工 `@Import` adapter 组件绕过 starter 装配；③上述 6 项真容器场景全绿，其中幂等场景必须经过 `starter-jpa` 的真实事务 `IntegrationEventHandlerInvoker`（Spring bean，`@Transactional` 生效，非手工 `new`）+ 真实 `ReceivedEventRepository` 与数据库唯一约束，禁止 fake；`exists(payload.getId())` 预检使已提交重复消息正常 ACK（无 `UnexpectedRollbackException`，spike 实证 RED）；`orion-integration-test` 独立并发事务 IT（barrier，真 MySQL + 代理 invoker）验证唯一约束仲裁（handler 仅一次）+ loser 二次 `exists` 命中正常返回，不声称 Kafka ACK；幂等 key 一致性（预检与持久化均用 `payload.getId()`，非 `eventData.getEventId()`）含 mismatch 子用例；④跨 adapter dual-path 对拍全绿：同一 versioned/legacy 输入得到等价 typed payload，非法 legacy resolver 类型在 Redis/Kafka 两侧均无 unchecked CCE 误标；⑤容器观测面 Path A 本任务修复（固定单一方案，无后置）：application event（`ConsumerStartedEvent`）捕获 + 真实 `spring.kafka.listener` timer 断言（registrar `setApplicationContext`+`setApplicationEventPublisher`+`ContainerProperties.setObservationEnabled`，字节码核验容器经 `getApplicationContext().getBeanProvider(ObservationRegistry.class)` 取 registry）；actuator 健康口径修正（Orion 全仓无 `spring-boot-actuator` 依赖，Boot 3.3.6 无 Kafka listener-container 健康指示器），listener 运行态信号由 observation 指标 + 容器事件承载，listener 专属健康指示器登记明确后续任务（README §跨任务通用遗留 #15）；⑥Kafka Fidelity + P0-9 + P2-9 + GA 回归集合单次全绿并连续 5 次零 flaky（固定精确命令、测试数与每轮结果；JDK 21 优先，使用其他 JDK 时记录 Byte Buddy `argLine`）；⑦性能基线由独立 `KafkaPublishConsumeLatencyBenchmark`/`benchmark` profile 执行，**不得进入默认回归或 5x 门禁**：20 轮预热 + 100 轮度量，归档 p50/p99/max；Testcontainers 单 broker 本地 p99 参考 < 500ms，p99 > 1s 必须调查 `linger.ms`/`fetch.min.bytes`/poll 超时并记录结论，但机器方差数值不作 CI 硬门禁；⑧全量 reactor 编译 + 全套 IT 零红，验收文档与索引闭环。
- **依赖**：2.1-K5。
- **引用**：K5 双 broker 守卫与 `StarterKafkaBootIT` 测试落点偏差；K3/K4 容器观测面遗留；acceptance README 遗留 #11；redis `RedisStreamFidelityIT`；P0-9 故障注入套件；GA-4 5x 零 flaky 门禁；GA-1 独立性能 harness 风格。

---

## 4. 任务依赖与并行机会

```mermaid
flowchart TD
    K0[2.1-K0 立 ADR-0005 + 回写 02/05/08]
    K1[2.1-K1 模块骨架 + 版本/依赖/边界守卫]
    K2[2.1-K2 KafkaEventBus 发布路径]
    K3[2.1-K3 消费容器 + deserializer + 幂等]
    K4[2.1-K4 DLT + error handler 恢复]
    K5[2.1-K5 starter-kafka 聚合壳 + 装配]
    K6[2.1-K6 Kafka Fidelity IT + 5x 门禁]

    K0 --> K1 --> K2
    K1 --> K3
    K2 --> K5
    K3 --> K4 --> K5 --> K6
```

**并行机会**：K2（发布）与 K3（消费）在 K1 骨架就位后可并行起草；K4 依赖 K3 的手动 ack。**关键路径**：`K0 → K1 → K3 → K4 → K5 → K6`。
**与既有基线衔接**：codec（自持 `GsonEventJsonCodec` 实现）/ 幂等（复用 `IntegrationEventHandlerInvoker`，类在 `orion-spring`，Bean 由 `starter-jpa` 装配）/ upgrade-on-read（复用 `decodeToLatest` 接口，deserializer dual-path 自实现）/ topic 解析（复用 `TopicResolver`/`TopicProvider`）全部基于既有资产，Kafka adapter **零 `orion-event-core` / `orion-api` SPI 改动**——这正是本主线验证 SPI 收敛的价值点（`orion-core` 依赖为已知泄漏点，P3-1a 明确保留 core 抽象基类不变，当前无可执行排期；`orion-event-bus-inmemory` 已证明 *domain* 总线路径可不依赖 `orion-core`（integration 消费路径的泄漏另由 `IntegrationEventHandlerInvoker` 承载，见 §1.1#3 / §2））。

---

## 5. 数据迁移与兼容（本期：无）

> **Kafka adapter 为纯 additive 新模块，零 Flyway 迁移、零 DB schema 变更、零核心 SPI 改动、零既有 adapter 行为变更。**

- **兼容红线**：①Kafka 与 Redis 双 adapter **默认二选一**（业务选一个 broker starter），并存即 fail-fast（K5 守卫，非静默二选一）；若需并存仲裁语义，单列 ADR-0005 引入（届时 redis 侧同步加 `@ConditionalOnProperty`）；②`received_event` 幂等表复用、无新增列；③`orion-event-core` / `orion-api` SPI 面零改动——若 Kafka 落地过程中发现必须改 SPI，即为新 SPI 泄漏点，**回退到补 03-abstractions.md 再继续**（不绕过抽象层硬塞，遵 skill Step 3）；④`orion-core` 依赖为已知泄漏点（`IntegrationHandler` 类型绑定到 `core.IntegrationEvent`），P3-1a 明确保留 core 抽象基类不变，当前无可执行排期，不妨碍本 adapter 立项；⑤2.0-GA 双总线形态不受影响，Kafka 用户 opt-in `starter-kafka`。

---

## 6. 阶段验收门禁

| 检查项 | 要求 |
| --- | --- |
| 测试通过 | P0-9 + P2-9 + GA 套件 + Kafka Fidelity IT 全绿；连跑 5 次零 flaky |
| SPI 零改动 | `orion-event-core` / `orion-api` SPI 无因 Kafka 而改（若改 = 记录为新 SPI 泄漏点 + 补 03）；`orion-core` 依赖为已知泄漏点（P3-1a 明确保留 core 抽象基类，当前无可执行排期），沿用 redis 既有模式，不触发此门禁 |
| 依赖方向 | `enforce-event-bus-kafka-deps` + `enforce-starter-kafka-deps` + `EVENT_BUS_KAFKA_ALLOWED_PACKAGES` ArchUnit 全绿；kafka 模块不触碰 `orion-core` 内部实现（白名单允许集成事件基类，镜像 redis 边界规则） |
| 幂等/升级复用 | 消费幂等继承 `IntegrationEventHandlerInvoker`（类在 `orion-spring`，Bean 由 `starter-jpa` 装配，无自造幂等表）；upgrade-on-read 复用 `decodeToLatest` 接口，deserializer dual-path 自实现并与 redis 对拍 |
| 兼容 | 2.0-GA 双总线形态不变；Kafka opt-in；无 DB 迁移 |
| 门禁定位 | ADR-0005 独立裁决「Kafka adapter 是否视为 ADR-0002 §5 门禁触发信号 #1」；即使视为成立，也不自动启动 P3-3/P3-4 |
| 文档同步 | 每任务落 commit 即写 `acceptance/2.1-k{编号}-*.md` + 更新索引 |

---

## 7. 不在本期范围 / 与门禁的关系

### 7.1 破坏性总线合并（P3-3/P3-4）——Kafka adapter 后的**独立裁决**

Kafka adapter 落地 = **技术上具备第二 broker 接入能力**。**是否将此视为 ADR-0002 §5 触发信号 #1（第二个 broker）由 ADR-0005 独立裁决**——当前没有业务使用该框架，Kafka adapter 更接近「技术验证」而非「真实多 broker 需求」。无论 ADR-0005 裁决结果如何，**本期不启动** P3-3（单总线 + per-channel Outbox）/ P3-4（LocalFirst + 双层去重）——两者仍是破坏性变更（`channel` 列迁移 `V2_0_0_054`、废 `domain()/integration()`、状态机键扩展），须：
1. ADR-0005 裁决后，若门禁信号成立，用户在 Kafka 落地后**显式裁决**是否启动总线合并（信号成立 ≠ 自动执行）；
2. 若启动，走 09-p3 §7.2 门禁后里程碑 + ADR-0002 §5 三项前置（per-channel 状态语义评审 + 迁移/回滚 IT + 性能基线复测），单独立执行计划文件；
3. ADR-0005 若认定当前不足以触发门禁信号，则维持现状——不自动启动总线合并，不默认开启后续裁决。

> **战略意义**：Kafka adapter 是把「总线合并该不该做」从**架构猜测**引向**有技术依据的显式裁决**的关键一步——这正是 ADR-0002/10 §7.3「触发式演进」设计的兑现。

### 7.2 其他 2.1 候选主线（B/C/D）

若用户改选 §1 的 B/C/D，本文 §3 替换为对应任务清单，各自单独立 ADR：
- **B 总线合并**：直接进 09-p3 §7.2 门禁流程（需先由 ADR-0005 裁决触发信号成立，逻辑上仍建议 A 先行）。
- **C Polling 发布 + Leader 选举**：`orion-outbox-publisher-pipeline` + `orion-leader-election`，接口草案见 08 §1.2。
- **D APT 编译期**：`orion-compiler`，把 P3-2b 契约校验提前到编译期，前置「EventTypeRegistry 稳定」已满足。

---

## 8. 决策记录

1. **2.1 主线已确认 = Kafka adapter（A）**（2026-07-06 裁决，[ADR-0005](./adr/0005-kafka-event-bus-adapter.md) Accepted 承接）。理由：就绪度最高（redis 1:1 模板 + SPI 冻结）、风险最低（additive/零迁移/零 SPI 改动）、战略价值最高（验证 SPI 收敛 + 建立第二 broker 技术能力）。
2. **Kafka adapter ≠ 真实多 broker 需求 ≠ 自动启动总线合并**。ADR-0005 独立裁决门禁信号是否成立；即使成立，执行破坏性合并也为独立显式裁决（§7.1）。
3. **零 SPI 改动红线**：Kafka adapter 只实现既有 SPI 端口，不改 `orion-event-core` / `orion-api` SPI。`orion-core` 依赖（`IntegrationHandler` 类型绑定到 `core.IntegrationEvent`）为已知泄漏点，P3-1a 明确保留 core 抽象基类不变，当前无可执行排期，Redis adapter 同口径。发现必须改 SPI 即暴露新泄漏点，回退补 03 再继续（skill Step 3）。
4. **接口复用、实现自持**：`EventJsonCodec` 接口复用（P2-8），Kafka adapter 自持 `GsonEventJsonCodec` 实现（与 Redis 共享接口但独立装配）；幂等（P2-7 `IntegrationEventHandlerInvoker`，类在 `orion-spring`，Bean 由 `starter-jpa` 装配）/ upgrade-on-read（P2-11 `decodeToLatest` 接口，deserializer dual-path 自实现并与 redis 对拍）/ topic 解析（P3-1b `TopicResolver`）全部基于既有资产；Kafka 只补 broker 特有的 send/listen/DLT/error-handler/topic-admin。
5. **Kafka vs Redis 语义差异记录（ADR-0005）**：顺序（分区 by `partitionKey`）/ 恢复（offset + `DefaultErrorHandler` 替 PEL）/ ack（`MANUAL_IMMEDIATE` 替不-ACK-保留-PEL）/ topic 创建（`KafkaAdmin` + `NewTopic`，**默认 `autoCreate=false`**，Testcontainers/开发显式打开，生产可预创建或显式置 true）。
6. **双 broker 默认二选一**：classpath 单 starter 即选择；`starter-redis` + `starter-kafka` 同时在场 → K5 `@Bean` 守卫（`kafkaBrokerExclusivityGuard` 实例化期 throw；原 `@PostConstruct` 实测不触发改 `@Bean` 载体）fail-fast 报明确错误（ADR-0005 记录）；**不引入 `orion.eventbus.broker` 属性**——并存仲裁若需要，由 ADR-0005 单列引入（届时 redis 侧同步加 `@ConditionalOnProperty`）。`starter-kafka` 单独引入 = 仅发布，消费幂等需同时引入 `starter-jpa`。
7. **文档形态 = 独立 `09-execution-plan-2.1.md`**（沿袭 P2/P3 分文件惯例）；主线已确认，导航/roadmap 回写由 K0 承接（见 §落地前动作）。
