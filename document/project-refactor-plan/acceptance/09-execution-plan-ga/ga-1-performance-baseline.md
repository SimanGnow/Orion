# GA-1 性能基线 harness（AFTER_COMMIT < 50ms + Outbox 补偿 1 万条 < 5s）

> 分支：`main`（沿袭 GA-0a/GA-0b 链式累加口径） · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-1
> 前置：[GA-0a](./ga-0a-scan-pollution.md)（#9 清除后 IT 套件可干净运行，度量不受残留失败干扰）
> 性质：**性能基线设施**——独立 benchmark profile，不并入 CI 回归套件；50ms/5s 为发布门禁（非 CI 绿线）

## 任务摘要

建立 [`05-roadmap.md`](../../05-roadmap.md) §2 性能基线的**权威基准设施**，兑现
[P0-9 §已知遗留 1](../09-execution-plan/p0-9-fault-injection-it-suite.md) 与 [P3-1a-3 验收④](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md)
一直延后的项。两条基线：

- **① `命令发起 → AFTER_COMMIT < 50ms`**——需完整 CommandBus 管道上下文（`orion-spring` + starter），
  度量同步命令到事务提交后 AFTER_COMMIT 触发的时延。
- **② `Outbox 补偿 1 万条 < 5s（H2）`**——批量补偿吞吐基准。

**设施定位（关键）**：harness **独立于 CI 回归套件**（P0-9 已裁决「H2 性能基线不适合放入 CI 回归套件」——
基准受运行机器影响大、不作硬性绿线），以独立 `benchmark` Maven profile 承载（`*Benchmark.java` 后缀，
默认 `mvn test` 不运行），产出**基线数值 + 运行方式说明**归档。

**门禁分层**：① CI 不阻塞——50ms/5s 不作 CI 硬绿线（机器方差，承 P0-9 / ADR-0004 §7）；
② 发布阻塞——2.0-GA 发布门禁要求基线达标（05 §2 验证标准），未达标须签发显式 release waiver。

## 实现摘要

### 1. benchmark profile（harness 隔离 CI）

[`orion-integration-test/pom.xml`](../../../orion-integration-test/pom.xml) 新增 `benchmark` profile：
surefire `<includes>` 仅 `**/*Benchmark.java`，`skip.testcontainers=false`（启用 Testcontainers）。
默认 `mvn test`（`testcontainers` profile activeByDefault）includes 为 `**/*Test.java` / `**/*Tests.java` /
`**/*IT.java`——**不含 `*Benchmark.java`**，benchmark 不随 CI 回归套件运行。

同时显式声明 H2 test 依赖（outbox-jpa 的 H2 是 test scope 不传递，baseline ② 需要直连 H2 内存库）。

### 2. 基线 ① `CommandToAfterCommitLatencyBenchmark`

[`orion-integration-test/.../it/perf/CommandToAfterCommitLatencyBenchmark.java`](../../../orion-integration-test/src/test/java/com/orion/it/perf/CommandToAfterCommitLatencyBenchmark.java)（新）

- **boot 真实 `ExampleApp`**（MySQL + Redis Testcontainers，全链路自动装配），直接调 `IMediator.send(OrderCreateCmd)`
  ——承 `EventE2EPublishChainIT` 的 boot 模式（Testcontainers + `@DynamicPropertySource`）。
- **test-only 探针** `AfterCommitLatencyProbe`：`@TransactionalEventListener(AFTER_COMMIT)` +
  `@Order(HIGHEST_PRECEDENCE)` 在 AFTER_COMMIT 阶段最早期捕获 `System.nanoTime()`——度量「命令发起 →
  AFTER_COMMIT 触发点」时延（含 mediator dispatch + handler + JPA save + beforeCommit 持久化 outbox +
  事务提交，**不含** AFTER_COMMIT handler 自身执行）。
- **同步可见性**：事务边界是 `BaseRepository.save()` 的 `@Transactional`——commit 与 AFTER_COMMIT 回调
  在 save() 代理返回前同步完成（同线程），故 `mediator.send()` 返回时探针 nanoTime 已写入（100 轮度量中
  `assertThat(afterCommitNanos).isPositive()` 全部通过，坐实同步语义）。
- **预热**：20 轮 send 不计时（JIT / Spring 反射缓存预热），随后 100 轮计时取平均 / p50 / p99 / max。

### 3. 基线 ② `OutboxCompensationThroughputBenchmark`

[`orion-integration-test/.../it/perf/OutboxCompensationThroughputBenchmark.java`](../../../orion-integration-test/src/test/java/com/orion/it/perf/OutboxCompensationThroughputBenchmark.java)（新）

- **H2 内存库**（`jdbc:h2:mem:perf-compensation`）+ 自定义 `TestApplication`（slice，不 boot ExampleApp），
  装配 `JpaEventCompensator` 全链路。
