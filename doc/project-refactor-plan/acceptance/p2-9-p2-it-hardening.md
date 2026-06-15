# P2-9 P2 集成测试加固（升级装配链 / 消费幂等 / 并发抢占）

> 分支：`refactor/p2-8-event-json-codec`（P2-9 续作同链）· 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-9
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §5（EventTypeRegistry / EventUpgrader）
> 问题来源：roadmap p25；收口 [P2-5](./p2-5-event-upgrader-chain.md) 遗留 #2/#3、[P2-7](./p2-7-received-event-idempotency.md) 验收 ④

## 任务摘要

P2 里程碑集成测试加固，补三类 IT（影响文件仅 `orion-integration-test`）：①事件 Schema 升级**装配链**端到端、②received_event 在 Redis 重投下的消费幂等端到端、③并发抢占在 P2-4/P2-6 新元数据列下的回归。**边界（用户裁决）**：① 只验证 Spring 装配链（真实 registry/factory/codec/upgrader），**不做**真实消息流 upgrade-on-read——后者（Redis 版本化 envelope / outbox read-path / `latestVersion`）另列 [P2-10](../09-execution-plan-p2.md)。

## 实现摘要

主 commit：`9ef6e69`（P2-9 三类 IT）

### 1. ① 事件 Schema 升级装配链端到端（无容器）

| 文件 | 变更 |
| --- | --- |
| `it/event/EventUpgradeIT.java` | 新增。`@SpringBootTest` 启 starter-core `EventTypeRegistryConfig` + `orion.event.scan-packages`；真实 `@RegisteredEvent` v1/v2/v3 事件（嵌套） + 真实 `EventUpgrader` bean（v1→v2 补 currency、v2→v3 补 region）；@Autowired 真实 `EventTypeRegistry` + `EventUpgraderFactory`，构造真实 `GsonEventJsonCodec(factory, registry)`。断言 `decodeWithUpgrade` v1→v2 typed、多级 1→3、无升级器原样、缺环 fail-fast |
| `orion-integration-test/pom.xml` | 加 `orion-spring-boot-starter-core`（test scope）——starter-core 装配（registry/factory/scanner）与 event-bus-redis 的 codec 仅在 integration-test 交汇 |

替换 P2-5 的 `FakeEventJsonCodec` + 手搭 registry，**经真实 Spring 装配 + 生产 codec** 验证升级链（收口 P2-5 遗留 #2 真实 codec、#3 单步语义经真实装配）。

### 2. ② received_event 在 Redis 重投下消费幂等（MySQL + Redis）—— 收口 P2-7 ④

| 文件 | 变更 |
| --- | --- |
| `it/event/RedisReplayIdempotencyIT.java` | 新增。真实 `RedisStreamListener` + `RedisStreamPendingRecoveryScheduler`（真 Redis）+ 真实 `IntegrationEventHandlerInvoker`（写真 MySQL `received_event` + 派发 handler）作 consumer。两场景：(a) 同 event_id 两条 entry 经 listener 投递 → handler 一次（at-least-once）；(b) 首投处理完成但 ACK 前"崩溃"（entry 留 PEL）→ recovery `XCLAIM` 重投 → invoker 复合唯一冲突幂等跳过 → handler 不再执行、PEL 清空 |

补 P2-7 ④「与 P0-7 Redis 手动 ACK / PEL 重投协同」端到端（P2-7 仅单机 invoker 证明机制）。

### 3. ③ 并发抢占在新元数据下回归（MySQL）

| 文件 | 变更 |
| --- | --- |
| `it/outbox/OutboxConcurrencyIT.java` | 扩展。新增 `concurrentClaimPreservesNewMetadataColumns`：INIT 行携带 `event_type`/`schema_version`/`stream_id`/`sequence_no` → N 线程并发 claim 仅 1 获胜，且新列在 claim/markSucceed 状态推进中原样保留（条件 UPDATE 只动 state/worker_id/lease） |

