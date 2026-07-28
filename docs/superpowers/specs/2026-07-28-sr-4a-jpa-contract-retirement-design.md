# SR-4a JPA Shim and Deprecated Contract Retirement Design

> 状态：已获用户批准（2026-07-28）
> 基线：`main` @ `af63cd4`（SR-3b 已合入）
> 分支：`refactor/2x-sr4a-jpa-shim-retirement`
> 权威变更：用户确认无外部 `OutboxEventEntity` 实现及 `orion-query-jpa.{ReadDb,QueryDslHelper}` 消费者；本设计据此取代 ADR-0007 §3.4 / §3.6 ②③ 的原保留裁决。

## Goal

在 2.2 破坏性窗口完成 SR-4a：删除两个 `orion-jpa` 转发壳、两个已无消费者的 `orion-query-jpa` deprecated 真实实现、`ReceivedEvent` 单参兼容构造，以及 `OutboxEventEntity#getEventType()` 兼容锚点。保留实际仍被使用的 `getEventKind()`、`QuerydslWrapper`、`ReceivedEventRepository` 和所有持久化数据语义。

## Approved Decision

ADR-0007 原先将 `getEventType()` 和 query-JPA 两个类留至下一窗口，理由分别是外部实现兼容和外部消费者兼容。用户现已确认这两类外部消费者均不存在，因此不再保留没有使用者的 deprecated API。

本次是明确的 source- / binary-breaking 变更，允许发生在已选定的 2.2 破坏性窗口；不提供运行时 fallback、反射兼容层或空实现。

## Exact Scope

### Delete

| Kind | Path / member | Reason |
| --- | --- | --- |
| JPA forwarding shim | `orion-jpa/.../extension/ReadDb.java` | 旧包转发入口，无仓内或外部消费者 |
| JPA forwarding shim | `orion-jpa/.../extension/QueryDslHelper.java` | 旧包转发入口，无仓内或外部消费者 |
| Deprecated real query API | `orion-query-jpa/.../ReadDb.java` | 用户确认无外部消费者；仓内仅专属测试使用 |
| Deprecated real query API | `orion-query-jpa/.../QueryDslHelper.java` | 用户确认无外部消费者；无生产调用 |
| Legacy constructor | `ReceivedEvent(IntegrationEventData<?>)` | 仓内已全部使用 `(IntegrationEventData<?>, String consumerId)` |
| Compatibility contract | `core.outbox.OutboxEventEntity#getEventType()` | 用户确认无外部实现；`getEventKind()` 成为唯一正式种类 API |
| Compatibility contract | `outbox.core.port.OutboxEventEntity#getEventType()` | 同上，两个公开端口同步收口 |
| Compatibility implementation | `OutboxEvent#getEventType()` | 只为已删除接口锚点存在 |
| Legacy tests | `ReadDbJpaTest`、`OutboxEventEntityCompatTest` | 分别只验证待删除类和旧外部实现兼容 |
| ReadDb test-only support | `orion-query-jpa` 的 `Sample.java`、`META-INF/persistence.xml` | 仅为已删除的 `ReadDbJpaTest` 提供 H2 持久化单元 |
| Obsolete module edge | `orion-jpa/pom.xml` 中对 `orion-query-jpa` 的直接依赖 | 该依赖唯一服务于两个已删除的转发壳 |
| Obsolete test dependency | `orion-query-jpa/pom.xml` 中 H2 test dependency 及其 Enforcer allow-list 项 | 仅为已删除的 `ReadDbJpaTest` 及其专属持久化单元存在 |

`OutboxRowFixturesTest` 中的断言改为 `getEventKind()`，不再调用删除的方法。

### Keep

- `core.event.integration.ReceivedEventRepository` 及其旧单参 default 方法仍是 ADR-0007 的永久红线，本任务不改。
- `OutboxEventEntity#getEventKind()` 是唯一的正式种类契约；两个接口均将其声明为抽象方法。`OutboxEvent` 已通过 Lombok 的 `eventKind` getter 实现该契约。
- `orion-query-jpa` 模块、`QuerydslWrapper`、Spring Data / QueryDSL 依赖与既有查询能力保留。
- 所有表、列、Flyway 迁移、`event_kind` / `event_type` / `schema_version` 读写语义保持不变。

## Design

### 1. Contract shape after removal

删除两个接口中的 `getEventType()` 与默认转发实现，改为直接声明：

```java
EventType getEventKind();
```

这是有意的破坏性端口收口：任何仍以旧方法实现接口的外部类会在编译期失败。仓内 `OutboxEvent` 的 `eventKind` 字段已有 Lombok getter，因此无需额外业务逻辑；删除其旧 override 和相关 Javadoc 即可。

### 2. Source-retirement proof

