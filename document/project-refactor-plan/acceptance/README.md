# 验收记录索引

> 上级文档：[`../../project-refactor-plan.md`](../../project-refactor-plan.md) · 实施计划：[`../09-execution-plan.md`](../09-execution-plan.md)

本目录按 P0/P1 任务粒度记录**实际验收结果**与**已知遗留**，每个任务一份，与 `09-execution-plan.md` 中的任务一一对应。

## 维护约定

- **每个 commit 落地后**：开发者补一份对应任务的 `.md`（首次落地）或 append 续记（review followup）。
- **文件命名**：`p{阶段}-{编号}-{kebab-case 简述}.md`，与分支命名一致（如 `refactor/p0-3-outbox-claim-state-machine` → `p0-3-outbox-state-machine.md`）。
- **不在本目录记录**：通用问题（Flyway 是否引入、CI 配置等）落在 `../07-risks.md` 或单独议题。

## 一致模板

```
# {任务编号} {标题}

> 分支：`refactor/...` · 状态：`已验收` / `部分验收` / `已回滚`

## 任务摘要
## 实现摘要（影响文件 + commit）
## 验收清单（来自 09-execution-plan.md 对应章节）
## 测试结果
## 已知遗留
## Refs
```

## 已落地任务

| 任务 | 状态 | 文档 | 主 commit |
| --- | --- | --- | --- |
| P0-1 引入 Testcontainers + IT 模块骨架 | ✅ 已验收 | [p0-1-testcontainers-it.md](./p0-1-testcontainers-it.md) | `ec869d1` |
| P0-2 拆出 test-support-core / test-support-jpa | ✅ 已验收 | [p0-2-test-support.md](./p0-2-test-support.md) | `89000e7` |
| P0-3 Outbox 状态机改造 + worker_id 抢占 | ✅ 已验收（review 已 followup） | [p0-3-outbox-state-machine.md](./p0-3-outbox-state-machine.md) | `745a7a9` + `6ddd65d` |
| P0-4 PROCESSING 卡住的恢复闭环 + worker_registry | ✅ 已验收（review 已 followup） | [p0-4-processing-recovery.md](./p0-4-processing-recovery.md) | `cdee586` + `770a2d7` |
| P0-5 Outbox 索引补齐 + event_record 唯一索引 | ✅ 已验收（review 已 followup） | [p0-5-outbox-indexes.md](./p0-5-outbox-indexes.md) | `2748a72` + `a9df52c` |
| P0-6 Redisson 锁释放 isHeldByCurrentThread 修复 | ✅ 已验收 | [p0-6-redis-lock-release.md](./p0-6-redis-lock-release.md) | `5f7b190` |
| P0-7 Redis Stream 手动 ACK + PEL 恢复 + DLQ | ✅ 已验收（review 已 followup ×3） | [p0-7-redis-stream-ack.md](./p0-7-redis-stream-ack.md) | `d452b71` + `9a18baa` + `545bbd8` + `2e29cf7` |
| P0-8 InMemoryEventBus 按 mode 派发 EventProcessingStrategy | ✅ 已验收 | [p0-8-inmemory-eventbus-strategy.md](./p0-8-inmemory-eventbus-strategy.md) | `5d346a2` |
| P0-9 故障注入集成测试套件 | ✅ 已验收（review 已 followup，CI flaky 门禁已坐实） | [p0-9-fault-injection-it-suite.md](./p0-9-fault-injection-it-suite.md) | `ede7abf` + `8d2566b` + `d73901e` + `0c5282a` |
| P1-1 前置边界守卫基线（ArchUnit + maven-enforcer） | ✅ 已验收（review 已 followup ×3） | [p1-1-archunit-baseline.md](./p1-1-archunit-baseline.md) | `033fc27` + `45a4ed7` + `08871cb` |
| P1-2 抽出 orion-api（纯业务契约）+ 新建 orion-spring（registrar） | ✅ 已验收（review 已 followup ×3） | [p1-2-orion-api-spring.md](./p1-2-orion-api-spring.md) | `3f2332e` + `31c7989` + `7bae333` |
| P1-3 抽出 orion-lock-core + 平迁 orion-outbox-core 到根级 | ✅ 已验收（review 已 followup ×5 + P1-9 收口） | [p1-3-extract-core-modules.md](./p1-3-extract-core-modules.md) | `9cc0891` + `9c3e26c` + `85cc8e9` + `12522e9` + `acfde7a` + `7a38c17` |
| P1-4 抽出 orion-event-core + event 契约/数据接口上移 orion-api | ✅ 已验收（review 已 followup ×3）（event-core 抽取部分） | [p1-4-extract-event-core.md](./p1-4-extract-event-core.md) | `1ed4abc` + `831c383` + `edaef48` |
| P1-4 followup: orion-outbox-core 摘除 orion-core | ✅ 已验收 | [p1-4-outbox-core-decouple.md](./p1-4-outbox-core-decouple.md) | `17b3fc1` |
| P1-4 拆解 orion-infrastructure：query-mongo / core event / spring TX 适配迁移 | ✅ 已验收（review 已 followup ×3） | [p1-4-infrastructure-split.md](./p1-4-infrastructure-split.md) | `8adb40c` + `a8dd10e` + `ed6924e` |
| P1-5 抽出 orion-query-jpa（QueryDSL 查询工具） | ✅ 已验收（review 已 followup） | [p1-5-extract-query-jpa.md](./p1-5-extract-query-jpa.md) | `9c4deb9` + `3e1b23f` |
| P1-6 拆分 orion-redis → event-bus-redis + lock-redis + event-bus-inmemory | ✅ 已验收（review 已 followup） | [p1-6-split-redis.md](./p1-6-split-redis.md) | `ae74883` + `1b5d1e1` + `83ef659` + `4217bc9` + `4adee11` + `5d12032` |
| P1-7 拆分 Starter：starter-core / starter-jpa / starter-redis + starter-all 兼容壳 | ✅ 已验收（review 已 followup ×1） | [p1-7-split-starter.md](./p1-7-split-starter.md) | `29f301a` + `85d3e5a` + `50ee786` + `920146d` + `f66ec81` + `47072a5` |
| P1-8 拆分 orion-example → domain / application / api / bootstrap | ✅ 已验收（review 已 followup ×1） | [p1-8-split-example.md](./p1-8-split-example.md) | `4cf3adc` + `2231cf7` + `ee34424` + `9104a90` |
| P1-9 依赖边界守卫强化 | ✅ 已验收（review 已 followup ×3） | [p1-9-boundary-hardening.md](./p1-9-boundary-hardening.md) | `1648786` + `184ffe3` + `a15f8d4` + `26a4587` + `1c0b151` + `ddc46e5` + `a558986` + `c351db9` + `7a0fbb4` + `1c32cc5` + `e408e00` + `d930ef0` + `12101e6` + `7a995e8` |
| P2-1 双总线裁决落档 + Filter 覆盖边界定义（ADR） | ✅ 已验收（review 已 followup） | [p2-1-event-bus-topology-adr.md](./p2-1-event-bus-topology-adr.md) | `ad79f31` |
| P2-2 命令/查询统一同步 Filter 链 | ✅ 已验收 | [p2-2-command-query-filter-chain.md](./p2-2-command-query-filter-chain.md) | `e729f54` |
| P2-3 事件分发并入 Filter 链 + EventHandlerInvoker 迁出 core | ✅ 已验收（review 已 followup） | [p2-3-event-filter-chain.md](./p2-3-event-filter-chain.md) | `6369446` + `f83c27c` |
| P2-4 event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入 | ✅ 已验收（review 已 followup ×2；P2 遗留收口） | [p2-4-event-type-registry-flyway.md](./p2-4-event-type-registry-flyway.md) | `c9c449e` + `8af5bc4` + `f13caf8` |
| P2-5 EventUpgrader + 事件 Schema 升级链 | ✅ 已验收（review 已 followup） | [p2-5-event-upgrader-chain.md](./p2-5-event-upgrader-chain.md) | `c1979d8` + `b38b79a` |
| P2-6 outbox_event stream_id/sequence_no（write-only reservation） | ✅ 已验收（review 已 followup） | [p2-6-outbox-stream-meta.md](./p2-6-outbox-stream-meta.md) | `3277225` + `760eba3` |
| P2-7 received_event 消费幂等（consumer_id + 复合唯一索引） | ✅ 已验收（review 已 followup ×2；④ 已由 P2-9 ② 收口） | [p2-7-received-event-idempotency.md](./p2-7-received-event-idempotency.md) | `eb9d86c` + `019dc40` |
| P2-8 EventJsonCodec 抽象（event-bus-redis 自持序列化）+ 生产 codec 接入 upgrader | ✅ 已验收（review 已 followup；② 升级链生产接入已由 P2-9①（装配）/ P2-10（持久化读）/ P2-11（Redis 在途）全部落地） | [p2-8-event-json-codec.md](./p2-8-event-json-codec.md) | `cb5d8e8` + `105b377` |
| P2-9 P2 集成测试加固（升级装配链 / 消费幂等 / 并发抢占） | ✅ 已验收 | [p2-9-p2-it-hardening.md](./p2-9-p2-it-hardening.md) | `9ef6e69` |
| P2-10 持久化读路径 upgrade-on-read（event_record 加载 + outbox 补偿读） | ✅ 已验收 | [p2-10-upgrade-on-read.md](./p2-10-upgrade-on-read.md) | `ba8e834` |
| P2-11 Redis 在途版本化 envelope（消费路径 upgrade-on-read） | ✅ 已验收（review 已 followup） | [p2-11-redis-versioned-envelope.md](./p2-11-redis-versioned-envelope.md) | `27a81db` + `e1d7c65` + `2142493` + `9b17676` + `09ce3f1` |
| P3-0 立 ADR-0003（窗口期 additive 决策）+ 回写 ADR-0002（ADR，非编码） | ✅ 已验收（review 已 followup） | [p3-0-adr-0003-window-additive.md](./p3-0-adr-0003-window-additive.md) | `2fc83d4` + `35371c6` + `24f7399` |
| P3-1b topic 迁出构造函数 → `TopicResolver`（接生产调用点） | ✅ 已验收（review 已 followup ×3） | [p3-1b-topic-resolver-publish-path.md](./p3-1b-topic-resolver-publish-path.md) | `ec16733` + `0fb404c` + `d9bec81` |
| P3-2a `@Published` 注解 + 事件 headers 载体 + 默认值红线 | ✅ 已验收（review 已 followup） | [p3-2a-published-headers.md](./p3-2a-published-headers.md) | `c467f23` + `b9230c0` |
| P3-2b 对外事件契约校验（ArchUnit + 启动扫描） | ✅ 已验收（review 已 followup） | [p3-2b-contract-validation.md](./p3-2b-contract-validation.md) | `23700d3` + `4c6c2de` |
| P3-1a-0 立 ADR-0004（类型合并决策 Accepted）+ 回写 ADR-0002 + 同步 03/10（ADR，非编码） | ✅ 已验收 | [p3-1a-0-adr-0004-type-hierarchy-merge.md](./p3-1a-0-adr-0004-type-hierarchy-merge.md) | `9124b2e` |
| P3-1a-1 前置路由审计 + 特征化测试（钉死合并前分类） | ✅ 已验收 | [p3-1a-1-routing-audit.md](./p3-1a-1-routing-audit.md) | `74db79e` |
| P3-1a-2 类型合并 + N1 收口 + handler 链 fail-fast + ArchUnit | ✅ 已验收（review 已 followup ×3） | [p3-1a-2-type-hierarchy-merge.md](./p3-1a-2-type-hierarchy-merge.md) | `04e63c1` + `3eac0b1` + `cb21a38` + `6b5b273` |
| P3-1a-3 `IntegrationEventConverter` 降级 + 回归 IT + 套件门禁 | ✅ 已验收（review 已 followup ×3） | [p3-1a-3-converter-deprecation.md](./p3-1a-3-converter-deprecation.md) | `2c4f03e` + `b8f91c5` + `fa849bd` |
| GA-0a 修 #9 `EventUpgradeIT` 扫描污染（轻，可先落地） | ✅ 已验收 | [ga-0a-scan-pollution.md](./ga-0a-scan-pollution.md) | `cc06760` |
| GA-0b 修 #8 `PackageCycleTest` 包循环（非破坏性解环 · GA-4 发布前强制门禁） | ✅ 已验收 | [ga-0b-package-cycle-break.md](./ga-0b-package-cycle-break.md) | `43e1388` |
| GA-1 性能基线 harness（AFTER_COMMIT < 50ms + Outbox 补偿 1 万条 < 5s） | ✅ 已验收 | [ga-1-performance-baseline.md](./ga-1-performance-baseline.md) | `99fe637` |
| GA-2 迁移指南（1.x → 2.0-GA：starter 切换 + Outbox 迁移 + @Deprecated 退役清单 + 事件类型合并） | ✅ 已验收 | [ga-2-migration-guide.md](./ga-2-migration-guide.md) | `5c3f990` |
| GA-3 配置参考 + Lint 报错排查（orion.* 配置全表 + 启动校验 + enforcer/ArchUnit 排查） | ✅ 已验收（验收收口） | [ga-3-config-reference.md](./ga-3-config-reference.md) | `12c29e4` + `65ab431` |
| GA-4 文档齐全度核验 + 对外发布 2.0-GA（4 类兼容 IT + release mechanics + 版本 bump 2.0.0） | ✅ 已验收（5x 零 flaky 已通过；业务预发 N/A release waiver） | [ga-4-release.md](./ga-4-release.md) | `7a56642` + `f1df798` + `a4e747d` + `4eca807` + `b6d3f30` + `49b057d` + `5fa0549` |
| 2.1-K0 立 ADR-0005（Kafka adapter 多 broker 能力验证）+ 回写 02/05/08/ADR-0002/导航（ADR，非编码） | ✅ 已验收（review 已 followup） | [2.1-k0-adr-0005-kafka-adapter.md](./2.1-k0-adr-0005-kafka-adapter.md) | `3d6ceb3` + `a9a84cb` + `5be2d3b` + `1917592` |
| 2.1-K1 新建 orion-event-bus-kafka 模块骨架 + 版本/依赖/边界守卫接线 | ✅ 已验收（review 已 followup） | [2.1-k1-module-skeleton.md](./2.1-k1-module-skeleton.md) | `b63bc33` + `c1a8b2e` |
| 2.1-K2 `KafkaEventBus` 发布路径（topic 惰性解析 + partitionKey 保序 + version header + KafkaTemplate.send） | ✅ 已验收（review 已 followup） | [2.1-k2-kafka-eventbus-publish.md](./2.1-k2-kafka-eventbus-publish.md) | `4f823cd` + `ca12760` |
| 2.1-K3 Kafka 消费容器 + upgrade-on-read + 手动 ACK 委托幂等 | ✅ 已验收（review 已 followup ×3） | [2.1-k3-kafka-consumer.md](./2.1-k3-kafka-consumer.md) | `7b9a29b` + `a0454ab` + `4e1ab4d` |
| 2.1-K4 Kafka DLT 死信 topic + DefaultErrorHandler 重试恢复 + topic admin | ✅ 已验收（review 已 followup ×5，闭环） | [2.1-k4-kafka-dlt-recovery.md](./2.1-k4-kafka-dlt-recovery.md) | `6f7660c` + `444dd0c` + `1d62151` + `634f9b2` + `39b1574` + `72da652` |
| 2.1-K5 `orion-spring-boot-starter-kafka` 聚合壳 + 自动装配兜让 + 双 broker 守卫 + publisher bootstrap 统一属性源 | ✅ 已验收（review 已 followup ×3） | [2.1-k5-starter-kafka-shell.md](./2.1-k5-starter-kafka-shell.md) | `165d910` + `0d9538a` + `d7b4a11` + `8cd229a` |
| 2.1-K6 Kafka Fidelity IT（真容器端到端）+ 5x 零 flaky 门禁 | ✅ 已验收（review 已 followup；5x 门禁 5/5 + 全量 reactor+IT 零红 258 tests） | [2.1-k6-kafka-fidelity.md](./2.1-k6-kafka-fidelity.md) | `bdfa859` + `ffde312` |
| 2.1-C0 立 ADR-0006（CQRS 投影抽象 additive 技术验证）+ 回写 02/05/08/导航/2.1 补注（ADR，非编码） | ✅ 已验收（review 已 followup ×1；2026-07-26 M0 复审通过，6+1 项全 CLOSED） | [2.1-c0-adr-0006-cqrs-projection.md](./2.1-c0-adr-0006-cqrs-projection.md) | `7789f6e` + `fa75ce8`（rebase 前 `c2e379d`）+ M0-A `72d694d` |
| 2.1-C1 新建 `orion-projection-core` 模块骨架 + 三 SPI + 中性订阅缝 + 边界守卫 | ✅ 已验收（review 已 followup ×1） | [2.1-c1-projection-core-skeleton.md](./2.1-c1-projection-core-skeleton.md) | `eaa83e8` + `7493e89` |
| 2.1-C2 同步参考实现：`@ProjectionProcess` 重构为 `Projection` 适配器 + `orion-projection-jpa` 同库 ProjectionStore + 同事务 opt-in 派发缝 | ✅ 已验收（gate1 事后过程偏差豁免已批准；dispatcher + rollback IT 已批准） | [2.1-c2-sync-projection-adapter.md](./2.1-c2-sync-projection-adapter.md) | `c58d403` + `72d16f8` + `012de71` + `574cefc` + `1028cb2` + `c5134f2` + `5ed774f` + `2aab9d9` + `47c1a96` + `8972592` + `5860acd` + `901545f` + `d350ed0` + `4b8ddb4` + `c3aed13` + `e8c38f3` + `611ae4d` + `6249a17` + `98a3783` + `662e663` + `38dfa39` + `da897ad` + `12fc16f` |
| 2.1-C3a 异步参考实现（上）：接入 `IntegrationEventConsumer` + `projection_checkpoint` 表 + 断点续传 | ✅ 已验收（2026-07-25；事后偏差豁免已批；5x→C6b） | [2.1-c3a-async-checkpoint.md](./2.1-c3a-async-checkpoint.md) | `48660a8`…`53328c3` + `d8fd954` + `185eaf8` + 收口 docs |
| 2.1-C3b 异步参考实现（下）：聚合内有序 + Mongo 异构读存储 | ✅ 已验收（2026-07-25；S-P1-red/Redis 批准例外；5x→C6b） | [2.1-c3b-async-order-mongo.md](./2.1-c3b-async-order-mongo.md) | `e5725f7` + `2eedf65` + `e1cb3ca` + `ac998b6` + `dfa662b` + `e3376c2` + `ea40470` |
| 2.1-C4 一致性两正交轴 + 读侧 QueryHandler 打通 | ✅ 已验收（2026-07-25；S-P1-tdd 双豁免；5x→C6b） | [2.1-c4-consistency-queryhandler.md](./2.1-c4-consistency-queryhandler.md) | `5f2caf5` + `781f6d3` + `a1ad049` + `4205fd0` + `2f16fe1` |
| 2.1-C5 投影自动装配分层（并入 starter-jpa · 方案 A） | ✅ 已验收（2026-07-25；S-P1-tdd 双段豁免；M0 #16 已闭合） | [2.1-c5-projection-starter.md](./2.1-c5-projection-starter.md) | `5c82255` + `0307653` + `5233e1a` + `f174255` + `e832ef9` + #16 `1cd01a6` |
| 2.1-C6a CQRS 投影 Fidelity design（非编码门禁） | ✅ 已验收（2026-07-25；design 全文已批） | [2.1-c6a-projection-fidelity-design.md](./2.1-c6a-projection-fidelity-design.md) | `34d7795` + `7ba6935` + `70c28df` + `c19cf51` |
| 2.1-C6b CQRS 投影 Fidelity IT + GATE/5x | ✅ 已验收（2026-07-26；§4.1 事后回归豁免已批；N=10 + GATE 43） | [2.1-c6b-projection-fidelity.md](./2.1-c6b-projection-fidelity.md) | `4bf54e1` + `e61992c` |
| 2.1-C6c Redis Stream 异步投影 Fidelity + #13 装配时序收口 | ✅ 已验收（2026-07-26；#13 归并迁移 RED→GREEN；S4 发现并修复容器早启动丢消息缺陷；M0 #16 已闭合） | [2.1-c6c-redis-projection-fidelity.md](./2.1-c6c-redis-projection-fidelity.md) | `d6888a9` + `9b26f3d` + `9409c2d` + `bd58e2e` + `d7da123` + `32db247` + `b644b3f` + 验收 `a1c8550` + #16 `1cd01a6` |
| 2.x-SR-0 立 ADR-0007（@Deprecated 兼容壳整批退役裁决）+ 冻结删除/保留 manifest + migration §3.7 口径修订（ADR，非编码） | ✅ 已验收（review 已 followup ×3） | [2x-sr0-shim-retirement-adr.md](./2x-sr0-shim-retirement-adr.md) | `aa801f7` + `48b54e6` + `01e0476` + `f9c512d` + `24bdb6c` + `d6a6263` |
| 2.x-SR-1 仓内旧 import 迁移（additive 零删除）- EntityId/event.bus/Subscribe/Command/CommandHandler/DomainEventHandler 非载体切新包 | ✅ 已验收（review 已 followup ×3；M0 §0.5 重扫闭合） | [2x-sr1-import-migration.md](./2x-sr1-import-migration.md) | `26b6c8f` + `e2b540a` + `f59715e` + `3602b1f` |
| 2.1-M0 复审整改 → SR-0/SR-1 合流与 §0.5 重扫 → 2.1.0 收口 | ✅ 已验收（C0 M0-A、#16、版本、5x 门禁、main fast-forward） | [2.1-m0-release-closure.md](./2.1-m0-release-closure.md) | `72d694d` + `9999ea3` + `3602b1f` + `1cd01a6` |
| 2.x-SR-2 退役 orion-redis / orion-infrastructure 壳模块（**破坏性**：旧 artifactId 与旧包不再存在）+ 边界守卫拆分更名 | ✅ 已验收（review 已 followup ×1；2026-07-27；守卫 RED→GREEN ×2；全量 520→517 tests 零红） | [2x-sr2-shell-module-retirement.md](./2x-sr2-shell-module-retirement.md) | `223b195` + `64bc863` + followup |
| 2.x-SR-3a 退役 core event/bus 别名 + 活跃调用方迁移 + 双接口兼容路径摘除（**破坏性**：11 个旧类型不再存在） | ✅ 已验收（review 已 followup ×1；2026-07-28；11 文件守卫 RED→GREEN；全量 reactor 零红） | [2x-sr3a-event-bus-shim-retirement.md](./2x-sr3a-event-bus-shim-retirement.md) | `f527568` + `908a3d8` |
| 2.x-SR-3b 退役 core lock/application/outbox 别名 + 直接 Filter / API handler / topic 收口 + 直接包循环规则（**破坏性**：14 个旧类型不再存在） | ✅ 已验收（2026-07-28；14 文件 guard RED→GREEN；真实 Redis/MySQL Testcontainers 与全量 reactor 零红） | [2x-sr3b-lock-application-outbox-shim-retirement.md](./2x-sr3b-lock-application-outbox-shim-retirement.md) | `c3bed17` + `ebd0775` + `cea8268` |
| 2.x-SR-4a 退役 JPA 转发壳、无消费者 query-JPA API 与 `getEventType()` 旧契约（**破坏性**：4 个旧 API、旧构造和旧方法不再存在） | ✅ 已验收（2026-07-28；7 项守卫 RED→GREEN；真实 MySQL Testcontainers 与全量 reactor 零红） | [2x-sr4a-jpa-contract-retirement.md](./2x-sr4a-jpa-contract-retirement.md) | `996b60f` + `de2f5c8` + `c9f9bde` |
| 2.x-SR-4c 退役 `QuerydslWrapper` 与整个 query-JPA 模块（**破坏性**：artifact、FQN 与 QueryDSL 管理项不再存在） | ✅ 已验收（2026-07-29；4 项 guard RED→GREEN；真实 projection Testcontainers 与全量 reactor 零红） | [2x-sr4c-query-jpa-module-retirement.md](./2x-sr4c-query-jpa-module-retirement.md) | `43be878` + `48d85b8` + `9cd651a` |
| 2.x-SR-4b-a 删除 `CheckpointedProjectionStore` / `preparedRow(String)`、冻结七项生产 `@Deprecated` manifest、终态文档对账与一次真实 Reactor 基线 | ✅ 已验收（2026-07-29；5-case guard RED→GREEN；全 Reactor **541 / 0 / 0 / 0**；仅一次基线） | [2x-sr4b-a-terminal-manifest-baseline.md](./2x-sr4b-a-terminal-manifest-baseline.md) | `a18c834` + `08a6542` + `9b0977d` + `d32ab53` + `f3d3277` |
| 2.x-SR-4b-b 冻结 SR-4b-a 候选的 5× 稳定性门禁 | ✅ 已验收（2026-07-29；冻结 `f3d3277` 上 5/5 全 Reactor **541 / 0 / 0 / 0**） | [2x-sr4b-a-terminal-manifest-baseline.md](./2x-sr4b-a-terminal-manifest-baseline.md) | `f3d3277` + 本记录 |
| 2.x-SR-4d 最终 Deprecated 契约退役（**破坏性**：三个 core data wrapper、converter/manager 与两个旧 repository default 方法不再存在） | ✅ 已验收（review 已 followup ×1；2026-07-29；9-case zero-deprecated guard RED 5 failures → GREEN；全 Reactor **544 / 0 / 0 / 0**） | [2x-sr4d-final-deprecation-retirement.md](./2x-sr4d-final-deprecation-retirement.md) | `6263368` + `19c24ac` + `deb81a9` + `9ea44c9` + `17b0264` |
| 2.3-U0 ADR-0008 + 统一事件总线执行计划 + 2.3 迁移口径（非编码） | ✅ 已验收（2026-07-31；独立计划审阅无 P0，2 P1 + 3 P2 全 CLOSED；18 份链接与 diff 检查通过；U1 未启动） | [2x-u0-unified-event-bus-adr-plan.md](./2x-u0-unified-event-bus-adr-plan.md) | `6e538fc` + 本记录 |
| 2.3-U1 Outbox per-channel 快照 expand + 纯 Java planner 端口骨架 | ✅ 已验收（2026-07-31；真 MySQL 迁移、混版兼容与双轴审查通过；相关 reactor **541 / 0 / 0 / 0**；计数 P1 follow-up CLOSED） | [2x-u1-outbox-snapshot-expand.md](./2x-u1-outbox-snapshot-expand.md) | `fdf26ac` + `feb01d1` + `f429e47` + `ffc99c8` + `38a5521` + 本记录 |
| 2.3-U3 中性发送能力（planner + 事务 writer + Redis/Kafka snapshot publisher，路由关闭） | ✅ 已验收（2026-07-31；真 MySQL/Redis/Kafka 与双轴审查通过；选定 reactor **599 / 0 / 0 / 0**） | [2x-u3-neutral-sending-capability.md](./2x-u3-neutral-sending-capability.md) | `487ea03` + `cb53535` + `af46802` + `fac2652` + `92b31a0` + `95c7f0b` + 本记录 |
| 2.3-U4 中性消费与 receipt SPI（统一 handler 注册面 + Redis/Kafka typed receive + 中性异步投影） | ✅ 已验收（2026-08-01；真 MySQL/Redis/Kafka/Mongo、双轴审查与全 Reactor **678 / 0 / 0 / 0**） | [2x-u4-neutral-consumption-receipts.md](./09-execution-plan-2.x-unified-bus/2x-u4-neutral-consumption-receipts.md) | `9858db3`…`238fdbb` + 本记录 |
| 2.3-U2 DISTRIBUTED 扇出激活（per-channel snapshot、事务发布、AFTER_COMMIT/补偿快照派发） | ✅ 已验收（2026-08-03；真 MySQL/Redis/Kafka Testcontainers、Projection 回归与全量 Reactor **751 / 0 / 0 / 0**；生产 V062 另行执行） | [2x-u2-distributed-fanout-activation.md](./09-execution-plan-2.x-unified-bus/2x-u2-distributed-fanout-activation.md) | `a3d1797`…`81d6c9a` + follow-up `2d8d896`、`112bc79` |
| 2.3-U5 Integration 事件族、双总线退役与兼容窗口收口（破坏性：Integration API、legacy decoder、双总线与 committed-event 删除；生产发布统一 DurableEventPublisher） | ✅ 已交付（2026-08-03；EventBus 四处兼容声明转交 U6 删除） | [2x-u5-integration-bus-retirement.md](./09-execution-plan-2.x-unified-bus/2x-u5-integration-bus-retirement.md) | `3bc42ab` |
| 2.3-U6-S1 DomainEvent / EventData 事件模型收敛（删除 Event、DomainEventData；Projection/JPA/Outbox/receipt 统一 DomainEvent） | ✅ 已验收（2026-08-04；全 Reactor 490 / 0 / 0 / 0） | [2x-u6-domain-event-model-convergence.md](./09-execution-plan-2.x-unified-bus/2x-u6-domain-event-model-convergence.md) | `2b03c0d` |
| 2.3-U6-S1b Outbox 契约收敛（删除 port 侧 OutboxEventEntity、OutboxEventFactory、OutboxRepository，保留 OutboxFindNextRetry） | ✅ 已验收（2026-08-05；全 Reactor 238 / 0 / 0 / 0；聚焦 15 / 0 / 0 / 0；2026-08-19 design/plan 生命周期已同步） | [2x-u6-outbox-contract-convergence.md](./09-execution-plan-2.x-unified-bus/2x-u6-outbox-contract-convergence.md) | `b021f52` |
| 2.3-U6-S2 DomainEventEnvelope 契约收敛（EventData API 删除，发送/消费/JPA/Outbox/Projection 全链迁移） | ⚠️ 行为验收通过；历史 TDD 门禁未满足（review followup `9adb4fe`；2026-08-16） | [2x-u6-domain-event-envelope-convergence.md](./09-execution-plan-2.x-unified-bus/2x-u6-domain-event-envelope-convergence.md) | 实现 `3df46a2` + 原验收 `5bf1991` + review followup `9adb4fe` |
| 2.3-U6-S3 LOCAL/broker 共享 receipt 执行内核 | ⚠️ 行为验收通过；历史 TDD 门禁未满足（2026-08-17；followup ×2：transaction 边界 `72cdfb4`、代理回归 `43311e7`；2026-08-19 已追加方法级事务勘误与代理影响传播） | [2x-u6-s3-shared-local-broker-receipts.md](./09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md) | `40a8c6f` + `72cdfb4` + `43311e7` |
| 2.3-U6-S4a LOCAL_FIRST 安全能力与正式开闸 | ✅ 已验收（2026-08-18；预提交 review 9 项 CLOSED；真 MySQL/Redis/Kafka；全 Reactor 544 / 0 / 0 / 0） | [2x-u6-s4a-local-first-safe-activation.md](./09-execution-plan-2.x-unified-bus/2x-u6-s4a-local-first-safe-activation.md) | `9b2d96b` |
| 2.3-U6-S4b EventBus 兼容窗口终结 | ✅ 已验收（2026-08-18；15-case guard RED 3 failures → GREEN；双轴 review 无阻断；review 已 followup ×1 文档措辞 `43311e7`） | [2x-u6-s4b-eventbus-retirement.md](./09-execution-plan-2.x-unified-bus/2x-u6-s4b-eventbus-retirement.md) | `695dd0e` + `43311e7` |
| 2.3-U6 里程碑收口（六切片终态复核 + 两处回归修复 + 全 Reactor 终态绿证） | ✅ 已验收（2026-08-19 事务重点重验收；聚焦 22 + 代理/守卫 23；全 Reactor JDK21 545 / 0 / 0 / 0；S2/S3 历史 TDD 门禁登记保留） | [2x-u6-milestone-closure.md](./09-execution-plan-2.x-unified-bus/2x-u6-milestone-closure.md) | `43311e7` + [重验收 ledger](../../../docs/superpowers/validation/2026-08-19-u6-milestone-reacceptance-closure-ledger.md) |
| 2.3-U7 终态守卫、双 adapter fidelity 与性能门（共享 Gson codec、manifest 冻结、真实容器闭环） | ✅ 已验收（2026-08-21；Redis/MySQL 45、Kafka 12、全 Reactor 633 均零失败；Standards/Spec PASS；U7-R1/R2/R3 CLOSED） | [2x-u7-terminal-fidelity-performance.md](./09-execution-plan-2.x-unified-bus/2x-u7-terminal-fidelity-performance.md) | 设计 `a99b33c` + 计划 `341e5bb` + baseline `e3561dc` + 终态代码 `b51ca44` + 本记录 |
| 2.3-M0 版本定版与发布闭环（U7 冻结、32 POM/60 处版本、完整 Reactor、本地 Maven、GitHub tag/Release） | ✅ 已完成（2026-08-26；633 / 0 / 0 / 0；GitHub 已发布，Maven 未 deploy） | [2.3-m0-release-closure.md](./09-execution-plan-2.x-unified-bus/2.3-m0-release-closure.md) | 冻结 `b457c36` + 发布 `f6f1749` + GitHub 续记 |

