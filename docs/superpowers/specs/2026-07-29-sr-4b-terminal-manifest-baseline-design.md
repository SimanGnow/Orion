# SR-4b-a 终态弃用 Manifest 与测试基线设计

> 状态：已批准（2026-07-29）<br>
> 分支：`refactor/2x-sr4b-terminal-manifest-baseline`（基于 SR-4c tip）<br>
> 上游：ADR-0006、ADR-0007、2.x SR-2 / SR-3a / SR-3b / SR-4a / SR-4c 验收记录<br>
> 下游：SR-4b-b（冻结基线后的 5× 全 Reactor 稳定性门禁）

## 1. 目标与拆分

SR-4b 保持为一个用户可见的 2.x 壳退役收口任务，但按不可逆依赖拆为两段：

1. **SR-4b-a（本设计）**：删除最后两个已批准的弃用 API，冻结严格的源码 `@Deprecated` manifest，完成终态文档对账，并以一次真实 Testcontainers 全 Reactor 构建建立新基线。
2. **SR-4b-b（后续）**：固定 SR-4b-a 的提交、JDK、Maven 本地仓库和命令，连续执行 5 次全 Reactor 门禁；只有 5/5 的测试总数相同且 failures/errors/skipped 均为零，才能关闭 SR-4b 总验收。

这样不会把一次基线测量误称为稳定性结论，也不会在测试总数尚未冻结时开始 5× 门禁。

## 2. 已批准的终态裁决

### 2.1 删除 `CheckpointedProjectionStore`

删除 `orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java`。

- 用户已确认不存在外部实现或引用，接受该 2.2 破坏性 API 删除。
- 仓内没有实现或可执行调用点；仅有该类型本身和四处 Javadoc 提及。
- 旧 `storeAndCheckpoint(T, ProjectionCheckpoint)` 不做 rename shim。异步路径统一使用 `Projection#on(...)` 写读模型，并由 `ProjectionCheckpointStore#checkpoint(...)` 提交位点。
- 同一 JPA 资源路径仍由既有 invoker 事务闭合；Mongo 等异构读模型继续遵循幂等 upsert + 重投收敛的最终一致语义。删除不改变已有 JPA/Mongo 实现的行为。
- ADR-0006 中“C1 兼容不删”的历史裁决须追加带日期的撤销/完成说明；不得保留与代码相反的承诺。

### 2.2 删除 `OutboxRowFixtures.preparedRow(String)`

删除 `orion-test-support-jpa` 的 `OutboxRowFixtures.preparedRow(String)`。

- 它是 P0-3 `PREPARED → PROCESSING` 重命名留下的 `@Deprecated(forRemoval = true)` 转发方法。
- 全仓无调用；`processingRow(String)` 是唯一现行 fixture API。
- 历史 P0 文档保留事实记录，不把历史证据从文档中抹去。

## 3. 最终 `@Deprecated` manifest

SR-4b-a 后，扫描范围严格为 `orion-*/src/main`，只允许以下 **7 个真实注解**：

| 类型 / 成员 | 位置 | 保留理由 |
| --- | --- | --- |
| `com.orion.core.event.data.EventData` | `orion-core` | 仍处于 API 数据包装兼容窗口 |
| `com.orion.core.event.data.DomainEventData` | `orion-core` | 同上 |
| `com.orion.core.event.data.IntegrationEventData` | `orion-core` | 同上 |
| `com.orion.core.event.integration.IntegrationEventConverter` | `orion-core` | 等待 ADR-0002 阶段三的 `ExternalContractFilter` |
| `com.orion.core.event.integration.IntegrationEventConversionManager` | `orion-core` | 同上，starter 保留 no-op 兼容装配 |
| `ReceivedEventRepository#save(IntegrationEventData)` | `orion-core` | 永久红线 SPI 的旧单参 default 委托 |
| `ReceivedEventRepository#exists(String)` | `orion-core` | 同上 |

任何第 8 项（含类、方法或构造器级注解）均为失败；不以过期的“61 个”历史盘点计数作为验收依据。

## 4. 守卫与 TDD

新增 `DeprecatedManifestRetirementGuardTest` 至 `orion-integration-test`：

1. 递归扫描所有 `orion-*/src/main/**/*.java`，忽略注释/Javadoc，仅识别实际 `@Deprecated` 注解与紧随其后的声明。
2. 断言扫描结果与第 3 节的七项精确 manifest 双向相等，避免“少扫一项”或“新增一项未裁决”。
3. 反射断言 `OutboxRowFixtures` 不再声明 `preparedRow(String)`；源文件 manifest 断言 `CheckpointedProjectionStore.java` 不存在。

