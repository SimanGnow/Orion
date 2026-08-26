# 2.3-U7 · 终态守卫、Fidelity 与性能门验收

> 状态：**✅ 已验收；0 个开放 P0～P2**
> 日期：2026-08-21
> 分支：`refactor/2x-u7-terminal-fidelity-performance`
> 设计：`a99b33c`
> 实施计划：`341e5bb`
> 测试基线：`e3561dc`
> 终态代码：`b51ca44`
> 原子账本：[`../../../../docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`](../../../../docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md)

## 1. 交付结果

- 新增 `orion-event-codec-gson`，依赖仅为 `orion-event-core + orion-api + Gson`；两个 adapter 共同依赖
  该模块，`orion-event-core` 保持零 Gson。
- `CanonicalReceivedEventDecoder` 统一 canonical root parse、公共字段/typed payload/origin 校验和异常 cause；
  Redis/Kafka 只保留 broker topic/key 校验、`BrokerPosition` 派生和 envelope 组装。
- 默认 `GsonEventJsonCodec` 使用内部 tree decode 消除 latest 路径 payload String round-trip；外部扩展 SPI
  仍且仅有 `EventJsonCodec`，自定义实现使用 String fallback。
- 删除 Redis/Kafka 两个旧 codec FQN，不提供 shim、反射 fallback 或 relocation metadata。
- 冻结 2.3 公共 API 与退役 TYPE/SOURCE manifest；生产 `@Deprecated`、旧 Integration/EventBus/codec
  引用保持为零。
- 补齐真实 Kafka upgrade、精确位点、receipt-before-offset、retry/DLT 与 Redis/MySQL receipt/事务/PEL
  证据，并完成两轮 review follow-up。

实现 commit 顺序：

| Commit | 内容 |
| --- | --- |
| `e3561dc` | 冻结终态 manifest 与 byte-stable benchmark harness |
| `411e366` | 新共享模块、canonical decoder、adapter 迁移及旧 codec 删除 |
| `c8db6d7` | 默认 bean 覆盖与真实 Kafka DLT fidelity |
| `c054e46` | 收窄共享 codec 架构守卫边界 |
| `53be38d` | adapter facade、Kafka upgrade/position/receipt 复审证据 |
| `b51ca44` | §7.1 公共失败跨 adapter 完整对拍矩阵 |

## 2. U7 验收清单

| 计划验收项 | 结果 | 直接证据 |
| --- | --- | --- |
| Integration/双总线/converter/fallback/生产 Deprecated 为零 | PASS | terminal API/retired manifests、U5/U6/U7 guards |
| Redis/Kafka topic/type/schema/partition/upgrade/receipt 等价 | PASS | facade tests、52-case parity、真实 Redis/Kafka IT |
| LOCAL/DISTRIBUTED/LOCAL_FIRST 与失败矩阵齐全 | PASS | Redis/MySQL 11 类、Kafka 7 类固定 gate |
| 完整 Reactor 稳定 | PASS | 32/32 modules；633 / 0 / 0 / 0 |
| 性能阈值 latest <=15%、upgrade <=20% | PASS | latest 全部显著提升；最大回退 +8.04% |
| adapter 不重复 canonical helper | PASS | shared module + structure/ArchUnit/Enforcer guards |
| 2.3 迁移指南可执行 | PASS | 两个旧 FQN 到共享 FQN/依赖动作已落档 |

## 3. RED / GREEN 与证据口径

| 阶段 | RED / baseline | GREEN |
| --- | --- | --- |
| Gate 0 | 既有六类 29 / 0 / 0 / 0；这是绿基线，不是 RED | 不适用 |
| 终态结构 | 三个方法分别在旧结构上命中新模块缺失、旧 codec 仍在、adapter Gson/helper 仍在 | `U7TerminalStructureGuardTest` 3 / 0 / 0 / 0 |
| shared decoder | skeleton 阶段 parse/decode 行为断言命中 `UnsupportedOperationException` | decoder 7 + shared codec 6，均全绿 |
| adapter/fidelity follow-up | `53be38d` 新 facade/Kafka 断言首次即绿，按回归基线登记，不伪造 RED | focused gate 59 / 0 / 0 / 0 |
| R3 parity follow-up | `b51ca44` 新增 10 组既有行为断言首次即绿，按回归基线登记 | parity 52 / 0 / 0 / 0；完整 focused 93 / 0 / 0 / 0 |

legacy benchmark 是测量基线，不是 TDD RED。U7 没有把编译、容器或 sandbox 错误计为 RED；首次
`clean install` 因受限进程不能写共享 Maven 仓库而在 0.17 秒退出，获准使用同一命令后完整重跑成功，
不计产品失败。

## 4. 固定真实容器 Gate

环境：Corretto JDK 21.0.9、Maven 3.9.12、OrbStack/Docker 28.5.2、MySQL 8.4.0、Redis
7.2-alpine、Kafka 3.8.0。

### Redis / MySQL

| Test class | Tests |
| --- | ---: |
| `DistributedDomainEventOutboxIT` | 9 |
| `LocalFirstSharedReceiptIT` | 3 |
| `RepositoryConstructorReceiptTransactionIT` | 1 |
| `OutboxDeliveryWriterTransactionIT` | 7 |
| `LocalFirstCapabilityAutoConfigIT` | 6 |
| `LocalFirstDisabledCapabilityJpaIT` | 1 |
| `OutboxConcurrencyIT` | 6 |
| `OutboxLeaseRecoveryIT` | 4 |
| `OutboxStartupAutoConfigIT` | 1 |
| `RedisNeutralPublisherFidelityIT` | 1 |
| `ProjectionRedisFidelityIT` | 6 |
| **TOTAL** | **45 / 0 / 0 / 0** |

