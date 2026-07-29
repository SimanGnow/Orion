# 2.1-C6a 设计：CQRS 投影 Fidelity IT + 5x 门禁（实现前置）

> 状态：**✅ 全文已批准**（2026-07-25 决策人「批准」；r2 + S-P1-redis 传播闭合）· 落点方案 A 已批  
> 驱动：[`09-execution-plan-2.1-cqrs.md`](../../../document/project-refactor-plan/09-execution-plan-2.1-cqrs.md) §3 C6a/C6b · ADR-0006 §2.5–§2.11  
> 前置：C2–C5 ✅ · 先例：K6 Fidelity design  
> **C6a 产物 = 本文 only**；编码与 5x 执行归 **C6b**。  
> **r2**：冻结唯一测试类 + 精确 5x 命令；mutation≠业务 RED；S5 真 Kafka 未 ACK 重投状态机；TestApp AutoConfig 白名单；Kafka-only 回写计划 + Redis → **2.1-C6c**。

## 1. Context

C1–C5 已落地投影能力与分散 IT，缺少经**生产自动装配**的双通道 Fidelity 收口套件、冻结场景/过程口径、以及固定 5x 命令。C6a 冻结方案；C6b 按表执行（过程见 §4.1）。

## 2. Goals / Non-Goals

### Goals

| ID | 目标 |
| --- | --- |
| G1 | 双通道真容器 Fidelity：同步 MySQL + 异步 Kafka/MySQL（+ Mongo 异构场景） |
| G2 | 生产装配：invoker / checkpoint store / registrar **必须来自 C5 AutoConfig**；Kafka consumer 显式生产装配 |
| G3 | 场景 S1–S10 冻结（§4） |
| G4 | 过程口径冻结（§4.1）：能力缺失 RED vs 事后回归 / characterization |
| G5 | **唯一** 5x 命令与测试类拓扑（§3 D6）——实现期**零**改类表 |
| G6 | 无 TBD |

### Non-Goals

- 独立 `starter-projection`  
- **C6b 门禁内** Redis Stream 异步投影 Fidelity（→ **2.1-C6c**）  
- Event store / rebuild 实现  
- 删除既有切片 IT（保留回归；不计入 CMD-FIDELITY）  
- 5x 性能数值硬线  

## 3. Decisions

### D1 · 测试落点与类拓扑（**唯一**，禁止拆类 / 通配符 / 实现期微调）

| 项 | **冻结** |
| --- | --- |
| 包 | `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/` |
| **唯一**测试类 | **`com.orion.it.cqrs.fidelity.ProjectionFidelityIT`**（单 top-level class） |
| 场景组织 | S1–S10 均为该类的 `@Test` 方法（或同文件 private 辅助）；**禁止**再拆 `*SyncIT` / `*MongoIT` / package 通配 `-Dtest=…fidelity.*` |
| 包隔离 | 与 `com.orion.it.projection`、`com.orion.it.cqrs.c4` 并列；Fidelity 内 `@QueryHandler` 仅放 `com.orion.it.cqrs.fidelity` 子命名空间（本类嵌套或同包仅本 IT 使用），避免污染其它 AutoConfig IT |
| Resume 既有 | `AsyncProjectionCheckpointResumeIT`（starter-kafka）**保留为参考**；S7 断言**必须出现在** `ProjectionFidelityIT` 输出中，不得「仅引用旧 IT 通过」交差 |

### D1.1 · TestApp AutoConfig 白名单（P2 冻结）

`ProjectionFidelityIT.TestApp` **固定**如下（实现期不得增删「是否加载」裁决；仅允许修复编译/排序所必需的 after 字符串）。

**必须经生产 AutoConfig 发现（禁止同名 `@Bean` 手写替身）**：

