# Kafka Fidelity IT + 5x Gate K6 Design

> 驱动：[`doc/project-refactor-plan/09-execution-plan-2.1.md`](../../../document/project-refactor-plan/09-execution-plan-2.1.md) §2.1-K6 · ADR-0005 §5
> 前置任务：[K5](../../../document/project-refactor-plan/acceptance/2.1-k5-starter-kafka-shell.md) · [K4](../../../document/project-refactor-plan/acceptance/2.1-k4-kafka-dlt-recovery.md) · [K3](../../../document/project-refactor-plan/acceptance/2.1-k3-kafka-consumer.md)
> 分支基线：`refactor/2.1-k5-starter-kafka-shell`（链式，非 `main`）
> 修订：r6（实现偏差回写：并发事务 IT 的确定性协调由 `CyclicBarrier` 改为 `SaveCountingRepository` save-latch。Barrier 只保证两线程同抵 `exists=false` 栅栏，**保证不了 winner 先于 loser `save()` 提交**--该 happens-before 正是本用例制造竞态（loser INSERT 撞 winner 已提交行）的必要条件，Barrier 后仍须 sleep/自旋等 winner 提交，重引时序 flaky。save-latch（`awaitSavesEntered(2)` + handler 内 `blockFirst` 持事务开）提供该确定性顺序，是 5x 门禁零 flaky 的原因。正文各处已同步改写并留 r6 标注）
> 修订：r5（review r4 反馈：scope 回写须实际落盘（plan/ADR/acceptance/README 已改）、并发验收改为独立事务 IT（无 Kafka ACK）、spike 仅作设计证据。已 spike/dep:tree/字节码核实）

## Context

K6 收口 2.1 Kafka adapter 主线：把 K1–K5 逐片落地整合成**一条经生产自动装配的真容器端到端 Fidelity 测试**，并入 5x 零 flaky 门禁。清收三处遗留 + 暴露修复一处生产事务缺陷：

- **K3 #3 / K4 #3（容器观测面缺失）**：`ConcurrentMessageListenerContainer` 由 registrar `new` 出、未注册进 `KafkaListenerEndpointRegistry`--容器事件、micrometer listener 指标未挂接。**actuator 健康口径修正**（r3）：Orion 全仓无 `spring-boot-actuator` 依赖，Boot 3.3.6 无 Kafka listener-container 健康指示器（仅 broker `KafkaHealthIndicator`，registry 无关），故 K3/K4「actuator 健康」对 Orion 既不可用也无对应物；listener 运行态信号由 D4 observation + 容器事件承载。**K3/K4 遗留口径修正确认须回写**（D8）。
- **README §跨任务通用遗留 #11**：Redis legacy resolver unchecked cast CCE 误标。K6 dual-path 对拍前置修复。
- **【spike 实证】真实事务幂等链缺陷**：`IntegrationEventHandlerInvoker.consume`（`orion-spring`，`@Transactional`）单事务 `save()`+handler，靠 `catch(DataIntegrityViolationException)` 兜幂等。**spike 实证生产事务路径下不成立**（D2）。此修复改 `orion-spring` 共享 GA 组件，**超出 K6 原影响文件，须回写计划+ADR**（D8）。
- **K3/K4/K5「K6 全链路 Fidelity/5x 门禁」**。

## Goals

- **G1 真容器 Fidelity**：`KafkaEventBusFidelityIT` 经生产自动发现装配全链路，Testcontainers Kafka+MySQL 端到端验证 6 场景。
- **G2 真实幂等 + 事务原子性**：场景②经真实 MySQL `uk_received_consumer_event` + 真实事务 invoker；`exists()` 预检修复**已提交重复消息**的 rollback-only 缺陷（正常 ACK）；handler 失败可回滚重投；并发由唯一约束仲裁（D2 精确口径）。禁止 H2/内存 fake/Flyway/手工 `new` invoker。
- **G3 dual-path 对拍前置修复**：先写非法 resolver 类型回归 RED，再对齐 Redis 侧诊断。
- **G4 容器观测面闭环**：Path A 完整接线（事件 + 真实 observation 指标，固定单一方案），TDD 断言真实 `spring.kafka.listener` timer；actuator 健康口径修正 + 明确后续。
- **G5 性能基线隔离**：`KafkaPublishConsumeLatencyBenchmark` 独立 `benchmark` profile（`combine.self="override"`），不进默认回归/5x；p99<500ms 本机参考。
- **G6 5x 零 flaky**。
- **G7 无 TBD**：所有方案固定单一，不留实现期裁决。
- **G8 scope 对齐**：K6 影响文件/验收标准/ADR 经回写正式纳入 `orion-spring` invoker 修复、micrometer 版本治理、幂等事务测试、K3/K4 遗留口径修正（D8）。

