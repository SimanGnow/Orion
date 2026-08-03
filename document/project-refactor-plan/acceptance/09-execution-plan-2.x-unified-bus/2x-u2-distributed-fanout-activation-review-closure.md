# 2.3-U2 · DISTRIBUTED Fan-out Activation Review Closure Ledger

> 状态：**CLOSED** — 代码、真实 MySQL/Redis/Kafka Testcontainers、全量 reactor 与双轴复审均已收口。
>
> 设计基线：`1451d47`（U2 设计与计划锁定） · 实现起点：`8fab94d` · 实现与 follow-up：`8fab94d..112bc79`
>
> 权威：[ADR-0008](../../adr/0008-unified-event-model-and-bus.md) · [U2 设计](../../../../docs/superpowers/specs/2026-08-01-u2-distributed-fanout-activation-design.md) · [执行计划](../../../../docs/superpowers/plans/2026-08-01-u2-distributed-fanout-activation.md)

本账本按 `review-followup-closure` 工作流维护。每一行是一个原子 finding；提交、编译或单个绿色套件都只是证据，不能替代其关闭条件。

## Scope

- Review baseline：`1451d47`；该提交锁定 U2 设计、owner 的 V062 option A（拒绝 NULL/空白 `event_id`）与 U5/U6 边界。
- Remediation range：`8fab94d..112bc79`；本轮 follow-up 代码提交为 `2d8d896`、`112bc79`。
- Original review source：U2 Task 11 的 Standards/Spec 双轴复审；审查分解出 5 个 P1、2 个 P2 建议，随后全量回归又显出 3 个测试/装配传播遗漏。
- Applicable standards/specs：ADR-0008 §2.3–§2.5、U2 设计 §3/§7/§10、主执行计划 U2、2.3 迁移指南、既有 phase/route/contract guards。
- Verification commands：本文件“传播扫描与验证”、最终 U2 验收记录及真实 MySQL/Redis/Kafka 矩阵；全量 `mvn test` 以 Surefire XML 汇总。
- Bounded assumption：生产目标数据库尚未执行 `V2_0_0_062`；测试容器中的 migration 通过不等于生产部署已完成。
- Canonical decisions：ADR-0008 与 U2 设计；执行计划和迁移指南是派生操作面。
- Acceptance rule：真实容器门禁与全量 reactor 为 U2 验收条件；生产 V062 仍须按迁移指南完成 preflight/drain-or-backfill 后单独批准。

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| U2-SPC-01 | P1 | `DefaultDurableEventPublisher` 只检查 actual transaction，未确认可注册 AFTER_COMMIT synchronization。 | 计划、写行和 committed signal 都必须属于可同步的调用方事务。 | 手工测试只设置了 actual-transaction flag。 | Implementation / transaction | 增加 synchronization gate。 | `DefaultDurableEventPublisher` | durable publisher 测试、starter 测试、U2 设计 §3。 | RED 后 `DurableEventPublisherTest` 证明 planner/writer 均未被调用；GREEN。 | 无。 | ADR-0008 §2.3 已裁决 caller transaction + AFTER_COMMIT。 | CLOSED |
| U2-DB-01 | P1 | V062/preflight 用 `TRIM` 判断空白，不能覆盖 tab/newline。 | option A 的 NULL/空白 identity 与快照字段必须被 MySQL 拒绝。 | SQL 空白语义弱于 Java `isBlank()`。 | Contract / migration | 以 `REGEXP_LIKE(..., '[^[:space:]]')` 统一判断。 | V062、preflight | 静态 SQL guard、真 MySQL tab/newline case、迁移指南。 | `OutboxDeliveryContractSqlGuardTest` RED→GREEN；`OutboxDeliveryContractMigrationIT` 真 MySQL 矩阵 5/5 通过。 | 无；目标生产库仍须单独执行 V062。 | owner option A（U2 设计头部）。 | CLOSED |
| U2-LGC-01 | P1 | 旧 typed committed publisher/listener 仍可在运行时走 AFTER_COMMIT。 | U2 新旧类型可编译，但生产派发只能接受 key-only snapshot signal。 | 兼容 overload 仍有 active listener/发布行为。 | Compatibility / runtime route | 保留 source shape，typed 调用立即 fail-closed，取消 legacy listener annotation。 | `DefaultTransactionCommittedEventPublisher`、`EventPublisherListener` | phase guard、Spring 单测、starter test、U5 删除清单。 | `OutboxDeliveryTransactionCommittedEventTest` RED→GREEN；sweep 精确确认仅 1 个 active listener。 | 无。 | U2 设计 §8 / ADR-0008 §2.3。 | CLOSED |
| U2-CAP-01 | P2 | 三参 `DefaultDurableEventPublisher` 默认为 DISTRIBUTED 可用，手工装配可绕过 broker capability gate。 | 未显式提供 broker capability 时，DISTRIBUTED 必须在 writer 前失败。 | 兼容构造器沿用了不安全默认值。 | Contract / capability | 三参构造器改为 fail-closed；生产四参装配显式传入 capability。 | `DefaultDurableEventPublisher` | aggregate transaction IT、starter context tests。 | `threeArgumentPublisherFailsClosed…` RED→GREEN。 | 无。 | ADR-0008 §2.5。 | CLOSED |
| U2-TST-01 | P1 | Redis E2E 每例删除 stream key，也删除已创建的 consumer group，后续用例变成 NOGROUP 人工失败。 | 每例只隔离自己的 event，保留生产 listener 的 group 拓扑。 | 测试清理粒度错误。 | Test evidence | 按 envelope `eventId` 过滤断言，不删除 stream key。 | `DistributedDomainEventOutboxIT` | Redis fidelity 语义、真实容器 E2E。 | 代码静态审查后，真实 Redis/PEL/recovery 矩阵 6/6 通过。 | 无。 | U2 Task 10 的真实 consumer-group 证明要求。 | CLOSED |
| U2-CFG-01 | P1 | 无 `OutboxDeliveryWriter` 的 starter 组合试图构造 default durable publisher，导致无关消费翼 context 启动失败。 | 只有快照 writer 可用时才注册默认 durable publisher；用户自定义 durable publisher 仍可注册 batch/collector。 | 同一 auto-configuration 内 conditional 既不可靠，也把能力门与依赖装配混在一起。 | Architecture / starter wiring | 拆为后置 `OrionJpaStarterDurablePublisherAutoConfig` 与 `OrionJpaStarterDomainEventAutoConfig`，并加入 imports。 | starter-JPA auto-config | imports guard、Kafka consumer assembly、显式 Redis test app。 | 无 writer back-off RED→GREEN；imports guard RED→GREEN；starter/JPA/Kafka focused suites GREEN。 | 无。 | U2 设计 §7；仓库 workflow 禁止同 auto-config 自引用条件。 | CLOSED |
| U2-CFG-02 | P1 | snapshot `EventPublisherListener` 位于基础 JPA auto-config 时，`@ConditionalOnBean` 可能在 Outbox 能力注册前求值，提交后的 LOCAL 行停留在 `INIT`。 | Outbox 能力注册完成后才装配 snapshot AFTER_COMMIT listener；提交后的 LOCAL/DISTRIBUTED 快照必须进入派发路径。 | listener 与 Outbox 条件装配处于同一过早解析阶段，导致 bean 静默缺席。 | Architecture / starter wiring | 新增后置 `OrionJpaStarterSnapshotDispatchAutoConfig`，显式晚于基础 starter 与 `OutboxJpaAutoConfig`，并加入 imports。 | starter-JPA auto-config、Projection/Outbox IT | auto-config imports、提交后 LOCAL delivery、投影 fidelity、全量 reactor。 | `ProjectionFidelityIT` 10/10、`AsyncProjectionAutoConfigIT` 2/2、`DistributedDomainEventOutboxIT` 6/6；移除修复可复现 listener 缺席。 | 无。 | U2 owner 批准；`112bc79`。 | CLOSED |
| U2-SCN-01 | P1 | `EventUpgradeIT` 的宽扫描误含 U2 动态 LOCAL_FIRST fixture，并且其有效 DISTRIBUTED fixture 无 fake broker。 | 无关 schema-upgrade context 不得被 U2 route gate 污染；被扫描的 DISTRIBUTED fixture 要显式满足 capability。 | fixture 包选址与启动能力不匹配。 | Test isolation | LOCAL_FIRST fixture 移至兄弟包；upgrade TestApp 加无发送 fake neutral broker。 | `EventUpgradeIT`、U2 fixture | validator 扫描范围、U2 真实 E2E。 | 原全量红（3 validator violations）→ `EventUpgradeIT` GREEN。 | 无。 | U2 设计 §7 的测试 fake broker 规则。 | CLOSED |
| U2-IMP-01 | P1 | 新的两个 auto-config 未同步到 exact imports guard。 | 生产发现必须装载基础、durable、collector 与 projection 四段配置。 | imports list 扩展后的派生测试未更新。 | Test / process | 扩展 exact imports assertion。 | `JpaAutoConfigurationImportsTest` | AutoConfiguration.imports、全 reactor。 | 全量首次 RED（1 failure）→ focused GREEN；最终全量 751/0/0/0。 | 无。 | starter-JPA imports 是生产发现权威。 | CLOSED |
| U2-STD-01 | P2 | starter planner/durable 与 Outbox dispatch 各有一个 “at most one broker” 私有选择器。 | planning 与 dispatch 必须分别拒绝多 broker，且不新增跨模块公共 SPI。 | 两处是不同 auto-config/责任边界。 | Standards | 不抽取公共 helper：只为 DRY 新增 public utility 会扩大 event-core 契约；两处已有同一选择语义与独立入口测试。 | starter-JPA、outbox-JPA configs | ADR/设计、capability context tests。 | `PublishedEventContractValidatorIT`、starter tests、route guards 均覆盖 zero/one/two capability。 | 无。 | **REJECTED（非缺陷）**；ADR-0008 §2.4–§2.5 明确要求规划和派发两个独立 gate。 | REJECTED |
| U2-STD-02 | P2 | listener 与 compensation 都有 claim→reload→publish→mark 的状态映射。 | 两条路径必须共享 snapshot reader/channel publisher，保留 AFTER_COMMIT 与 lease-aware compensation 的不同事务/claim 语义。 | 相同数据流在不同失败与 lease 边界上刻意实现。 | Standards | 不为表面重复创建新 dispatch port；当前共同依赖已在类型和 guard 中冻结。 | `EventPublisherListener`、`CompensationExecutor` | U2 设计 §3 不变量 4、failure tests。 | source sweep 证明二者都只读 `OutboxDeliveryReader`/`OutboxChannelPublisher`，无 resolver 依赖。 | 无。 | **REJECTED（非缺陷）**；U2 owner 设计明确“相同快照路径、不同发现/lease”。 | REJECTED |
| U2-EVD-01 | P1 | 初次复审时 Redis/Kafka/V062 Testcontainers 因 Docker 不可用而无法运行。 | 只有真 MySQL/Redis/Kafka 能证明 migration、broker ACK、receipt、PEL/retry、offset 与 target mismatch。 | 初次验证环境的 Docker socket 暂不可用；已恢复。 | Test evidence / deployment gate | 已执行真实矩阵并以全量 reactor 汇总关闭证据门。 | `OutboxDeliveryContractMigrationIT`、`DistributedDomainEventOutboxIT`、`KafkaEventBusFidelityIT` | 最终验收、README、部署开闸。 | MySQL 5/5、Redis 6/6、Kafka 8/8；全量 751/0/0/0。 | 无；生产目标库 V062 另行执行。 | owner 批准 U2 验收；`112bc79` 后续修复纳入同一门禁。 | CLOSED |