## 跨任务通用遗留

下列问题与具体任务无强绑定，记于此处避免在各任务文档中重复出现。每条标注**触发清理动作的最早任务**。

0. ✅ **2.x 退役期测试基线随删随变** — SR-2 起每个 SR-* 任务都会删除兼容测试，测试数持续变化。**口径务必分清**：`mvn clean install` 日志末尾的聚合行是 `orion-integration-test` **单模块**数，不是全量（SR-2 验收初稿即在此误标，followup #1 订正）。同命令实测：pre-SR-2 全量 **520** / integration-test **312** → SR-2 后 **517** / **310**；SR-4b-a 在冻结 `f3d3277e8689fd348749c3f779846d805fce30bc` 上以 Surefire XML 重定为全 Reactor **541 / 0 / 0 / 0**，SR-4b-b 已在同一 SHA/环境/命令完成 **5/5**，每轮总数一致且 failures/errors/skipped 全为 0。SR-4d 的后续破坏性删除候选 `9ea44c9` 为 **544 / 0 / 0 / 0**；两次计数对应不同源码，后者不能替代 SR-4b-b 的冻结稳定性证据，故本项关闭。

0a. ✅ **doc / acceptance / migration 的当前终态对账** — SR-4d 已把 migration、configuration、architecture review、ADR、执行计划与导航收敛为当前的零 Deprecated 决策，并把七项 manifest、converter 与旧坐标明确限定为历史快照；不倒写 SR-2～SR-4c 或 SR-4b-a 的验收证据。SR-4b-b 已由冻结候选上的独立 5× 证据关闭；SR-4d 的一次构建不替代该证据，二者共同构成可审计的终态记录，本项关闭。