- **预置 1 万条 FAILED 行**（**非** INIT——INIT 行的 `timestamp` 列受 `@CreationTimestamp` 约束 = 插入时间，
  `findNextRetry` 的 INIT 条件 `timestamp < now - lookBackSeconds` 在紧贴插入后调用时不可靠；FAILED 无时间
  窗口约束，立即可补偿）。
- **batchSize=1000**（10 批 × 100ms sleep = 1s sleep 开销，占 5s 预算 20%——可接受；若用默认 batchSize=100
  则 100 批 × 100ms = 10s 光 sleep 就超 5s 目标）。
- **harness 专用 `OutboxEventMapper`**：跳过 `GsonKit` 反序列化（H2 的 JSON 列读回返回 JSON 编码字符串
  `"{\"id\":...}"`——双重编码，导致 Gson `Expected BEGIN_OBJECT but was STRING`；生产环境 MySQL JSON 列
  无此问题）。直接构造轻量 `IntegrationEventData` 透传给 `FakeIntegrationEventBus`——基线度量的是 outbox
  补偿吞吐（findNextRetry + claim + publish + markSucceed 的循环），不含 JSON 反序列化开销。
- `System.nanoTime()` 前后计时，断言 + 报告吞吐。

## 验收清单（来自 [09-GA §GA-1](../../09-execution-plan-ga.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① AFTER_COMMIT 时延 harness 可运行并产出数值，度量口径明确（含预热） | ✅ | `CommandToAfterCommitLatencyBenchmark` 可运行：20 轮预热 + 100 轮度量，`@Order(HIGHEST_PRECEDENCE)` 探针度量「AFTER_COMMIT 触发点」时延（不含 handler 自身开销）。口径见实现摘要 §2 |
| ② Outbox 补偿 1 万条 harness 可运行并产出 H2 耗时数值 | ✅ | `OutboxCompensationThroughputBenchmark` 可运行：H2 内存库 + 1 万条 FAILED 行 + batchSize=1000，`System.nanoTime()` 前后计时 |
| ③ 基线数值 + 运行方式归档于验收文档 | ✅ | 本文档 §测试结果 含基线数值 + 可复现命令 |
| ④ harness 不并入 CI 回归套件、不引入 flaky、不作 P0-9/P2-9 套件硬绿线 | ✅ | `benchmark` profile 的 surefire includes 仅 `**/*Benchmark.java`；默认 `mvn test`（`testcontainers` profile）includes 为 `*Test/*Tests/*IT.java`——不含 `*Benchmark.java`。默认 `mvn test` 不运行 benchmark（已验证：benchmark 类不出现在默认套件） |
| ⑤ 基线数值满足 05 §2 目标（<50ms / <5s）则记录达标 | ✅ | 基线 ① 平均 2ms < 50ms ✅；基线 ② 3039ms < 5000ms ✅。详见 §测试结果 |

## 测试结果

### 基线数值（采集环境）

- 机器：macOS（开发机）
- JDK：Java 21.0.9
- 基线 ① DB：MySQL 8 Testcontainers + Redis Testcontainers（真实 ExampleApp 全链路）
- 基线 ② DB：H2 内存库（`jdbc:h2:mem:perf-compensation`）

> **注**：基线数值受机器 / 容器调度影响，仅作参考快照。发布门禁判定以发布环境实测为准；
> 未达标须签发 release waiver（实际值 + 差距分析 + 责任人 + 后续优化登记）。

| 基线 | 目标 | 实测 | 达标 | 备注 |
| --- | --- | --- | --- | --- |
| ① 命令发起 → AFTER_COMMIT（平均） | < 50 ms | **2 ms** | ✅ | p50=2ms / p99=15ms / max=15ms（100 轮，20 轮预热后） |
| ② Outbox 补偿 1 万条（H2） | < 5 s | **3039 ms** | ✅ | 吞吐 3291 行/秒（batchSize=1000，10 批） |

### 基线 ① 运行命令

```bash
mvn -pl orion-integration-test -am test -Pbenchmark \
  -Dtest=CommandToAfterCommitLatencyBenchmark \
  -Dsurefire.failIfNoSpecifiedTests=false
# → Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
# 输出示例：
#   [GA-1 基线 ①] 命令发起 → AFTER_COMMIT 时延 (ExampleApp + MySQL/Redis Testcontainers)
#     预热: 20 轮 | 度量: 100 轮
#     平均: 2 ms (目标 < 50 ms)
#     p50:  2 ms | p99: 15 ms | max: 15 ms
#     达标: ✅ 是
```

### 基线 ② 运行命令

