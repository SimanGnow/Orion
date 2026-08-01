# P0-7 Redis Stream 手动 ACK + PEL 恢复 + DLQ 闭环

> 分支：`refactor/p0-7-redis-stream-ack-recovery` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-7
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §4
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) 3.1

## 任务摘要

把 Redis Stream 消费链路从「`receiveAutoAck` 一收即 ACK」改造成「手动 ACK + PEL 恢复 + DLQ 兜底」可靠性闭环。
对齐 Redis Streams PEL（Pending Entries List）模型：普通 `receive` 不会自动重投 PEL 旧消息，必须通过 `XPENDING + XCLAIM` 显式抢回。

## 实现摘要

主 commit：`d452b71 feat(redis): P0-7 Redis Stream 手动 ACK + PEL 恢复 + DLQ 闭环`
review followup commit：`9a18baa fix(redis): P0-7 review followup — typed handler 派发、DLQ 顺序、共享 properties、fidelity IT`
review followup #2 commit：`545bbd8 fix(redis): P0-7 review followup #2 — unresolved type 不 ACK / DLQ 计数修正 / 文件末尾空行`
review followup #3 commit：`2e29cf7 fix(redis): P0-7 保留反序列化异常消息到 PEL`

### 1. 手动 ACK（替代 receiveAutoAck）

| 文件 | 变更 |
| --- | --- |
| `RedisStreamConsumerAutoConfig.java` | `receiveAutoAck` → `receive` |
| `RedisStreamListener.java` | 业务 consume 成功才 XACK；业务异常、typed payload 缺失、反序列化过程异常均不 ACK，保留 PEL 交由 recovery / DLQ 兜底 |

### 2. Gson 接口反序列化修复

**根因**：`GsonKit.fromJson(value, IntegrationEventData.class)` 抛 `JsonIOException: Interfaces can't be instantiated` —— Gson 不支持反序列化到接口。生产代码长期带此隐患（每条消息都会失败，本次手动 ACK 改造把这个问题暴露出来）。

**修复**：新增 `orion-core/event/integration/ReceivedIntegrationEventData` concrete 类，listener / scheduler 用它做反序列化目标。保留 `eventId / timestamp / topic` 元数据；review followup 后通过 `IntegrationEventTypeResolver` 将 payload 反序列化为 typed `IntegrationEvent`，供默认 `IntegrationEventHandlerInvoker` 派发。

### 3. RedisStreamPendingRecoveryScheduler（新增）

- `@Scheduled` 周期扫描所有 topic 的 PEL（`fixedDelayString = orion.redis.stream.recovery.scan-interval-ms`，默认 30s）
- 受 `orion.redis.stream.recovery.enabled` 控制，默认开启
- 通过 `XPENDING` 列出每条 entry 的 `idleTime / deliveryCount`
- 三态判定：
  - `idle < minIdleTime` → 跳过（避免与活跃 consumer 抢消息）
  - `deliveryCount ≥ maxDeliveryCount` → 转 DLQ + XACK
  - 其他 → `XCLAIM` 接管 + 重投 → 成功才 XACK，失败留 PEL 等下一轮
- 暴露 `runOnce()` 公共方法供 IT 主动触发验证

### 4. DeadLetterPublisher（新增）

- `sendToDlq(originalStream, group, recordId, payload)`：`XADD` 到 `{streamKey}.dlq` + `XACK` 原 entry，终止重试循环
- 业务侧可对 DLQ stream 起独立 listener 做人工干预 / 持久化 / 告警

### 5. RedisStreamProperties 扩展

| 字段 | 默认值 | 说明 |
| --- | --- | --- |
| `maxDeliveryCount` | `5` | 投递次数上限；超过则转 DLQ |
| `dlqSuffix` | `.dlq` | DLQ stream 后缀 |
| `recovery.enabled` | `true` | 启用 PEL 恢复调度 |
| `recovery.scanIntervalMs` | `30_000` | 扫描周期 30s |
| `recovery.minIdleTimeMs` | `60_000` | 仅恢复 idle 超过该时长的 entry |
| `recovery.batchSize` | `100` | 每轮最多接管的 entry 数 |

### 6. AutoConfig 注册

- `OrionRedisAutoConfig` 加 `@EnableScheduling`
- 注册 `DeadLetterPublisher`（无条件）+ `RedisStreamPendingRecoveryScheduler`（`@ConditionalOnProperty + @ConditionalOnBean({TopicProvider, Consumer})`）
- `RedisStreamListener` Bean 装配新参数 (`StringRedisTemplate + properties`)

