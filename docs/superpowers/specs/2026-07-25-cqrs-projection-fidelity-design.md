# 2.1-C6a 设计：CQRS 投影 Fidelity IT + 5x 门禁（实现前置）

> 状态：**待用户批准全文**（落点方案 A 已批 2026-07-25）  
> 驱动：[`09-execution-plan-2.1-cqrs.md`](../../../doc/project-refactor-plan/09-execution-plan-2.1-cqrs.md) §3 C6a/C6b · ADR-0006 §2.5–§2.11  
> 前置：C2–C5 ✅ · 先例：[`2026-07-14-kafka-fidelity-design.md`](./2026-07-14-kafka-fidelity-design.md)（K6）  
> 分支基线：`refactor/2.1-c5-projection-starter` tip（C5 收口后）  
> **C6a 产物 = 本文 only**；编码与 5x 执行归 **C6b**。

## 1. Context

C1–C5 已落地投影 SPI、双通道参考实现、一致性两正交轴、读侧 QueryHandler、装配 opt-in（方案 A：并入 starter-jpa + `orion-projection-jpa` classpath）。分散 IT 已覆盖多数切片（Rollback / Resume / Ordering / Mongo / AutoConfig / C4 QueryHandler），但**缺少**：

1. 经**生产自动装配**的双通道端到端 Fidelity 收口套件；  
2. 场景清单与 RED 断言的**冻结表**（实现期零裁决）；  
3. 并入 5x 零 flaky 的**固定命令与测试集**。

C6a 冻结方案；C6b 按表 TDD 执行。

## 2. Goals / Non-Goals

### Goals

| ID | 目标 |
| --- | --- |
| G1 | 双通道真容器 Fidelity：同步（MySQL）+ 异步（Kafka + MySQL [+ Mongo 异构场景]） |
| G2 | 生产装配真实性：starter-jpa + projection-jpa opt-in +（异步）Kafka consumer 链；禁止手工 `new` invoker 冒充生产事务 |
| G3 | 六场景 + rebuild 边界显式断言（见 §4） |
| G4 | 每场景 RED 断言设计可复核（C6b 先红后绿） |
| G5 | 5x 门禁命令/测试集冻结（C6b 执行） |
| G6 | 无 TBD |

### Non-Goals（C6a/C6b 均不做）

- 独立 `starter-projection`（C5 已否决）  
- Redis 聚合内保序 TC（C3b Redis N/A）  
- Event store / rebuild 实现（ADR-0006 §2.5）  
- 把既有切片 IT 全部删除（可保留为回归；Fidelity 为收口套件）  
- 5x 数值性能基线作 CI 硬线（仅零 flaky）

## 3. Decisions

### D1 · 测试落点（用户批准方案 A）

| 项 | 裁决 |
| --- | --- |
| 主套件 | `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/` |
| 主类名 | `ProjectionFidelityIT`（可拆 `ProjectionFidelitySyncIT` / `ProjectionFidelityAsyncIT` 同包，**同一 5x 命令一次跑齐**） |
| 包隔离 | 与 `com.orion.it.projection` 切片 IT、`com.orion.it.cqrs.c4` 并列；**禁止**在 `projection` 包放 `@QueryHandler` 以免 AutoConfig 扫描污染（C5 教训） |
| Kafka 双 broker | TestApp **不**加载 `OrionEventBusKafkaAutoConfig` 若与 Redis 冲突；采用 C3b 成功模式：显式 `ImportAutoConfiguration` / exclude Redis EventBus AutoConfig，**Kafka consumer 生产路径**（`KafkaConsumerAutoConfig` + starter-jpa invoker） |
| Resume 既有 | `AsyncProjectionCheckpointResumeIT`（starter-kafka）保留；Fidelity 场景④ **复验同语义**于 integration-test 生产链，或 `@Import` 共享 fixture——**不得**仅引用旧 IT 而不在 Fidelity 套件出现断言（验收须在 Fidelity 命令输出中可见） |

**不选 B/C**：避免双入口 5x 命令分裂；避免 projection-jpa 模块缺 starter 聚合真实性。

### D2 · 容器与依赖

| 资源 | 用途 | 禁止 |
| --- | --- | --- |
| MySQL 8.x TC | 写模型 / 读模型 JPA / `received_event` / `projection_checkpoint` | H2 代替幂等或事务边界 |
| Kafka TC | 异步集成事件 | mock broker / 内存 fake bus 冒充消费 |
| Mongo 7 TC | 场景②异构读（C3b 路径） | mock MongoTemplate 冒充 upsert 最终一致 |
| 生产 AutoConfig | `OrionJpaStarterAutoConfig`、`OrionProjectionJpaAutoConfig`、`OrionProjectionAutoConfig`、Kafka consumer 相关 | 手工 `new IntegrationEventHandlerInvoker` 无 `@Transactional` 代理 |

