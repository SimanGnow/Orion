# 2.3-U2 · DISTRIBUTED 扇出激活验收记录

> 状态：**⚠️ 部分验收（代码与非容器门禁通过；真实 MySQL/Redis/Kafka Testcontainers 待 Docker）**
>
> 日期：2026-08-01
>
> 分支：`refactor/2x-u2-distributed-fanout-activation`
>
> 设计基线：`1451d47`
>
> 实现提交：`a3d1797`、`1a307fd`、`96e4593`、`d457f61`、`86d0045`、`506de01`、`89480bc`、`b54058a`、`c58a307`、`81d6c9a`
> Review follow-up：`2d8d896`

> 本记录不是 V062 的部署批准，也不表示 U2 已验收或 U5 可以启动。当前唯一阻塞是本机 Docker
> daemon 不可用；恢复后须完成本文件第 4 节的真实容器矩阵和完整 reactor 零错误验证。

---

## 1. 已交付的 U2 行为

- V062 和运营 preflight 将 outbox identity 收紧为 `(event_id, channel)`：拒绝 NULL 或仅空白的
  `event_id`，并在非终态 DISTRIBUTED 快照缺 `transport_target`/`topic` 时拒绝开闸。
- 聚合收集与 `EventBus.publish(DomainEvent)` 共用调用方事务内的 planner、writer 和 key-only
  committed signal；无调用方事务、无 synchronization 或动态 `LOCAL_FIRST` 都在写入前失败。
- AFTER_COMMIT 与补偿都只接收 `OutboxDeliveryKey(eventId, channel)`，重新读取持久化快照后按
  `LOCAL` / `DISTRIBUTED` 发送；target mismatch 仅 park 精确行，不动态改投。
- starter 的 durable publisher 只在 writer 在场时装配；自定义 durable publisher 仍可支撑 collector。
  旧 typed committed-event 方法保留源码形状，但运行时 fail-closed；仅 key-only listener 是 active
  `@TransactionalEventListener`。
- Redis E2E 改为按 canonical envelope 的 `eventId` 做断言隔离，不再删除 stream key 或 consumer group。

## 2. RED → GREEN 与非容器验证

| 领域 | RED 事实 | 当前 GREEN 证据 |
| --- | --- | --- |
| transaction / capability | 仅有 actual transaction flag 时 planner 会执行；三参 publisher 可默认放行 DISTRIBUTED | `DurableEventPublisherTest` 证明 synchronization 与 capability 都在 writer 前 fail-closed |
| V062 identity | `TRIM` 无法识别 tab/newline-only 值 | `OutboxDeliveryContractSqlGuardTest` 要求 `REGEXP_LIKE(..., '[^[:space:]]')`；真 MySQL case 已编译，待执行 |
| legacy route | typed committed events 仍可作为 active AFTER_COMMIT 路由 | `OutboxDeliveryTransactionCommittedEventTest`；传播扫描确认仅 1 个 active key-only listener |
| starter assembly | 无 writer 的消费翼会尝试创建 default durable publisher | `StarterJpaAutoConfigurationTest`、`JpaAutoConfigurationImportsTest` 与 `KafkaConsumerStarterAssemblyTest` 通过 |
| scan / Redis isolation | `EventUpgradeIT` 有 3 个 validator violations；Redis 测试破坏 group | `EventUpgradeIT` 通过；测试只过滤当前 event 的 record |

已通过的可复现非容器门禁：

```bash
# U2 focused integration suite（本机需带 Byte Buddy javaagent）
mvn -pl orion-integration-test -am \
  -Dtest=EventUpgradeIT,KafkaConsumerStarterAssemblyTest,DeliveryPlannerSkeletonContractTest,U2PhaseBoundaryGuardTest,NeutralSendingRouteIsolationTest,DurableEventPublisherTest,OutboxDeliveryContractSqlGuardTest,PublishedEventContractValidatorIT \
  -Dsurefire.failIfNoSpecifiedTests=false test

# Spring / starter route gates
mvn -pl orion-spring -am \
  -Dtest=OutboxDeliveryTransactionCommittedEventTest test
mvn -pl orion-spring-boot-starter-jpa -am \
  -Dtest=JpaAutoConfigurationImportsTest,StarterJpaAutoConfigurationTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

# 全源码编译
mvn -DskipTests test
```