| Bean | 来源 |
| --- | --- |
| `IntegrationEventHandlerInvoker` | `OrionJpaStarterAutoConfig`（C5 / starter-jpa） |
| `ProjectionCheckpointStore`（默认 JPA） | `OrionProjectionJpaAutoConfig`（classpath 含 `orion-projection-jpa`） |
| `AsyncProjectionRegistrar` | `OrionProjectionAutoConfig`（条件：Consumer + **Invoker** + Store） |
| `ReceivedEventRepository` 等 JPA 链 | starter-jpa / orion-jpa 生产装配 |

**Kafka 消费翼（显式 `ImportAutoConfiguration`，与 C3b Ordering/Mongo IT 同型）**：

| 配置 | 角色 |
| --- | --- |
| `KafkaConsumerAutoConfig` | 生产消费容器 + listener → invoker |
| `KafkaTopicAdminAutoConfig`（若需建 topic） | 仅 topic 管理；**无** consumer 门控依赖 |

**禁止加载（双 broker / 发布侧守卫）**：

| 配置 | 原因 |
| --- | --- |
| `OrionEventBusKafkaAutoConfig` | classpath 含 redis 时双 broker 守卫炸；Fidelity 用 **独立 KafkaProducer** 投递，不经 KafkaEventBus 发布 AutoConfig |
| `OrionEventBusRedisAutoConfig` | 双 broker |
| `RedisStreamConsumerAutoConfig` | 非本门禁；且触发 redis 消费链 |
| `RedissonAutoConfigurationV2` | 非本门禁 |

**同步腿**：`InTransactionProjectionDispatcher` / `DomainProjectionRegistrar` 经 starter-core / starter-jpa 生产链；命令服务 `@Transactional` 写聚合 + `collectFrom`。

**属性**：`orion.projection.enabled=true`（默认即可）；`orion.event.consumer-id` 固定 Fidelity 专用 id。

### D2 · 容器

| 资源 | 用途 | 禁止 |
| --- | --- | --- |
| MySQL 8.x TC | 写/读模型 JPA、`received_event`、`projection_checkpoint` | H2 代事务/UK |
| Kafka TC | 异步集成事件 | mock broker |
| Mongo 7 TC | S5 异构读 | mock 冒充 upsert 主证据 |

### D3 · 异步生产链路（语义）

```
Kafka ConsumerRecord
  → KafkaIntegrationEventListener
  → deserialize → IntegrationEventHandlerInvoker.consume（@Transactional）
  → received_event
  → ProjectionIntegrationEventDataHandler
  → Projection#on + checkpoint
  → 仅 consume 成功后 acknowledgment.acknowledge()   // 见 listener L40-41
```

失败：consume 抛异常 → **不 ACK** → 容器重试 / 同 partition 同 offset 重投。

### D4 · Broker 范围 + Redis 归属

| 通道 | 范围 |
| --- | --- |
| 同步 | LOCAL + MySQL |
| 异步主路径 | **Kafka only**（本 design / C6b 门禁） |
| 异构读 | Mongo（S5） |
| **Redis Stream 异步投影 Fidelity** | **不在 C6b**；登记后续任务 **`2.1-C6c` Redis Stream 异步投影 Fidelity**（见 §8 + 执行计划回写） |

执行计划 §3 C6b 原文「Kafka/Redis 承载异步」→ **以本 design 为准收窄**：C6b 异步 = Kafka；Redis = C6c。

### D5 · checkpoint / broker（S7）

1. 恢复第一权威 = Kafka group offset  
2. checkpoint = 投影进度，不替代 broker  
3. 停→投 backlog→续；显式 p0/p1；shard/offset 精确；波①不重投影  

### D6 · 5x 与回归命令（**冻结，禁止实现期改类表**）

**测试类拓扑**：仅 `ProjectionFidelityIT` 一类承载 S1–S10（方法级）。

#### CMD-FIDELITY（5× 零 flaky 专用，每轮必须相同）

```bash
mvn -pl orion-integration-test -am test \
  -Dtest=com.orion.it.cqrs.fidelity.ProjectionFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false
```