## Non-Goals

- 不改 `orion-event-core`/`orion-api` SPI（`exists` 已在 `orion-core` `ReceivedEventRepository` 端口）。
- 不碰 `received_event` schema；不引入双 broker 并存仲裁；不启动破坏性总线合并。
- 不把性能基线数值作 CI 硬绿线。

## Decisions

### D1 · 测试模块边界 + 测试依赖 + micrometer 版本治理

K5 双 broker 守卫使 `orion-integration-test` 无法跑 Kafka `@SpringBootTest`。故：

- **`KafkaEventBusFidelityIT` + `KafkaPublishConsumeLatencyBenchmark`** -> `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/`。
- **starter-kafka 测试 classpath 追加 test-scope**：`orion-spring-boot-starter-jpa`、`mysql-connector-j`、`testcontainers-mysql`、`spring-boot-testcontainers`（`@ServiceConnection`）、`micrometer-core`（D4，版本治理见下）。`enforce-starter-kafka-deps` allow-list 追加（含 `io.micrometer:micrometer-core`）。starter-kafka 仍纯聚合壳，test-scope 不污染运行期聚合（无 Redis，守卫通过）。
- **dual-path 对拍** -> 留 `orion-integration-test/.../it/kafka/KafkaRedisDeserializerParityTest.java`（纯反序列化契约，无 `@SpringBootTest`，避开守卫）。
- 容器自洽：Fidelity IT inline `MySQLContainer(mysql:8.4.0)` + `@ServiceConnection` + inline `KafkaContainer`。

**micrometer 版本治理（r4，dep:tree 实证）**：spring-kafka 3.2.5 的 `micrometer-observation` **1.13.7 是 compile 传递依赖**（已在 `orion-event-bus-kafka` classpath，`dependency:tree` 实证：`micrometer-observation:1.13.7:compile` -> `micrometer-commons:1.13.7`）；`micrometer-core` 1.13.7 在 spring-kafka 中是 **`<optional>true</optional>` 不传递**。Orion BOM **未管理 micrometer 版本**。故：
- **复用 spring-kafka 传递的 `micrometer-observation` 1.13.7**（不显式加，不重复）--提供 `ObservationRegistry`/`ObservationRegistry.create()`。
- **显式加 `micrometer-core`**（提供 `SimpleMeterRegistry` + `DefaultMeterObservationHandler`），版本经 **orion-bom dependencyManagement 固定**（新增 `micrometer.version`=1.13.7 property + `micrometer-core` 受管条目，与传递 observation 同链），避免局部版本覆盖。**此 BOM 改动纳入 D8 回写**。
- enforcer allow-list 加 `io.micrometer:micrometer-core`（test scope）。

### D2 · 真实幂等持久化 + 事务原子性修复（Critical，spike 实证，精确口径）

**缺陷 spike 实证**（throwaway，已移除；MySQL 8.4 + Hibernate 6.5.3 + IDENTITY，invoker 作 `@Bean` Spring 代理，`@Transactional` 生效）：
```
first consume:  save 成功 -> handler invoked=1
second consume (duplicate, 同 payload.getId()):
  SQL Error: 1062, Duplicate entry 'spike-consumer-iEvent-Z9vkjCZNQS6bxumlroYkVg' for key 'received_event.uk_received_consumer_event'
  [invoker catch 命中] 集成事件已被消费，幂等跳过
  [commit] org.springframework.transaction.UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only
```
IDENTITY 立即 INSERT -> 冲突在 `save()` 内抛（catch 命中）-> 但冲突 INSERT 已标记事务 rollback-only -> catch-and-return 提交时 `UnexpectedRollbackException` -> listener 不 ACK -> 重投 -> 同样 rollback-only -> 重复消息无限重投/落 DLT。`ReceivedEventIdempotencyIT` 手工 `new` invoker（无代理）掩盖此缺陷。**RED 确定性可复现，无 hedge。**

