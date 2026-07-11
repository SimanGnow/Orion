# Kafka DLT + 错误恢复 K4 实施计划（已批准，已落地）

> 驱动：[`doc/project-refactor-plan/09-execution-plan-2.1.md`](../../doc/project-refactor-plan/09-execution-plan-2.1.md) §2.1-K4
> ADR：[`doc/project-refactor-plan/adr/0005-kafka-event-bus-adapter.md`](../../doc/project-refactor-plan/adr/0005-kafka-event-bus-adapter.md) §2.6 / §5(K4)
> 上游：K3 验收 [`2.1-k3-kafka-consumer.md`](../../doc/project-refactor-plan/acceptance/2.1-k3-kafka-consumer.md) 已知遗留 #1（K4 触发）
> 状态：**已批准，已落地**（含 review followup，见 acceptance §Review followup）

## 1. 目标与范围

K3 落地了消费侧 typed decode + MANUAL_IMMEDIATE + 幂等继承，但**故意把失败语义留给 K4**：容器目前装配 Spring Kafka **隐式** `DefaultErrorHandler`（`FixedBackOff(0,9)`，不读 `orion.kafka.max-attempts`、无 DLT），重试耗尽后仅在内存跳过 record（不 commit），后续成功 record 的 ack 提交更高 offset 会**永久掩埋**失败 record（K3 验收「已知遗留 #1」）。

K4 落地 Kafka 形态的失败闭环（对齐 redis DLQ + PEL 恢复的**能力等价、机制不同**，ADR-0005 §2.6）：

1. 显式 `DefaultErrorHandler` + `FixedBackOff`（读 `orion.kafka.max-attempts`，对齐 redis `maxDeliveryCount=5`）。
2. 超重试上限 -> `DeadLetterPublishingRecoverer` 投递死信 topic（`{topicPrefix}{topic}{dltSuffix}`，对齐 redis `.dlq`）。
3. 死信 topic 保留原 record + 失败上下文 header（对齐 redis DLQ 记录）。
4. `KafkaAdmin` + `NewTopic` 按 `orion.kafka.topic.auto-create/partitions/replication-factor` 自动创建业务 topic + DLT topic；**默认 `autoCreate=false`**。
5. 与 K3 手动 ack 协同（error handler 接管未 commit 的失败；`commitRecovered=true` 让 DLT 后 offset 推进，消除掩埋 + 避免无限重投）。

**不在本期**：K5 starter 聚合壳 / 双 starter fail-fast；K6 全链路 Fidelity IT + 5x 门禁 + 容器观测面（K3 遗留 #2/#3）；redis PEL 恢复调度器无对应物（ADR-0005 已记录，Kafka 由 consumer group offset 未推进天然「保留待处理」）。

## 2. 关键设计决策

### 2.1 error handler 的条件装配（`@ConditionalOnBean(KafkaTemplate)`）

DLT recoverer 需 `KafkaTemplate`（投递死信 topic）。但 K3 的 `KafkaConsumerManualAckIT` 只 `@ImportAutoConfiguration(KafkaConsumerAutoConfig.class)`，**不引 Boot `KafkaAutoConfiguration`**，上下文无 `KafkaTemplate`/`KafkaAdmin` bean——K3 IT 刻意测「无 DLT、失败重投」语义。

- **决策**：error handler bean `@ConditionalOnBean(KafkaTemplate.class)` + `@ConditionalOnMissingBean(CommonErrorHandler.class)`。
  - 生产（starter-kafka，Boot `KafkaAutoConfiguration` 提供 `KafkaTemplate`）→ DLT error handler 生效。
  - K3 IT（无 `KafkaTemplate`）→ bean 跳过 → 容器回退 Spring Kafka 隐式默认（K3 现状不变，K3 IT 全绿不受影响）。
  - K4 新 IT（显式提供 `KafkaTemplate`）→ DLT error handler 生效。
- registrar 经 `ObjectProvider<CommonErrorHandler>` 注入，`getIfAvailable()` 非空则 `container.setCommonErrorHandler(...)`，空则不挂（保持隐式默认）。

> 备选（不采）：error handler 始终装配、无 `KafkaTemplate` 时降级为 log-only recoverer。否决：会改变 K3 IT 失败重投时序（`maxAttempts` 内快速重试可能在校验断言前耗尽 → `commitRecovered=true` 推进 offset → K3 IT `handlerFailureDoesNotAdvanceOffsetAndRecordIsRedelivered` 时序敏感变红）。