- 连续 **5** 轮，每轮 `Failures: 0, Errors: 0`  
- 记录：每轮 `Tests run: N`（N 在 C6b 首绿后写入 acceptance，**5x 期间 N 不得变**）  
- JDK 21  

#### CMD-GATE（单次全绿门禁 = Fidelity + P0-9 + P2-9 + GA 回归集合）

计划 C6b ⑦：Fidelity + P0-9 + P2-9 + GA。**精确类表如下（逗号分隔，顺序无关，禁止增减）**：

```bash
mvn -pl orion-integration-test -am test \
  -Dtest=com.orion.it.cqrs.fidelity.ProjectionFidelityIT,OutboxConcurrencyIT,OutboxLeaseRecoveryIT,OutboxStateMachineIT,RedisStreamRecoveryIT,EventUpgradeIT,RedisReplayIdempotencyIT,ReceivedEventIdempotencyTransactionIT,HistoricalEventDeserializationIT,PackageCycleTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

| 集合 | 类 |
| --- | --- |
| Fidelity | `ProjectionFidelityIT` |
| P0-9 核心 | `OutboxConcurrencyIT`, `OutboxLeaseRecoveryIT`, `OutboxStateMachineIT`, `RedisStreamRecoveryIT` |
| P2-9 核心 | `EventUpgradeIT`, `RedisReplayIdempotencyIT`（+ 并发已在 OutboxConcurrencyIT） |
| 幂等/事务加固 | `ReceivedEventIdempotencyTransactionIT` |
| GA 兼容 | `HistoricalEventDeserializationIT`, `PackageCycleTest` |

C6b 验收须同时：**CMD-GATE 单次全绿** + **CMD-FIDELITY ×5 零 flaky**。

## 4. 场景清单（冻结）

### 4.1 过程口径（Standards）

| 类型 | 定义 | C6b 用法 |
| --- | --- | --- |
| **业务 RED** | 能力**尚未实现**时写断言 → 失败原因为缺行为 | 仅针对 Fidelity **新**接线/新断言路径 |
| **事后回归** | 行为已在 C2–C5 存在，Fidelity 在生产装配下重断言 | S1–S3/S6–S8 等大量场景；**不得**标 RED→GREEN |
| **mutation characterization** | 实现已 GREEN 后故意改断言/接线证敏感性 | **不是**业务 RED；若用作过程证据须**一次性流程豁免** |

**C6b 默认过程**：以**事后回归**为主（复用 C2–C5 能力 + 生产装配收口）。  
**请求决策人（可与 C6b 开工一并批）**：

> 批准 C6b ProjectionFidelityIT 对 C2–C5 既有能力采用一次性「事后回归」流程豁免；mutation characterization 不得记为业务 RED。

新增能力（若有）仍须业务 RED→GREEN。

### 4.2 场景表

| # | 场景 | GREEN 观察（生产装配） | 过程默认 |
| --- | --- | --- | --- |
| **S1** | IN_TRANSACTION 成功 → QueryHandler 立即读回 | 命令后 `mediator.send(Query)` 命中；写模型=1 | 事后回归 |
| **S2** | IN_TRANSACTION 投影失败无脏写 | 异常；写/读模型=0；投影调用计数=1 | 事后回归 |
| **S3** | AFTER_COMMIT 成功读回 + boom 写模型存活 | boom：写=1 读=0 **throw 计数=1**；成功：Query 命中 | 事后回归 |
| **S4** | Kafka → 投影 → JPA 读模型 → QueryHandler | 真 produce→listener→**生产 invoker**→读模型；checkpoint 行 | 事后回归（装配收口） |
| **S5** | Mongo 最终一致 + **真 Kafka 同 offset 重投** | 见 §4.3 状态机 | 事后回归 + 真重投路径 |
| **S6** | 幂等：同 event 投影一次 | 生产 invoker + MySQL UK；on 计数不增 | 事后回归 |
| **S7** | 停-投-续 + 多 partition | 见 D5 | 事后回归（对齐 ResumeIT） |
| **S8** | partitionKey 精确序 | `isEqualTo` + matchedCount=3 + 单 partition | 事后回归 |
| **S9** | 读侧仅 Mediator+QueryHandler | 主断言不直读仓储 | 契约 |
| **S10** | 无 rebuild | 反射/ArchUnit 无 `rebuild` | 契约 |

### 4.3 S5 状态机（**真 Kafka listener**，冻结）

对齐 `KafkaIntegrationEventListener`：`consume` 成功后才 `acknowledge`（失败不 ACK）。

| 步 | 动作 | 期望状态 |
| --- | --- | --- |
| 1 | 业务投影：`Projection#on` **Mongo upsert** by arId（可注入「首次 checkpoint 必失败」） | Mongo 可能已有 1 文档 |
| 2 | `ProjectionCheckpointStore#checkpoint` **抛错** | 异常出 `consume` |
| 3 | listener **不** `acknowledge` | Kafka offset 未提交 |
| 4 | invoker `@Transactional` **回滚** | `received_event` **不存在**；JPA checkpoint **无行** |
| 5 | 容器重投 **同一** `topic-partition-offset` 的 record（**禁止**新 event id / 手工二次 `invoker.consume` 作为主证据） | broker 重投语义 |
| 6 | 第二次：checkpoint 成功 + upsert | `received_event` 存在；checkpoint 1 行 position=该 offset；**Mongo count=1** 且 status 正确 |
| 7 | `IMediator.send(Query)` 经 QueryHandler / MongoQueryExecutor 读回 | 与文档一致 |