## 验收清单（来自 09-execution-plan-p2.md §P2-9）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① 事件 Schema 升级装配链端到端（真实 registry/factory/codec/upgrader） | ✅ | `EventUpgradeIT`（4：v1→v2 typed / 多级 1→3 / 无升级器原样 / 缺环 fail-fast） |
| ② 消费幂等（重投同一 event_id 不重复处理，真 Redis listener + JPA received_event） | ✅ | `RedisReplayIdempotencyIT`（2：listener 重复投递 / recovery XCLAIM 重投，handler 均一次） |
| ③ 并发抢占在新元数据下回归 | ✅ | `OutboxConcurrencyIT#concurrentClaimPreservesNewMetadataColumns`（+ 既有 4 例） |
| 连跑 5 次零 flaky | ✅ | 三类新 IT ×5 全 PASS（11/11 每轮） |
| 禁止 mock Redis/MySQL | ✅ | 全部用 Testcontainers（MySQL 8.4 / Redis 7.2-alpine 真容器） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `EventUpgradeIT` | @SpringBootTest（starter-core 装配，无容器） | 4 | ✅ |
| `RedisReplayIdempotencyIT` | Testcontainers MySQL + Redis | 2 | ✅ |
| `OutboxConcurrencyIT`（扩展后） | Testcontainers MySQL（并发） | 5 | ✅ |
| 三类新 IT 连跑 ×5 | flaky 门禁 | 11×5 | ✅ 零 flaky |
| `mvn -pl orion-integration-test test`（全量回归） | ArchUnit + Testcontainers IT | 121 | ✅ |
| `mvn -T1C install`（全量 reactor 编译 + 测试 + enforcer） | reactor 30 模块 | 全绿 | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| ① 「造 v1 历史 → 升级 → 消费 v2」端到端 | ① 改为**装配链端到端**（真实 Spring 装配 + 生产 codec 验 `decodeWithUpgrade`），非消息流读写 | 用户裁决：P2-9 影响文件仅 test；真实消息流 upgrade-on-read 需新增生产代码/扩展 registry API/改 outbox 装配 + 定"目标版本来源"，属生产链路改造，另列 P2-10。§P2-9 ① 标题已同步收紧 |
| 影响文件列 `ReceivedEventIdempotencyIT.java` | ② 新增 `RedisReplayIdempotencyIT.java`（sibling），不改 P2-7 的 `ReceivedEventIdempotencyIT`（MySQL-only） | P2-7 的 IT 是单机 invoker；②需 MySQL+Redis 双容器 + 真实 listener/recovery，另起 sibling 更清晰、不污染 P2-7 验收 |
| ① 无新生产代码 | 加 `orion-spring-boot-starter-core` test 依赖 | starter-core 装配（registry/factory/scanner）与 event-bus-redis 的 codec 仅在 integration-test 交汇；test-scoped 依赖不影响生产构件 |

## 已知遗留

1. **真实消息流 upgrade-on-read 未做（P2-10）** — P2-9 ① 验证了升级链<b>装配</b>正确，但无任何真实消息流路径调用 `decodeWithUpgrade`（Redis envelope 无版本、outbox 读路径用静态 GsonKit 且取不到 codec）。**触发清理**：[P2-10](../09-execution-plan-p2.md)（三前置：目标版本来源 / outbox-jpa codec 策略 / Redis versioned envelope）。
2. **② 首投"崩溃"为手工模拟** — recovery 重投场景用「XREADGROUP 入 PEL + 手工 invoker.consume（不 ACK）」模拟"处理完成但 ACK 前崩溃"，非真实进程崩溃。属 IT 时序可控范式（同 P0-7 `RedisStreamRecoveryIT` 手工 dispatch），不引真实崩溃注入。

## Refs

- 主 commit：`9ef6e69`（P2-9 三类 IT）· 文档 commit：紧随同名 docs 提交
- 计划：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-9（+ §P2-10 拆出）· 收口：[P2-5](./p2-5-event-upgrader-chain.md) #2/#3、[P2-7](./p2-7-received-event-idempotency.md) ④
- 下游：P2-10（真实消息流 upgrade-on-read，生产链路另立）