### 2.2 MANUAL_IMMEDIATE + `commitRecovered=true`（核心正确性点）

K3 listener：`deserialize -> consume -> acknowledge`，异常透传不 ack。挂 `DefaultErrorHandler` 后：

- 成功：listener ack → offset 推进（不变，验收④）。
- 失败（重试内）：error handler seek 回退重投，不 commit（验收②）。
- 失败（耗尽）：recoverer 投 DLT；**`setCommitRecovered(true)`** → 已恢复 record 的 offset 推进 → 不无限重投 DLT、不掩埋（验收①⑥）。

`commitRecovered=true` 是 DLT + MANUAL_IMMEDIATE + listener-成功才-ack 组合下**避免无限 DLT 重投**的必要设置。此交互为 Spring Kafka 框架语义，**由 Testcontainers IT 权威钉死**（workflow skill 禁止 mock broker）：IT 断言「1 条持续失败 record → DLT topic 恰好 1 条」（若 `commitRecovered` 失效则 DLT 条数持续增长，IT 超时变红）。

### 2.3 `FixedBackOff` 与 `maxAttempts` 对齐（off-by-one 由 IT 钉死）

- `orion.kafka.max-attempts`（默认 5）驱动 `FixedBackOff(interval, N)`。语义目标：持续失败 record 的总投递次数 = `maxAttempts`（对齐 redis `max-delivery-count=5` = 5 次投递），耗尽后 DLT。
- 初步假设 `FixedBackOff(interval, maxAttempts-1)` → 总投递 = `maxAttempts`（Spring Retry `FixedBackOff.maxAttempts` = 重试次数，含首次共 maxAttempts 次）。**IT 计数 handler 调用次数 == `maxAttempts` 后断言 DLT**，若实际为 `maxAttempts±1` 则调整 N 并记录为设计偏差。
- 新增 `orion.kafka.retry-interval-ms`（默认 0，对齐隐式 `FixedBackOff(0,9)` 无间隔；可配非零做退避）。

### 2.4 DLT topic 命名 + 失败上下文 header

- `DeadLetterPublishingRecoverer(kafkaTemplate, (record, ex) -> new TopicPartition(record.topic() + properties.getDltSuffix(), record.partition()))`。`record.topic()` = 物理名 `{topicPrefix}{logical}`，`+ dltSuffix` = `{topicPrefix}{logical}{dltSuffix}` = `buildDltTopic(logical)` ✓。
- 默认 `appendOriginalHeaders=true` + `setRetainExceptionHeader(true)` → DLT record 含原 payload（默认原 value 透传）+ `dlt-original-topic/partition/offset` + `dlt-exception-fqcn/message`（验收③）。

### 2.5 `KafkaAdmin` + topic 自动创建（`autoCreate` 门控）

- **KafkaAdmin bean**：`@ConditionalOnProperty(orion.kafka.topic.auto-create=true)` + `@ConditionalOnMissingBean(KafkaAdmin.class)`，bootstrap 解析镜像 consumer factory（`orion.kafka.bootstrap-servers` 覆盖 → 否则 `spring.kafka.*` 经 `KafkaProperties.buildAdminProperties`）。生产 Boot `KafkaAutoConfiguration` 已提供 `KafkaAdmin` → Orion 的 `@ConditionalOnMissingBean` 跳过（Boot 的建 topic）；K4 IT（不引 Boot KafkaAutoConfig）→ Orion 的生效。
- **`KafkaTopicProvisioner`**（`SmartInitializingSingleton`）：`autoCreate=true` 时按 `topicProvider.getTopics()` 构造业务 `NewTopic` + DLT `NewTopic`（`partitions`/`replicationFactor` 取 properties），调 `kafkaAdmin.createOrModifyTopics(...)`。`autoCreate=false` 时 no-op（验收⑤）。
  - 取「程序化 `createOrModifyTopics`」而非「动态注册 `NewTopic` bean」：可单测断言 NewTopic 列表，不依赖 `BeanDefinitionRegistryPostProcessor`。

### 2.6 bootstrap 一致性（设计偏差登记项）

