# 2.3-U4 · 中性消费与 receipt SPI 验收

> 状态：**✅ 已验收**  
> 日期：2026-08-01  
> 分支：`refactor/2x-u4-neutral-consumption-receipts`  
> 基线：`3a080389e1397039d286358be28e87078d91ab43`  
> 实施计划：[`../../../../docs/superpowers/plans/2026-08-01-u4-neutral-consumption-receipts.md`](../../../../docs/superpowers/plans/2026-08-01-u4-neutral-consumption-receipts.md)

---

## 1. 交付结果

- `orion-event-core` 新增中性 `ReceivedEventEnvelope<T extends DomainEvent>`、`BrokerPosition`、
  `ReceivedEventConsumer`、`ReceivedEventHandler` 与 `EventTopicProvider`；canonical envelope 校验
  eventId、timestamp、eventType、schemaVersion、topic、payload 与 broker position。
- `EventHandlerRegistry` 成为本地腿与 broker 腿共享的业务 payload 注册面；
  `DomainEventHandler` 可统一处理纯 `DomainEvent` 与窗口期 Integration 子类型，broker-only envelope handler
  单独登记，不混入业务 handler 集合。
- `ReceivedEventRepository` 直接破坏为中性签名：
  `save(EventData<? extends DomainEvent>, String consumerId)`；未提供旧 SPI bridge。
- `ReceivedEventHandlerInvoker` 在同一 Spring 事务内执行 receipt exists、`saveAndFlush`、payload handlers、
  envelope handlers；唯一键冲突由数据库仲裁，并发败者回滚、重投后按 receipt 跳过。
- Redis/Kafka 对 canonical 纯 `DomainEvent` 执行严格根字段解析、升级、typed dispatch 和 broker position
  派生；handler/receipt 事务返回后才 ACK Redis record 或提交 Kafka offset。
- 异步投影改用中性 envelope/position；checkpoint、业务副作用与 receipt 维持同事务回滚语义。
- U4 仅交付消费能力：U2 的 DISTRIBUTED 路由、V062 contract 与 U6 LOCAL_FIRST 均未激活。

中性消费链路终态为：

`broker wire → strict decoder/upgrade → ReceivedEventEnvelope → receipt 事务 → 共享 payload handlers → broker-only envelope handlers/投影 → 事务提交 → ACK/offset commit`。

---

## 2. 验收矩阵

| U4 要求 | 实现/不变量 | 验证证据 |
| --- | --- | --- |
| 中性 envelope 与 position | 公共类型只依赖 `DomainEvent`；canonical 输入 fail-closed，legacy direct invocation 仅保留窗口期宽松项 | `NeutralReceiveContractShapeTest`、`ReceivedEventEnvelopeTest`、`BrokerPositionTest` |
| 单一业务 handler 注册面 | local/broker 共享 `EventHandlerRegistry`，exact-type + `@Order`；Integration subtype 不再被旧 guard 拒绝 | `HandlerPayloadTypeResolverTest`、`EventHandlerRegistryTest`、`DomainEventHandlerTypeGuardTest`、`InMemoryEventBusTest` |
| 中性 receipt SPI | repository 生产实现和调用点接受 `EventData<? extends DomainEvent>`，无兼容 overload/bridge | `ReceivedEventRepositoryShapeTest`、`JpaReceivedEventRepositoryTest`、`NeutralReceiveContractShapeTest` |
| receipt 与 handler 同事务 | receipt 在 handler 完成前对外不可见；handler/投影失败时 receipt 与副作用一起回滚 | `ReceivedEventHandlerInvokerTest`、`InvokerSameTransactionIT`、`ReceivedEventIdempotencyTransactionIT`、`ProjectionRollbackIT` |
| 并发先到者胜 | `(consumer_id,event_id)` 唯一约束继续作为权威仲裁；相同 consumer 只处理一次，不同 consumer 各自处理 | `NeutralReceivedEventConcurrencyIT`、`ReceivedEventIdempotencyTransactionIT` |
| Redis canonical 纯事件 | canonical body 升级并派发纯 `DomainEvent`；receipt 成功后 ACK；失败保留 PEL；root-topic legacy 回归仍在 | `RedisReceivedEventDeserializerTest`、`RedisStreamFidelityIT`、`RedisReplayIdempotencyIT`、`ProjectionRedisFidelityIT` |
| Kafka canonical 纯事件 | headerless canonical body 可 typed dispatch；真实 JPA receipt commit 后才推进 offset；失败进入既有 retry/DLT | `KafkaReceivedEventDeserializerTest`、`KafkaConsumerManualAckIT`、`KafkaDltRecoveryIT`、`KafkaEventBusFidelityIT` |
| 中性异步投影 | envelope position 生成 checkpoint shard/position；顺序、恢复、幂等与回滚不变 | `AsyncProjectionConsumeIT`、`AsyncProjectionOrderingIT`、`AsyncProjectionAutoConfigIT`、`AsyncProjectionCheckpointResumeIT`、`ProjectionFidelityIT` |
| 双 adapter 等价 | canonical 成功、畸形字段、升级与 canonical 不回退 legacy 的结果一致 | `KafkaRedisDeserializerParityTest` |
| 决策/迁移一致 | ADR-0006/0008、立项、执行计划与迁移指南同意 U4/U5/U6 边界 | `U4DecisionConsistencyGuardTest` |
| 范围关闭 | 无新增 `@Deprecated`；adapter 无 `orion-core` 源码/POM 依赖；无 V062/U2/U6 激活 | diff/依赖扫描零命中；route-isolation 与 consistency guards 全绿 |

