# SR-3b Lock/Application/Outbox Shim Retirement Design

> 状态：已获用户批准（2026-07-28）
> 基线：`main` @ `f963d80`（SR-3a 已合入）
> 分支：`refactor/2x-sr3b-lock-application-outbox-shim-retirement`
> 权威：ADR-0007（Accepted）§3.3、§3.4、§3.7；`09-execution-plan-2.x-shim-retirement.md` §SR-3b

## Goal

在 2.2 破坏性窗口删除剩余的 core lock/application/outbox 兼容 shim，保留正式 API、运行时行为和明确的红线契约；同时完成 legacy `@Subscribe`、`PipelineBehavior` 兼容层与 core→outbox→core ArchUnit frozen cycle 的收口。

## Scope

删除以下 14 个 source shim：

| 集群 | 删除类型 | 正式替代 |
| --- | --- | --- |
| lock | `core.lock.{DistributedLock,LockAdapter}`、`core.exception.OrionLockException` | `com.orion.lock.*`、`com.orion.lock.core.exception.OrionLockException` |
| application | `core.application.{Command,Query,Request}`、`core.application.annotation.{CommandHandler,QueryHandler,Subscribe}`、`core.application.mediator.PipelineBehavior`、`core.domain.EntityId` | `com.orion.api.command.*`、`com.orion.api.annotation.*`、`com.orion.api.filter.*`、`com.orion.api.domain.EntityId` |
| outbox | `core.outbox.{WorkerIdGenerator,DefaultWorkerIdGenerator,OutboxRepository}` | `com.orion.outbox.core.port.*` |

本任务不删除或改变下列红线：

- `core.event.integration.IntegrationEvent`、`ReceivedEventRepository` 与 event data wrapper。
- `core.outbox.OutboxEventEntity`、`OutboxEventFactory`；尤其 `getEventType()` 保留至 3.0。
- `core.application.{RequestHandler,IMediator,CommandLock,LockConfig}` 与 mediator 的现有核心实现。
- 自定义 `TopicResolver`、`@Published` topic 契约与 Redis/Kafka 已有派发策略。

## Design

### 1. Retirement proof before deletion

新增 SR-3b source retirement guard，先在旧 shim 仍存在时取得预期 RED。GREEN 后它必须验证：

1. 14 个 manifest source 文件均不存在；
2. 生产、测试、资源和构建配置中不存在精确的删除集 FQN 或反射/字符串引用；
3. 删除集自身包内不存在简单名 `extends`、`implements` 或泛型边界残留；
4. `PipelineBehaviorRegistry` 不再公开 `addBehavior` / `getBehaviors`，也不再把旧 `PipelineBehavior` 当作 command-only filter；
5. `IntegrationEvent` 与 `TopicRegistry` 不再读取 legacy `core.@Subscribe`。

守卫自身的 manifest 常量和历史文档不计为活跃引用；扫描保持 SR-3a 使用的 token-safe 边界规则。

### 2. Filter migration preserves mediator behavior

`LoggingBehavior`、`ValidationBehavior` 与 `CommandLockBehavior` 改为直接实现 `Filter<Exchange<Request>>`：

- 保留现有 `@FilterType`：日志/校验适用于 COMMAND 和 QUERY，锁仅适用于 COMMAND；
- 保留 order：日志 100、校验 150、锁 200；
- 它们从 `exchange.request()` 读取请求，并以 `next.next(exchange)` 保持原有环绕、短路和异常传播语义；
- 直接 Filter 在 `next.next(exchange)` 边界保留旧 `PipelineBehavior` adapter 的异常归一化：下游 `RuntimeException` 原样重抛，下游 checked `Exception` 包装为 `RuntimeException`。`CommandLockBehavior` 的 `tryAcquire` 和 `LockAdapter.close` 自身抛出的 checked exception 则继续作为声明异常上传，由外层 Filter 或 `Mediator` 按原有链路处理；
- `EventBusConfig` 不再以 `instanceof PipelineBehavior` 排除 filter。Filter 的 `@FilterType` 已阻止上述 command/query filter 进入 EVENT 链。

`PipelineBehaviorRegistry` 保留为 Filter 注册、排序和缓存失效的宿主；只移除已经废弃的 behavior API 及其兼容判断。`MediatorAutoConfig` 继续把 Spring `Filter` bean 注册到该类，`Mediator` 的注入不变。

三个 Filter 的直接行为契约如下，测试不得只经由 `Mediator` 间接覆盖：

| Filter | 成功/短路契约 | 异常契约 |
| --- | --- | --- |
| `LoggingBehavior` | 记录开始和完成日志，调用下游一次 | 下游 runtime 原样重抛并记录 error；checked exception 记录 error 后包装为 `RuntimeException` |
| `ValidationBehavior` | 仅 `@Validated` 请求验证成功后调用下游一次 | 验证失败抛 `IllegalArgumentException`，且下游零调用；checked downstream exception 包装为 `RuntimeException` |
| `CommandLockBehavior` | 非 `CommandLock` 直接调用下游；成功获取锁时调用下游一次，并恰好关闭一次 `LockAdapter` | 未获取锁抛 `CommandLockedException` 且下游零调用；下游 checked exception 包装为 `RuntimeException`，获取/释放锁的 checked exception 保持声明异常上传 |

### 3. API annotation and topic resolution cutover

处理器发现只识别 API `@CommandHandler` / `@QueryHandler`。`HandlerRegistry` 和 `OrionHandlerBeanDefinitionRegistrar` 同步删除旧注解的反射、扫描和 bean-name 回退分支。