TDD 顺序固定为：先提交/运行守卫使其因当前两个额外弃用项而 RED；随后删除两项、修正引用 Javadoc 与 ADR 说明，运行同一命令 GREEN。守卫不依赖被删除类型，以确保删除后仍能编译运行。

## 5. 文档终态对账

终态事实与历史记录必须分层：历史 2.0 GA / 2.1 评审证据不重写，当前指南以带日期的 2.2 reconciliation 明确覆盖。

| 文档 | 变更方式 |
| --- | --- |
| `adr/0006-cqrs-projection-abstraction.md` | 追加 SR-4b-a 撤销 C1 保留的裁决、无消费者依据和替代语义；保留原 C3a 历史记录。 |
| `adr/0007-shim-retirement.md`、`09-execution-plan-2.x-shim-retirement.md` | 记录两项最终删除、七项 manifest、SR-4b-a / SR-4b-b 依赖及状态。 |
| `migration/2.0-ga-upgrade.md` | 追加“2.2 / 2.x 退役已完成”章节：最终旧 FQN/artifact → 新 FQN 或“无替代、删除”表，业务升级步骤，SR-3a 旧注入类型的编译期破坏说明，以及 `CheckpointedProjectionStore` 的拆分迁移说明。 |
| `migration/2.0-ga-config-reference.md` | 以当前源码为准更新 Maven/ArchUnit 守卫模块数、测试类与名称；不再列已删的 `ShellModulesBoundaryTest` / `InfrastructureSplitBoundaryTest`。 |
| `project-architecture-review-2.1.md` | 在 §2–§6 各追加带日期的 2.2 terminal reconciliation：当前模块表、依赖图、CI 守卫、D3 和改善项均反映 SR-2 至 SR-4b-a 终态，而不改写 2026-07-17 snapshot。 |
| `02-architecture.md` | 追加 2.2 terminal supplement，标明它覆盖原 2.0 GA 目标图中已退役的 query-JPA/壳模块和已落地 projection 模块，避免“目标架构”与终态代码冲突。 |
| `09-execution-plan.md`、`acceptance/README.md` | 导航升级为 SR-4a → SR-4c → SR-4b-a → SR-4b-b；创建两个验收条目。跨任务遗留 0 / 0a 仅在 SR-4b-b 完成后关闭。 |

`migration/2.0-ga-release.md`、既有 SR-2~SR-4c 验收正文和历史 issue mapping 不做改写；若需关联，只追加明确的下游完成链接。

## 6. 基线与 5× 门禁

### SR-4b-a 的一次基线

在工作树无本任务未提交变更、Docker 可用的条件下，使用固定 Maven 调用（不使用 `-q`，以保留可审计的 Reactor/Surefire 摘要）：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
```

日志重定向仅用于保存每轮证据，可使用不同的临时文件路径；冻结的是上述 Maven 参数、JDK、Maven 本地仓库和 Testcontainers 开关。从本次构建产生的所有 Surefire `TEST-*.xml` 汇总每个 reactor 模块与全仓的 tests / failures / errors / skipped；不得把 `orion-integration-test` 的单模块汇总行误记为全 Reactor 总数。验收中还须列出 SR-2 至 SR-4b-a 删除或新增的兼容测试/守卫清单，并用提交范围和现有验收记录复核。

### SR-4b-b 的稳定性门禁

SR-4b-b 不改源码或基线口径。它从 SR-4b-a 的冻结提交开始，以完全相同的命令连续运行五次；每轮记录 commit、总测试数、失败/错误/跳过数、耗时和结果。任一轮非零或总数漂移即不通过，先诊断后重新建立候选基线，不能挑选性忽略一轮。

## 7. 非目标与验收

本任务不新增 projection API、不修改 Flyway/schema、不改变投影 runtime 路由，也不提前声称 SR-4b-b 的 5× 成功。

SR-4b-a 完成条件：

1. 两项 API 的守卫 RED → GREEN 证据完备，七项 manifest 严格一致。
2. 迁移和架构终态文档与源码/POM/测试守卫一致，历史记录保持可追溯。
3. 一次真实全 Reactor + Testcontainers 构建通过，并记录可复现的全仓基线。
4. `acceptance/2x-sr4b-a-terminal-manifest-baseline.md` 和 README 索引记录完成，同时明确 SR-4b-b 仍待执行。