关键因果证明单独执行：

```bash
mvn -pl orion-spring-boot-starter-kafka -am \
  -Dtest=KafkaEventBusFidelityIT#rawCanonicalDomainEventCommitsJpaReceiptBeforeKafkaOffset \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

结果：**1 / 0 / 0 / 0**。阻塞 handler 时，外部事务看不到 receipt 且 Kafka offset 不推进；释放后 receipt
先可见，随后 offset 才推进。

---

## 3. RED / GREEN 与 follow-up 闭环

| 切片/发现 | RED | GREEN / 提交 |
| --- | --- | --- |
| 中性公共契约 | shape test 找不到中性 FQN；行为测试对空白 metadata、非法 version/position 断言失败 | 中性 kernel 与行为测试全绿，`9858db3` |
| 共享 handler 与 receipt | 旧 Integration subtype guard、空 registry/receipt shell 不满足统一 dispatch/事务断言 | registry、repository、invoker 全绿，`f777df6`、`58ff6b1`、`a597da1` |
| Redis root-topic legacy | payload 不带 topic 时报 `payload could not be decoded` | root topic 优先传入旧 resolver；真实 Redis fidelity 全绿，`832153d` |
| neutral topic provider 边界 | shape test 观察到 legacy provider 可赋值给 neutral provider | 撤销 SPI 继承，`TopicRegistry` 显式实现两端口，`832153d` |
| Kafka receipt→offset 因果 | 原 K3 fixture 只用内存 receipt，不能证明 JPA commit 顺序 | 增加真实 Kafka+MySQL 阻塞式因果测试，完整 fidelity 7/7，`832153d` |
| 聚合扫描夹具 | `@Published(DISTRIBUTED)` 测试事件缺 `@RegisteredEvent`，聚合矩阵 27 项中 2 errors | 四个投影 fixture 补版本锚点，矩阵 27/27，`a469bb1` |
| checkpoint legacy fixture | 启动 fail-fast：`ResumeEvent` 缺 `@Published`；随后 strict decoder 报 `timestamp must not be null` | 补发布/版本契约并固化 canonical timestamp，starter 9/9，`5300e95` |
| projection fidelity 夹具 | 4 个异步事件缺发布契约；随后 envelope 报 `eventId must not be blank` | 固化 canonical eventId/timestamp/topic/payload，单类 10/10，`238fdbb` |

---

## 4. 最终测试证据

真实 receipt/事务/投影聚合门禁：

```bash
mvn -pl orion-integration-test -am \
  -Dtest=RedisStreamFidelityIT,RedisReplayIdempotencyIT,KafkaConsumerManualAckIT,KafkaDltRecoveryIT,NeutralReceivedEventConcurrencyIT,ReceivedEventIdempotencyTransactionIT,AsyncProjectionConsumeIT,InvokerSameTransactionIT,ProjectionRollbackIT,ProjectionRedisFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