## Per-Finding Proof

### U2-SPC-01 / U2-CAP-01

- Proof defined before fix：缺 synchronization 或 broker capability 时，planner/writer 必须零交互。
- RED：`DurableEventPublisherTest` 分别观察到 planner 在只有 actual transaction 的情形被调用、三参 publisher 未拒绝 DISTRIBUTED。
- GREEN：同类定向 Maven 命令全绿；`DefaultDurableEventPublisher` 在 planning 前检查 actual transaction 与 synchronization，三参构造器默认 `distributedDeliveryEnabled=false`。
- Failure semantics：未创建 `REQUIRES_NEW`、未写 snapshot、未发 committed event。

### U2-DB-01

- Proof defined before fix：SQL 必须拒绝 `"\\t\\n"` identity，而不是只拒绝空字符串。
- RED：`OutboxDeliveryContractSqlGuardTest` 在旧 `CHAR_LENGTH(TRIM(...))` 资源上失败。
- GREEN：资源 guard 通过；`OutboxDeliveryContractMigrationIT#tabAndLineBreakOnlyIdentityAbortsBeforeReplacingTheLegacyUniqueKey` 已加入真 MySQL 矩阵。
- Remaining proof：生产目标库仍须在部署前执行 preflight 与 `V2_0_0_062`；本验收已由真 MySQL migration IT 关闭代码与迁移行为 finding。