## 验收清单（来自 09-execution-plan.md §P0-7）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| 业务消费成功 → XPENDING 计数为 0；DLQ 长度 0 | ✅ | `successfulConsumeAcksAndClearsPel` |
| 业务消费抛异常 → 消息保留 PEL；recovery 在 `min-idle-time-ms` 后 XCLAIM 接管并重投 | ✅ | `failedConsumeKeepsEntryInPel` + `recoveryRedispatchesIdleEntriesUntilSuccess`（fail → wait → recovery → 切换 success → 再 recovery → PEL 清空） |
| `deliveryCount ≥ maxDeliveryCount` → DLQ；原 stream PEL 清空 | ✅ | `deliveryCountExceededTransfersToDlq`（实测 5 轮内进 DLQ） |
| Consumer 崩溃 → 重启后 `min-idle-time-ms + scan-interval-ms` 内自动接管 | ✅ | `recoveryRedispatchesIdleEntriesUntilSuccess` 等价模拟（崩溃 ≡ consumer fail 时 PEL 残留，recovery 同样路径接管） |
| `recovery.enabled=false` → 不自动接管 | ✅ | `disabledRecoveryDoesNotTouchPendingEntries`（runOnce 返回 0，PEL 仍 1 条） |

补充测试：
- `recoverySkipsEntriesYoungerThanMinIdleTime` —— idle 未到阈值跳过
- `invalidJsonPayloadKeepsPelUntilRecoveryRoutesToDlq` —— 坏 JSON 保留 PEL，交由 recovery / DLQ 兜底
- `malformedEnvelopeThatThrowsDuringDeserializeKeepsPel` —— envelope 字段类型异常导致反序列化过程抛错时，也不 ACK 丢弃

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `RedisStreamRecoveryIT`（新增） | Redis Testcontainers 7.2 | 8 | ✅ |
| `RedisStreamFidelityIT`（新增） | Redis Testcontainers 7.2 + Spring Boot container | 2 | ✅ |
| 历史 P0-1 / P0-3 / P0-4 / P0-5 / P0-6 IT | MySQL+Redis Testcontainers | 28 | ✅ 持续通过 |
| H2 单测 | H2 | 49 | ✅ 持续通过 |
| **合计** | | **87** | ✅ |

`orion-redis` 模块原有 4 个 unit test 类：
- `RedisStreamConsumerAutoConfigTest` — 10 测试全绿
- `OrionRedisAutoConfigTest` — **5 测试预存在失败**（依赖本地 Redis on localhost:6379；CI 无该环境）
- `RedisEventBusTest` — **1 测试预存在失败**（`testPublish_shouldPublishEventSuccessfully` 触发 Gson 接口反序列化 bug；与本任务发现的是同一问题，但测试断言 `assertThat(deserializedEvent).isNotNull()` 直接抛异常）

P0-7 没有引入这些失败，记入跨任务通用遗留（详见已知遗留 #1 / #2）。

## P1 / P2 review followup 修复对照

### P1 默认消费链路 ACK 但 handler 不执行（最严重）

**根因**：原 `ReceivedIntegrationEventData.getPayload()` 永远返回 null；默认 `IntegrationEventHandlerInvoker.consume()` 看到 null payload 只 WARN 后 return；listener 随后 XACK → 消息从 PEL 清掉，但业务 handler 没执行 = 静默丢失业务事件。

**修复**：
- 新增 `IntegrationEventTypeResolver` 接口（orion-core）：`Class<? extends IntegrationEvent> resolveType(String topic)`
- `TopicRegistry` 同时实现 `TopicProvider + TypeResolver`，扫描包时建 `topic→class` 映射
- 新增 `IntegrationEventDeserializer` 工具：解析 JSON 树 → 提取 `payload.topic` → 通过 resolver 查 typed class → 反序列化 payload 到 typed IntegrationEvent
- `ReceivedIntegrationEventData` 加 mutable `payload` 字段（可被 deserializer 注入 typed event）
- `RedisStreamListener` / `RedisStreamPendingRecoveryScheduler` 注入 `TypeResolver`（`@Autowired ObjectProvider` 可选）替代直接 `GsonKit.fromJson`；payload 为 null 时 listener 明确 ERROR 日志而非静默 ACK 丢弃

