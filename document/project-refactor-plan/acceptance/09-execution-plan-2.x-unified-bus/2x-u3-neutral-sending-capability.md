# 2.3-U3 · 中性发送能力验收

> 状态：**✅ 已验收**
> 日期：2026-07-31
> 分支：`refactor/2x-u3-neutral-sending-capability`
> 主提交：`487ea03` + `cb53535` + `af46802` + `fac2652` + `92b31a0` + `95c7f0b`
> 实施计划：[`../../../docs/superpowers/plans/2026-07-31-u3-neutral-sending-capability.md`](../../../../docs/superpowers/plans/2026-07-31-u3-neutral-sending-capability.md)

---

## 1. 交付结果

- `orion-event-core` 提供纯 Java `DefaultDeliveryPlanner`、八字段
  `PublishedEventEnvelope`、同步 `EventBusImplementation` 与 target mismatch 专用异常。
- planner 完整表达 `LOCAL`、`DISTRIBUTED`、有序 `LOCAL_FIRST`；eventData ID 为权威，
  对外投递要求显式 topic、注册类型、正 schemaVersion 与确定 transport target。
- `orion-outbox-core/-jpa` 提供 `OutboxDeliveryWriter` / `JpaOutboxDeliveryWriter`：
  非空批次必须加入调用方事务，整批一次 `saveAll`；V062 前同 eventId 双行在 repository/SQL 前失败。
- Redis、Kafka 既有 adapter 在旧 `IntegrationEventBus` 之外并行实现中性发送 SPI，
  只读取不可变快照；Redis 写 logical topic 对应 Stream，Kafka 使用快照 key 并同步等待 broker ack。
- 两个 adapter 使用相同 canonical envelope；target 不匹配或快照非法时，在 codec/broker I/O 前 fail-loud。
- U3 保持 capability-only：未修改或接入 `EventBus`、聚合批处理器、committed event、listener、补偿；
  2.2 生产路由与旧 Integration wire/header 保持不变。

---

## 2. 计划验收

- [x] writer 无事务确定性失败；真 MySQL 中提交持久化全部列、回滚不留行、约束失败整批回滚。
- [x] planner 覆盖三种 delivery；`LOCAL_FIRST` 输出本地腿后分布式腿，writer 在 SQL 前拒绝重复 eventId。
- [x] Redis/Kafka 对同一纯 `DomainEvent` 快照生成语义一致的八字段 JSON。
- [x] 两个 adapter 仅使用快照 topic/type/schema/partition/target；不读取注解或 `TopicResolver`。
- [x] target mismatch 与非法 LOCAL/快照均为零 broker I/O。
- [x] Kafka 中性 SPI 等待 ack；异步失败同步抛出，线程中断标记得到恢复。
- [x] 新能力无生产调用点；旧 Redis/Kafka 发布与真实 broker fidelity 回归通过。
- [x] 未引入 V062、复合唯一键、per-channel claim/mark、生产 `LOCAL_FIRST`、U4 消费或 U5 删除。

---

## 3. RED / GREEN 证据

| 切片 | RED | GREEN |
| --- | --- | --- |
| planner / envelope / broker SPI | 公共类型缺失或 shell 抛 `UnsupportedOperationException` | 三路规划、八字段快照、target 校验与纯模块边界通过 |
| JPA writer | 空实现未检查事务/映射；重复 eventId 曾进入 repository | 事务 guard、全量映射、单次批写与 duplicate pre-I/O 通过 |
| Redis adapter | 未实现中性 SPI，随后 shell 未发送 | 快照-only key/body、mismatch/非法输入零 I/O 与旧路径回归通过 |
| Kafka adapter | 未实现中性 SPI，随后 shell 未等待 future | record fidelity、ack 阻塞、异常/中断语义与旧路径回归通过 |
| 测试扫描隔离 | 首次全 reactor：`EventUpgradeIT` 5 errors；planner 的 3 个负例夹具被事件包扫描 | 夹具迁至兄弟包 `com.orion.it.delivery`；planner 12 + EventUpgrade 5 定向全绿，最终 reactor 全绿 |

---

## 4. 真实基础设施与回归门禁

最终流程严格执行一次 `clean`，随后不再 clean：

1. 真容器聚焦门禁：**7 suites / 20 tests / 0 failures / 0 errors / 0 skipped**。
   - MySQL：writer commit、rollback、数据库约束整批回滚、无事务失败、LOCAL_FIRST pre-SQL，共 5 tests。
   - Redis：新中性 Stream fidelity 1 test + 旧 Stream fidelity 2 tests。
   - Kafka：新中性 broker fidelity 1 test + 旧 broker fidelity 6 tests。
   - canonical envelope parity 1 test + route-isolation ArchUnit 4 tests。
2. 同一工作树、不再 clean 的选定 reactor `verify`：
   **150 suites / 599 tests / 0 failures / 0 errors / 0 skipped**。
   `orion-integration-test` 单模块为 **106 suites / 384 tests**。

运行环境为 Java 21.0.9、MySQL 8.4、Redis 7.2、Kafka 3.8、Mongo 7.0。
Mockito/Byte Buddy 的动态 agent 提示与 Flyway 对 MySQL 8.4 的版本提示不影响通过判定。

---

## 5. 双轴审查与范围守卫

- **Standards：PASS，P0/P1 = 0。** Java 21、模块依赖、事务原子性、Kafka 同步失败语义、
  Testcontainers 隔离与变更范围均符合现有规则。
- **Spec：PASS，P0/P1 = 0。** capability-only、planner、writer、canonical envelope、
  snapshot-only adapter、零 I/O mismatch、旧链路不变及 U2/U4/U5 边界全部吻合。
- Spec 初审唯一 P2 是缺少本验收、索引和执行状态；本次落档后关闭。
- Standards 唯一 P2 是 planner/envelope/writer 对快照字段存在重复防御校验。
  本期保留：三者是可独立调用的公共边界，`OutboxDelivery` 尚未拥有强制构造不变量；
  若 U7 收紧快照构造，再集中不变量并删除冗余检查，避免字段演进产生散点修改。
- `NeutralSendingRouteIsolationTest` 证明旧 publisher/listener/compensation 不依赖新 planner、envelope、
  broker SPI 或 writer；`EventBus` 仍只有 2.2 的 `domain()/integration()`。
- `orion-event-core` 保持零 Spring/Gson/JPA/broker 依赖；未新增 `@Deprecated`。

---

## 6. 后续交接

- U3 只提供能力，不代表分布式路由已经激活。
- 下一任务为 U4：中性消费 envelope、统一 handler 注册面与
  `ReceivedEventRepository` 的 `DomainEvent` 类型边界。
- U2 必须同时等待 U3、U4 验收，并在旧 writer 停止、两项 preflight 归零后才能激活 DISTRIBUTED。
- LOCAL_FIRST 继续在 U6 前禁止生产写入。

---

## Refs

- [ADR-0008](../../adr/0008-unified-event-model-and-bus.md)
- [U3 设计补充](../../../../docs/superpowers/specs/2026-07-31-u3-neutral-sending-capability-design.md)
- [U1 验收](./2x-u1-outbox-snapshot-expand.md)