### U2-LGC-01 / U2-CFG-01 / U2-SCN-01 / U2-IMP-01

- RED：legacy signal 单测曾仍可发布 Spring event；Kafka starter assembly 曾因缺 writer 失败；全量回归先后暴露 `EventUpgradeIT` validator 3 项违例和 imports exact-list 1 项 failure。
- GREEN：`OutboxDeliveryTransactionCommittedEventTest`、`StarterJpaAutoConfigurationTest`、`KafkaConsumerStarterAssemblyTest`、`EventUpgradeIT`、`JpaAutoConfigurationImportsTest` 均通过。
- Production seam：`EventBus.publish` → durable publisher，和 production AutoConfiguration.imports；没有通过 private helper 或 mock broker 假造成功。

### U2-TST-01

- Proof defined before fix：Redis consumer group 必须跨 test method 存活，断言只取当前 event 的 canonical record。
- Code proof：stream filtering 已替换 destructive key deletion；真实 Redis PEL/recovery side effect 已由 `DistributedDomainEventOutboxIT` 6/6 确认。

### U2-CFG-02

- Proof defined before fix：Outbox 能力注册后必须存在 snapshot `EventPublisherListener`，提交后的 LOCAL 行不能停留在 `INIT`。
- Failure observed：listener 放在基础 JPA auto-config 时，`@ConditionalOnBean` 过早求值，提交后缺少 snapshot dispatch。
- GREEN：`112bc79` 将 listener 拆到后置 auto-config，并加入 imports；`ProjectionFidelityIT` 10/10、`AsyncProjectionAutoConfigIT` 2/2、`DistributedDomainEventOutboxIT` 6/6 通过。
- Would proof fail without key fix：会恢复为 listener 缺席，Projection/Outbox 提交后断言失败。