**幂等 key 一致性**：`ReceivedEvent` 持久化 `payload.getId()`（L58，非 `eventData.getEventId()`）；`IntegrationEvent.id` 构造期自动生成 `"iEvent-"+uuid`（final，Gson 反序列化从 JSON 还原，重投稳定）；envelope `eventId`=`eventData.getEventId()` 是独立字段。故 `exists()` 预检 key 必须 = 持久化 key = `payload.getId()`。

**修复 = `exists(consumerId, payload.getId())` 预检**（在 `consume` 开头、`save()` 之前；`exists` 已在 `orion-core` 端口，零 SPI 改动）。**精确口径（r4，修正 r3 过度声明）**：

| 场景 | 机制 | 行为 |
| --- | --- | --- |
| **已提交重复**（常见） | `exists(payload.getId())` 命中已提交行 -> return -> 事务**无 INSERT** -> 干净提交 -> ACK | **exists() 是此场景的 fast-path**，避免冲突 INSERT + rollback-only（**这是修复点**） |
| handler 失败 | `save`+handler 同 `@Transactional`，handler 抛 -> 整事务回滚（received_event 未提交）-> 重投 exists=false -> 再处理 | 可回滚重投 ✓ |
| **并发同新消息**（事务级，rare） | 两事务 `exists` 均 false（互不可见未提交行）-> 均 `save` -> **唯一约束仲裁**：一者 INSERT 成功，一者冲突 -> rollback-only | **唯一约束是并发仲裁者**（非 exists）。loser 首次 `consume` 抛 `UnexpectedRollbackException`；loser 二次 `consume`（显式）`exists=true` -> 正常返回。**handler 仅一次**（约束保证单 save 成功） |

**精确口径**：`exists()` 是**已提交重复的 fast-path**（事务内无 INSERT -> 干净提交 -> ACK），**并发仲裁由唯一约束承担**（既有能力，非本修复新增）。本修复**不声称「并发幂等已修复」**--并发无重复处理（唯一约束）本就成立，本修复只修「已提交重复消息正常 ACK」。

**并发验证 = 独立事务 IT（r5 立项，r6 更新协调机制）**：直接调 invoker 无 Kafka error handler、无 ACK；真 Kafka 同 key 落同分区 + 容器 `concurrency=1` **不形成 Kafka 并发**。故并发验证为 `orion-integration-test/.../event/ReceivedEventIdempotencyTransactionIT.java`（**纯事务级，非 Kafka 测试**）：真 MySQL + Spring 代理 invoker + `SaveCountingRepository` save-latch（**r6，取代 r5 设想的 `CyclicBarrier`**——Barrier 只保证两线程同抵 `exists=false` 栅栏，保证不了 winner 先于 loser `save()` 提交，Barrier 后仍须 sleep/自旋等提交；save-latch 的 `awaitSavesEntered(2)` + handler 内 `blockFirst` 持 winner 事务开，硬保证「两 consume 均入 `save`（loser 的 `exists` 已执行且 winner 未提交）」再释放 winner 提交）确保 loser INSERT 撞 winner 已提交行 -> 断言 loser 首次 `consume` 抛 `UnexpectedRollbackException` -> 测试显式发起 loser 二次 `consume` 断言 `exists` 命中正常返回（无 URE）+ handler 仅一次。**不声称 Kafka ACK**；Kafka 顺序重复 ACK 由 Fidelity 场景②验证。无 max-attempts 介入（无 error handler）；Kafka 路径 max-attempts 属 handler 失败重试（场景④/⑤），非幂等路径。