`orion.projection.enabled` 默认 true（C5）；Fidelity TestApp 显式依赖 `orion-projection-jpa`（integration-test 已有）。

### D3 · 生产装配链（异步）

固定顺序（已由 C3a/C5 验证，Fidelity 须再次端到端命中）：

```
Kafka record
  → Kafka consumer / PositionedIntegrationEventData
  → IntegrationEventHandlerInvoker（@Transactional，真实 Spring bean）
  → received_event 幂等
  → AsyncProjectionRegistrar 注册的 ProjectionIntegrationEventDataHandler
  → Projection#on + ProjectionCheckpointStore#checkpoint
```

同步：

```
命令 @Transactional
  → collectFrom → beforeCommit
  → InTransactionProjectionDispatcher（IN_TRANSACTION）
    或 AFTER_COMMIT → EventHandlerInvoker / 投影
  → IMediator + @QueryHandler 读读模型
```

### D4 · Broker 与异构存储范围

| 通道 | Broker / 存储 | 备注 |
| --- | --- | --- |
| 同步 | 进程内 + MySQL | Delivery=LOCAL |
| 异步主路径 | **Kafka** + MySQL checkpoint | 对齐 C3b 主证据 |
| 异步异构读 | **Mongo** upsert by arId | 最终一致（C3b 契约） |
| Redis Stream 异步 | **C6b 非门禁** | 记 backlog；双 broker 守卫成本高，C3b 已 N/A 保序 |

### D5 · checkpoint 与 broker 协作（场景④）

固定协作次序（ADR-0006 §2.7）：

1. **恢复第一权威** = Kafka consumer group offset  
2. **checkpoint** = 投影进度可观测 + 读模型重放判据，不替代 broker offset  
3. 停-投-续：停机窗口 backlog → 续传后仅处理未消费消息；**已 checkpoint 事件不因重投重复投影**（received_event 幂等 + 投影幂等 upsert）  
4. 多 partition：各 shard `kafka:<topic>:<p>` 独立位点，无跨分片全序假设  

Fidelity 场景④须：**显式 partition** 写入 + 断言 shard 精确 + AdminClient group offset（对齐 ResumeIT 质量，不得 ≥1 partition 假绿）。

### D6 · 5x 门禁（C6b 执行，命令冻结）

**单轮命令（固定）**：

```bash
# Fidelity 主套件
mvn -pl orion-integration-test -am test \
  -Dtest=com.orion.it.cqrs.fidelity.ProjectionFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false

# 并入回归（与计划一致：P0-9 + P2-9 相关 + 投影聚焦；精确类表 C6b 开写时从 acceptance 冻结，不得 silent 删项）
mvn -pl orion-integration-test -am test \
  -Dtest=ProjectionFidelityIT,AsyncProjectionAutoConfigIT,AsyncProjectionRegistrarTest,C4ConsistencyContractTest,InvokerSameTransactionIT,CheckpointMonotonicGuardIT \
  -Dsurefire.failIfNoSpecifiedTests=false
```

**5x**：同一 Fidelity 主命令连续 5 次，每次 `Failures: 0, Errors: 0`，记录测试总数。JDK 21 优先。

> 注：第二段「并入回归」类表可在 C6b 实现前按仓库现状微调，但须在 C6b 验收 md **首段冻结**后 5x 不得再改。

## 4. 场景清单与 RED 断言设计（冻结）

每场景 C6b：**先写失败断言跑出 RED（能力缺失或变异）→ 再实现/接线至 GREEN**。

| # | 场景 | 通道 | RED 断言设计（观察什么失败） | GREEN 观察层 |
| --- | --- | --- | --- | --- |
| **S1** | 同事务强一致成功读回 | 同步 IN_TRANSACTION | 无投影 / 投影不写 → `mediator.send(Query)` empty；或回滚后 count≠0 | 命令成功后 **立即** QueryHandler 命中读模型；写模型 count=1 |
| **S2** | 同事务投影失败无脏写 | 同步 IN_TRANSACTION | 投影 boom 后写模型或读模型仍落库 | 异常传播；写模型 count=0；读模型 count=0；投影调用计数=1 |
| **S3** | AFTER_COMMIT 最终一致 + 失败写模型存活 | 同步 AFTER_COMMIT | 投影 boom 后写模型被回滚；或未进入投影却绿 | 写模型提交后投影跑；boom：写模型=1、读模型=0、**throw 进入计数=1** |
| **S4** | 异步 Kafka → 投影 → QueryHandler（JPA 读模型） | 异步 | 无 registrar / 无 consumer → Awaitility 超时读不到 | 真 Kafka produce → invoker → 读模型经 Mediator 可见；checkpoint 行存在 |
| **S5** | 异步 Mongo 异构最终一致 | 异步 | checkpoint boom 后无 upsert 时重投 count=2；或不同 event id 假重投 | 同 payload+position 重投；received_event + 真 checkpoint + Mongo count=1 |
| **S6** | 幂等：同 `(consumer_id,event_id)` 仅投影一次 | 异步 | 手工 new invoker 或 fake repo 假绿 | **真实** `@Transactional` invoker bean + MySQL UK；二次投递 Projection.on 计数不增；exists 预检干净提交 |
| **S7** | 停-投-续 + 多 partition | 异步 | 停→续→投 假序；partition≥1 假绿 | 严格停→投 backlog→续；p0/p1 各 1；波①不重投影；shard/offset 精确 |
| **S8** | partitionKey 聚合内有序 | 异步 | subsequence 假绿 | 同 arId 精确序 `isEqualTo`；matchedCount=3；单 partition |
| **S9** | 读侧不绕过 QueryHandler | 双通道 | 测试只 assert repository 不经 Mediator | 主断言一律 `IMediator.send(Query)`；禁止测例主路径直读仓储代替 Query |
| **S10** | 不做 rebuild | 契约 | SPI 出现 `rebuild` 方法 | ArchUnit/反射：`Projection*` 无 `rebuild`；可选 classpath 扫描 |

