# SR-4d 最终 Deprecated 契约退役设计

> 状态：已批准（2026-07-29）<br>
> 分支：`refactor/2x-sr4d-final-deprecation-retirement`<br>
> 基线：`631f97a`（SR-4b-a 冻结候选；SR-4b-b 仍须在该冻结提交独立完成 5× 门禁）<br>
> 授权：用户已确认所有下游均无这七项 API 的调用或实现，并接受 2.2 的源码/二进制破坏。

## 目标

删除 `orion-*/src/main` 中最后七项真实 `@Deprecated` 声明，使生产源码的弃用契约预算归零。此次是独立的 SR-4d，不把源码改动混入 SR-4b-b 的冻结稳定性候选。

## 已批准裁决

### 1. 删除 core 事件数据包装壳

删除：

- `com.orion.core.event.data.EventData`
- `com.orion.core.event.data.DomainEventData`
- `com.orion.core.event.data.IntegrationEventData`

所有活跃生产使用点改为 `com.orion.api.event.data.*`。API 仍保有
`DomainEventData <: EventData` 与 `IntegrationEventData <: EventData` 的层级，因此事件 ID、时间戳、聚合 ID、topic 和 type 元数据及基于 `instanceof` 的路由语义不变；消失的只是旧 core FQN 与它们的兼容层级。

迁移范围包括 core/JPA 的 `Generic*EventData`、`EventStore`、`AbstractEventStore`、`OutboxEventFactory`、`DomainEventRecord`、`JpaDomainEventStore`，以及 `EventPublisherListener`。现有 generic 实现继续包装 core 事件基类，但直接实现 API 数据契约。

### 2. 删除领域事件转换兼容链

删除：

- `IntegrationEventConverter`
- `IntegrationEventConversionManager`
- `CoreEventConfig` 中的兼容 manager Bean

`DomainEventBatchProcessor` 移除 manager 构造参数、转换判断和集成事件结果集合；它只创建领域事件的数据包装、写入领域 Outbox 行并发布领域事务事件。`OrionJpaStarterAutoConfig` 同步移除 manager 注入。

删除前后的边界如下：

```text
删除前：DomainEvent ─┬─> domain data + DOMAIN Outbox
                    └─> legacy converter ─> integration data + INTEGRATION Outbox

删除后：DomainEvent ───> API domain data + DOMAIN Outbox
```

本次不实现 `ExternalContractFilter`，也不提供 converter 的 rename shim、空 Bean 或反射 fallback。未来确有外部 schema 与内部 schema 不一致时，P3-3 应以独立设计在发布边界引入 schema 映射能力，而不是恢复这条领域事件自动转换链。

这会移除 converter 返回 `null` 或抛异常的旧分支；仓内生产没有 converter 实现，用户也已确认无外部实现，因此现有有效业务流不丢失。

### 3. 收口 ReceivedEventRepository 的旧单参 API

删除 `ReceivedEventRepository` 的两个 deprecated default 方法：

- `save(IntegrationEventData<?>)`
- `exists(String)`

保留接口本身和正式 SPI：

- `save(IntegrationEventData<?>, String consumerId)`
- `exists(String consumerId, String eventId)`

`IntegrationEventHandlerInvoker` 已按 `(consumer_id, event_id)` 使用正式方法，JPA 实现和仓内测试替身也迁移到这两个签名。`orion.event.consumer-id` 的配置解析及其 `__default__` 回退仍存在；被删除的是旧调用方遗漏 `consumerId` 时由 default 方法隐式委托到 `__default__` 的行为。

## 兼容性与非目标

这是有意的 2.2 breaking change：七个旧 FQN 或两条旧单参调用将在编译/链接期失败。用户的下游零消费者确认是此裁决的唯一兼容性前提。

不修改数据库 schema、Flyway、Outbox 状态机、received-event 复合唯一键、现有 consumer-id 解析、投影事务语义或直接事件总线能力。不提前实现 ExternalContractFilter，也不将 SR-4b-b 的一次或五次结果挪作本任务的验证结论。

## 守卫、测试与 TDD

1. 将 `DeprecatedManifestRetirementGuardTest` 的生产 AST 期望从精确七项改为零项，并增加五个已删类的 FQN/source 缺席断言，以及两个旧仓储签名的反射缺席断言。先运行守卫，预期因现有七项而 RED。
2. 迁移生产与测试 import、删除七个声明和已废弃的 converter 专属 E2E 场景；用同一守卫命令 GREEN。
3. 将原 core wrapper 红线契约测试改为 API 契约/路由回归：generic wrapper 可作为 API 数据契约进入现行总线端口，`EventPublisherListener` 仍按 API domain/integration 数据识别 event ID。
4. 更新 starter JPA/Kafka 组合装配测试，移除仅为 manager 存在的 mock Bean；保留领域 Outbox、事务发布、consumer-aware 幂等与 JPA 自动配置测试。
5. 运行受影响模块的单测和真实 Testcontainers 回归，再运行一次完整 Reactor `clean install`。SR-4b-b 的 5× 门禁保持对 `631f97a` 的独立证据，不因 SR-4d 而被宣称完成或复用。

守卫扫描范围只限活跃生产源码，历史文档中的 FQN 作为决策证据可保留。测试源码中为 parser fixture 使用的 `@Deprecated` 也不计入生产预算。

## 文档与决策历史

ADR-0007、2.x 执行计划、2.0 GA upgrade guide 和架构评审中“七项终态保留”或 `ReceivedEventRepository` 永久红线的当前结论，改为带日期的 SR-4d 覆盖裁决，并记录本次用户的零消费者确认。

SR-4b-a 的验收正文与其 `631f97a` 基线是历史事实，不改写；在新 SR-4d acceptance 中明确它的七项 manifest 已被后续裁决取代。`DeprecatedManifestRetirementGuardTest` 的名称可以保留，但 DisplayName、注释和断言需改为“生产源码零 deprecated”。

## 验收条件

1. 活跃生产源码 AST 扫描结果为空，五个已删类型和两个旧仓储方法均无法再被发现。
2. 所有活跃生产/测试/POM 代码不再依赖旧 core data FQN、converter FQN 或 manager FQN；历史文档命中单独保留并已说明现行裁决。
3. 领域事件的 Outbox 持久化与事务后发布、按 consumer 的幂等去重和 starter 装配均有回归证据。
4. ADR、迁移说明、执行计划、架构评审和新的 SR-4d acceptance 与源代码保持一致，SR-4b-b 的冻结门禁状态不被改写。
5. 每项新/改变的可观察行为均具备 RED → GREEN 记录，且完整 Reactor 验证成功。