1. ✅ **`orion-jpa` `OrionJpaAutoConfigTest` 预存在失败** — 已由 P0-9 修复。
   - 根因：`OutboxJpaAutoConfig` 通过 `AutoConfiguration.imports` 泄露到 JPA 模块测试上下文（引入 `EventCompensator` 缺失）+ 属性名 `orion.jpa.domain-repository-base-packages` 与 `@ConditionalOnProperty` 不匹配。
   - 修复：`spring.autoconfigure.exclude=OutboxJpaAutoConfig` + 属性名修正为 `orion.jpa.domain-repository`。
   - 16/16 测试全部通过。

1a. ✅ **`orion-redis` `OrionRedisAutoConfigTest` 6 个测试预存在失败** — 已由 P1-6 消除：orion-redis 退化为 `@Deprecated` 聚合壳，autoconfig 拆至 `orion-event-bus-redis` / `orion-lock-redis`，该测试删除；总线/锁链路覆盖转移到 `RedisStreamFidelityIT` / `RedisLockReleaseIT`（Testcontainers 真 Redis）。

1b. ✅ **`orion-redis` `RedisEventBusTest` Gson 接口反序列化 bug** — 已由 P1-6 消除：`RedisEventBus` 迁至 `orion-event-bus-redis`，该单测删除；序列化/反序列化生产路径由 `RedisStreamFidelityIT` 真容器端到端验证（typed payload 经 `IntegrationEventDeserializer` + `TypeResolver`）。