**禁止**：EventualConsistencyIT 式纯 invoker 双调用作为 Fidelity S5 主证据（可作切片）；Fidelity 必须经 listener ACK 边界。

## 5. 禁止项（硬）

| 禁止 | 原因 |
| --- | --- |
| H2 代 MySQL 事务/UK | 假语义 |
| mock broker / mock checkpoint 作 Fidelity 主证据 | 假绿 |
| 手工 `new` invoker 无 Spring 代理 | 掩盖事务 |
| 新 event id / 非同 offset 冒充重投 | 非 broker 重投 |
| subsequence 保序 | C3b |
| boom 输入 flag 当执行观测 | 须计数 |
| 拆 Fidelity 类 / 改 CMD 类表 / `fidelity.*` 通配 | 破坏 5x 冻结 |
| 将 mutation 记为业务 RED | 流程 |
| C6b 门禁内做 Redis 异步 Fidelity | → C6c |

## 6. C6b 实现顺序

1. `ProjectionFidelityIT` + TestApp（D1.1 白名单）  
2. S10 → S1–S3 → S4/S6 → S5（真重投）→ S8 → S7 → S9 审查  
3. CMD-GATE 单绿 → CMD-FIDELITY ×5 → acceptance  

## 7. C6a 验收

| # | 标准 | 证据 |
| --- | --- | --- |
| ① | design 无 TBD | D1–D6 单一类/命令；S5 状态机；TestApp 白名单 |
| ② | 场景冻结 | §4.2–4.3 |
| ③ | 禁止项 | §5 |

**批准本文后** C6a 可 ✅；未批准前禁止 C6b 生产代码。

## 8. 后续任务登记

| 任务 | 范围 |
| --- | --- |
| **2.1-C6b** | 按本文实现 Fidelity + CMD-GATE + CMD-FIDELITY×5 |
| **2.1-C6c** | Redis Stream 异步投影 Fidelity（真容器；与 Kafka 门禁拆分，避双 broker） |

## 9. Refs

- ADR-0006 §2.5–§2.11 · C5 design · K6 design  
- `KafkaIntegrationEventListener` deserialize → consume → ack  
- C3b OrderingIT：不加载 `OrionEventBusKafkaAutoConfig`  
