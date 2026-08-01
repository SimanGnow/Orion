# P0-8 InMemoryEventBus 接入现有 `EventProcessingStrategy`

> 分支：`refactor/p0-8-inmemory-eventbus-strategy` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-8
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §4
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) 3.2

## 任务摘要

`InMemoryEventBus.publish(mode, events)` 原实现直接调 `EventHandlerInvoker.handle(events)`，**忽略 mode 参数**，导致构造器注入的 `EnumMap<EventProcessingMode, EventProcessingStrategy>` 形同摆设——`EventBusConfig` 注册 SYNC/ASYNC/AUTO 三键策略 bean 但运行时全被 bypass，**异步配置等于静默失效**。本任务把 publish 改成按 mode 查 strategies map 派发，并在构造器对三键齐全做 fail-fast 校验。

## 实现摘要

主 commit：`5d346a2 feat(infrastructure): P0-8 InMemoryEventBus 按 mode 派发 EventProcessingStrategy`

### 1. 按 mode 派发 publish

| 文件 | 变更 |
| --- | --- |
| `orion-infrastructure/src/main/java/com/orion/infrastructure/event/bus/InMemoryEventBus.java` | `publish` 改为 `strategies.get(mode).handle(List.of(events), invoker转发链)`；processorChain 把 list 中每个 `DomainEventData<?>` 转交 `EventHandlerInvoker.handle` |

派发链路：
```java
strategy.handle(List.of(events), list -> {
    for (var event : list) {
        eventHandlerInvoker.handle((DomainEventData<?>) event);
    }
});
```

- `DirectEventProcessingStrategy.INSTANCE.handle` 直接同步调用 chain → SYNC / AUTO 均在调用线程内完成。
- `AsyncEventProcessingStrategy.handle` 按 arId 分片 → ShardWorker 线程池异步执行 chain；publish 在 `submit()` 后立即返回。

### 2. 构造器 fail-fast

| 文件 | 变更 |
| --- | --- |
| `InMemoryEventBus.java` 构造器 | `Objects.requireNonNull` 校验 invoker / map；遍历 `EventProcessingMode.values()` 校验每个 mode key 都有非 null 策略，缺一即 `IllegalStateException` |

防御点：
- map 为 null → NPE
- 三键缺任一 → `IllegalStateException: InMemoryEventBus missing EventProcessingStrategy for mode: <X>`
- 三键存在但 value 为 null → 同 `IllegalStateException`

启动期就暴露注入错误，避免运行时 `strategies.get(mode)` 返回 null 后 NPE 才暴露。

### 3. AUTO 语义

**沿用 `EventBusConfig` 现状映射**：AUTO → `DirectEventProcessingStrategy.INSTANCE`（与 SYNC 同实例）。InMemoryEventBus 内不做额外路由——`strategies.get(AUTO)` 透明派发到 map 当前注入的实例。

### 4. 测试

新增 `orion-infrastructure/src/test/java/com/orion/infrastructure/event/bus/InMemoryEventBusTest.java`（6 测试）：
- `syncModeRunsHandlerOnCallerThread`
- `asyncModeRunsHandlerOnExecutorThreadAndPublishReturnsImmediately`（使用真实 `AsyncEventProcessingStrategy` + 阻塞 handler + `Awaitility`；断言 publish 用时 < 200ms 且 handler 在 `p0-8-test-async-*` 线程执行）
- `autoModeDispatchesViaAutoStrategyEntry`（注入 SpyStrategy 到 AUTO 键，断言 spy.invocationCount == 1 且 handler 仍被 chain 触发）
- `constructorRejectsMissingStrategyKey`（缺 ASYNC → IllegalStateException）
- `constructorRejectsNullStrategiesMap`（null map → NPE）
- `constructorRejectsNullValueInStrategiesMap`（AUTO 键值为 null → IllegalStateException）

