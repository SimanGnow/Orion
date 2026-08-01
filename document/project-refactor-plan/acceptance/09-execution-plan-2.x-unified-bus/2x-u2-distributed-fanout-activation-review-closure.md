# 2.3-U2 · DISTRIBUTED Fan-out Activation Review Closure Ledger

> 状态：**PARTIALLY CLOSED** — 代码、静态/非容器验证与双轴复审已收口；真实 MySQL/Redis/Kafka
> Testcontainers 门禁因本机 Docker 不可用而保持开放。
>
> 设计基线：`1451d47`（U2 设计与计划锁定） · 实现起点：`8fab94d` · 实现与 follow-up：`8fab94d..2d8d896`
>
> 权威：[ADR-0008](../../adr/0008-unified-event-model-and-bus.md) · [U2 设计](../../../../docs/superpowers/specs/2026-08-01-u2-distributed-fanout-activation-design.md) · [执行计划](../../../../docs/superpowers/plans/2026-08-01-u2-distributed-fanout-activation.md)

本账本按 `review-followup-closure` 工作流维护。每一行是一个原子 finding；提交、编译或单个绿色套件都只是证据，不能替代其关闭条件。

## Scope

- Review baseline：`1451d47`；该提交锁定 U2 设计、owner 的 V062 option A（拒绝 NULL/空白 `event_id`）与 U5/U6 边界。
- Remediation range：`8fab94d..2d8d896`；本轮 follow-up 代码提交为 `2d8d896`。
- Original review source：U2 Task 11 的 Standards/Spec 双轴复审；审查分解出 5 个 P1、2 个 P2 建议，随后全量回归又显出 3 个测试/装配传播遗漏。
- Applicable standards/specs：ADR-0008 §2.3–§2.5、U2 设计 §3/§7/§10、主执行计划 U2、2.3 迁移指南、既有 phase/route/contract guards。
- Verification commands：本文件“传播扫描与验证”及最终 U2 验收记录；真实容器命令在 Docker 恢复后必须重跑。
- Bounded assumption：2026-08-01 探针 `curl --unix-socket /Users/simanone/.orbstack/run/docker.sock http://localhost/_ping` 返回连接失败。没有把编译或静态断言写成 broker/数据库 E2E 已通过。
- Canonical decisions：ADR-0008 与 U2 设计；执行计划和迁移指南是派生操作面。
- Acceptance rule：在所有真实容器门禁完成前，U2 不得标“已验收”、不得执行 V062 部署开闸、不得启动 U5。

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| U2-SPC-01 | P1 | `DefaultDurableEventPublisher` 只检查 actual transaction，未确认可注册 AFTER_COMMIT synchronization。 | 计划、写行和 committed signal 都必须属于可同步的调用方事务。 | 手工测试只设置了 actual-transaction flag。 | Implementation / transaction | 增加 synchronization gate。 | `DefaultDurableEventPublisher` | durable publisher 测试、starter 测试、U2 设计 §3。 | RED 后 `DurableEventPublisherTest` 证明 planner/writer 均未被调用；GREEN。 | 无。 | ADR-0008 §2.3 已裁决 caller transaction + AFTER_COMMIT。 | CLOSED |
| U2-DB-01 | P1 | V062/preflight 用 `TRIM` 判断空白，不能覆盖 tab/newline。 | option A 的 NULL/空白 identity 与快照字段必须被 MySQL 拒绝。 | SQL 空白语义弱于 Java `isBlank()`。 | Contract / migration | 以 `REGEXP_LIKE(..., '[^[:space:]]')` 统一判断。 | V062、preflight | 静态 SQL guard、真 MySQL tab/newline case、迁移指南。 | `OutboxDeliveryContractSqlGuardTest` RED→GREEN；真 MySQL case 已编译，待 Docker。 | 真 MySQL 执行待环境。 | owner option A（U2 设计头部）。 | IMPLEMENTED |
| U2-LGC-01 | P1 | 旧 typed committed publisher/listener 仍可在运行时走 AFTER_COMMIT。 | U2 新旧类型可编译，但生产派发只能接受 key-only snapshot signal。 | 兼容 overload 仍有 active listener/发布行为。 | Compatibility / runtime route | 保留 source shape，typed 调用立即 fail-closed，取消 legacy listener annotation。 | `DefaultTransactionCommittedEventPublisher`、`EventPublisherListener` | phase guard、Spring 单测、starter test、U5 删除清单。 | `OutboxDeliveryTransactionCommittedEventTest` RED→GREEN；sweep 精确确认仅 1 个 active listener。 | 无。 | U2 设计 §8 / ADR-0008 §2.3。 | CLOSED |
| U2-CAP-01 | P2 | 三参 `DefaultDurableEventPublisher` 默认为 DISTRIBUTED 可用，手工装配可绕过 broker capability gate。 | 未显式提供 broker capability 时，DISTRIBUTED 必须在 writer 前失败。 | 兼容构造器沿用了不安全默认值。 | Contract / capability | 三参构造器改为 fail-closed；生产四参装配显式传入 capability。 | `DefaultDurableEventPublisher` | aggregate transaction IT、starter context tests。 | `threeArgumentPublisherFailsClosed…` RED→GREEN。 | 无。 | ADR-0008 §2.5。 | CLOSED |
| U2-TST-01 | P1 | Redis E2E 每例删除 stream key，也删除已创建的 consumer group，后续用例变成 NOGROUP 人工失败。 | 每例只隔离自己的 event，保留生产 listener 的 group 拓扑。 | 测试清理粒度错误。 | Test evidence | 按 envelope `eventId` 过滤断言，不删除 stream key。 | `DistributedDomainEventOutboxIT` | Redis fidelity 语义、真实容器 E2E。 | 代码编译、静态审查；真实 Redis 命令待 Docker。 | Redis container 不可用。 | U2 Task 10 的真实 consumer-group 证明要求。 | IMPLEMENTED |
| U2-CFG-01 | P1 | 无 `OutboxDeliveryWriter` 的 starter 组合试图构造 default durable publisher，导致无关消费翼 context 启动失败。 | 只有快照 writer 可用时才注册默认 durable publisher；用户自定义 durable publisher 仍可注册 batch/collector。 | 同一 auto-configuration 内 conditional 既不可靠，也把能力门与依赖装配混在一起。 | Architecture / starter wiring | 拆为后置 `OrionJpaStarterDurablePublisherAutoConfig` 与 `OrionJpaStarterDomainEventAutoConfig`，并加入 imports。 | starter-JPA auto-config | imports guard、Kafka consumer assembly、显式 Redis test app。 | 无 writer back-off RED→GREEN；imports guard RED→GREEN；starter/JPA/Kafka focused suites GREEN。 | 无。 | U2 设计 §7；仓库 workflow 禁止同 auto-config 自引用条件。 | CLOSED |
| U2-SCN-01 | P1 | `EventUpgradeIT` 的宽扫描误含 U2 动态 LOCAL_FIRST fixture，并且其有效 DISTRIBUTED fixture 无 fake broker。 | 无关 schema-upgrade context 不得被 U2 route gate 污染；被扫描的 DISTRIBUTED fixture 要显式满足 capability。 | fixture 包选址与启动能力不匹配。 | Test isolation | LOCAL_FIRST fixture 移至兄弟包；upgrade TestApp 加无发送 fake neutral broker。 | `EventUpgradeIT`、U2 fixture | validator 扫描范围、U2 真实 E2E。 | 原全量红（3 validator violations）→ `EventUpgradeIT` GREEN。 | 无。 | U2 设计 §7 的测试 fake broker 规则。 | CLOSED |
| U2-IMP-01 | P1 | 新的两个 auto-config 未同步到 exact imports guard。 | 生产发现必须装载基础、durable、collector 与 projection 四段配置。 | imports list 扩展后的派生测试未更新。 | Test / process | 扩展 exact imports assertion。 | `JpaAutoConfigurationImportsTest` | AutoConfiguration.imports、全 reactor。 | 全量首次 RED（1 failure）→ focused GREEN；第二次全量无 failure。 | 全量容器 errors 见 U2-EVD-01。 | starter-JPA imports 是生产发现权威。 | CLOSED |
| U2-STD-01 | P2 | starter planner/durable 与 Outbox dispatch 各有一个 “at most one broker” 私有选择器。 | planning 与 dispatch 必须分别拒绝多 broker，且不新增跨模块公共 SPI。 | 两处是不同 auto-config/责任边界。 | Standards | 不抽取公共 helper：只为 DRY 新增 public utility 会扩大 event-core 契约；两处已有同一选择语义与独立入口测试。 | starter-JPA、outbox-JPA configs | ADR/设计、capability context tests。 | `PublishedEventContractValidatorIT`、starter tests、route guards 均覆盖 zero/one/two capability。 | 无。 | **REJECTED（非缺陷）**；ADR-0008 §2.4–§2.5 明确要求规划和派发两个独立 gate。 | REJECTED |
| U2-STD-02 | P2 | listener 与 compensation 都有 claim→reload→publish→mark 的状态映射。 | 两条路径必须共享 snapshot reader/channel publisher，保留 AFTER_COMMIT 与 lease-aware compensation 的不同事务/claim 语义。 | 相同数据流在不同失败与 lease 边界上刻意实现。 | Standards | 不为表面重复创建新 dispatch port；当前共同依赖已在类型和 guard 中冻结。 | `EventPublisherListener`、`CompensationExecutor` | U2 设计 §3 不变量 4、failure tests。 | source sweep 证明二者都只读 `OutboxDeliveryReader`/`OutboxChannelPublisher`，无 resolver 依赖。 | 无。 | **REJECTED（非缺陷）**；U2 owner 设计明确“相同快照路径、不同发现/lease”。 | REJECTED |
| U2-EVD-01 | P1 | 新 Redis/Kafka/V062 Testcontainers 用例尚不能在本机运行。 | 只有真 MySQL/Redis/Kafka 能证明 migration、broker ACK、receipt、PEL/retry、offset 与 target mismatch。 | Docker socket 不可连接。 | Test evidence / deployment gate | 保持开放；不以编译、mock 或静态 guard 替代 E2E。 | `OutboxDeliveryContractMigrationIT`、`DistributedDomainEventOutboxIT`、`KafkaEventBusFidelityIT` | 最终验收、README、部署开闸。 | `mvn test`：345 tests、0 failures、55 Docker/Testcontainers errors；socket probe 失败。 | 外部环境未恢复。 | 无 approved waiver；U2 不能验收。 | ANALYZED |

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
- Remaining proof：Docker 恢复后运行 MySQL migration IT，确认 CHECK 在 drop `idx_event_id` 前中止。