### P1 DLQ 写失败仍 ACK 原消息

**根因**：原 `DeadLetterPublisher.sendToDlq` 不论 DLQ XADD 成功与否都执行原 stream XACK → 极端情况「消息既不在 PEL 又不在 DLQ」的丢失场景。

**修复**：
- DLQ XADD 失败 → 返回 null，**不 ACK**，原消息保留 PEL 等下一轮 recovery 重试
- DLQ XADD 成功 → 安全 XACK 原 entry；XACK 极小概率失败仅 ERROR 不抛（业务侧 DLQ 消费需带幂等）

### P2 RedisEventBus 硬编码 stream key 前缀

**根因**：`RedisEventBus.STREAM_KEY_PREFIX = "event:stream:"` 硬编码；与消费端 `properties.buildStreamKey(topic)` 解耦 → 业务方自定义 `orion.redis.stream.stream-key-prefix` 时 publisher 写到默认 key、consumer 监听自定义 key，导致收不到消息。

**修复**：`RedisEventBus` 注入 `RedisStreamProperties`，使用 `properties.buildStreamKey(topic)`；与 consumer / recovery 共享命名规则。

### P2 fidelity IT 覆盖真容器 + 真 handler

**根因**：原 `RedisStreamRecoveryIT` 不启动 `StreamMessageListenerContainer`，手工 XREADGROUP + 调用 listener；测试 consumer 也只计数，不验证 typed payload + handler 调用 → 未覆盖默认 `IntegrationEventHandlerInvoker` 真实处理路径。

**修复**：新增 `RedisStreamFidelityIT`（`orion-integration-test/redis/`）：
- `@SpringBootTest` + `@Container Redis` + `@ImportAutoConfiguration({RedisAutoConfiguration, OrionRedisAutoConfig})` 真实启动 `StreamMessageListenerContainer`
- 真实 `IntegrationEventHandlerInvoker` consumer + in-memory `ReceivedEventRepository`
- `FidelityEvent` (`@Subscribe(TOPIC)` IntegrationEvent 子类) + `FidelityHandler` 注册到 invoker
- 两个测试：
  - `publishViaBusInvokesTypedHandlerWithRealContainer`：publish → 真 container 自动消费 → typed handler 调用，payload 非 null
  - `handlerFailureLeavesPelAndRecoverySchedulerRedispatches`：handler 失败 → PEL 保留 → 切成功 + scheduler.runOnce() → typed handler 再次被调用

### 配套底层修复

- `RedisStreamConsumerAutoConfig` 移除 `@ConditionalOnBean({TopicProvider, Listener})` —— 同 AutoConfig 内不可靠（与 P0-4 CompensationStartupRecovery 同样的 Spring 限制），改由构造注入 fail-fast
- `OrionRedisAutoConfig` 的 `redisDistributedLock` 加 `@ConditionalOnBean(RedissonClient.class)`，让无 Redisson 的测试场景能跳过 lock bean
- `RedisEventBusTest` 同步更新（新构造）

### review followup #2 修复

| 反馈 | 修复 |
| --- | --- |
| P1 manual topics 配置场景：unresolved type → 静默 ACK 丢弃合法事件 | listener 改为「payload=null 时 ERROR + 不 ACK，保留 PEL」，重投仍 unresolved → deliveryCount 累计 → DLQ；运维可在 DLQ 看到类型解析失败的真实事件。同步把「坏 JSON ACK 丢弃」改为「保留 PEL → DLQ」，统一行为 |
| P3 DLQ 写失败时仍 `processed++`，runOnce 误报已处理 | `recoverTopic` 仅在 `sendToDlq` 返回非 null（已 ACK 原 entry）时计入 processed；DLQ 写失败保留 PEL 等下一轮 |
| P3 `TopicRegistry.java` 文件末尾多余空行 | 删除，git diff --check 通过 |

### review followup #3 修复

| 反馈 | 修复 |
| --- | --- |
| P2 `IntegrationEventDeserializer.deserialize` 抛异常时 listener catch 分支仍 ACK 丢弃 | listener catch 分支改为 ERROR + 不 ACK，保留 PEL，让 recovery 按 deliveryCount 兜底转 DLQ；新增 `malformedEnvelopeThatThrowsDuringDeserializeKeepsPel` 覆盖 `eventId` 字段类型异常场景 |