2. ✅ **Flyway 依赖**（已由 P2-4 引入并坐实）
   - P2-4 正式引入 Flyway：runtime 依赖由 `orion-spring-boot-starter-jpa` 拉入 `flyway-core`+`flyway-mysql`（版本归 `orion-bom`=10.10.0）；SQL 由 `orion-jpa`/`orion-outbox-jpa` 各自提供（`V2_0_0_050`/`051`）。
   - starter-jpa 默认注入 `spring.flyway.enabled=false`，避免空库首次启动在基础表创建前执行增量 ALTER；业务显式 `spring.flyway.enabled=true` 后，baseline 默认值（`baseline-on-migrate=true` + `baseline-version=2.0.0.040`）由 `OrionFlywayDefaultsEnvironmentPostProcessor` 以最低优先级注入，业务可覆盖；既有无-history 库只跑 050+，有 history 库正常迁移（`FlywayBaselineIT` 两场景验证，真 MySQL）。
   - **范围 = 既有库升级**（Option 1）：基础表仍由 ddl-auto/schema.sql 建，迁移脚本为增量 ALTER。空库「纯 Flyway 全量」（需 baseline CREATE 脚本 + 全应用 `ddl-auto=validate/none`）推迟，见 [p2-4 验收](./p2-4-event-type-registry-flyway.md) §设计偏差记录 + §已知遗留 1。