### U2-LGC-01 / U2-CFG-01 / U2-SCN-01 / U2-IMP-01

- RED：legacy signal 单测曾仍可发布 Spring event；Kafka starter assembly 曾因缺 writer 失败；全量回归先后暴露 `EventUpgradeIT` validator 3 项违例和 imports exact-list 1 项 failure。
- GREEN：`OutboxDeliveryTransactionCommittedEventTest`、`StarterJpaAutoConfigurationTest`、`KafkaConsumerStarterAssemblyTest`、`EventUpgradeIT`、`JpaAutoConfigurationImportsTest` 均通过。
- Production seam：`EventBus.publish` → durable publisher，和 production AutoConfiguration.imports；没有通过 private helper 或 mock broker 假造成功。

### U2-TST-01

- Proof defined before fix：Redis consumer group 必须跨 test method 存活，断言只取当前 event 的 canonical record。
- Code proof：stream filtering 已替换 destructive key deletion；真实 PEL/recovery side effect 仍由 Testcontainers E2E 确认，未提前关闭。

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

- Not run successfully: all three require the currently unavailable Docker daemon. No substitute proof is accepted.

## Claim-to-Proof Threshold

| Claim wording | Quantified scope | Evidence required | Evidence present | Safe wording |
| --- | --- | --- | --- | --- |
| “U2 code path is fail-closed and snapshot-only” | transaction gate, legacy route, startup assembly, LOCAL_FIRST boundary | focused public-seam tests + source guards | present | verified for non-container paths |
| “V062 rejects dirty data and installs composite identity” | MySQL 8.4 migration | real V061→V062 MySQL matrix | source/static test only | implemented; MySQL verification pending |
| “Redis/Kafka flow reaches receipt” | both production brokers + MySQL | true broker, receipt, retry/PEL/offset assertions | E2E source compiled only | implemented; broker verification pending |
| “U2 accepted / ready to open V062” | every Task 12 gate | zero-error full reactor including Testcontainers | absent | **must not claim** |