上述命令均通过。确定性 consistency sweep 为 **14 PASS / 0 FAIL**，覆盖 V062/preflight、空白
identity、V063 absence、单一 active listener、legacy fail-closed、U6 reserve、迁移资源与 Javadoc。

## 3. 双轴复审与闭环

- **Spec：非容器范围 PASS。** transaction/snapshot authority、per-channel state、DISTRIBUTED gate、
  LOCAL_FIRST pre-write barrier、无 legacy fallback、target mismatch PARKED 与 U5/U6 边界均符合
  ADR-0008 和批准的 U2 设计。
- **Standards：所有可行动 finding 已关闭。** 修正了同 auto-configuration condition、导入清单、
  兼容旧路由和测试夹具/stream 隔离问题；没有引入新 API/SPI 或 active typed route。
- 两个 P2 建议被判定为非缺陷：planning/dispatch 的 exact-one broker gate 必须分别存在；
  listener 与补偿的 AFTER_COMMIT/lease 事务边界不同，不应为表面重复新增跨模块 dispatcher SPI。
- 逐项 finding、RED/GREEN、传播面、owner 决策与开放证据门禁见
  [review closure ledger](2x-u2-distributed-fanout-activation-review-closure.md)。

## 4. 未关闭的真实基础设施门禁

2026-08-01 的 Docker socket 探针无法连接。全量 `mvn test` 已重新运行至 integration-test：
**345 tests / 0 failures / 55 errors**；55 个 error 都来自 Testcontainers 无法发现 Docker，不能当作
绿色 reactor，也不能用 mock/static proof 替代。

Docker 恢复后，必须在同一提交上依次执行：

```bash
# V061 → preflight → V062：包括 NULL、空白、tab/newline 与 dirty snapshot 拒绝，及 clean migration
mvn -pl orion-integration-test -am -Dskip.testcontainers=false \
  -Dtest=OutboxDeliveryContractMigrationIT -Dsurefire.failIfNoSpecifiedTests=false test

# MySQL + Redis：事务、snapshot、typed sibling handler、receipt、retry/PEL 与 outbox SUCCEED
mvn -pl orion-integration-test -am -Dskip.testcontainers=false \
  -Dtest=DistributedDomainEventOutboxIT -Dsurefire.failIfNoSpecifiedTests=false test

# MySQL + Kafka：ack、offset、typed receipt 与旧 Kafka fidelity 回归
mvn -pl orion-spring-boot-starter-kafka -am -Dskip.testcontainers=false \
  -Dtest=KafkaEventBusFidelityIT -Dsurefire.failIfNoSpecifiedTests=false test

# 最终门禁：以 Surefire XML 汇总并要求 failures/errors 均为 0
mvn test
```

然后复跑 `git diff --check`、依赖/树守卫、Integration/Deprecated/V063/U6 扫描，并把每组容器结果、
Surefire 总数、运行环境与 V062 audit 输出追加到本记录。只有这些结果全部当前且为绿，才能：

1. 将状态提升为“✅ 已验收”；
2. 批准生产 V062 的既定 preflight/drain-or-backfill 后 roll-forward；
3. 把 U5 标为下一项工作。

## 5. U5 handoff inventory

U2 有意保留到 U5 的 compile-only compatibility surface：

- `IntegrationEvent`、`IntegrationEventData`、双总线 accessors、legacy codecs；
- legacy typed committed-event types/methods 与 listener overloads（运行时已 fail-closed）；
- 历史 Integration payload 的 read compatibility。

U5 应物理删除这些类型、调用点、codec 和自动配置边，不提供 shim；不得恢复 U2 的 typed runtime route
或基于当前 metadata 重算 persisted snapshot。