### U2-EVD-01

- Required command — Redis:

  ```bash
  mvn -pl orion-integration-test -am -Dskip.testcontainers=false \
    -Dtest=DistributedDomainEventOutboxIT -Dsurefire.failIfNoSpecifiedTests=false test
  ```

- Required command — Kafka:

  ```bash
  mvn -pl orion-spring-boot-starter-kafka -am -Dskip.testcontainers=false \
    -Dtest=KafkaEventBusFidelityIT -Dsurefire.failIfNoSpecifiedTests=false test
  ```

- Required command — V061 → V062 dirty/clean migration matrix:

  ```bash
  mvn -pl orion-integration-test -am -Dskip.testcontainers=false \
    -Dtest=OutboxDeliveryContractMigrationIT -Dsurefire.failIfNoSpecifiedTests=false test
  ```

- Results: `OutboxDeliveryContractMigrationIT` 5/5、`DistributedDomainEventOutboxIT` 6/6、`KafkaEventBusFidelityIT` 8/8；真实 MySQL/Redis/Kafka 门禁全部通过。
- Full reactor: `mvn test` 汇总 **751 tests / 0 failures / 0 errors / 0 skipped（185 reports）**。容器日志中的 duplicate JSON、Flyway/MySQL 版本提示和故障注入堆栈为已知非阻塞 warning。

