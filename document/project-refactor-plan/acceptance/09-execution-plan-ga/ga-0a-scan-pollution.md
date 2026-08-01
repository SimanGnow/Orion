# GA-0a 修 #9 `EventUpgradeIT` 扫描污染（轻，可先落地）

> 分支：`main`（沿袭 P3-1a 链式累加口径） · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-0a
> 前置：[P3-1a-3](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md)（P3-1a 链路全部 ✅）
> 性质：**存量红测清零（#9）**——纯测试 fixture/配置隔离，不改产品码、不改 Validator 行为

## 任务摘要

清掉 [`acceptance/README.md`](../README.md) §跨任务通用遗留 #9。`EventUpgradeIT` 的
`@TestPropertySource(properties = "orion.event.scan-packages=com.orion.it.event")` 扫进了同包下
`MetadataResolverTest` 的合成 fixture（`DistributedNoTopicEvent` 等带 `@Published(DISTRIBUTED)` 但缺
topic/`@RegisteredEvent`），触发 `PublishedEventContractValidator` 启动期 fail-fast（7 项违例，5 用例
ApplicationContext 加载失败）。

**处置（择一，计划优先前者）**：把合成 fixture 迁出扫描包。**实际落地**：迁到 `com.orion.it.violation`
兄弟包（**非** `com.orion.it.event` 子包——关键发现见下）。

**红线遵守**：纯测试 fixture/配置隔离，**0 产品码变更、0 Validator 行为变更**。

## 实现摘要

### 关键发现：`ClassPathScanningCandidateComponentProvider` 递归扫描子包

计划建议迁到 `com.orion.it.event.fixture.metadata` 子包。**实施时发现不可行**：Spring 的
`ClassPathScanningCandidateComponentProvider.findCandidateComponents(pkg)` 会**递归扫描 `pkg` 及其所有子包**。
若把违例 fixture 放在 `com.orion.it.event.fixture` 子包，`scan-packages=com.orion.it.event` 仍会递归命中，
fail-fast 不解除（已实测复现）。

**正确切口**：迁到 `com.orion.it.event` 的**兄弟包** `com.orion.it.violation`（与 `com.orion.it.event` 平级、
非其子包），`scan-packages=com.orion.it.event` 不会递归扫到本包。同时 `PublishedEventContractValidatorIT`
的违例测试显式扫描 `com.orion.it.violation`，违例素材仍被覆盖。

### 1. 迁移 4 个违例 fixture 到 `com.orion.it.violation`（新增包）

| 文件（新路径） | 原位置 | 迁移理由 |
| --- | --- | --- |
| [`orion-integration-test/.../it/violation/DistributedNoTopicEvent.java`](../../../orion-integration-test/src/test/java/com/orion/it/violation/DistributedNoTopicEvent.java)（新） | `MetadataResolverTest` 内嵌静态类 | 原 P3-2a 合成 fixture：`@Published(DISTRIBUTED)` 缺 topic + 缺 `@RegisteredEvent`。嵌套类仍被 `ClassPathScanningCandidateComponentProvider` 扫到（满足 `isIndependent()`），是 #9 的主违例源 |
| [`orion-integration-test/.../it/violation/DualTopicEvent.java`](../../../orion-integration-test/src/test/java/com/orion/it/violation/DualTopicEvent.java)（新） | `com.orion.it.event.DualTopicEvent` | P3-2a fixture：`@Published(DISTRIBUTED, topic="published.first")` + `@Subscribe("subscribe.second")`，缺 `@RegisteredEvent` |
| [`orion-integration-test/.../it/violation/PublishedDistributedBlankTopicEvent.java`](../../../orion-integration-test/src/test/java/com/orion/it/violation/PublishedDistributedBlankTopicEvent.java)（新） | `com.orion.it.event.PublishedDistributedBlankTopicEvent` | P3-2a review followup fixture：`@Published(DISTRIBUTED, topic="   ")` 纯空白 topic |
| [`orion-integration-test/.../it/violation/PublishedDistributedNoTopicWithSubscribeEvent.java`](../../../orion-integration-test/src/test/java/com/orion/it/violation/PublishedDistributedNoTopicWithSubscribeEvent.java)（新） | `com.orion.it.event.PublishedDistributedNoTopicWithSubscribeEvent` | P3-2a review followup fixture：`@Published(DISTRIBUTED)` 缺 topic + `@Subscribe("subscribe.fallback")` |