新增一个 SR-4a retirement guard，先在删除前得到可解释的 RED，再在同一组断言上 GREEN。它必须检查：

1. 四个待删除 `ReadDb` / `QueryDslHelper` 源文件不存在；
2. 生产、测试、资源和所有 Maven POM 中不再出现四个精确 FQN，包含字符串/反射引用；
3. `ReceivedEvent` 不再声明单参 `IntegrationEventData` 构造器，`JpaReceivedEventRepository` 仍使用双参构造；
4. 两个 `OutboxEventEntity` 接口不再声明 `getEventType()`，而是声明非 default 的 `getEventKind()`；
5. `OutboxEvent` 和活跃测试不再引用 `getEventType()`。

Java 注释从活跃引用扫描中剥离；历史文档命中单独归类。对 `getEventType()` 的扫描限定在 outbox contract、实体和相关测试路径，避免误报 event-record 的同名业务字段 getter。

### 3. Tests and failure semantics

新增的 guard / reflection contract 测试在删除前必须因以下事实 RED：源文件存在、单参构造存在、旧接口方法存在。删除后同一命令必须 GREEN。

保留并运行现有 `JpaOutboxEventMapperTest`，它已验证 `OutboxEvent#getEventKind()` 的 DOMAIN / INTEGRATION 语义。迁移 `OutboxRowFixturesTest` 断言至该正式 API。删除只验证旧外部实现兼容的 `OutboxEventEntityCompatTest`，而不是把它改写成对已不存在的兼容层的测试。

删除 `ReadDbJpaTest`，以及只为它存在的 `Sample.java`、`META-INF/persistence.xml`、query-JPA H2 test dependency 和对应 Enforcer allow-list；不以 mock 或替代实现重新引入同一 API。保留 `QuerydslWrapperTest` 所需的 JUnit / AssertJ 依赖，`QuerydslWrapper` 的现有使用和模块边界规则继续回归。

两个 JPA forwarding shim 删除后，移除 `orion-jpa` 到 `orion-query-jpa` 的直接 Maven 依赖；`orion-jpa` 自己的 H2 test dependency 仍供 `OrionJpaAutoConfigTest` 使用，不能随本次清理删除。

本任务没有数据迁移、异常策略或运行时降级：受影响的已删除 API 在 2.2 直接编译失败；持久化的 consumer-id、outbox event kind、事件类型和 schema version 行为不变。

### 4. Documentation authority

在生产删除前，同一分支上更新 ADR-0007，使它明确记录用户确认的无外部消费者事实，并将：

- §3.4 的 `getEventType()` 裁决改为 SR-4a 删除；
- §3.6 ②③改为 SR-4a 删除；
- §3.7 / §3.8 的成员级 manifest 改为删除；
- §5 / §6 的后果和风险口径同步为已无保留项。

同步更新 `09-execution-plan-2.x-shim-retirement.md` 的 SR-4a 范围和验收标准。`migration/2.0-ga-upgrade.md` 中涉及这几个 API 的即时事实也应改正；SR-4b 仍负责完整 migration 指南收口、测试基线重定和 5x 门禁，不能被提前标为完成。

## Verification Strategy

1. 新 guard / contract 测试 RED → 删除后同命令 GREEN。
2. 运行涉及 `orion-jpa`、`orion-query-jpa`、`orion-outbox-jpa`、`orion-test-support-jpa` 与 `orion-integration-test` 的 focused regression，包括 `JpaOutboxEventMapperTest`、迁移后的 `OutboxRowFixturesTest`、JPA received-event 路径、保留的 `QuerydslWrapperTest` 和模块边界测试。
3. 对四个 FQN 分别跑 Java、resources、POM 三路精确扫描；对 outbox contract 跑限定路径的 `getEventType()` 扫描。活跃引用为零，历史文档必须与更新后的 ADR/迁移指南一致。
4. 运行完整 Maven reactor 的 clean lifecycle；如果现有配置启用 Testcontainers，则以真实 MySQL/Redis 路径完成，不以 mock 代替持久化语义。
5. 在验收记录中保存 RED/GREEN、删除清单、用户授权的 ADR 变更、全量构建结果和 SR-4b 未完成范围。

## Rejected Alternatives

1. **维持 ADR-0007 原裁决**：已没有外部消费者，继续保留只会延长无效 API 和测试负担。
2. **只删 `getEventType()`、保留 query-JPA 真实实现**：没有一致的消费者依据，且会留下无效类级 `@Deprecated` 终态。
3. **删除后保留 default / 反射 fallback**：会掩盖破坏性升级，且与 2.2 窗口的明确 source-breaking 契约矛盾。

因此采用单一、可守卫的扩展 SR-4a 删除集，并把“无外部消费者”作为 ADR 修订的明确前提。
