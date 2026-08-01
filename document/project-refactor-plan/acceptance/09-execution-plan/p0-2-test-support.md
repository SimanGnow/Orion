# P0-2 拆出 `orion-test-support-core` / `orion-test-support-jpa` 双层模块

> 分支：`refactor/p0-1-testcontainers-it-skeleton`（与 P0-1 同分支，独立 commit） · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-2

## 任务摘要

测试支撑 DSL 拆为两层：
- `orion-test-support-core` — 纯 EventBus / Awaitility DSL，**不依赖** JPA / Spring Data；
- `orion-test-support-jpa` — Outbox 状态断言、`OutboxEvent` 实体辅助；依赖 `test-support-core` + `orion-jpa` + `orion-outbox-jpa`。

避免「仅需 `FakeEventBus`」的业务测试被迫拉入 JPA。

## 实现摘要

主 commit：`89000e7 test: P0-2 拆出 orion-test-support-core / orion-test-support-jpa 双层模块`

### `orion-test-support-core`（100 行主代码 / 217 行测试）

| 影响文件 | 性质 |
| --- | --- |
| `orion-test-support-core/pom.xml` | 新建：`orion-core` + AssertJ + Awaitility + JUnit Jupiter；**无 JPA / Spring Data** |
| `FakeIntegrationEventBus.java` | 新建：`IntegrationEventBus` impl，捕获所有 `publish` 调用 |
| `FakeDomainEventBus.java` | 新建：`DomainEventBus` impl，记录 `(mode, data)` |
| `OrionAwaitility.java` | 新建：封装默认 5s 上限 / 100ms 轮询 |

### `orion-test-support-jpa`（108 行主代码 / 127 行测试）

| 影响文件 | 性质 |
| --- | --- |
| `orion-test-support-jpa/pom.xml` | 新建：`test-support-core` + `orion-jpa` + `orion-outbox-jpa` + AssertJ |
| `OutboxAssertions.java` | 新建：`against(repo).assertEventually(id).reachesState(SUCCEED, within(5s))` DSL |
| `OutboxRowFixtures.java` | 新建：`initRow` / `processingRow`（P0-3 rename） / `succeedRow` / `failedRow` / `rowInState` 5 个工厂 |

### 其他

| 影响文件 | 性质 |
| --- | --- |
| `pom.xml` | 父 pom 注册 2 个新模块 |
| `orion-bom/pom.xml` | 增加 JUnit BOM (5.14.3) / AssertJ (3.27.3) / Awaitility (4.2.2) / Mockito (5.14.2) + 2 个新模块 BOM 条目 |

## 验收清单

### P0 阶段验收（本任务）

| 验收项 | 状态 | 说明 |
| --- | --- | --- |
| `orion-test-support-core/pom.xml` 直接依赖列表无 `spring-data-jpa` / `spring-data-redis` / `mysql` / `h2` / `jakarta.persistence-api` | ✅ | grep 通过 |
| 源码无 `import jakarta.persistence.*` / `import org.springframework.data.*` | ✅ | grep 通过 |
| `OutboxAssertions.assertEventually(id).reachesState(SUCCEED, within(5s))` DSL 可用 | ✅ | 自测验证 |
| 两模块自测全绿 | ✅ | 19 个测试通过 |

### P1 阶段附加验收（提前满足）

| 验收项 | 状态 | 说明 |
| --- | --- | --- |
| `dependency:tree` 中无 `jakarta.persistence` / `spring-data-jpa` / `mysql` / `h2` / `spring-data-redis` transitive 节点 | ✅ | `orion-core` 通过 `provided` scope 屏蔽 `spring-data-commons` / `jakarta.persistence-api`；`querydsl-jpa-jakarta` 内部 provided 拉 `jakarta.persistence-api`，无 transitive 泄漏 |

## 测试结果

| 测试 | 数量 | 状态 |
| --- | --- | --- |
| `FakeIntegrationEventBusTest` | 4 | ✅ |
| `FakeDomainEventBusTest` | 3 | ✅ |
| `OrionAwaitilityTest` | 3 | ✅ |
| `OutboxRowFixturesTest` | 5 | ✅ |
| `OutboxAssertionsTest`（含 Mockito 异步状态变化） | 4 | ✅ |
| **合计** | **19** | ✅ |

## 已知遗留

1. **DSL 语义偏移**：计划字面 `OutboxAssertions.assertEventually(id).reachesState(...)` 是静态调用；实际采用 `OutboxAssertions.against(repository).assertEventually(id).reachesState(...)`（一层 factory）
   - 避免 thread-local 全局状态，更贴合 DI 实践。
   - **保持现状**，不视为偏差。

2. **`OutboxRowFixtures.preparedRow(eventId)` 在 P0-3 被 rename 为 `processingRow`**
   - P0-2 创建时仍叫 `preparedRow`；P0-3 PREPARED→PROCESSING 重命名带动该方法重命名。
   - 旧名保留 `@Deprecated(forRemoval = true)` 转发别名，业务测试升级窗口宽松。
   - **触发清理**：P0-9 或下个小版本统一移除 deprecated 别名。

3. **`orion-outbox-jpa ↔ orion-test-support-jpa` 循环引用风险**（最终未发生）
   - 评估过将 `orion-test-support-jpa` 作为 `orion-outbox-jpa` 的 test 依赖（用于其单测复用 `OutboxRowFixtures`），但反向依赖链 `test-support-jpa → outbox-jpa` 已存在，会触发 Maven reactor 顺序问题。
   - **当前方案**：`orion-outbox-jpa` 自身单测内联手写 fixtures，不依赖 `test-support-jpa`。
   - **保持现状**。

4. **Mockito self-attaching agent 警告** — 详见 [README.md](../README.md) §跨任务通用遗留 #4。

## Refs

- 主 commit：`89000e7`
- 触发的下游任务：P0-3（`OutboxAssertions` 用于 IT 状态断言；`OutboxRowFixtures` rename）