## 验收清单（来自 09-execution-plan.md §P0-8）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| SYNC mode：调用线程直接 invoke handler，断言 handler 在调用栈内执行完成 | ✅ | `InMemoryEventBusTest#syncModeRunsHandlerOnCallerThread`（断言 handler 线程 `isSameAs(Thread.currentThread())`） |
| ASYNC mode：handler 在 ExecutorService 线程执行；publish 调用方立即返回 | ✅ | `InMemoryEventBusTest#asyncModeRunsHandlerOnExecutorThreadAndPublishReturnsImmediately`（publish < 200ms；handler 线程名 `p0-8-test-async-*`） |
| AUTO mode：依事件元数据中的 hint 决策（沿用当前 `AsyncEventBusProperties` 配置） | ⚠️ **部分满足**（设计偏差） | `autoModeDispatchesViaAutoStrategyEntry`——AUTO 走 `strategies.get(AUTO)` 透明派发；hint 路由本任务未引入（见设计偏差） |
| 三个 mode 的策略 bean 注入失败时启动 fail-fast | ✅ | `constructorRejectsMissingStrategyKey` + `constructorRejectsNullStrategiesMap` + `constructorRejectsNullValueInStrategiesMap` |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `InMemoryEventBusTest`（新增） | H2 单测 / Awaitility | 6 | ✅ |
| 历史 P0-1 / P0-3 / P0-4 / P0-5 / P0-6 / P0-7 IT | Testcontainers MySQL 8.4 + Redis 7.2 | 38 | ⚠️ 未在本任务回归（与 P0-8 改动无重叠；orion-infrastructure 反向依赖 starter 编译通过） |
| H2 单测（orion-core / orion-outbox-jpa / orion-test-support-*） | H2 | 49 | ✅ 持续通过 |
| 全 reactor 编译 | `mvn -DskipTests -am -pl orion-spring-boot-starter,orion-infrastructure install` | 8 模块 | ✅ |
| **合计本任务相关** | | **6 + 8 模块编译** | ✅ |

`orion-jpa` 模块 `OrionJpaAutoConfigTest` 16 测试中 8 Failures + 7 Errors —— 预存在跨任务通用遗留 #1（详见 [README.md](../README.md) §跨任务通用遗留），与 P0-8 无关。

## 已知遗留

1. **AUTO 语义未引入事件元数据 hint**（设计偏差，见下节）
   - 当前 `EventData` / `DomainEventData` 接口无 hint 字段；引入需破坏 SPI。
   - **触发清理**：P2 Filter 抽象统一引入 `Exchange` 元数据后，AUTO 可改为依 `Exchange.attribute("processing.mode")` 决策。

2. **`AsyncEventProcessingStrategy` 单元素 publish 不发挥分片并发优势**
   - `publish(mode, events)` 单次只传一个 `DomainEventData<?>`，`List.of(events)` 长度为 1，`AsyncEventProcessingStrategy.handle` 按 arId 分组后只产生一个分片任务。
   - 与原 SPI 签名一致，本任务不改 `DomainEventBus.publish` 接口。
   - **触发清理**：P2 批量发布优化（`stream_id` 元数据写入后启用 batch publish）。

3. **跨任务通用遗留 #1 / #4 / #5** — 见 [README.md](../README.md)。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「AUTO mode 依事件元数据中的 hint 决策（沿用当前 `AsyncEventBusProperties` 配置）」 | AUTO 沿用 `EventBusConfig` 现有映射 → `DirectEventProcessingStrategy.INSTANCE`；InMemoryEventBus 内不做额外路由 | `EventData` / `DomainEventData` 接口当前**无 hint 字段**；`AsyncEventBusProperties` 也仅含线程池参数无路由策略字段。引入 hint 需破坏 SPI 或新增 properties 字段——前者超出本任务范围（与 P2 Filter 抽象冲突），后者未在验收标准明确要求。**沿用现状是最小侵入解读**，AUTO 行为保持与 P0-8 改造前一致（零行为差异），仅把 SYNC/ASYNC 显式 mode 的派发链路修通 |

## Refs

- 主 commit：`5d346a2`
- 触发的下游任务：
  - **P0-9 故障注入套件**：可复用 `InMemoryEventBusTest` 的阻塞 handler + Awaitility 模式做并发场景验证
  - **P2 Filter 抽象 + Exchange 元数据**：届时实现真正的 AUTO hint 路由，本任务的设计偏差可消除
  - **P1-3 抽出 `orion-event-core`**：`InMemoryEventBus` / `EventProcessingStrategy` / `EventProcessingMode` 将迁移至新模块，本任务的派发逻辑可平迁