每个迁入 fixture 的 javadoc 均补「GA-0a 迁包理由」段，说明兄弟包选址关键（递归扫描约束）。

### 2. 引用方更新 import（5 个测试类）

| 文件 | 变更 |
| --- | --- |
| [`orion-integration-test/.../it/event/MetadataResolverTest.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/MetadataResolverTest.java) | 删除内嵌 `DistributedNoTopicEvent` 静态类；import 改引 `com.orion.it.violation.DistributedNoTopicEvent` + `com.orion.it.violation.DualTopicEvent`；补 GA-0a 迁包注释 |
| [`orion-integration-test/.../it/event/TopicResolverTest.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/TopicResolverTest.java) | 3 个 import 改引 `com.orion.it.violation.*`（DualTopicEvent / PublishedDistributedBlankTopicEvent / PublishedDistributedNoTopicWithSubscribeEvent） |
| [`orion-integration-test/.../it/event/PublishedMissingTopicFailFastIT.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/PublishedMissingTopicFailFastIT.java) | 2 个 import 改引 `com.orion.it.violation.*`（PublishedDistributedBlankTopicEvent / PublishedDistributedNoTopicWithSubscribeEvent） |
| [`orion-integration-test/.../it/event/PublishedTopicPublishIT.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/PublishedTopicPublishIT.java) | import 改引 `com.orion.it.violation.DualTopicEvent` |
| [`orion-integration-test/.../it/event/PublishedEventContractValidatorIT.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/PublishedEventContractValidatorIT.java) | 违例测试扫描目标从 `com.orion.it.event` 改为 `com.orion.it.violation`：`ViolationTestApp` 的 `@AutoConfigurationPackage(basePackages="com.orion.it.violation")` + `scanPackagesWithViolationsFailsStartup` 的 `orion.event.scan-packages=com.orion.it.violation`；DisplayName/注释同步更新 |

### 3. 旧 fixture 文件删除（3 个）

`com.orion.it.event.DualTopicEvent.java` / `PublishedDistributedBlankTopicEvent.java` /
`PublishedDistributedNoTopicWithSubscribeEvent.java` 删除（内容已迁到 `com.orion.it.violation`）。
`DistributedNoTopicEvent` 原为 `MetadataResolverTest` 内嵌类，随该类编辑移除（无独立文件可删）。

## 验收清单（来自 [09-GA §GA-0a](../../09-execution-plan-ga.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① `EventUpgradeIT` 5 用例 Context 正常加载、全绿 | ✅ | `Tests run: 5, Failures: 0, Errors: 0`——迁包后 `scan-packages=com.orion.it.event` 不再扫到违例 fixture，Context 正常加载，5 用例全绿。修复前 5 用例 Context 加载失败（7 项违例 fail-fast） |
| ② `MetadataResolverTest` 合成 fixture 不再污染其他 IT 的扫描范围（隔离验证） | ✅ | 4 个违例 fixture 全部迁出 `com.orion.it.event` 包到兄弟包 `com.orion.it.violation`。`scan-packages=com.orion.it.event` 递归扫描不命中 `com.orion.it.violation`（兄弟包非子包——`ClassPathScanningCandidateComponentProvider` 递归约束）。`PublishedEventContractValidatorIT` 显式扫描 `com.orion.it.violation` 仍 fail-fast，证明违例素材未被删除、仅隔离 |
| ③ 产品码 / Validator 行为不变 | ✅ | 本任务 **0 产品码变更**——`PublishedEventContractValidator` / `RegisteredEventRegistrar` / `EventTypeRegistryConfig` / `OrionEventProperties` 全部未改。仅测试 fixture 包路径 + 引用方 import + 违例 IT 扫描目标变更 |
| ④ P0-9 + P2-9 套件维持绿 | ✅ | 全量 `orion-integration-test` 模块测试 `Tests run: 215, Failures: 1`——唯一失败为 `PackageCycleTest`（跨任务通用遗留 #8，GA-0b 责任，base 上即红、非本任务引入）。P0-9 + P2-9 套件全绿 |

## 测试结果

### 受影响测试（迁包后回归）

| 测试套件 | 类型 | 用例数 | 状态 |
| --- | --- | --- | --- |
| `EventUpgradeIT`（#9 修复目标） | Spring `@SpringBootTest` IT | 5 | ✅（修复前 5 用例 Context 加载失败） |
| `MetadataResolverTest`（fixture 迁出方） | JUnit5 单测 | 10 | ✅ |
| `PublishedEventContractValidatorIT`（违例扫描重定向） | `ApplicationContextRunner` IT | 6 | ✅ |
| `TopicResolverTest`（引用方） | JUnit5 单测 | 11 | ✅ |
| `EventTypeRegistryTest`（同包、用 FQCN 白名单不受影响） | JUnit5 单测 | 16 | ✅ |
| `PublishedTopicPublishIT`（引用方，Redis） | Testcontainers IT（Redis） | 2 | ✅ |
| `PublishedMissingTopicFailFastIT`（引用方，Redis） | Testcontainers IT（Redis） | 2 | ✅ |

**回归命令**：

```bash
mvn -pl orion-integration-test -am test \
  -Dtest='EventUpgradeIT,MetadataResolverTest,PublishedEventContractValidatorIT,TopicResolverTest,EventTypeRegistryTest' \
  -Dsurefire.failIfNoSpecifiedTests=false -q
# → Tests run: 48, Failures: 0, Errors: 0, Skipped: 0 + BUILD SUCCESS
```

Redis IT（需 Testcontainers）单独回归：

```bash
mvn -pl orion-integration-test -am test \
  -Dtest='PublishedTopicPublishIT,PublishedMissingTopicFailFastIT' \
  -Dsurefire.failIfNoSpecifiedTests=false -q
# → Tests run: 4, Failures: 0, Errors: 0, Skipped: 0 + BUILD SUCCESS
```

### 全模块套件（确认无新增红）

```bash
mvn -pl orion-integration-test -am test -q
# → Tests run: 215, Failures: 1, Errors: 0, Skipped: 0
#   唯一失败：PackageCycleTest（#8，GA-0b 责任，base 上即红）
```

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 建议迁到 `com.orion.it.event.fixture.metadata` 子包 | 迁到 `com.orion.it.violation` **兄弟包** | `ClassPathScanningCandidateComponentProvider.findCandidateComponents(pkg)` 递归扫描 `pkg` 及所有子包——子包选址会继续被 `scan-packages=com.orion.it.event` 命中，fail-fast 不解除（已实测）。兄弟包不被递归扫到，是正确切口 |

## 已知遗留

1. **`PackageCycleTest` 包循环** — 既有失败，非本任务引入（[跨任务通用遗留 #8](../README.md)），归 GA-0b 收口。
2. **`arch-violations-store` 行号漂移** — 运行 `PackageCycleTest` 时 ArchUnit `FreezingArchRule` 因 `DomainEventBatchProcessor` 行号漂移（P3-1a-3 加 `@SuppressWarnings` 致行号 +1）尝试自动清理 store 中的陈旧 `core→outbox→spring→core` 条目。本任务已**回退**该 store 文件改动（不在 GA-0a 范围），store 漂移随 GA-0b 解环一并处理。

## Refs

- 主 commit：`cc06760 test(it): GA-0a 修 #9 EventUpgradeIT 扫描污染 — 违例 fixture 迁兄弟包 com.orion.it.violation`
- 计划章节：[09-GA §GA-0a](../../09-execution-plan-ga.md)
- 跨任务遗留：[#9 `EventUpgradeIT` 扫描污染](../README.md)（本任务清零）
- 前置任务：[P3-1a-3](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md)（P3-1a 链路全部 ✅）
- 关联任务：[GA-0b](../README.md) §跨任务遗留 #8（`PackageCycleTest` 包循环，GA-4 发布前强制门禁）
- Spring 文档：`ClassPathScanningCandidateComponentProvider` 递归扫描子包行为（`findCandidateComponents(basePackage)` 扫描 `basePackage` 及其所有子包）
