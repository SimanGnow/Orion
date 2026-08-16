# 2.3-U6-S2 DomainEventEnvelope 契约收敛验收

> 状态：**⚠️ 行为验收通过；历史 TDD 门禁未满足（Gate 0 follow-up `9adb4fe`）**
> 日期：2026-08-06
> 分支：`refactor/2x-u6-domain-event-model-convergence`
> 主 commit：`3df46a2 refactor(2.3-U6): 收敛 EventData 为 DomainEventEnvelope`
> 实施计划：[2026-08-06-u6-domain-event-envelope-convergence.md](../../../../docs/superpowers/plans/2026-08-06-u6-domain-event-envelope-convergence.md)
> 路线图：[09-execution-plan-2.x-unified-bus.md](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md) §U6-S2

## 1. 任务摘要

本切片将 U6-S1 留下的过渡 `EventData<T extends DomainEvent>` 正式收敛为
`DomainEventEnvelope<T extends DomainEvent>`。`orion-api` 旧契约被删除，生产代码、测试、JPA、Outbox、
Spring、in-memory EventBus、receipt 与投影相关边界统一迁移到新契约。

本切片只做 API/源码命名收敛，不改变 wire 字段、数据库 schema、Outbox 状态机、`OutboxFindNextRetry`、
`LOCAL_FIRST`、receipt 激活或 U5 EventBus 兼容窗口行为。

## 2. 设计与实现摘要

- 新增纯 API 接口 `DomainEventEnvelope<T extends DomainEvent>`，声明 `getEventId()`、`getPayload()`、
  `getTimestamp()` 和抽象 `getArId()`。
- 删除 `orion-api/src/main/java/com/orion/api/event/data/EventData.java`，旧 FQN
  `com.orion.api.event.data.EventData` 不再可加载。
- 全 Reactor 的发送、消费、事件溯源、Outbox、receipt、Projection 与测试夹具改用
  `DomainEventEnvelope`；`DomainEventDataSnapshot` 的冻结 `arId` 语义保持不变。
- `ReceivedEventEnvelope#getArId()` 继续返回冻结的 `partitionKey`，与发送侧从 arId 规划分区键的语义对称。
- `DomainEventDataSnapshot`、`GenericDomainEventData`、`ReceivedEventEnvelope` 类名及运行时行为保留。
  `PublishedEventEnvelope` 有意不实现该接口，因为它是没有 `arId` 的独立 wire record。
- `OutboxFindNextRetry` 未重命名、迁移或修改。

## 3. 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| `DomainEventEnvelope<T>` 直接绑定 `DomainEvent` 并声明四个方法 | ✅ | `DomainEventModelConvergenceGuardTest` |
| `EventData.java` 与旧 API FQN 不存在 | ✅ | 收敛守卫、源路径检查、精确旧 FQN 扫描 |
| 全 Reactor 的生产/测试/JPA/Outbox/Spring/EventBus 边界完成迁移 | ✅ | 全 Reactor 编译与回归测试 |
| 快照 `arId`、接收 `partitionKey` 冻结语义保持 | ✅ | receipt、snapshot、wire envelope 合同测试 |
| U5/U6 退役守卫保持通过 | ✅ | 27 项架构守卫组合 |
| 未修改 schema、retry finder、LOCAL_FIRST 或 receipt 激活 | ✅ | 变更范围审计、`git diff --name-only` |

## 4. 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | ---: | --- |
| `mvn -q clean install` | 全 Reactor 单测 + Testcontainers IT | 492 | ✅ 0 failures / 0 errors / 0 skipped |
| U6 收敛 + U5 退役守卫组合 | Arch/source guard | 27 | ✅ 0 failures / 0 errors / 0 skipped |
| `mvn -q -DskipTests package` | 全 Reactor 编译 | - | ✅ |
| `git diff --check` | 工作树检查 | - | ✅ |

权威全量验证使用项目 JDK 21 和默认 Maven 本地仓库，未指定其他项目的 repository：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q clean install
```

守卫组合使用：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest,U4DecisionConsistencyGuardTest,\
U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

精确旧契约扫描：

```bash
rg -n 'com\.orion\.api\.event\.data\.EventData' \
  --glob '*.java' --glob '!**/target/**' \
  --glob '!orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java'