3. ✅ **`orion-example/pom.xml` `mysql.version` 局部覆盖** — 已由 P1-8 消化：example 拆分时旧 pom 整体重写为 `pom` 聚合壳，移除 `mysql.version`/`spring-boot.version`/lombok 等局部版本覆盖，版本统一由 orion-bom 管理。

4. **Mockito self-attaching agent 警告**（JDK 21 + Mockito 5.x 已知 deprecation 信息）
   - 出现在 `JpaOutboxEventServiceTest` / `OutboxAssertionsTest` 等测试日志末尾，不影响通过判定。
   - **触发清理**：P0-9 故障注入套件接入 CI 时考虑统一 `-javaagent:byte-buddy-agent.jar` 配置。

5. **`.idea/` / `graphify-out/` 未入 `.gitignore`**
   - 一直出现在 `git status` 噪声中。
   - **触发清理**：可与上述任一任务一并补 `.gitignore`，本身工作量 <5 分钟。

6. ✅ **`WorkerIdGenerator` 接口在 orion-core 与 orion-outbox-core 重复**（P1-3 遗留，P1-4 暴露） — 已由 P1-4 followup 解决：全链统一迁至 `com.orion.outbox.core.port.WorkerIdGenerator`，core shim `extends port.WorkerIdGenerator`，outbox-core 摘 orion-core，enforcer 白名单 + ArchUnit 边界测试通过。

