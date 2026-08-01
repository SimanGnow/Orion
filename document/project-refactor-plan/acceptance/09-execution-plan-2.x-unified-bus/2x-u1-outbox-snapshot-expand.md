# 2.3-U1 · Outbox 投递快照 expand 验收

> 状态：**✅ 已验收**
> 日期：2026-07-31
> 分支：`refactor/2x-u1-outbox-snapshot-expand`
> 主提交：`fdf26ac` + `feb01d1` + `f429e47` + `ffc99c8` + `38a5521`
> 实施计划：[`../../../docs/superpowers/plans/2026-07-31-u1-outbox-snapshot-expand.md`](../../../../docs/superpowers/plans/2026-07-31-u1-outbox-snapshot-expand.md)

---

## 1. 交付结果

- `orion-event-core` 新增纯 Java `Channel` / `OutboxDelivery` / `DeliveryPlanner` 端口骨架，
  没有默认实现、Spring 装配或生产调用点。
- 两份 `OutboxEventEntity` 契约增加兼容 default getter；旧实现无需改造，
  `INTEGRATION -> DISTRIBUTED`，其余按 `LOCAL` 读取。
- JPA `OutboxEvent` 持久化 `channel` / `transport_target` / `topic` /
  `origin_consumer_id` 四个 nullable 快照列；新 writer 只固化 2.2 既有单通道拓扑，
  旧 writer 产生的 null channel 由新代码兼容回退。
- `V2_0_0_061` 已作为 expand-only 迁移落地；保留 `UNIQUE idx_event_id(event_id)`
  和 eventId 状态机语义，未增加复合唯一键。
- `partitionKey` 持久化来源裁定为复用 `stream_id`，不增加第二真相列。
- 全量门禁发现并修复 example `schema.sql` 与 U1 JPA 实体不同步问题，
  三个 validate-based 启动上下文已恢复。

---

## 2. 计划验收

- [x] DOMAIN / INTEGRATION 历史数据在真 MySQL 上按旧拓扑无损回填。
- [x] 迁移后旧 writer 省略四列仍能写入，且 `channel` 保持 null。
- [x] 默认仍是一事件一行，旧唯一键、repository、claim、listener 和补偿状态机语义未变。
- [x] 四列的值、长度、nullable、索引不变性和回滚 SQL 经真 MySQL 验证。
- [x] Flyway 可从 baseline 2.0.0.040 顺序到达 V061，第二次 migrate 为 no-op。
- [x] planner 骨架保持纯 Java 且无生产消费者，未激活 DISTRIBUTED / LOCAL_FIRST。
- [x] U2 的混版 null-channel 二次回填与零值断言已同步到设计、执行计划和迁移指南。

---

## 3. RED / GREEN 证据

| 切片 | RED | GREEN |
| --- | --- | --- |
| 纯 Java 端口骨架 | 4 tests，4 failures，0 errors；三个契约类缺失 | 4 / 0 / 0 / 0；`CoreModulesBoundaryTest` 同步通过 |
| Outbox 契约 / JPA / fixture | 9 tests，5 failures，0 errors；default getter、JPA 列和 fixture channel 缺失 | 9 / 0 / 0 / 0 |
| V061 + Flyway | 4 tests，4 failures，0 errors；缺少快照列且迁移数仍为 5 | 4 / 0 / 0 / 0；顺序到达 050/051/052/053/060/061 |
| JPA 聚焦回归 | — | 37 / 0 / 0 / 0；覆盖 snapshot、mapper、service 和 fixture |
| example 基线跟进 | 首次全量回归的 integration-test 为 339 tests，5 errors；三个启动类均缺 `channel` | 补齐 `schema.sql` 后定向 5 / 0 / 0 / 0 |
| U1 相关模块 reactor verify | — | **541 / 0 / 0 / 0**（137 suites） |