### Kafka

固定命令产生恰好七份 fresh report，合计 **12 / 0 / 0 / 0**。Maven 末尾显示的 11 是
`orion-integration-test` 单模块数，另有 `orion-spring-boot-starter-kafka` 的 1 个 publisher fidelity
用例；终态计数以七份 XML 求和。其中
`KafkaCanonicalDltFidelityIT` 直接证明 v1→v2 typed upgrade、精确 Kafka `BrokerPosition`、retry/DLT
payload/headers 与 recovered offset；`KafkaLocalFirstFidelityIT` 证明 listener 返回前真实 JPA receipt
可见，随后 committed offset 前移。其余五类覆盖 publisher、topic provisioning、error-handler/lifecycle
装配与双 broker fail-fast。

## 5. 性能证据

冻结 harness blob：`883369987d57552c0bece24e8544969f127d8488`。legacy 与 candidate 使用同一
JDK、`-Xms512m -Xmx512m -XX:+AlwaysPreTouch`、九批次中位数；只替换 codec FQN。

| Adapter | Payload | Mode | Legacy ns/op | Candidate ns/op | 变化 |
| --- | ---: | --- | ---: | ---: | ---: |
| Redis | 1 KiB | latest | 4,330.14 | 2,342.48 | -45.89% |
| Kafka | 1 KiB | latest | 4,326.79 | 2,249.32 | -48.03% |
| Redis | 1 KiB | v1→v2 | 6,219.23 | 6,719.13 | +8.04% |
| Kafka | 1 KiB | v1→v2 | 6,248.86 | 6,159.73 | -1.43% |
| Redis | 16 KiB | latest | 41,884.15 | 13,274.58 | -68.29% |
| Kafka | 16 KiB | latest | 40,446.25 | 13,439.08 | -66.78% |
| Redis | 16 KiB | v1→v2 | 71,751.73 | 68,090.44 | -5.10% |
| Kafka | 16 KiB | v1→v2 | 69,122.85 | 67,577.04 | -2.24% |

Redis 1 KiB upgrade 的 `+8.04%` 低于设计上限 `+20%`；其余三格 upgrade 持平或更快。latest 四格均
显著提升，关闭 acceptance README #10。

## 6. 最终 Reactor

命令：

```bash
mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install
```

32/32 模块 `BUILD SUCCESS`，耗时 4:35。fresh Surefire XML 共 143 份：

| 模块 | Tests | 模块 | Tests |
| --- | ---: | --- | ---: |
| `orion-bom` | 0 | `Orion` | 0 |
| `orion-api` | 0 | `orion-event-core` | 22 |
| `orion-event-codec-gson` | 13 | `orion-outbox-core` | 7 |
| `orion-projection-core` | 3 | `orion-query-mongo` | 8 |
| `orion-projection-jpa` | 5 | `orion-lock-core` | 0 |
| `orion-core` | 12 | `orion-event-bus-inmemory` | 9 |
| `orion-outbox` | 0 | `orion-outbox-jpa` | 56 |
| `orion-jpa` | 17 | `orion-event-bus-redis` | 5 |
| `orion-event-bus-kafka` | 31 | `orion-lock-redis` | 0 |
| `orion-spring` | 46 | `starter-core` | 8 |
| `starter-jpa` | 11 | `starter-redis` | 1 |
| `starter-kafka` | 1 | `starter` | 0 |
| `example-domain` | 0 | `example-application` | 0 |
| `example-api` | 0 | `example-bootstrap` | 0 |
| `orion-example` | 0 | `orion-test-support-core` | 6 |
| `orion-test-support-jpa` | 9 | `orion-integration-test` | 363 |
| **TOTAL** | **633** | **Failures / Errors / Skipped** | **0 / 0 / 0** |

> 2026-08-26 定版勘误：2.3 M0 在同一冻结点重新执行 `clean install`，按 fresh Surefire XML 汇总为
> 143 份、633 项。原表漏计 `starter-kafka` 的 `KafkaNeutralPublisherFidelityIT` 1 项；§4 已明确该
> 用例属于跨模块 Kafka gate。仅校正计数，不改变 U7 验收结论。

## 7. 独立复审与 finding 闭环

| Finding | 结论 | 关闭证据 |
| --- | --- | --- |
| `U7-R1` P1 | CLOSED | Kafka 固定命令纳入 canonical DLT IT，七份 fresh report 防遗漏/陈旧假绿 |
| `U7-R2` P2 | CLOSED | 真实 Kafka upgrade/position 与 receipt-before-offset 直接断言 |
| `U7-R3` P2 | CLOSED | facade tests + §7.1 全部结构/origin/typed failures 跨 adapter exact parity |

- Standards：`a99b33c...53be38d` PASS；`53be38d...b51ca44` 增量复审 PASS。
- Spec：R1/R2 首轮 follow-up CLOSED；R3 补强后 `PASS / Approved`。
- 最终结论：**0×P0、0×P1、0×P2 open**；没有生产 hot-path follow-up，因此无需重跑已冻结 benchmark。

## 8. 已知边界

1. U2/V062 尚未部署到目标数据库；生产启用仍须执行迁移指南的 preflight、drain-or-backfill 与
   roll-forward。这是部署动作，不是 U7 代码遗留。
2. U6-S2/U6-S3 的历史 TDD 偏差保持原验收原文，U7 不倒写。
3. `EventUpgrader` 仍以 String 为契约，因此 upgrade 路径保留 tree-to-String；U7 未扩大 SPI 范围。