结果：**31 tests / 0 failures / 0 errors / 0 skipped**。

starter 实机门禁：

```bash
mvn -pl orion-spring-boot-starter-redis,orion-spring-boot-starter-kafka -am \
  -Dtest=StarterRedisBootIT,StarterKafkaBootIT,KafkaEventBusFidelityIT,AsyncProjectionCheckpointResumeIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

结果：**9 tests / 0 failures / 0 errors / 0 skipped**。

最终全量：

```bash
mvn test
```

结果：**31/31 reactor modules BUILD SUCCESS**；Surefire XML 汇总
**678 tests / 0 failures / 0 errors / 0 skipped**。运行环境为 Java 21.0.9、MySQL 8.4、Redis 7.2、
Kafka 3.8、Mongo 7.0。Mockito 动态 agent、重复 `org.json` 与 Flyway/MySQL 版本提示不影响通过判定。

---

## 5. 双轴审查

- **Spec：PASS。** Redis legacy root topic、Kafka JPA receipt commit-before-offset、legacy/neutral topic provider
  边界三项均已关闭；最终无可执行 P0/P1/P2。
- **Standards：PASS — VERIFIED WITH APPROVED EXCEPTION。** 重复 Why-less 注释与 handler 泛型解析器重复已关闭。
  Redis/Kafka canonical parser helper 的结构重复不在 U4 强行抽取：`orion-event-core` 必须保持零 Gson，两个
  sibling adapter 也不得反向依赖。`KafkaRedisDeserializerParityTest` 已冻结行为等价；U7 在 U5 删除 legacy
  decoder 后建立共享 Gson receive-codec 薄模块。该例外不豁免任何行为或测试门禁。

review follow-up 提交：`7c8f5ab`、`832153d`、`62f3bb3`、`a469bb1`、`5300e95`、`238fdbb`。

---

## 6. U5 删除清单

U4 仅允许旧链路委托到中性能力，以下对象仍是临时窗口资产，由 U5 物理删除且不提供 shim：

1. api/core 事件族：`IntegrationEvent`、`IntegrationEventData`、`GenericIntegrationEventData`。
2. 双总线：`IntegrationEventBus`、`EventBus#domain()/integration()`、InMemory/test-support Integration bus。
3. Integration 专属消费契约：consumer、data handler、topic/type resolver、旧 position/data 类型与
   `IntegrationEventHandlerInvoker`。
4. Redis/Kafka legacy listener、deserializer、received-data wrapper、legacy fallback 与专属异常/自动装配边。
5. `IntegrationEventTransactionCommittedEvent`、旧 outbox/compensation 分支和只服务 Integration 的投影适配器。
6. 仓内生产、example 与测试 fixture 的 Integration 类型/`@Subscribe` 用法，统一迁为
   `DomainEvent + @Published`。

U5 必须用源码、字节码、POM 与构建产物 retirement guard 证明上述 manifest 为零。

---

## 7. 后续交接

- 下一任务是 **U2**。只有 U3/U4 均验收后，才可执行旧实例 drain/backfill、preflight 和 V062 contract，
  激活 `@Published(DISTRIBUTED)`。
- U2 前生产分布式路由仍关闭；U2 也不得激活 LOCAL_FIRST。
- LOCAL_FIRST 继续由 U6 负责；若存在 broker-only `ReceivedEventHandler`，U6 必须启动 fail-fast。
- U5 在 U2 后删除本记录 §6 的窗口资产；U7 收口共享 parser、终态守卫、Fidelity 与性能门。

## Refs

- [ADR-0008](../../adr/0008-unified-event-model-and-bus.md)
- [U4 设计](../../../../docs/superpowers/specs/2026-08-01-u4-neutral-consumption-receipts-design.md)
- [U3 验收](../2x-u3-neutral-sending-capability.md)