7. ✅ **P1-6 / P1-8 新模块临时依赖 `orion-core`（Pragmatic 取舍）** — P1-9 已部分消化：`OrionLockException` → `orion-lock-core.exception`；integration `Consumer` / `TopicProvider` / `TypeResolver` → `orion-event-core.integration`；`EventProcessingStrategy` → `orion-event-core`；lock-redis 摘除 orion-core 依赖。P2-3 继续收口：`EventHandlerInvoker` + `DomainEventHandler` 迁至 `orion-event-core`，`orion-event-bus-inmemory` 摘除 `orion-core` 生产依赖。**P2-8 收尾最后一项 carve-out**：`Deserializer` + `ReceivedIntegrationEventData` 迁 `orion-event-bus-redis.codec`、`GsonKit` 迁 `orion-outbox-jpa.kit`、Gson 耦合抽象为 `EventJsonCodec`（event-core 纯接口 + event-bus-redis 自持 Gson），`orion-core` 自此**零 Gson**（`CORE_BASELINE_BANNED_PACKAGES` 加入 `com.google.gson..` 守卫）。P1-9/P2-3/P2-8 已收窄 inmemory/redis ArchUnit allow-list + 新增全部 6 个新模块 enforcer 规则（3 starter + 3 adapter）。
   - **✅ 已清理（P2-8）**：EventJsonCodec 抽象 → event-bus-redis 自持序列化，见 [p2-8 验收](./p2-8-event-json-codec.md)。剩余仅 `@Deprecated` 兼容壳（`orion-redis` 转发壳、`orion-core.event.data` 等），下一大版本删除。