test ! -e orion-api/src/main/java/com/orion/api/event/data/EventData.java
```

扫描无活动旧 API FQN；`DeprecatedManifestRetirementGuardTest` 中的
`com.orion.core.event.data.EventData` 是另一批历史退役契约的守卫素材，不是本切片的 `orion-api` API 引用。

## 5. TDD 证据

| 验收项 | RED | GREEN |
| --- | --- | --- |
| 新 envelope 契约存在且直接绑定 `DomainEvent` | 收敛守卫在新接口尚未创建时，`Class.forName("com.orion.api.event.data.DomainEventEnvelope")` 断言失败；失败是预期契约缺失，不是编译或环境错误。 | 同一守卫命令通过，接口可加载、类型变量边界和四个方法均符合断言。 |
| 全链路从 `EventData` 迁移到 `DomainEventEnvelope` | 删除旧契约前保留迁移桥接；逐模块迁移后，未迁移 fixture 的编译失败暴露剩余边界，补齐后聚焦测试通过。 | 全 Reactor `492 / 0 / 0 / 0`，且旧 API 文件/FQN 扫描为空。 |

## 6. 设计取舍与偏差

- `getArId()` 保持抽象方法，不使用 default 委托 payload，避免快照冻结值被静默绕过。
- `ReceivedEventEnvelope#getArId()` 返回 `partitionKey`，保持接收侧冻结值与发送侧分区规划的一致性。
- 本切片只做命名/API 收敛，不把 `DomainEventDataSnapshot`、`GenericDomainEventData` 改名，也不抽取
  `ReceivedEventEnvelope` 与 `PublishedEventEnvelope` 的 transport 基类；这些结构调整留给后续独立切片。
- `GenericDomainEventData` 保留在 `orion-jpa`，因为 `fromRecord` 的版本升级与反序列化入口仍属于 JPA 读取边界。

## 7. 已知遗留与后续切片

1. `DomainEventDataSnapshot`、`GenericDomainEventData` 的类名历史包袱及 transport envelope 基类抽取，登记为后续独立重构，不阻塞本切片。
2. U6-S3/S4 保留给 `LOCAL_FIRST` 双腿 receipt、安全开闸、统一注册面和 `origin_consumer_id` 激活。
3. Mockito/Byte Buddy 自附加、Testcontainers reuse 未开启、Flyway 对 MySQL 8.4 的版本提示属于环境/工具提示，未形成测试失败。

## Refs

- 设计：[2026-08-06-u6-domain-event-envelope-convergence-design.md](../../../../docs/superpowers/specs/2026-08-06-u6-domain-event-envelope-convergence-design.md)
- 实施计划：[2026-08-06-u6-domain-event-envelope-convergence.md](../../../../docs/superpowers/plans/2026-08-06-u6-domain-event-envelope-convergence.md)
- 前置：[2x-u6-domain-event-model-convergence.md](./2x-u6-domain-event-model-convergence.md)
- 前置：[2x-u6-outbox-contract-convergence.md](./2x-u6-outbox-contract-convergence.md)

## Spec P2 review followup 修复对照（2026-08-12）

### P2 测试 fixture 仍使用 EventData 命名

**反馈**：12 个 U6-S2 变更测试仍使用 `TestEventData`、`StoredEventData`、`WireEventData` 或
`EventDataBatches`，与实施计划的 fixture 命名收敛要求不一致。

**根因**：主迁移只替换了 fixture 实现的接口与 import，没有同步本地测试类型和测试方法名称。

**修复**：将上述测试符号统一改为 `TestEventEnvelope`、`StoredEventEnvelope`、
`WireEventEnvelope` 和 `EnvelopeBatches`；明确保留设计指定不改名的生产类
`DomainEventDataSnapshot`、`GenericDomainEventData`。精确旧名扫描归零，相关模块聚焦测试通过。

### P2 当前态架构文档仍暴露 EventData

**反馈**：`02-architecture.md` 与 `03-abstractions.md` 的 2.3 当前目标章节仍以 `EventData` 描述
receive、publisher、planner 和 receipt repository 边界。

**根因**：U6-S2 已同步 ADR、迁移指南和执行计划，但漏同步两个当前态架构摘要。

**修复**：两个当前态章节统一改为 `DomainEventEnvelope`；明确标注日期或里程碑的 2.0、2.2、U5、
U6-S1 历史快照保留当时真实的 `EventData` 术语，不倒写历史证据。

