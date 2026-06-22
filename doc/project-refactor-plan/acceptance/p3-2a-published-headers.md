# P3-2a `@Published` 注解 + 事件 headers 载体 + 默认值红线

> 分支：`refactor/p3-2a-published-headers` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p3.md`](../09-execution-plan-p3.md) §P3-2a
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §1 · [`../adr/0003-event-metadata-window.md`](../adr/0003-event-metadata-window.md) §2.1/§2.2/§2.3
> 问题来源：[`../06-issue-mapping.md`](../06-issue-mapping.md) §窗口期 additive

## 任务摘要
在 `orion-api` 落地 `@Published(delivery, topic, mode)` 注解 + `Delivery` 枚举 + 最小 `MessageHeaders` 事件 headers 载体（纯 JDK，过 enforcer/ArchUnit api 纯度）。`MetadataResolver`（纯 Java，`orion-event-core`）把 `@Published` + `@RegisteredEvent.version()` + 事件 payload 派生字段解析为 headers。把 `@Published.topic` 最高优先级接入 `TopicResolver` 本身（`DefaultTopicResolver` + `TopicRegistry` 两条路径），而非仅在 `MetadataResolver` 内前置——否则发布路径 `RedisEventBus→TopicResolver` 取不到 `@Published.topic`。默认值红线：`delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`→回退 `event_id`（对齐 P2-6）/ `delivery≠LOCAL` 必显式 `@Published.topic`（不回退 @Subscribe/类名，缺失 fail-fast 交 P3-2b）。本期仅声明 + 解析为 headers，**不接发布扇出**（扇出 = 门禁后 P3-3 `DeliveryRouter`）。

## 实现摘要
主 commit：`c467f23 feat(event): P3-2a @Published 注解 + MessageHeaders 载体 + 默认值红线 + TopicResolver 接入`

### 1. orion-api：注解 + 枚举 + headers 载体（纯 JDK）
| 文件 | 变更 |
| --- | --- |
| `orion-api/.../event/Delivery.java`（新） | `LOCAL` / `DISTRIBUTED` / `LOCAL_FIRST` 枚举，javadoc 注明默认值红线 + P3-3 扇出留门禁后 |
| `orion-api/.../annotation/Published.java`（新） | `@Target(TYPE) @Retention(RUNTIME)` 注解，`delivery()` 默认 `LOCAL` / `topic()` 默认 `""` / `mode()` 默认 `AUTO`（复用 `EventProcessingMode`）；javadoc 含默认值红线表 + topic 优先级链 + 业务依赖契约（@Published 在 api、@RegisteredEvent 在 event-core） |
| `orion-api/.../event/MessageHeaders.java`（新） | 不可变 `Map<String, String>` 包装 + 标准键常量（`KEY_DELIVERY`/`KEY_TOPIC`/`KEY_MODE`/`KEY_SCHEMA_VERSION`/`KEY_PARTITION_KEY`）+ 类型化 getter（`getDelivery()`/`getMode()`/`getTopic()`/`getSchemaVersion()`/`getPartitionKey()`）+ `Builder` 链式填入 |

### 2. orion-event-core：MetadataResolver + TopicResolver 链扩展
| 文件 | 变更 |
| --- | --- |
| `orion-event-core/.../metadata/MetadataResolver.java`（新） | 纯 Java、无状态、线程安全。`resolve(Class, arId, eventId) → MessageHeaders`：`@Published.delivery/topic/mode` + `@RegisteredEvent.version`（schemaVersion 来源，ADR-0003 §2.3 裁决三）+ `partitionKey = arId != null && !blank ? arId : eventId`（P2-6 口径）。无 `@Published` → `delivery=LOCAL`/`mode=AUTO`。`delivery=LOCAL` 不写 topic header |
| `orion-event-core/.../integration/DefaultTopicResolver.java` | 解析链扩展：`@Published.topic`（P3-2a 最高）→ `api.@Subscribe` → null。`@Published.topic` 非空即返回（`isEmpty()` 语义，与 `@Subscribe` 的 `isBlank()` 一致） |
| `orion-event-core/.../integration/TopicResolver.java` | javadoc 更新优先级链（`@Published.topic` 最高 → api.@Subscribe → getTopic()） |

### 3. orion-spring：TopicRegistry adapter 扩展
| 文件 | 变更 |
| --- | --- |
| `orion-spring/.../event/integration/TopicRegistry.java` | `resolveTopic(...)` 解析链扩展：`@Published.topic`（P3-2a 最高）→ `api.@Subscribe`（委托 `DefaultTopicResolver`）→ legacy `core.@Subscribe` → null。javadoc 同步 |

### 4. orion-spring-boot-starter-core：bean 注册
| 文件 | 变更 |
| --- | --- |
| `orion-spring-boot-starter-core/.../CoreEventConfig.java` | 新增 `@Bean @ConditionalOnMissingBean(MetadataResolver.class) MetadataResolver metadataResolver()`；`topicResolver` adapter javadoc 更新（`@Published.topic` 最高） |

### 5. orion-test-support-core：headers 断言 DSL
| 文件 | 变更 |
| --- | --- |
| `orion-test-support-core/.../test/event/MessageHeadersAssert.java`（新） | 链式断言：`hasDelivery`/`hasMode`/`hasTopic`/`hasNoTopic`/`hasPartitionKey`/`hasSchemaVersion`/`hasNoSchemaVersion`/`hasEntry`/`hasNoEntry`。仅依赖 orion-api（经 orion-core 传递）+ AssertJ + JUnit，不引 starter 依赖。`assertThat` 内部用 `Assertions.assertThat` 避免与本类静态方法冲突 |

### 6. IT：默认值红线 + 优先级链 + 发布路径 + 回归
| 文件 | 变更 |
| --- | --- |
| `orion-integration-test/.../it/event/MetadataResolverTest.java`（新） | 验收 ①②③④ 单测：零元数据默认值 / @Published(LOCAL) / partitionKey 派生（arId/eventId/blank）/ @Published(DISTRIBUTED) 解析 / @Published.topic 优先级 / delivery≠LOCAL 缺 topic（resolver 不 fail-fast，交 P3-2b）/ DomainEvent 也支持 |
| `orion-integration-test/.../it/event/TopicResolverTest.java` | 扩展验收 ③：`@Published.topic` 最高优先级对拍（⑦⑧⑨） |
| `orion-integration-test/.../it/event/PublishedTopicPublishIT.java`（新） | 验收 ⑤：standalone redis 发布 `@Published` 事件，stream key 反映 `@Published.topic`（不回退 @Subscribe/类名）；证明 headers 解析不触发发布扇出 |
| `orion-integration-test/.../it/event/PublishedDistributedEvent.java`（新） | fixture：`@Published(DISTRIBUTED, topic="order.published", mode=SYNC)` + `@RegisteredEvent(version=2)` |
| `orion-integration-test/.../it/event/PublishedLocalEvent.java`（新） | fixture：`@Published(LOCAL)`（默认值，无 topic，无 @RegisteredEvent） |
| `orion-integration-test/.../it/event/DualTopicEvent.java`（新） | fixture：`@Published(topic="published.first")` + `@Subscribe("subscribe.second")`（验证 @Published.topic 优先级最高） |
| `orion-integration-test/.../it/event/PublishedDomainEvent.java`（新） | fixture：纯 `DomainEvent`（非 IntegrationEvent）+ `@Published(LOCAL)` + `@RegisteredEvent(version=1)`（验证 @Published 也适用 DomainEvent） |

## 验收清单（来自 09-execution-plan-p3.md §P3-2a）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① 零元数据事件解析出 `delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`（默认值红线） | ✅ | `MetadataResolverTest#zeroMetadataEventResolvesToDefaults` + `#publishedLocalResolvesToDefaults` |
| ② 有 `arId` → `partitionKey=arId`，无 `arId`（集成事件）→ 回退 `event_id`（对齐 P2-6，非 null） | ✅ | `MetadataResolverTest#partitionKeyPrefersArId` + `#partitionKeyFallsBackToEventId` + `#partitionKeyFallsBackOnBlankArId` |
| ③ `@Published(delivery=DISTRIBUTED, topic="order")` 正确解析为 headers；同时存在 `@Subscribe`/类名时 `@Published.topic` 优先级最高（解析链 §8 #16 对拍单测） | ✅ | `MetadataResolverTest#publishedDistributedResolvesToHeaders` + `#publishedTopicBeatsSubscribe`；`TopicResolverTest#publishedTopicResolved` + `#publishedTopicBeatsSubscribe` + `#publishedLocalWithoutTopicReturnsNull`；`PublishedTopicPublishIT#publishedTopicBeatsSubscribeInPublishPath` |
| ④ `@Published(delivery=LOCAL)` 不需 topic、`@Published(delivery≠LOCAL)` 必有**显式** `@Published.topic`（不回退 @Subscribe/类名，10 §7.4.2 红线，缺失 fail-fast） | ✅ | `MetadataResolverTest#localDeliveryDoesNotRequireTopic` + `#distributedDeliveryMissingTopicDoesNotFailFastInResolver`（resolver 不 fail-fast，交 P3-2b 启动校验） |
| ⑤ headers 解析**不触发任何发布扇出**（发布模型未动，IT 回归） | ✅ | `PublishedTopicPublishIT#publishedTopicDrivesStreamKey` + `#publishedTopicBeatsSubscribeInPublishPath`（standalone redis 发布 @Published 事件，stream key 反映 @Published.topic，发布行为等价 legacy）；`RedisStreamFidelityIT` 回归（legacy core.@Subscribe 行为不变） |
| ⑥ `orion-event-core` 零 Spring / 零 Reactor、`orion-api` 纯度不破（ArchUnit） | ✅ | `CoreModulesBoundaryTest#eventCoreOnlyAllowedDeps` 通过；`CoreModulesBoundaryTest` api 纯度规则通过；`maven-enforcer:enforce-event-core-deps` + `enforce-banned-deps`(api) 通过 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `MetadataResolverTest`（默认值红线 + partitionKey 派生 + @Published 解析 + topic 优先级） | JUnit5 单测 | 10 | ✅ |
| `TopicResolverTest`（P3-1b + P3-2a @Published.topic 最高优先级） | JUnit5 单测 | 9 | ✅ |
| `PublishedTopicPublishIT`（验收⑤ 真 Redis 发布路径） | Testcontainers Redis IT | 2 | ✅ |
| `RedisEventBusTopicResolverStandaloneIT`（P3-1b 回归） | Testcontainers Redis IT | 2 | ✅ |
| `RedisEventBusTopicResolverStarterCoreIT`（P3-1b 回归） | Testcontainers Redis IT | 1 | ✅ |
| `RedisStreamFidelityIT`（P0-7 回归，legacy 行为不变） | Testcontainers Redis IT | 2 | ✅ |
| `CoreModulesBoundaryTest`（event-core + api 纯度 ArchUnit） | ArchUnit | 3 | ✅ |
| `ShimInterfaceCompatTest`（TopicRegistryCompat 等） | ArchUnit | 9 | ✅ |
| `TopicResolverWiringTest`（starter-core adapter slice） | ApplicationContextRunner slice | 2 | ✅ |