**映射计划 C6b 六项**：S1–S2≈①；S4–S5≈②；S6≈③；S7≈④；S8≈⑤；S9≈⑥；S10≈rebuild 边界。S3 补齐 C4 行为差。

### 已有切片与 Fidelity 关系

| 既有 IT | 关系 |
| --- | --- |
| `ProjectionRollbackIT` / C4 `ConsistencyQueryHandlerIT` | 语义输入；Fidelity S1–S3 **生产装配下重做**，不得只引用通过 |
| `AsyncProjectionCheckpointResumeIT` | S7 质量基线；Fidelity 须同级断言 |
| `AsyncProjectionOrderingIT` | S8 可迁入 fidelity 包或 Fidelity 内嵌同等断言 |
| `AsyncProjectionMongoEventualConsistencyIT` | S5 语义；Fidelity 走 Kafka 生产入口优先 |
| `InvokerSameTransactionIT` | 异步 JPA 三写；S4/S6 互补 |

## 5. 禁止项（硬）

| 禁止 | 原因 |
| --- | --- |
| H2 验证 `received_event` UK / 事务回滚 | 与生产 MySQL 语义不一致 |
| mock Kafka / mock `ProjectionCheckpointStore` 作为 Fidelity 主证据 | 假绿 |
| 手工 `new IntegrationEventHandlerInvoker` 无 Spring 事务代理 | 掩盖 rollback-only / 幂等 |
| 新 event id 冒充 broker 重投 | 非重投语义（C3b Sp-P1-tx） |
| `containsSubsequence` 代替精确序 | C3b Sp-P2-assert |
| boom 输入 flag 作「已执行」观测 | 须 invocation/throw 计数 |
| 实现期再选模块落点 / Redis 是否必测 | 已冻结 D1/D4 |

## 6. C6b 实现顺序（建议，非 C6a 编码）

1. 脚手架 `com.orion.it.cqrs.fidelity` + TestApp（生产 AutoConfig + TC）  
2. S10 契约（最快 RED）  
3. S1–S3 同步  
4. S4、S6 异步 JPA  
5. S5 Mongo  
6. S8 保序、S7 续传  
7. S9 全局审查（Mediator only）  
8. 5x + 并入回归 + acceptance  

## 7. 验收（C6a 任务本身）

| # | 标准 | 证据 |
| --- | --- | --- |
| ① | design 无 TBD、单一方案 | 本文 D1–D6 + §4 表 |
| ② | 双通道场景清单冻结 | §4 S1–S10 |
| ③ | 禁止项明确 | §5 |

**用户批准本文后** C6a 可 ✅；**禁止**在未批准本文前开 C6b 生产代码。

## 8. 风险与缓解

| 风险 | 缓解 |
| --- | --- |
| 双 broker 守卫 | D1：Kafka-only 显式装配 |
| Fidelity 过重 flaky | 场景拆方法 + 固定 partition + 禁止 sleep 竞态；5x 抓稳 |
| 与切片 IT 重复 | Fidelity 为生产链收口；切片保留回归 |
| Mongo 与 JPA 同 IT 类过重 | 允许 `ProjectionFidelityAsyncMongoIT` 同包，计入同一 5x 命令 `-Dtest=…fidelity.*` |

## 9. Refs

- ADR-0006 §2.5 rebuild / §2.6 正交轴 / §2.7 checkpoint / §2.10 保序 / §2.11 模块  
- C5 design：`2026-07-25-c5-projection-starter-design.md`  
- K6 design：`2026-07-14-kafka-fidelity-design.md`  
- 既有：ResumeIT、OrderingIT、Mongo EventualConsistencyIT、C4 ConsistencyQueryHandlerIT  