## Claim-to-Proof Threshold

| Claim wording | Quantified scope | Evidence required | Evidence present | Safe wording |
| --- | --- | --- | --- | --- |
| “U2 code path is fail-closed and snapshot-only” | transaction gate, legacy route, startup assembly, LOCAL_FIRST boundary | focused public-seam tests + source guards | present | verified |
| “V062 rejects dirty data and installs composite identity” | MySQL 8.4 migration | real V061→V062 MySQL matrix | `OutboxDeliveryContractMigrationIT` 5/5 + static guard | verified in disposable MySQL; production deployment remains separate |
| “Redis/Kafka flow reaches receipt” | both production brokers + MySQL | true broker, receipt, retry/PEL/offset assertions | `DistributedDomainEventOutboxIT` 6/6 + `KafkaEventBusFidelityIT` 8/8 | verified |
| “U2 accepted” | every Task 12 gate | zero-error full reactor including Testcontainers | 751 / 0 / 0 / 0; 185 reports | **safe to claim** |
| “Production V062 is deployed” | target database migration | production audit/preflight and roll-forward record | absent by design | **must not claim** |

## Propagation Topology

| Surface | Authority/Derived | Expected role | Evidence | Status |
| --- | --- | --- | --- |
| ADR-0008 | Authority | U2 DISTRIBUTED only; U5/U6 boundary; option A | §2.3–§2.5 reviewed against code/guards | CURRENT |
| U2 design | Authority | transaction/snapshot/gate invariants | §§3, 7, 10 mapped to tests | CURRENT |
| Main execution plan | Derived | U2 scope, accepted test gate and production V062 boundary | current implementation status note added | CURRENT |
| Migration guide | Derived | V062 roll-forward and deployment status | clearly distinguishes code readiness from unexecuted migration | CURRENT |
| Auto-config imports | Derived runtime discovery | all four starter-JPA sections registered | exact imports test | CURRENT |
| Legacy compatibility surfaces | Derived runtime route | source shape only, no active typed listener | one-listener sweep + Spring tests | CURRENT |
| U2 acceptance / README | Derived evidence | accepted status, 2026-08-03 evidence and production V062 boundary | persisted alongside this ledger | CURRENT |

## Type Relationship Check

| Type/contract | Declared relationship | Actual relationship | State | Result |
| --- | --- | --- | --- | --- |
| `EventBus` / `DurableEventPublisher` | U2 explicit publish delegates to durable transactional entry | `SimpleEventBusManager` delegates to `DurableEventPublisher` | active | CURRENT |
| `TransactionCommittedEventPublisher` / typed methods | old type shape survives to U5, no U2 runtime route | typed methods throw; `publishDeliveries` publishes only keys | compile-only compatibility | CURRENT |
| `EventPublisherListener` / committed events | only key event is an AFTER_COMMIT listener | exactly one `@TransactionalEventListener`; typed overloads unannotated | active + compatibility-only | CURRENT |
| `ReceivedEventRepository` / `originConsumerId` | configured `consumerId` owns receipt; origin is U6 reserve | invoker saves with `consumerId`, no origin reference | active / reserved | CURRENT |

## Propagation Sweep and Verification

- `publishDomainEvents` / `publishIntegrationEvents` search: production has only the compatibility interface and the fail-closed adapter; no U2 producer caller.
- `@TransactionalEventListener` search: `EventPublisherListener` has exactly one active key-only listener.
- `V2_0_0_063` search: absent from migration resources; U2 owns only V062.
- `originConsumerId` search: allowed snapshot/wire reservation locations only; receipt invoker has zero references, enforced by `U2PhaseBoundaryGuardTest`.
- Deterministic sweep:

  ```bash
  python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py \
    --root /Users/simanone/Developer/Java/Orion \
    --config /private/tmp/u2-consistency-sweep.json
  ```

  Result: **14 PASS / 0 FAIL** — V062/preflight resources, whitespace guard, V063 absence, one active listener,
  fail-closed legacy methods, origin receipt reserve, required U2 paths, and changed Javadoc tags.