Mockito / Byte Buddy 在受限沙箱内无法 self-attach，相同聚焦命令在允许附加 agent 的环境中通过；
该环境差异不是代码失败。真 MySQL / Redis / Kafka 用例使用 Testcontainers 运行。

---

## 4. 迁移与回滚证据

1. V061 仅新增 4 个 nullable 列：`channel(16)`、`transport_target(16)`、
   `topic(255)`、`origin_consumer_id(255)`。
2. 迁移执行时在场的 DOMAIN / INTEGRATION 行分别回填为 LOCAL / DISTRIBUTED；
   payload、state 和行数不变。
3. 迁移后用旧 INSERT 列集写入成功，证明 rolling compatibility；此类行的
   null channel 是 U1～U4 混跑期的预期状态。
4. `idx_event_id` 仍是只含 `event_id` 的 UNIQUE 索引，重复 eventId 继续被拒绝；
   不存在 `(event_id, channel)` 复合唯一键。
5. 真 MySQL 上手工执行文档化的 4 个 `DROP COLUMN` 后，快照列均消失且
   `idx_event_id` 仍保持 UNIQUE；U2 contract 之前因此可回滚。

---

## 5. 审查与范围守卫

- **Standards 轴：PASS**。命名、依赖边界、Javadoc、JPA 映射、迁移与测试结构均符合仓库约定。
- **Spec 轴：PASS**。四列 expand、回填、旧唯一键、null-channel 兼容读、纯 Java 骨架与 U1 非目标均一致。
- `rg` / ArchUnit 证明 `DeliveryPlanner` 和 `OutboxDelivery` 没有 declaration package 外的生产调用点。
- 对 `8d46ad7...HEAD` 的文件范围审计确认：repository、claim/mark 签名、
  committed-event listener、compensation 和 `MetadataResolver` 未改动。
- 未引入 V062、复合唯一键、双行写入、planner 实现、broker 解析、路由激活、
  Integration 删除或 LOCAL_FIRST 行为。

---

## 6. U2 强制交接项

V061 的 UPDATE 只会处理迁移当时已在表中的行。U2 开闸前必须按以下顺序执行：

1. 停止全部 2.2 旧 writer。
2. 再次按 `event_kind` 回填 `channel IS NULL` 行，断言其计数为 0。
3. 对非终态 DISTRIBUTED 行执行 drain-or-backfill，断言 `topic` / `transport_target`
   缺失计数为 0。
4. 只有上述两项 preflight 都通过，才能执行 V062 并激活 DISTRIBUTED。

U1 本身没有执行上述 U2 运维动作，也没有将 nullable 列提前收紧。

---

## 7. Review follow-up

| ID | 优先级 | 原始不变量 | 根因 | 直接/传播面 | 证据 | 状态 |
| --- | --- | --- | --- | --- | --- | --- |
| U1-R1 | P1 | 验收中的 reactor 计数必须完整、可重算 | XML 时间下界过晚 | 本验收表 + README 索引 | 137 suites / 541 tests / 0 failures / 0 errors / 0 skipped；原 Standards 审查者复核 | CLOSED |

- **U1-R1 / P1（reactor 计数证据）**：初稿用 `19:56:00` 作 Surefire XML 时间过滤下界，
  漏计本轮在 `19:55:51～19:55:59` 已完成的前置模块，因此错记为 383 tests / 109 suites。
- **修正证据**：以本轮首个报告时间 `19:55:51` 为边界重算，并排除 6 份
  2026-07-29 遗留报告（13 tests），得到 **137 suites / 541 tests / 0 failures /
  0 errors / 0 skipped**；`orion-integration-test` 单模块为 97 suites / 339 tests。
- **传播面**：本文的当前结果和验收索引均改为 541 / 0 / 0 / 0；本段保留的
  初稿错误值标记为 `HISTORICAL_WITH_FOLLOWUP`，不构成当前验收结果。
- **双轴复审**：Standards 原审查者确认 U1-R1 `CLOSED`；Spec 轴仍为 P0/P1/P2 全 0。