## 已知遗留

1. **`orion-redis` 模块部分 unit test 依赖本地 Redis**
   - `OrionRedisAutoConfigTest` 用 `ApplicationContextRunner` 自动接入 `RedissonAutoConfigurationV2`，后者会尝试连接 `localhost:6379`，无 Redis 时整个上下文起不来
   - 与 `orion-jpa` 的 `OrionJpaAutoConfigTest` 模式类似
   - **触发清理**：P0-9 故障注入套件统一治理 unit test 对本地服务的依赖（改 Testcontainers 或 Mock）

2. **`RedisEventBusTest#testPublish_shouldPublishEventSuccessfully` 触发 Gson 接口反序列化 bug**
   - 本任务通过 `ReceivedIntegrationEventData` 在 listener / scheduler 路径修复了生产代码受影响的部分；该测试断言用法独立，仍直接调 `GsonKit.fromJson(json, IntegrationEventData.class)` 抛异常
   - **触发清理**：单独修该测试，改为 `GsonKit.fromJson(json, ReceivedIntegrationEventData.class)`

3. ~~**`ReceivedIntegrationEventData.getPayload()` 永远返回 null**~~ — **P1 review followup 已修复**
   - 通过 `IntegrationEventTypeResolver` + `IntegrationEventDeserializer` 实现 topic→typed payload 反序列化
   - 业务侧需在 `TopicRegistry` 通过包扫描注册 IntegrationEvent 子类（或手动 `registerTopicClass`），否则 listener 拿到 null payload → ERROR 日志 + 不 ACK，最终由 recovery 转 DLQ
   - 未来 P2 可考虑给 `IntegrationEventData` 注册 RuntimeTypeAdapterFactory 实现更通用的 typed payload deserialization

4. **Recovery scheduler `@Scheduled` 周期默认 30s，IT 用 `runOnce()` 主动触发**
   - 真实生产环境第一次 scan 在应用启动后 30s 才发生
   - 与 P0-4 启动期补偿模式不同；如需「应用启动后立刻 scan」可加 `initialDelayString` 设短
   - **保持现状**

5. **kill -9 场景测试用「consumer fail + recovery 接管」等价模拟**
   - 真实 Consumer 进程崩溃需要分布式测试基础设施
   - 数据库 / Redis 可观察行为完全一致（PEL 保留 → XCLAIM 接管）
   - 更严格的进程级验证待 P0-9 故障注入套件

6. **Mockito self-attaching agent / `.idea`/`graphify-out` / OrionJpaAutoConfigTest** — 见 [README.md](../README.md) §跨任务通用遗留

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「新建 `orion-redis/src/test/.../RedisStreamPendingRecoveryTest.java`（mock RedisTemplate）」 | 改用 `orion-integration-test/com/orion/it/redis/RedisStreamRecoveryIT.java`（真 Redis + Testcontainers） | mock RedisTemplate 对复杂 Stream API 行为（PEL 状态机、XCLAIM 副作用）会非常脆弱；用真 Redis 更可靠且与既有 IT 模式一致 |
| 「`acknowledge(messageId)` 调用，仅在业务返回成功后执行」 | 同步执行；并补充：typed payload 缺失 / 解析异常不 ACK，保留 PEL 由 recovery / DLQ 兜底 | 避免 manual topics、字段类型异常等坏数据或配置错误被静默吞掉；DLQ 提供可观测与人工处理入口 |
| 计划未明确说 `ReceivedIntegrationEventData` | 本任务新增此类 | Gson 接口反序列化是生产代码隐藏 bug；P0-7 手动 ACK 改造把它暴露，必须修否则所有消息会被「解析失败」ACK 丢弃，整个 P0-7 闭环失效 |

## Refs

- 主 commit：`d452b71`
- review followup commit：`9a18baa`
- review followup #2 commit：`545bbd8`
- review followup #3 commit：`2e29cf7`
- 触发的下游任务：
  - P0-9 故障注入套件可复用 `RedisStreamRecoveryIT` + `RedisStreamFidelityIT` 的 fail / recover / DLQ 验证模式
  - P1-6（Redis 拆分为 event-bus-redis + lock-redis）时本套 IT 可平迁
  - P2 事件元数据：考虑给 `IntegrationEventData` 注册 RuntimeTypeAdapterFactory 实现 typed payload deserialization（替代当前依赖 `TopicRegistry` 包扫描）