- publisher（Boot `KafkaTemplate`）/ DLT recoverer（同 `KafkaTemplate`）/ KafkaAdmin（Boot 的）读 `spring.kafka.bootstrap-servers`；consumer factory 读 `orion.kafka.bootstrap-servers || spring.kafka.*`（K3 既有）。
- 规范配置：`spring.kafka.bootstrap-servers` 为权威 broker 地址（publisher + admin + DLT + consumer 回退一致）；`orion.kafka.bootstrap-servers` 为可选 consumer-only 覆盖。K4 IT 设 `spring.kafka.bootstrap-servers`。若用户设 `orion.kafka.bootstrap-servers` ≠ `spring.kafka.*`，DLT/admin 走 spring.kafka 侧——记为已知限制（非 K4 引入，K3 既有 consumer-only 覆盖口径），acceptance「设计偏差记录」登记。

## 3. 影响文件

**生产代码**（`orion-event-bus-kafka`）：
- 改 `config/KafkaConsumerAutoConfig.java`：+ error handler bean + `KafkaAdmin` bean + `KafkaTopicProvisioner` 装配；registrar 注入 `ObjectProvider<CommonErrorHandler>`。
- 改 `config/KafkaConsumerEndpointRegistrar.java`：开 seam——构造器接 `CommonErrorHandler`（可空），`createContainer` 后 `setCommonErrorHandler`。
- 改 `config/properties/KafkaEventBusProperties.java`：+ `retryIntervalMs`（默认 0）字段 + Javadoc。
- 新 `config/KafkaTopicProvisioner.java`：`SmartInitializingSingleton`，`autoCreate=true` 时建业务 + DLT topic。

**测试**（`orion-event-bus-kafka` 单测/切片）：
- 新 `config/KafkaErrorHandlerConfigurationTest.java`（ApplicationContextRunner 切片）：error handler 在 `KafkaTemplate` 在场时装配为 `DefaultErrorHandler`+DLT recoverer+`FixedBackOff(maxAttempts)`+`commitRecovered=true`；缺席时无 bean。
- 新 `config/KafkaTopicProvisionerTest.java`：`autoCreate=true` 构造正确业务+DLT `NewTopic` 列表（partitions/replicationFactor）；`false` no-op。
- 改 `config/KafkaConsumerEndpointRegistrarTest.java`：+ error handler 挂载/缺席两态用例。

**IT**（`orion-integration-test`，Testcontainers 真 broker，禁 mock）：
- 新 `it/kafka/KafkaDltRecoveryIT.java`：建模 `KafkaConsumerManualAckIT`，+ 显式 `@Bean KafkaTemplate<String,String>`（`DefaultKafkaProducerFactory` + StringSerializer）+ `spring.kafka.bootstrap-servers`。

**文档**：
- 新 `acceptance/2.1-k4-kafka-dlt-recovery.md`（套 skill §6 模板，映射验收①-⑥ + TDD 证据 + 设计偏差）。
- 改 `acceptance/README.md`：+ K4 行；K3 遗留 #1 标注「已由 K4 收口」。
- 新 `docs/superpowers/specs/2026-07-11-kafka-dlt-recovery-design.md`（设计批准后落）。

**enforcer/边界**：`spring-kafka` 已在 `enforce-event-bus-kafka-deps` 白名单（`KafkaAdmin`/`NewTopic`/`DefaultErrorHandler`/`DeadLetterPublishingRecoverer` 均 spring-kafka 或其传递 kafka-clients，`searchTransitive=false` 不阻）；`InfrastructureSplitBoundaryTest` 既有 `eventBusKafkaOnlyAllowedDeps` 覆盖，预期无需改（若 K4 新增非白名单依赖才补）。

## 4. TDD 任务拆解（RED→GREEN→REFACTOR，逐验收项）

> 基线：JDK 21（`JAVA_HOME` 指 sdkman 21.0.9-amzn，shell 默认 17 会失败）。全程 Testcontainers 真 broker，禁 mock Kafka。

- **Task 1 · properties + registrar seam（单测 RED→GREEN）**
  - `KafkaEventBusProperties` 增 `retryIntervalMs`；registrar 开 `CommonErrorHandler` seam。
  - RED：`KafkaConsumerEndpointRegistrarTest` + error-handler 挂载用例失败；GREEN：实现 seam。