**`saveAndFlush()` 不采用**：仅确定冲突抛出时机，不解决 rollback-only（冲突 INSERT 仍标记事务 rollback-only）。

**作用域**：`IntegrationEventHandlerInvoker` 是 Redis+Kafka 共享 GA 组件（`orion-spring`），修复同受益。**超出 K6 原影响文件 -> D8 回写**。

**TDD（确定性，无 hedge）**：
- **RED**：真实事务 invoker（Spring bean）+ 同 `payload.getId()` 重复 -> `UnexpectedRollbackException`（spike 已证可复现）。
- **GREEN**：`consume` 加 `if (receivedEventRepository.exists(consumerId, eventData.getPayload().getId())) return;` -> 重复 ACK 正常、handler 一次。
- **mismatch 子用例**：`eventData.getEventId() != payload.getId()` 时预检用 `payload.getId()` 仍正确幂等。
- **并发事务 IT（r5 立项 / r6 协调机制，`orion-integration-test/.../event/ReceivedEventIdempotencyTransactionIT.java`）**：真 MySQL + Spring 代理 invoker + `SaveCountingRepository` save-latch（r6，取代 `CyclicBarrier`），两事务同新事件 -> save-latch 确认双双入 `save` 后释放 winner 提交 -> 断言 loser 首次 `consume` 抛 `UnexpectedRollbackException` -> 测试显式发起 loser 二次 `consume` -> `exists` 命中正常返回（无 URE）+ handler 仅一次。**不声称 Kafka ACK**（无 error handler，无 max-attempts）。
- **门禁纪律**：RED 必须先复现。若 TDD 期某环境首次为绿 -> 停止写生产码，返回 design 复审，不得以「鲁棒性加固」名义落 `exists()`。

### D3 · 生产自动发现装配（验收②）：固定单一方案，无 fallback

`@SpringBootTest`（TestApp 仅提供 fixture + Testcontainers 属性，不 `@ImportAutoConfiguration` adapter 配置、不手工 `@EntityScan`、不手工 `new` invoker、不 `exclude` auto-config）经 imports 自动装配。bean 来源已逐项核实：

| bean | 来源 auto-config（已核实） | 满足 |
| --- | --- | --- |
| `KafkaTemplate` | Boot `KafkaAutoConfiguration`（harmonizer 已 `orion.kafka.bootstrap-servers`->`spring.kafka.*`） | publisher |
| `KafkaEventBus` | `OrionEventBusKafkaAutoConfig`（`@AutoConfigureBefore(OrionAutoConfig)` 抢先 NoOp；守卫通过） | `IntegrationEventBus` |
| consumer/DLT/admin | `KafkaConsumerAutoConfig`（`afterName=OrionJpaStarterAutoConfig`）+ `KafkaTopicAdminAutoConfig` | 消费翼 |
| `JpaReceivedEventRepository` | `OrionJpaAutoConfig`（`@EntityScan(com.orion.jpa.entity)` + `@EnableJpaRepositories(com.orion.jpa.repository)`） | 真 repo + received_event 扫描 |
| `IntegrationEventHandlerInvoker` | `OrionJpaStarterAutoConfig`（`@ConditionalOnBean(ReceivedEventRepository)` + SpEL consumer_id 链） | 真实事务 invoker，非手工 `new` |
| `IntegrationEventConversionManager` | `CoreEventConfig`（starter-core，`@Bean`） | `domainEventBatchProcessor` 依赖 |
| `OutboxEventRepository`/`OutboxEventFactory`/`OutboxEventService`/`WorkerIdGenerator` | `OutboxJpaAutoConfig`（`@EntityScan(com.orion.outbox.jpa.entity)`；`DefaultWorkerIdGenerator` L157） | outbox 链 + outbox 扫描 |
| `DomainEventBatchPublisher` | `OrionJpaStarterAutoConfig.domainEventBatchProcessor` 本身 | `domainEventCollector` 依赖 |
| `EventBus` | `EventBusConfig.eventBus`=`SimpleEventBusManager(domainBus=InMemoryEventBus, integrationBus=KafkaEventBus)` `implements EventBus` | `eventPublisherListener` 的 `EventBus` 依赖 |