8. ✅ **`PackageCycleTest` 包循环 `core→outbox→spring→core`** — 已由 GA-0b 修复。
   - 根因：`core.outbox.DefaultWorkerIdGenerator` 依赖 `outbox.core.port`、`outbox.jpa.DomainEventBatchProcessor` 依赖 `spring.event`（构造 `DomainEventTransactionCommittedEvent` / `IntegrationEventTransactionCommittedEvent`）、`spring.event` 依赖 `core.event` 形成循环。
   - 修复（GA-0b）：非破坏性解环——拆 `outbox.jpa.DomainEventBatchProcessor → spring.event` 边。把发布动作抽象为端口 `TransactionCommittedEventPublisher`（orion-core，`com.orion.core.event.domain`），`DomainEventBatchProcessor` 仅依赖端口；适配器 `DefaultTransactionCommittedEventPublisher`（orion-spring）实现端口，内部仍构造原 Spring `ApplicationEvent` 子类——`EventPublisherListener` 的 `@TransactionalEventListener` 链路完全不变。`orion-outbox-jpa` pom 摘除 `orion-spring` 依赖。0 运行期行为变更、0 @Deprecated shim 删除。freeze store refreeze 后从 81 行收窄至 31 行（仅剩 `core→outbox→core` @Deprecated shim 循环）。bonus：`outbox→spring→outbox` 循环同时消除（共享 `outbox→spring` 边）。
   - 全量 215 IT 零红（GA-0b 前 1 失败 = `PackageCycleTest`）。详见 [ga-0b 验收](./ga-0b-package-cycle-break.md)。

9. ✅ **`EventUpgradeIT` 5 用例 ApplicationContext 加载失败** — 已由 GA-0a 修复。
   - 根因：`EventUpgradeIT` 的 `@SpringBootTest(classes=TestApp, properties="orion.event.scan-packages=com.orion.it.event")` 扫描了 `com.orion.it.event` 包下所有类，包括 `MetadataResolverTest` 的合成 fixture（`DistributedNoTopicEvent` 等带 `@Published(DISTRIBUTED)` 但缺 topic/@RegisteredEvent），触发 `PublishedEventContractValidator` 启动期 fail-fast（7 项违例）。
   - 修复（GA-0a）：把 4 个违例 fixture 迁到**兄弟包** `com.orion.it.violation`（非子包——`ClassPathScanningCandidateComponentProvider` 递归扫描子包，子包选址无效，已实测）；`PublishedEventContractValidatorIT` 违例测试显式扫描 `com.orion.it.violation` 仍 fail-fast，违例素材仅隔离未删除。纯测试 fixture/配置隔离，0 产品码/Validator 行为变更。
   - 5 用例全绿 + `MetadataResolverTest`(10) / `PublishedEventContractValidatorIT`(6) / `TopicResolverTest`(11) / `EventTypeRegistryTest`(16) + 2 Redis IT(4) 全绿。详见 [ga-0a 验收](./ga-0a-scan-pollution.md)。

10. ✅ **双 adapter deserializer payload 双重解析**（2.1-K3 review 暴露，U7 收口）
   - U7 将 canonical root parse 与内置 Gson tree decode 收敛到 `orion-event-codec-gson`；默认 latest 路径不再执行 payload String round-trip，`EventJsonCodec` 公共 SPI 未增加 Gson 类型。
   - 同一冻结 harness 的 candidate 相对 legacy：latest 1 KiB Redis/Kafka 分别 `-45.89%/-48.03%`，latest 16 KiB 分别 `-68.29%/-66.78%`；upgrade-on-read 因 `EventUpgrader` String 契约保留一次转换，四格仅 Redis 1 KiB 为 `+8.04%`，其余持平或更快。
   - **关闭证据**：U7 benchmark blob `883369987d57552c0bece24e8544969f127d8488`、共享 tree decode 与双 adapter parity/结构守卫。

11. ✅ **Redis `IntegrationEventDeserializer` legacy 路径 unchecked cast CCE 误标**（2.1-K3 review 暴露，U5 关闭）
   - U5 删除 `IntegrationEventDeserializer`、legacy resolver/cast 路径与 Integration received-data 家族，问题随被错误建模的路径本身退役，不再存在可修补的生产入口。
   - U7 终态源码/FQN manifest 再次确认旧 Redis/Kafka legacy decoder 均缺席；关闭归因仍是 U5，不追记为 U7 修复。

12. ✅ **`EventJsonCodec` 测试 fake 重复 ×4**（2.1-K3 review 暴露，U5 关闭）
   - U5 删除 legacy Kafka/Redis decoder 测试及其 `RecordingCodec`/`FixedPayloadCodec`/`NoOpCodec` 重复组；保留的 fake 按当前测试边界各自承担故障注入或 test-support Map API，不再存在旧 default 漏覆写风险。
   - U7 在 `EventJsonCodec` 不变的前提下完成 shared codec、custom-codec fallback 与 adapter parity 审计，确认没有恢复旧四份重复；关闭归因仍是 U5。

13. ✅ **Redis 消费自动配置存在同型时序风险**（2.1-K3 review followup #2 暴露，**2.1-C6c 收口**）
   - `RedisStreamConsumerAutoConfig` 与 `OrionEventBusRedisAutoConfig.redisStreamListener` 使用 `@ConditionalOnBean(IntegrationEventConsumer.class)`，但未声明晚于提供该 bean 的 `OrionJpaStarterAutoConfig`；生产 imports 同时注册时，可能因自动配置排序过早求值而静默跳过 Redis 消费组件。
   - 与 K3 无强绑定：Kafka 侧已由 `4e1ab4d` 增加 `afterName` 和真实 starter 组合测试；Redis 属已发布 GA 链路，本任务仅登记，不跨 adapter 修改。
   - **触发清理**：下次触碰 Redis 消费自动配置时补 `afterName` 与 starter-jpa 组合装配回归测试；最迟在下一次 Redis adapter 发布前清理。**已指派 → 2.1-C6c**（2026-07-26 修订纳入其范围②，见 [`../09-execution-plan-2.1-cqrs.md`](../09-execution-plan-2.1-cqrs.md) §3 C6c）。✅ **2.1-C6c 收口**（`9b26f3d`）：消费组件归并迁移到 `RedisStreamConsumerAutoConfig` 单一求值点（类级 `@ConditionalOnBean` + `afterName`，镜像 Kafka `4e1ab4d` 手法）+ `StarterRedisBootIT` 全量自动发现组合回归（修复前确定性 RED：`listenerContainer` 静默缺席）。同任务顺带修复 S4 发现的容器早启动丢消息缺陷（`b644b3f`，见 C6c 验收 §设计偏差 3）。

