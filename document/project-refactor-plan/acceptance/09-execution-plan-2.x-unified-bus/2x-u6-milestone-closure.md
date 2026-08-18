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