EventBus 可行性已核验（`IntegrationEventBus`/`EventBus` 独立接口；`SimpleEventBusManager` implements EventBus）。实体扫描自洽（两 auto-config 各扫）。ExampleApp 证全链可装配，Redis-free 仅 `IntegrationEventBus` 实现不同。Fidelity IT context 加载即 TDD 确认。

### D4 · 容器观测面：Path A 完整接线（固定单一方案）+ actuator 健康口径修正

**spring-kafka 3.2.5 字节码核验**：`ObservationRegistry` 经 `getApplicationContext().getBeanProvider(ObservationRegistry.class)` 取，`applicationContext` null -> `NOOP`。`AbstractMessageListenerContainer implements ApplicationEventPublisherAware, ApplicationContextAware`。

**Path A 完整接线**（registrar 改 `ApplicationContextAware` + `ApplicationEventPublisherAware`，每个容器 start 前调）：
1. `container.setApplicationEventPublisher(applicationEventPublisher)` -- 容器事件流向 context；
2. `container.setApplicationContext(applicationContext)` -- 使容器能经 context 查到 `ObservationRegistry` bean（否则 NOOP）；
3. `containerProperties.setObservationEnabled(true)` -- 开 `spring.kafka.listener` observation。

容器仍由 registrar `new` + `SmartLifecycle`（不重写 `KafkaListenerEndpointRegistry`）。

**observation 固定单一接线方案（r4，删 Boot auto-config 退让误述）**：Orion 无 `spring-boot-actuator`，`ObservationAutoConfiguration`（在 actuator-autoconfigure）**不在 classpath**，故无 Boot observation auto-config 退让一说。TestApp 显式提供：
- `@Bean SimpleMeterRegistry meterRegistry()`（micrometer-core，BOM 受管 1.13.7）；
- `@Bean ObservationRegistry observationRegistry(SimpleMeterRegistry mr)` = `ObservationRegistry.create()`（micrometer-observation，spring-kafka 传递）+ `observationConfig().observationHandler(new DefaultMeterObservationHandler(mr))`（micrometer-core）；
- 容器（`setApplicationContext` + `setObservationEnabled`）经 `getBeanProvider` 取该**唯一** `ObservationRegistry` -> observation 经 `DefaultMeterObservationHandler` 落 `SimpleMeterRegistry`。
- **断言真实 `spring.kafka.listener` timer**（`meterRegistry.find("spring.kafka.listener").timer()` 非空）。
- micrometer 类已核实：`DefaultMeterObservationHandler`（micrometer-core 1.13.7）、`ObservationRegistry.create()`（micrometer-observation 1.13.7 传递）。

**事件面 TDD**：`ApplicationListener<ConsumerStartedEvent>` 捕获启动事件（证 `setApplicationEventPublisher`）。

**actuator 健康口径修正（r3/r4）**：Orion 无 actuator；Boot 3.3.6 无 Kafka listener-container 健康指示器。**修正 K3/K4 遗留口径**（D8 回写）：listener 运行态信号由 D4 observation 指标 + 容器事件承载。**listener 专属健康指示器登记明确后续任务**（触发：业务接入 actuator 后需 per-container 健康端点；届时加 actuator + 自定义 `HealthIndicator` 遍历 registrar 容器，单独立任务，非 K6 隐式遗留）。

### D5 · #11 Redis deserializer 修复（dual-path 对拍前置，TDD RED 先行）

- **RED**：`KafkaRedisDeserializerParityTest` 加用例--resolver 返回仅实现 `com.orion.api.event.IntegrationEvent`、未继承 `core.IntegrationEvent` 的类；Kafka 侧已准确 warn + null payload，Redis 侧 unchecked cast 后 `codec.decode` 抛 CCE 被 `catch(Throwable)` 误标。RED 断言「两侧诊断等价」-> Redis 侧 RED。
- **GREEN**：Redis `IntegrationEventDeserializer.deserialize` legacy 分支对齐 Kafka `decodeLegacy`：`if (!IntegrationEvent.class.isAssignableFrom(apiClass)) { log.warn(...); }` else `apiClass.asSubclass(IntegrationEvent.class)`。
- versioned/legacy 对拍（既有 2 用例）保留；新增非法 resolver 类型对拍 1 用例。纯生产码改 1 文件 + 测试，零 SPI 改动。