### P2 U6-S2 生命周期状态不一致

**反馈**：设计头部和主执行计划仍把 U6-S2 描述为待实施，而验收记录与索引已经标为已验收。

**根因**：实现与验收完成后未传播生命周期状态。

**修复**：设计状态改为已实施并验收；主执行计划把 U6-S2 移入已验收集合，仍保留 U6-S3/S4 与
U7 待执行。任务专项一致性扫描和双轴复审结果记录在
[`2026-08-12-u6-s2-spec-p2-review-closure-ledger.md`](../../../../docs/superpowers/validation/2026-08-12-u6-s2-spec-p2-review-closure-ledger.md)。

**验证**：12 个受影响测试类共 `53 / 0 / 0 / 0`；专项一致性扫描 `19 / 0`；本次修复文件的
`git diff --check` 通过。

## Gate 0 review followup（2026-08-16）

### P1 收敛守卫没有覆盖完整架构边界

**反馈**：`DomainEventModelConvergenceGuardTest` 只验证新接口的方法形态和旧运行时 FQN，不验证接口属性、
三个 canonical wrapper、旧源文件路径和活动源码旧 FQN，因此不能阻止局部回退。

**根因**：U6-S2 实现已经建立正确类型关系，但验收守卫只移植了实施期的最小反射断言，没有把设计 §6.1
声明的全部 rollback 类别固化为可执行约束。

**修复**：守卫新增 `DomainEventEnvelope` 必须是接口，以及 `ReceivedEventEnvelope`、
`DomainEventDataSnapshot`、`GenericDomainEventData` 必须实现该接口的断言；同时验证旧
`EventData.java` 路径不存在，并扫描活动 Java 源码确保旧 API FQN 零引用。生产类型本来已经满足这些约束，
本项是 characterization coverage，不修改运行时行为，也不人为制造 RED。

### P1 编译失败被错误登记为 RED

**反馈**：§5 第二行把“未迁移 fixture 的编译失败”写入 RED 列，违反 Orion 工作流中“编译错误不得作为
RED”的硬门禁，也不能证明旧 API 退役具有断言级失败证据。

**根因**：机械类型迁移跨越多个模块，实施时把编译器暴露的剩余调用点误当成 TDD RED，而没有在删除旧 API
前建立能够独立失败的全链路契约断言。

**纠正**：保留 §5 原表作为历史记录，但该行不再被视为有效 RED，也不用于证明 U6-S2 满足了历史 TDD 门禁。
实施完成后无法补造当时的 RED；此前没有获得 TDD 例外批准，本 follow-up 也不声称追认。U6-S2 的运行时行为
仍由原有全 Reactor、架构守卫和本次新增 characterization 证明，但流程状态明确降为“行为验收通过；历史
TDD 门禁未满足”。

### P2 主执行计划缺少影响文件

**反馈**：主计划 U6-S2 从“范围”直接进入“验收”，缺少 Orion 执行任务强制五段中的“影响文件”。

**修复**：补充 API、core/event-core、JPA/Outbox、Spring/EventBus、测试与文档的实际影响边界，不改变
U6-S2 已冻结的范围、验收标准或后续 LOCAL_FIRST 切片。

### Gate 0 验证

- `DomainEventModelConvergenceGuardTest`：`7 / 0 / 0 / 0`。
- U4/U5/U6 架构守卫：`28 / 0 / 0 / 0`。
- 12 个 Spec P2 受影响测试类：`53 / 0 / 0 / 0`，包含真实 MySQL、Redis、Kafka Testcontainers。
- Gate 0 + Spec P2 一致性扫描：`26 / 26 PASS`；仓库 `git diff --check` 和旧 API 源/FQN 扫描通过。
- 沙箱内首次 Testcontainers 回归因 Docker socket 权限失败；相同命令在获批 Docker 环境通过。环境失败不作为 RED 或行为证据。
- 历史 TDD 纠正、五段结构与完整命令结果记录于
  [`2026-08-12-u6-s2-spec-p2-review-closure-ledger.md`](../../../../docs/superpowers/validation/2026-08-12-u6-s2-spec-p2-review-closure-ledger.md)。
- Gate 0 代码与测试 follow-up 已由 `9adb4fe` 固化；本段为其验收续记。