14. ✅ **Kafka publisher bootstrap 仍读 `spring.kafka.*`**（2.1-K4 review followup 收窄后残留，**2.1-K5 收口**）
   - 2.1-K4 review followup#3 已修 DLT/admin 一致：DLT recoverer 自建 producer + `orionKafkaAdmin` 权威，均走 `orion.kafka.*||spring.kafka.*`（与 consumer 同集群，失败闭环不破）。**残留**：publisher（`KafkaEventBus` 用 Boot `KafkaTemplate`）仍读 `spring.kafka.*`，与 consumer（`orion.kafka.*` 覆盖）可能分叉--非失败闭环路径（publisher/consumer 分叉致 publish/consume 错集群，非 DLT 掩埋）。
   - 与 K4 无强绑定：K2 既有（publisher 用 Boot KafkaTemplate）。规范配置设 `spring.kafka.bootstrap-servers` 即一致。
   - **触发清理**：2.1-K5 starter-kafka 装配时评估 publisher bootstrap 统一（自建 producer 或统一属性源）。✅ **2.1-K5 收口**：选「统一属性源」`KafkaBootstrapHarmonizer`（EnvironmentPostProcessor）把 `orion.kafka.bootstrap-servers` 复制到 `spring.kafka.bootstrap-servers`（后者缺省时），publisher 仍用 Boot KafkaTemplate 保留全部 customizers、零 bean 污染（排除「自建 producer」--重蹈 followup#3 覆辙）。ADR-0005 §2.6 补记。

15. **Kafka listener-container 专属健康指示器缺失**（2.1-K6 口径修正登记）
   - K3/K4 遗留 #3 原述「actuator 健康」对 Orion 既不可用也无对应物：Orion 全仓无 `spring-boot-actuator` 依赖（已核实），Boot 3.3.6 无 Kafka **listener-container** 健康指示器（仅 broker `KafkaHealthIndicator`，registry 无关，且需 actuator 在场）。
   - 2.1-K6 **Path A 闭合**了 listener 运行态信号：容器事件（`setApplicationEventPublisher`）+ `spring.kafka.listener` observation 指标（`setApplicationContext`+`setObservationEnabled`，registrar 手工容器经 context 查 `ObservationRegistry`），不重写 `KafkaListenerEndpointRegistry`。
   - **残留**：若业务接入 `spring-boot-actuator` 后需 per-container 健康端点（`/actuator/health` 暴露 listener 容器状态），须自定义 `HealthIndicator` 遍历 `KafkaConsumerEndpointRegistrar` 容器（手工容器不在 `KafkaListenerEndpointRegistry`，Boot 无内建指示器）。
   - **触发清理**：业务首次接入 actuator 并需 listener 健康端点时单独立任务（非 K6 隐式遗留；K6 已闭合观测面事件+指标）。ADR-0005 §2.6 / K3/K4 acceptance #3 口径已修正。

16. ✅ **stale ~/.m2 暴露的 C3a/C5 存量漏网 ×2**（2.1-C6c 全量 install 时暴露，bisect 证非 C6c 引入；**M0 2.1 收口已修**）
   - 背景：本机 ~/.m2 的 orion-* jar 自 7-23 未刷新（C3a AutoConfig / C5 starter-jpa 改造均晚于此）；此后所有无 `-am` 的 `-pl orion-integration-test` 单跑均用旧 jar，两处漏网因此从未暴露。C6c 全量 `mvn -DskipTests install` 刷新后确定性复现；**基线 `f999a63`（C6b tip）+ 新鲜 m2 同红**（bisect 实证，非 C6c 改动引入）。
   - **16a `projection_checkpoint` schema 校验失败（5 errors）**：`ExampleBootstrapIT` / `EventE2EPublishChainIT` / `StarterAllAggregationShellIT` 的 ExampleApp ctx 起不来——orion-integration-test classpath 含 projection-jpa（C5 classpath opt-in）→ `OrionProjectionJpaAutoConfig` `@EntityScan` 将 `ProjectionCheckpointEntity` 纳入持久化单元 → Hibernate `validate` 要求 `projection_checkpoint` 表，而 ExampleApp 的 Flyway 迁移面未含 `V2_0_0_060__projection_checkpoint.sql`（projection-jpa 的迁移脚本未挂入 example 组合的 locations）。
   - **16b `StarterModulesBoundaryTest.starterJpaOnlyAllowedDeps` 违例（1 failure）**：C5 方案 A 使 `OrionProjectionAutoConfig`（starter-jpa）引用 `com.orion.projection.ProjectionCheckpointStore`，但冻结规则「starter-jpa 仅 Outbox/JPA」的 allow-list 未随 C5 更新（2 处违例）。
   - RED 复现：新鲜 `mvn -DskipTests install -q` 后执行 `mvn -pl orion-integration-test test -Dtest='ExampleBootstrapIT,EventE2EPublishChainIT,StarterAllAggregationShellIT,StarterModulesBoundaryTest' -Dsurefire.failIfNoSpecifiedTests=false` → **9 tests、1 failure、5 errors**。
   - 与当前任务关系：无关（C6c 改动面 = Redis 消费装配；bisect 已证正交），但 C6c 的 m2 刷新使其显形；亦说明 C5/C6b 的 IT 模块级验证存在 stale-classpath 盲区（全量 reactor `mvn test` 口径不受影响的部分才可信）。
   - **M0 处置（`1cd01a6`）**：16a 选择 C5 方案 A 一致的测试上下文隔离——ExampleApp 不声明 `orion-projection-jpa`，因此在三处 ExampleApp/聚合壳 IT 和 benchmark 的测试配置中排除 `OrionProjectionJpaAutoConfig` 与 `OrionProjectionAutoConfig`，并新增「两类投影 bean 均缺席」守卫；不把 projection Flyway migration 挂入 ExampleApp，也不把 `orion.projection.enabled` 改为默认 false。16b 将 `com.orion.projection..` 纳入 starter-jpa 的冻结 allow-list，并说明它只允许 C5 投影装配缝、**不**引入 projection-jpa 传递依赖。
   - GREEN：同一聚焦命令 → **10 tests、0 failures、0 errors**；随后 `mvn -DskipTests install -q` 和全量 `mvn -q test` 串行 5 次均为 **525 tests、0 errors、0 failures**。