### D6 · 性能基线隔离：`benchmark` profile `combine.self="override"`，三集互斥

镜像 GA-1 但修正其 Maven 合并缺陷（GA-1 未声明 `combine.self`，默认 append -> `-Pbenchmark` 跑全集）。
- **base**（默认 `mvn test`）：`<includes>*Test, *Tests</includes>`。
- **`testcontainers-it`**（`-Dskip.testcontainers=false`）：追加 `*IT`。
- **`benchmark`**（`-Pbenchmark`）：`<includes combine.self="override">*Benchmark</includes>` -- override 非 append，仅跑 `*Benchmark`。
互斥验证（验收）：三集两两互斥，记实测 resolved includes。`KafkaPublishConsumeLatencyBenchmark`：20 预热 + 100 度量，归档 p50/p99/max；p99<500ms 本机参考，机器方差不作 CI 硬门禁。

### D7 · 5x 零 flaky 纪律

Awaitility 确定性等待；失败/重投/DLT 时序用 latch/gate + 稳定窗口（承 K4）；幂等场景经真实约束 + `exists()` 预检（非计数猜测）。固定精确命令、测试数、每轮结果。JDK 21 优先；其他 JDK 记 Byte Buddy `argLine`。

### D8 · Scope 回写（plan + ADR，r5 已落盘）

r3/r4 的 `orion-spring` invoker 修复、micrometer 版本治理（orion-bom）、幂等事务 IT、K3/K4 遗留口径修正**超出 K6 原影响文件**。按 workflow（影响文件对不上须先回写计划+ADR），**r5 已实际落盘**（非仅 design 内描述）：

- **`09-execution-plan-2.1.md` §2.1-K6 影响文件**（已改）：追加 `orion-spring/.../event/integration/IntegrationEventHandlerInvoker.java`（`exists(payload.getId())` 预检）+ orion-spring 单测；`orion-integration-test/.../event/ReceivedEventIdempotencyTransactionIT.java`（独立并发事务 IT，`SaveCountingRepository` save-latch，r6 取代 r5 `CyclicBarrier`）；`orion-bom/pom.xml`（`micrometer.version`=1.13.7 + `micrometer-core` 受管）；starter-kafka pom（`micrometer-core` test + enforcer）；观测面 Path A（`KafkaConsumerEndpointRegistrar`+`KafkaConsumerAutoConfig`，固定单一方案非条件）；K3/K4 遗留 #3 actuator 健康口径修正。
- **`09-execution-plan-2.1.md` §2.1-K6 验收标准**（已改）：③ 增真实事务 invoker + `exists` 预检 + 并发事务 IT + mismatch 子用例；⑤ 改 Path A 固定（事件捕获 + 真实 `spring.kafka.listener` timer）+ actuator 健康口径修正 + README #15。
- **ADR-0005**（已改）：§2.4 补 `exists()` 预检修复裁决；§2.6 补 Path A observation 接线 + actuator 健康口径修正；§5 K6 行更新（exists/Path A/health/micrometer/并发 IT/benchmark combine.self）。
- **acceptance**（已改）：`2.1-k3`/`2.1-k4` #3 追加【2.1-K6 口径修正】；`acceptance/README.md` 追加 §跨任务通用遗留 **#15**（listener 专属健康指示器后续--非 #11 Redis CCE / #13 Redis auto-config 时序，二者不承载 health 遗留）。
- 回写不扩 SPI/DB（`exists` 已在 `orion-core` 端口，`received_event` 复用）。

## Fidelity Scenarios（`KafkaEventBusFidelityIT`，6 场景）