`mvn -DskipTests install` 全模块 reactor 编译 OK；`orion-event-core` enforcer `Rule 0: passed`；`orion-api` enforcer `Rule 0: passed`。

## 已知遗留
1. **`@Published(delivery≠LOCAL)` 缺 `topic` 的 fail-fast** — 本期 `MetadataResolver` 不 fail-fast（仅不写 topic header），fail-fast 校验由 P3-2b 启动扫描器 + ArchUnit 落地（10 §7.4.3「对外必显式 topic」红线兜底）。**触发清理**：P3-2b。
2. **`@Published(delivery≠LOCAL)` 必带 `@RegisteredEvent` 的校验** — 同 P3-2b（schemaVersion 锚点，ADR-0003 §2.3 裁决三）。**触发清理**：P3-2b。
3. **`MessageHeaders` 完整 `Message<H,P>` 重构** — 03 §1 `Message<H,P>` 维持草案，本期仅落最小 `MessageHeaders` 子集（routing 元数据），不做完整消息重构（ADR-0003 §2.4 范围红线）。**触发清理**：门禁后 P3-3+ 或 2.1+。
4. **`MetadataResolver` 未接入 publish 路径自动写 headers** — 本期 `MetadataResolver` 仅提供解析能力 + bean 注册，publish 路径（`RedisEventBus`）仍走 `TopicResolver` 取 topic，未把完整 headers 写入 envelope。完整 headers 写入随 P3-3 `DeliveryRouter` 扇出落地（ADR-0002 §2.3 发布链路）。**触发清理**：门禁后 P3-3。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `MetadataResolver` 落 `orion-event-core`（纯 Java、零 Spring） | 落 `orion-event-core/.../metadata/MetadataResolver.java`，纯 Java、无状态、线程安全 | 与计划一致，无偏差 |
| `@Published.topic` 接入 `TopicResolver` 本身（非仅 MetadataResolver 内前置） | `DefaultTopicResolver` + `TopicRegistry.resolveTopic` 两条路径都前置 `@Published.topic` 最高优先级 | 与计划一致（评审 round5 补漏要求），无偏差 |
| `MessageHeaders` 最小载体（不做完整 `Message<H,P>` 重构） | 落 `orion-api/.../event/MessageHeaders.java`，不可变 `Map<String, String>` + 标准键常量 + Builder | 与计划一致（避免范围蔓延），无偏差 |
| `orion-test-support-core` 新增 headers 断言 DSL（不引 starter 依赖） | `MessageHeadersAssert` 仅依赖 orion-api（经 orion-core 传递）+ AssertJ + JUnit | 与计划一致，无偏差 |

## Refs
- 主 commit：`c467f23 feat(event): P3-2a @Published 注解 + MessageHeaders 载体 + 默认值红线 + TopicResolver 接入`
- 上游任务：P3-1b（`TopicResolver` 复用）、P3-0（ADR-0003 立）
- 下游任务：P3-2b（对外事件契约校验 ArchUnit + 启动扫描，含 `@Published(≠LOCAL)` 必带 `@RegisteredEvent` + 必显式 `topic` 的 fail-fast）
- ADR-0003 §2.1（默认值红线）+ §2.2（topic 发布路径，`@Published.topic` 最高优先级）+ §2.3（schemaVersion 锚点 = `@RegisteredEvent.version`）+ §2.4（范围红线：不接扇出）
- 10 §7.4.2（元数据模型 + 默认值红线）+ §7.4.3（契约校验 = P3-2b）
- P2-6（`partitionKey` 回退口径 = `stream_id` 派生）