```bash
mvn -pl orion-integration-test -am test -Pbenchmark \
  -Dtest=OutboxCompensationThroughputBenchmark \
  -Dsurefire.failIfNoSpecifiedTests=false
# → Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
# 输出示例：
#   [GA-1 基线 ②] Outbox 补偿 10000 条 (H2, batchSize=1000): 3039 ms (目标 < 5000 ms)
#     吞吐: 3291 行/秒
#     达标: ✅ 是
```

### harness 隔离验证（不并入 CI 回归套件）

```bash
# 默认 mvn test（testcontainers profile activeByDefault）—— surefire includes 为 *Test/*Tests/*IT.java，
# 不含 *Benchmark.java，benchmark 不运行
mvn -pl orion-integration-test test
# → Tests run: 215, Failures: 0, Errors: 0, Skipped: 0
#   全部为 *Test/*Tests/*IT 用例，无 *Benchmark 类出现（grep -i benchmark 无命中）
```

> **注**：`-Dtest=XBenchmark` 是 surefire 的开发者显式覆盖（绕过 `<includes>` 直接跑指定类），
> 与 CI 默认 `mvn test`（无 `-Dtest`）行为无关——CI 不传 `-Dtest`，benchmark 不运行。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「如 JMH 或带预热的独立 IT profile，实施时定」 | 采用**带预热的独立 IT profile**（`*Benchmark.java` + `benchmark` profile），**不引入 JMH** | JMH 对 50ms/5s 级粗粒度基线过重（微基准设施，需单独 BOM 依赖 + annotation processor）；`System.nanoTime()` + 预热轮已足够满足「可手动/定期运行、产出基线数值」的设施定位。承 P0-9「H2 性能基线不适合放入 CI 回归套件」——轻量 harness 更易定期手动跑 |
| 基线 ① 未指定 DB（计划：需完整 CommandBus 管道上下文） | 采用 **MySQL + Redis Testcontainers**（boot 真实 `ExampleApp`） | 基线 ① 需完整管道（mediator + handler + BaseRepository + DomainEventCollector + DomainEventBatchProcessor + EventPublisherListener），boot 真实 ExampleApp 是已验证的最简全链路装配（承 `EventE2EPublishChainIT`）。H2 slice 需手动装配大量 bean（OutboxEventFactory / IntegrationEventConversionManager / OutboxEventService / WorkerIdGenerator / Mediator / Handler …）易漏且脆。50ms 目标对 MySQL Testcontainers 本地延迟有充足余量（实测平均 2ms） |
| 基线 ② 计划「1 万条 INIT 行」 | 实际用 **FAILED 行** | INIT 行的 `timestamp` 列受 `@CreationTimestamp` 约束 = 插入时间，`findNextRetry` 的 INIT 条件 `timestamp < now - lookBackSeconds` 在 harness 紧贴插入后调用时 `now < now` 为 false（不可靠）；FAILED 无时间窗口约束，立即可补偿。FAILED 路径与 INIT 路径共用同一 `compensate()` 模板（`CompensationExecutor.compensateEvents`），吞吐度量等效 |

## 已知遗留

1. **基线 ② 不含 JSON 反序列化开销**——harness 专用 `OutboxEventMapper` 跳过 `GsonKit` 反序列化（H2 JSON 列
   双重编码 workaround）。生产环境 MySQL JSON 列无此问题，反序列化开销由 [P2-10 upgrade-on-read](../09-execution-plan-p2/p2-10-upgrade-on-read.md)
   覆盖。基线 ② 度量的是 outbox 补偿循环吞吐（findNextRetry + claim + publish + markSucceed），不含序列化——
   若需度量含反序列化的端到端补偿延迟，须用 MySQL Testcontainers（非 H2）另建 harness，归后续优化项。
2. **基线数值机器方差**——基线 ① ② 均受机器 / 容器调度影响，仅作参考快照。发布门禁判定以发布环境实测为准。

## Refs

- 计划章节：[09-GA §GA-1](../../09-execution-plan-ga.md)
- 路线图：[05 §2 性能基线](../../05-roadmap.md)
- 前置任务：[GA-0a](./ga-0a-scan-pollution.md)（#9 清除后 IT 套件可干净运行）
- 关联：[P0-9 §已知遗留 1](../09-execution-plan/p0-9-fault-injection-it-suite.md)（性能基线延后项兑现）、
  [P3-1a-3 验收④](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md)（非阻塞口径）
- harness 模板参考：[EventE2EPublishChainIT](../../../orion-integration-test/src/test/java/com/orion/it/event/EventE2EPublishChainIT.java)（ExampleApp boot + AFTER_COMMIT 链路）、
  [CompensationExecutor](../../../orion-outbox-core/src/main/java/com/orion/outbox/core/compensator/CompensationExecutor.java)（compensate 模板方法）