| # | 场景 | 装配/时序要点 | 断言 |
| --- | --- | --- | --- |
| ① | publish -> 真 broker -> 真 listener -> typed handler | `KafkaEventBus.publish` -> `KafkaTemplate.send` -> listener -> 真实事务 invoker 派发 | handler 收 typed payload，`invokedTimes==1` |
| ② | 同 `(consumer_id, payload.getId())` 重复投递仅生效一次 | 同事件 publish 两次；真实事务 invoker：首次 `save` 成功，第二次 `exists(payload.getId())` 预检命中 -> ACK | handler `invokedTimes==1`；`received_event` 仅 1 行；**第二次 ACK 正常无 `UnexpectedRollbackException`**；**mismatch 子用例**：`eventData.getEventId() != payload.getId()` 时仍幂等 |
| ③ | upgrade-on-read | publish 旧 schemaVersion -> `decodeVersioned` -> `decodeToLatest` 升级 -> typed 派发 | handler 收升级后 typed payload（V2） |
| ④ | 失败不 commit + 重投 | handler 首次抛 -> listener 不 ack -> offset 不推进 -> 重投；切成功后重投成功 | 首次失败 offset 未推进；切成功后 `invokedTimes` 增长且 ack |
| ⑤ | 超重试上限落 DLT | handler 持续抛达 `max-attempts` -> DLT，`commitRecovered=true` 推进 offset | DLT 收原 payload + 失败 header；`attempts==maxAttempts`；不无限重投 |
| ⑥ | 同 partitionKey 保序 | publish N 个同 `arId` 事件 -> 同分区 -> 按偏移顺序派发 | handler 收到顺序 == publish 顺序 |

> 并发幂等（事务级）不在 Fidelity 场景表--直接调 invoker 无 Kafka ACK、真 Kafka `concurrency=1` 同分区不形成并发；由 D2 独立事务 IT（`orion-integration-test/.../event/ReceivedEventIdempotencyTransactionIT.java`，`SaveCountingRepository` save-latch，r6 取代 r5 `CyclicBarrier`）验证。场景② = Kafka **顺序**重复 ACK（exists 预检）。

## Dual-Path Parity Extension（`KafkaRedisDeserializerParityTest`，orion-integration-test）

既有 2 用例保留；新增非法 resolver 类型对拍（D5）。纯反序列化契约（无 `@SpringBootTest`）。

## Verification

- **生产码 TDD（断言式 RED -> GREEN）**：D2 `exists(payload.getId())`（RED `UnexpectedRollbackException` spike 已证 -> GREEN + mismatch + 并发用例）；D4 观测面（RED 事件未捕获 + timer 缺失 -> GREEN 真实 timer）；D5 #11（RED 诊断不等价 -> GREEN 对齐）。
- **Fidelity IT（Testcontainers Kafka+MySQL，禁 mock）**：6 场景 + 并发扩展全绿。
- **dual-path 对拍**：3 用例全绿。
- **benchmark**：`-Pbenchmark` 仅 `*Benchmark`，归档 p50/p99/max。
- **5x 零 flaky** + **reactor** `mvn clean install` + enforcer/ArchUnit 绿。

## TDD 门禁纪律（无 hedge）

每项新增/修复行为须先有确定性断言式 RED。D2 RED 已 spike 实证可复现（`UnexpectedRollbackException`）；若 TDD 期某环境首次为绿 -> 停止写生产码，返回 design 复审。D4/D5 RED 均断言式。

**spike 仅作设计证据**：r3/r4 的 throwaway `IdempotencyTxSpikeIT`（已移除）仅证明 D2 缺陷可复现，**不计入 TDD 证据**；正式 RED 须在 TDD 实施首步重新取得（真实事务 invoker + 重复 -> `UnexpectedRollbackException`）并记录于验收文档。

## Dependency Note

K6 基于 K5 分支 `refactor/2.1-k5-starter-kafka-shell`（链式）。本 design（r5，spike/dep:tree/字节码核实、固定单一方案、无 TBD、scope 回写**已落盘** D8：plan/ADR/acceptance/README 均已实际编辑）经用户批准后方可进入 TDD（K6 实现前置门禁）。
