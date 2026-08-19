# 2.3-U6 里程碑收口验收

> 状态：**✅ 已验收（S2/S3 历史 TDD 门禁未满足已如实登记，不随里程碑洗白）**
> 日期：2026-08-18
> 分支：`refactor/2x-u6-s4b-eventbus-retirement`
> 复核基线：`7daf50a` · 里程碑 followup commit：`43311e7`
> 计划章节：[`../../09-execution-plan-2.x-unified-bus.md`](../../09-execution-plan-2.x-unified-bus.md) §U6-S1～S4b

## 任务摘要

对 U6 六个切片做里程碑级终态复核：核对各切片验收记录与 09 计划验收项一致、repository transaction
follow-up 已闭合，并在当前 tip 上以全 Reactor JDK 21 clean install（真 MySQL/Redis/Kafka
Testcontainers）作为唯一权威绿证。复核发现并修复两处切片验收后引入的回归（见下）。

## 切片终态

| 切片 | 状态 | 记录 | 主 commit |
| --- | --- | --- | --- |
| U6-S1 DomainEvent 模型收敛 | ✅ 已验收 | [2x-u6-domain-event-model-convergence.md](./2x-u6-domain-event-model-convergence.md) | `2b03c0d` |
| U6-S1b Outbox 契约收敛 | ✅ 已验收 | [2x-u6-outbox-contract-convergence.md](./2x-u6-outbox-contract-convergence.md) | `b021f52` |
| U6-S2 DomainEventEnvelope 契约收敛 | ⚠️ 行为验收通过；历史 TDD 门禁未满足 | [2x-u6-domain-event-envelope-convergence.md](./2x-u6-domain-event-envelope-convergence.md) | `3df46a2` + `9adb4fe` |
| U6-S3 共享 receipt 执行内核 | ⚠️ 行为验收通过；历史 TDD 门禁未满足（followup ×2） | [2x-u6-s3-shared-local-broker-receipts.md](./2x-u6-s3-shared-local-broker-receipts.md) | `40a8c6f` + `72cdfb4` + `43311e7` |
| U6-S4a LOCAL_FIRST 安全开闸 | ✅ 已验收 | [2x-u6-s4a-local-first-safe-activation.md](./2x-u6-s4a-local-first-safe-activation.md) | `9b2d96b` |
| U6-S4b EventBus 兼容窗口终结 | ✅ 已验收（followup ×1） | [2x-u6-s4b-eventbus-retirement.md](./2x-u6-s4b-eventbus-retirement.md) | `695dd0e` |

## 里程碑复核发现的回归（均已修复于 `43311e7`）

### 1. P1 · 类级 @Transactional 触发 JDK 代理破坏 LOCAL_FIRST 装配

`72cdfb4`（S3 followup #1，已批准 Option A）在 `ReceivedEventHandlerInvoker.consume` 加
`@Transactional` 后，`OrionAutoConfig` 裸 `@EnableTransactionManagement`（`proxyTargetClass=false`）
使该 bean 在最小上下文中成为 JDK 接口代理，S4a 的具体类注入与拓扑 identity 校验失效，
`LocalFirstCapabilityAutoConfigIT` ×2、`PublishedEventContractValidatorIT` ×1 转红。
修复：固定 `@EnableTransactionManagement(proxyTargetClass = true)`。详见 S3 记录 followup #2。

### 2. P2 · 迁移指南措辞回归

`9bdafc6`（S4b 验收 docs）改写指南状态行时丢失 `U4DecisionConsistencyGuardTest` 断言措辞，
守卫转红。修复：恢复“U4 中性消费能力已交付”并保留 U6 交付表述。详见 S4b 记录 followup。

## 终态验证

| 验证 | 结果 |
| --- | --- |
| 回归修复聚焦（U4 守卫 3、LocalFirstCapabilityAutoConfigIT 6、PublishedEventContractValidatorIT 13、RepositoryConstructorReceiptTransactionIT 1） | 全绿 |
| 全 Reactor JDK 21 `mvn -q clean install`（含 U4/U5/U6 退役守卫、真 MySQL/Redis/Kafka Testcontainers） | ✅ 545 / 0 / 0 / 0，exit 0 |

U6 终态断言随之成立：零生产 `@Deprecated`、零 Integration/EventBus 兼容面、`DurableEventPublisher`
唯一生产发布端口、LOCAL_FIRST 双通道能力 fail-closed 开闸、LOCAL/broker 共享 receipt 内核。

## 已知遗留

1. **U2/V2_0_0_062 生产 roll-forward 未执行**——目标数据库启用前仍须按迁移指南完成
   preflight/drain-or-backfill。**触发清理**：生产部署。