- Focused non-container gate:

  ```bash
  mvn -pl orion-integration-test -am \
    -Dtest=EventUpgradeIT,KafkaConsumerStarterAssemblyTest,DeliveryPlannerSkeletonContractTest,U2PhaseBoundaryGuardTest,NeutralSendingRouteIsolationTest,DurableEventPublisherTest,OutboxDeliveryContractSqlGuardTest,PublishedEventContractValidatorIT \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Result: **PASS** (with the required Byte Buddy javaagent in this sandbox).

- Spring/starter gate: `StarterJpaAutoConfigurationTest`, `JpaAutoConfigurationImportsTest`, and
  `OutboxDeliveryTransactionCommittedEventTest` all **PASS**.
- Whole source compile: `mvn -DskipTests test` **PASS**.
- Full `mvn test`: **751 tests / 0 failures / 0 errors / 0 skipped（185 reports）**。
- `ProjectionFidelityIT` 10/10、`AsyncProjectionAutoConfigIT` 2/2、`OutboxDeliveryContractMigrationIT` 5/5、
  `DistributedDomainEventOutboxIT` 6/6、`KafkaEventBusFidelityIT` 8/8 均通过。
- `git diff --check`、U4 consistency guard 与 consistency sweep（14 PASS / 0 FAIL）均通过。

## Acceptance Trace

- Task 12 的交付记录为[U2 验收记录](2x-u2-distributed-fanout-activation.md)：已持久化真实容器矩阵、全量
  reactor 结果和 `112bc79` listener 装配修复。
- 导航索引与主执行计划同步为 U2 已验收、U5 为下一项；迁移指南仍明确
  **U2/V2_0_0_062 尚未执行于目标数据库**。
- 本轮可审计的 follow-up 代码和测试在 `2d8d896`、`112bc79`；实现切片保持在
  `a3d1797..81d6c9a`。未把容器环境 warning 折叠成失败。

## Two-Axis Re-review

- **Spec：PASS for all findings.** Transaction synchronization, V062 whitespace definition,
  snapshot-only dispatch, no legacy runtime fallback, exact capability gating, LOCAL_FIRST writer barrier and scan isolation all match the approved U2 design.
- **Standards：PASS for every actionable finding.** The starter condition was moved out of its own auto-configuration,
  imports are exact-guarded, no new API/SPI fork or active typed route exists, and documented P2 duplication reports are intentional boundary separations rather than unaddressed defects.
- **Evidence gate：U2-EVD-01 CLOSED.** 真实 MySQL/Redis/Kafka 与全量 reactor 均通过；生产 V062 部署仍是迁移前置，不属于本验收的测试缺口。

## Closure Report

| ID | Status | Evidence | Remaining work or exception |
| --- | --- | --- | --- |
| U2-SPC-01 | CLOSED | RED/GREEN durable publisher test | — |
| U2-DB-01 | CLOSED | static guard + `OutboxDeliveryContractMigrationIT` 5/5 | production V062 remains a separate deployment action |
| U2-LGC-01 | CLOSED | Spring route test + one-listener sweep | — |
| U2-CAP-01 | CLOSED | three-argument fail-closed RED/GREEN | — |
| U2-TST-01 | CLOSED | `DistributedDomainEventOutboxIT` 6/6 with real group/PEL topology | — |
| U2-CFG-01 | CLOSED | starter/Kafka assembly tests | — |
| U2-CFG-02 | CLOSED | post-Outbox snapshot auto-config plus Projection/Outbox IT | — |
| U2-SCN-01 | CLOSED | `EventUpgradeIT` GREEN | — |
| U2-IMP-01 | CLOSED | exact imports RED/GREEN | — |
| U2-STD-01 | REJECTED | separate planning/dispatch responsibilities are mandated | no new cross-module utility |
| U2-STD-02 | REJECTED | transaction/lease differences are deliberate | no new dispatch port |
| U2-EVD-01 | CLOSED | MySQL 5/5, Redis 6/6, Kafka 8/8, full reactor 751/0/0/0 | production target DB V062 intentionally remains unexecuted |