旧 `core.@Subscribe` 完全退出。为保持非 legacy 事件的可观察行为：

- `IntegrationEvent` 构造时仍初始化 `topic`，但只采用 API `@Subscribe`，未标注时采用现有类名推导；
- `TopicRegistry` 对非 `@Published` 事件只委托 API resolver；没有 API annotation 时返回 `null`，由既有适配器按当前规则回退到 `payload.getTopic()`；
- Redis 与 Kafka 均先使用当前选中的 `TopicResolver`（业务自定义 bean 存在时即为该 bean；否则为默认 resolver）。其返回非 `null` 且非空字符串时始终为最终 topic——包括 `@Published.topic` 为空的事件；这是自定义 resolver 的显式接管，不是 annotation/class-name fallback。适配器当前使用 `!isEmpty()`，所以业务 resolver 返回纯空白字符串也原样作为 topic 使用；SR-3b 不改变该既有语义；
- 当前 resolver 返回 `null` 或空字符串时，`@Published.topic` 为空仍不回退到 API `@Subscribe` 或类名：`delivery != LOCAL` 继续 fail-fast，`delivery == LOCAL` 继续返回 `payload.getTopic()`；默认 resolver 会把空白 `@Published.topic` 归一为 `null`，非空时返回该值。业务自定义 resolver 返回 `null` 或空字符串时不会再级联调用默认 resolver，保持既有注入语义；
- 无 `@Published` 且 resolver 返回空值时，适配器继续回退 `payload.getTopic()`；该值由 `IntegrationEvent` 的 API `@Subscribe` → 类名链生成。

删除 `LegacyCoreSubscribeEvent` 与只证明 legacy 行为的断言；将需要保留的 topic 行为改为 API annotation 或无注解类名 fallback 的回归覆盖。

### 4. Core/outbox cycle becomes a direct invariant

删除 WorkerId shim 后，移除 `orion-core` 对 `orion-outbox-core` 的仅 shim 依赖。先以现有 ArchUnit 机制确认删除导致 frozen violation 消失，再将 `PackageCycleTest` 改为直接 `beFreeOfCycles()` 规则并移除该规则的旧 freeze store 条目。不得手改或扩大 freeze store；其他仍在使用 freeze 的 ArchUnit 规则保持不动。

同时收窄已失效的 ArchitectureRules allow-list/enforcer 例外，并更新只描述旧兼容层的 Javadocs。

## Failure Semantics

- 过滤器继续传播现有异常：日志记录后重抛 runtime；下游 checked exception 在 Filter 的 `next` 边界包装为 `RuntimeException`；校验失败抛参数错误且不执行下游；锁未获得时抛出 `CommandLockedException`，成功获取的锁必关闭一次，获取/释放锁的 checked exception 保持声明异常上传。
- `@Published` 缺失 topic 的错误边界不变：选中 resolver 给出非 `null` 且非空字符串时采用该值（包括业务 resolver 的纯空白值）；否则 `delivery != LOCAL` fail-fast，不会因为删除 legacy annotation 而悄悄降级为 API annotation 或类名 topic；`LOCAL` 保持 `payload.getTopic()` 回退。
- 缺少 API `@Subscribe` 的普通 `IntegrationEvent` 继续获得类名 fallback，不会产生空 topic。
- 旧注解与旧 shim 的业务代码在 2.2 编译期失败，这是本任务明确的破坏性契约。

## Verification Strategy

1. 对 retirement guard 和 legacy-source absence 得到可解释的 RED，再在迁移/删除后以相同命令 GREEN。
2. 为三个直接 Filter 增加独立行为测试：Logging 以 log appender 断言失败记录和 checked-exception 包装；Validation 断言失败短路；CommandLock 以 fake/mock lock 断言未获得锁、下游一次与 release/close 一次，并分别锁定「下游 checked → `RuntimeException`」及「获取/释放锁 checked → 原异常直接上传」的 cause 链。再用 `MediatorFilterChainTest` 证明 filter 顺序、query 排除 command-only filter、缓存失效与最终 `Mediator#send` 异常包装；用 starter-core 回归证明 Filter 装配和事件链隔离。
3. 用 `TopicResolverTest`、Redis TopicResolver IT、stub resolver IT、Kafka/Published 回归证明 API annotation、类名 fallback、custom resolver 与 `@Published` 优先级；其中 Redis 和 Kafka 均须覆盖「空 `@Published.topic` + 自定义 resolver 返回非 `null`/非空字符串 topic」的既有接管语义，及 resolver 返回 `null` 或空字符串时仍 fail-fast 的分支。
4. 用 `PackageCycleTest` 的 direct rule、module boundary/enforcer 测试和全 reactor 构建证明没有借由 frozen baseline 隐藏 cycle。
5. 以 Testcontainers 运行真实 Redis/MySQL 适配器路径，不以 mock 替代 broker 或持久化语义。

## Deliberately Rejected Alternatives

1. **分阶段暂留兼容层**：能缩小单次 diff，但会延后破坏性契约和 cycle 收口，并允许旧路径持续假绿。
2. **先删 shim、再用编译错误逐点迁移**：缺少行为基线，容易误删 topic fallback、filter order 或 `@Published` fail-fast 语义。

因此采用“先 RED 证明、迁移活跃调用方、原子删除 manifest、直接架构验证”的单一 SR-3b 交付。