2. **S2/S3 历史 TDD 门禁未满足**——已如实登记于各自记录，里程碑不予洗白；无补救计划变更。
3. **U7 终态守卫、双 adapter fidelity、性能门与共享 Gson receive-codec 收口**——下一任务。

## Refs

- 里程碑 followup commit：`43311e7`
- repository transaction 设计：`docs/superpowers/specs` U6 Repository Constructor Transaction Safety（Option A，`8114aa7` 批准）
- 下游：U7

## 2026-08-19 事务重点重验收

> 结论：**✅ PASS；无未关闭 P0～P2。** 本次只修正文档传播与验收证据，不修改 Java 运行时行为。

### 历史术语勘误

上文“类级 `@Transactional`”是 2026-08-18 历史验收原文中的术语错误，按 append-only 规则不倒写。
实际注解位于 `ReceivedEventHandlerInvoker.consume()`，是**方法级** `REQUIRES_NEW`，并声明
`rollbackFor=Exception.class`；类本身没有事务注解。该历史段落按 `HISTORICAL_WITH_FOLLOWUP` 解释。

### 事务链复核

| 路径 | 实际事务边界 | 重验收结论 |
| --- | --- | --- |
| repository 构造器 | Spring class proxy 拦截 `consume()` 并开启 T1；内部 `new TransactionalReceiptAwareEventExecutor` 不代理，receipt 与 handler 均加入 T1 | 真 MySQL 失败后 receipt/副作用均回滚；原异常对象、message、cause 原样传播；retry 第二次执行并各提交一行 |
| canonical starter | class-proxied invoker 开启兼容 T1；被代理的 executor 开启权威 T2 并挂起 T1，receipt 与 handler 位于 T2 | executor 独立事务的挂起/恢复、回滚和外层继续提交已有真 MySQL 证据；完整 Kafka canonical 成功链与最小上下文具体类装配全绿 |

`proxyTargetClass = true` 是用户批准并再次确认的 proxy-remediation Option A，不是 repository transaction
safety Option A 的改名。它选择同一 Spring 应用上下文的 class-based AOP 代理策略，影响事务、`@Async` 等
需要代理的 bean；兼容条件已传播到权威事务设计和 2.3 迁移指南。canonical receipt 事务所有权仍在
`TransactionalReceiptAwareEventExecutor.execute()`，没有移回 invoker。

### Finding 闭环

| ID | 优先级 | 结果 |
| --- | --- | --- |
| `U6-REACC-P1-01` | P1 | 全局 class proxy 决策及 `final`/JDK proxy 兼容影响已传播到权威设计、09 计划、迁移指南、S3 验收、索引与 ledger，CLOSED |
| `U6-REACC-P2-01` | P2 | S1b design 已改为 `b021f52` 已实施/已验收；implementation plan 已标记为不可变历史快照，CLOSED |
| `U6-REACC-P2-02` | P2 | S3 与里程碑记录已追加方法级事务勘误，历史原文标记 `HISTORICAL_WITH_FOLLOWUP`，CLOSED |

### 新鲜验证

| 验证 | 结果 |
| --- | --- |
| invoker/executor + repository constructor + shared receipt + AFTER_COMMIT 事务聚焦 | ✅ 22 / 0 / 0 / 0；MySQL 8.4；1062 / 23000 / `uk_received_consumer_event` 证据存在 |
| U4 文档守卫 + LOCAL_FIRST 最小上下文装配 + publish gate + repository constructor | ✅ 23 / 0 / 0 / 0 |
| JDK 21 全 Reactor `mvn -q clean install` | ✅ 545 / 0 / 0 / 0，exit 0；MySQL/Redis/Kafka/Mongo Testcontainers |
| 文档一致性与 diff | ✅ stale S1b 状态为 0；方法级勘误、proxy 决策、迁移影响和 ledger 链接齐全；`git diff --check` 通过 |

### 证据边界

现有测试通过组合证据证明生产事务链和已发现回归，但没有一个测试单独对 canonical
`invoker -> proxied executor` 的双层失败链做 mutation-proof，也未使用 checked exception 单独证明
`rollbackFor=Exception.class`。这不否定已观测的 MySQL 原子性、代理装配或 full-reactor 结果，按 P3 测试强化
建议保留；本次验收不把该精确组合描述为已有直接测试覆盖。

完整原子账本：
[2026-08-19-u6-milestone-reacceptance-closure-ledger.md](../../../../docs/superpowers/validation/2026-08-19-u6-milestone-reacceptance-closure-ledger.md)。