- **Task 2 · error handler 切片装配（RED→GREEN）**
  - RED：`KafkaErrorHandlerConfigurationTest` 断言 `DefaultErrorHandler`+DLT recoverer+`FixedBackOff`+`commitRecovered=true`，`KafkaTemplate` 缺席无 bean → 失败；GREEN：`KafkaConsumerAutoConfig` 落 error handler bean。
- **Task 3 · topic provisioner（单测 RED→GREEN）**
  - RED：`KafkaTopicProvisionerTest`（autoCreate true/false 两态）失败；GREEN：实现 `KafkaTopicProvisioner` + `KafkaAdmin` bean。
- **Task 4 · DLT 恢复 IT（Testcontainers RED→GREEN）** — 验收①②③④⑥
  - RED：`KafkaDltRecoveryIT` 5 用例（持续失败→DLT / 重试内不推进重投 / DLT 保留原 payload+failure header / 正常不触发 DLT / DLT 后 offset 推进不无限重投）→ 失败；GREEN：校准 `commitRecovered`/`FixedBackOff` N 使 IT 全绿（off-by-one 在此钉死）。
- **Task 5 · autoCreate topic IT（Testcontainers RED→GREEN）** — 验收⑤
  - RED：auto-create=true 不预建 topic → 业务+DLT topic 不存在 → 消费/投 DLT 失败；auto-create=false 切片无 NewTopic 动作。GREEN：provisioner 建 topic 后 IT 绿。
- **Task 6 · 边界 + reactor + 验收**
  - `mvn -pl orion-integration-test -am -Dtest='InfrastructureSplitBoundaryTest,KafkaDltRecoveryIT,KafkaConsumerManualAckIT'`（边界 + K4 IT + K3 IT 回归不破）；全 reactor `mvn clean install -DskipTests`；写 acceptance + 更新 README 索引 + K3 遗留 #1 收口标注。

## 5. 验收标准映射（09-execution-plan-2.1.md §2.1-K4）

| 验收项 | 验证 |
| --- | --- |
| ①持续失败达上限→DLT | `KafkaDltRecoveryIT#persistentFailureSendsRecordToDltTopic` |
| ②未达上限→offset 不推进、重投 | `#withinRetryLimitOffsetNotAdvancedAndRedelivered` |
| ③DLT 保留原 payload + 失败原因 header | `#dltRecordRetainsOriginalPayloadAndFailureHeader` |
| ④正常消费不触发 DLT | `#successfulConsumptionDoesNotTriggerDlt` |
| ⑤autoCreate=false 不建 topic / =true 建业务+DLT | `KafkaTopicProvisionerTest`（false）+ `KafkaDltRecoveryIT#autoCreateTrueCreatesBusinessAndDltTopics`（true） |
| ⑥与 K3 手动 ack 协同 | `#recoveredRecordOffsetAdvancesAfterDlt`（DLT 后 offset 推进，不无限重投） |

## 6. 分支 / commit / 验收策略

- 分支：`refactor/2.1-k4-kafka-dlt-recovery`，**base = 当前 K3 分支 tip `a1d792c`**（refactor 分支链式，非 main——记忆 [[orion-refactor-branches-chained]]）。
- commit（中文 conventional）：主 `feat(2.1): K4 Kafka DLT 死信 topic + DefaultErrorHandler 重试恢复 + topic admin`；验收 `docs(2.1): 新增 K4 Kafka DLT 验收记录 + 更新索引 + K3 遗留#1 收口`。
- review followup 按需在原分支续 commit + acceptance append（skill Step 5）。
- 收口 K3「已知遗留 #1」；K3 #2/#3 留 K6；跨任务 #10-#13 不动（K6/redis 触发）。

## 7. 风险 / 验证点

- **`commitRecovered` + MANUAL_IMMEDIATE 交互**：IT 权威验证。若 DLT 条数增长（无限重投）→ 调整（备选：error handler 显式 ack recovered record，或评估 ack 模式）。
- **`FixedBackOff` off-by-one**：IT 计数钉死，记设计偏差。
- **K3 IT 回归**：`@ConditionalOnBean(KafkaTemplate)` 保证 K3 IT（无 KafkaTemplate）行为不变，Task 6 显式跑 `KafkaConsumerManualAckIT` 确认。
- **bootstrap 一致性**：IT 设 `spring.kafka.bootstrap-servers`；限制登记 acceptance。