## Propagation Topology

| Surface | Authority/Derived | Expected role | Evidence | Status |
| --- | --- | --- | --- |
| ADR-0008 | Authority | U2 DISTRIBUTED only; U5/U6 boundary; option A | §2.3–§2.5 reviewed against code/guards | CURRENT |
| U2 design | Authority | transaction/snapshot/gate invariants | §§3, 7, 10 mapped to tests | CURRENT |
| Main execution plan | Derived | U2 scope plus unaccepted environment gate | current implementation status note added | CURRENT |
| Migration guide | Derived | V062 roll-forward and deployment status | clearly distinguishes code readiness from unexecuted migration | CURRENT |
| Auto-config imports | Derived runtime discovery | all four starter-JPA sections registered | exact imports test | CURRENT |
| Legacy compatibility surfaces | Derived runtime route | source shape only, no active typed listener | one-listener sweep + Spring tests | CURRENT |
| U2 acceptance / README | Derived evidence | partial status and Docker next action | persisted alongside this ledger | CURRENT |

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
- Full `mvn test`: no assertion failure; integration-test reached **345 tests / 0 failures / 55 errors**, each error is the unavailable Docker/Testcontainers environment. This is not a green full-reactor result.
- `git diff --check` passed before follow-up commit.

## Acceptance Trace

- Task 12 的交付记录为[U2 验收记录](2x-u2-distributed-fanout-activation.md)：它只记录当前可复现的
  非容器证据和 Docker 阻塞，不把 U2 写成已验收。
- 导航索引、主执行计划与迁移指南同步为“代码实现/非容器验证完成，真实容器验收待 Docker”；它们不是
  V062 已部署或可开闸的声明。
- 本轮可审计的 follow-up 代码和测试在 `2d8d896`；实现切片保持在
  `a3d1797..81d6c9a`。未把环境失败折叠进任一功能提交。
- Docker 恢复后先执行 U2-EVD-01 的 MySQL、Redis、Kafka 三个命令，再运行完整 reactor；只有
  Surefire 聚合为零 failures/zero errors 后，才可将本账本、验收记录和 README 一并提升为“已验收”。

## Two-Axis Re-review

- **Spec：PASS for every non-container finding.** Transaction synchronization, V062 whitespace definition,
  snapshot-only dispatch, no legacy runtime fallback, exact capability gating, LOCAL_FIRST writer barrier and scan isolation all match the approved U2 design.
- **Standards：PASS for every actionable finding.** The starter condition was moved out of its own auto-configuration,
  imports are exact-guarded, no new API/SPI fork or active typed route exists, and documented P2 duplication reports are intentional boundary separations rather than unaddressed defects.
- **Open evidence gate：U2-EVD-01.** This is neither a standards nor a spec waiver; it prevents final U2 acceptance.

## Closure Report

| ID | Status | Evidence | Remaining work or exception |
| --- | --- | --- | --- |
| U2-SPC-01 | CLOSED | RED/GREEN durable publisher test | — |
| U2-DB-01 | PARTIALLY CLOSED | static guard + source migration IT | true MySQL execution remains in U2-EVD-01 |
| U2-LGC-01 | CLOSED | Spring route test + one-listener sweep | — |
| U2-CAP-01 | CLOSED | three-argument fail-closed RED/GREEN | — |
| U2-TST-01 | PARTIALLY CLOSED | code/static inspection | true Redis execution remains in U2-EVD-01 |
| U2-CFG-01 | CLOSED | starter/Kafka assembly tests | — |
| U2-SCN-01 | CLOSED | `EventUpgradeIT` GREEN | — |
| U2-IMP-01 | CLOSED | exact imports RED/GREEN | — |
| U2-STD-01 | REJECTED | separate planning/dispatch responsibilities are mandated | no new cross-module utility |
| U2-STD-02 | REJECTED | transaction/lease differences are deliberate | no new dispatch port |
| U2-EVD-01 | PARTIALLY CLOSED | sources compile; full run has Docker-only errors | restore Docker and run the three commands above, then rerun full reactor and promote U2 acceptance |
