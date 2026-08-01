# 2.x-SR-0 · @Deprecated 兼容壳整批退役裁决门（ADR-0007）

> 分支：`refactor/2x-sr0-shim-retirement-adr` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-0
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)（Accepted）
> 类型：非编码（ADR + manifest 冻结 + 口径修订），无 TDD 证据

## 任务摘要

2.x 壳退役的 brainstorming 裁决门。计划文件 r11（经 SR-0 review followup #1/#2）为任务拆解、非已批准设计；本任务过门产出 ADR-0007（Accepted），冻结删除/保留双 manifest，修订 migration §3.7 口径，把 09-2.x 状态翻为「已裁决，SR-1 可启动；SR-2+ 受 2.1 GA 门禁」。SR-1（additive import 迁移）与 SR-2~SR-4b（破坏性）的执行范围由此锁定。

## 实现摘要

主 commit：`aa801f7 docs(2x-SR-0): 立 ADR-0007 壳退役裁决（Accepted）+ 冻结删除/保留 manifest + 09-2.x 翻已裁决`

| 文件 | 变更 |
| --- | --- |
| `adr/0007-shim-retirement.md` | 新增 ADR-0007 Accepted（裁决 + manifest 冻结 + 证据 + 后果/风险） |
| `09-execution-plan-2.x-shim-retirement.md` | 状态翻已裁决；r10 修订；§0.1 红线（ReceivedEventRepository 永久红线 / getEventType 留 3.0）；§0.2 尾三项裁决；§0.4 表补 5 项新发现 + 逐项裁决 + row #9 勘误；§0.5 计数改标 import-only + ShimInterfaceCompatTest 补入 |
| `migration/2.0-ga-upgrade.md` §3.7 | ReceivedEventRepository 移出别名集群（红线 SPI）；orion-jpa 转发壳 vs orion-query-jpa 真实实现区分 |
| `project-architecture-review-2.1.md` | 新增 2.1 时点架构评审（ADR-0007 §2 输入） |
| `09-execution-plan.md` | 导航补 2.x 壳退役条目 |

## 验收清单（来自 09-2.x §SR-0）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① ADR Accepted，含消费者调查结论、版本窗口、三项去留裁决、ReceivedEventRepository 处置 | ✅ | ADR-0007 §2.1 / §3.1 / §3.6 / §3.3 |
| ② 删除/保留双 manifest 冻结且逐条附 grep 证据，§0.4 成员级逐项标注删除/保留 | ✅ | §0.1/§0.2/§0.4 frozen；ADR §2.2/§2.3 grep 证据；§3.7/§3.8 逐项裁决 |
| ③ 本文件状态翻「已裁决，SR-1 可启动；SR-2+ 受 2.1 GA 门禁」 | ✅ | 09-2.x line 5 |
| migration §3.7 ReceivedEventRepository 口径修订 | ✅ | migration line 234 勘误 |

## 证据摘要

- **外部消费者调查**：根 pom 无 `distributionManagement`、无 CI 发布流水线；ADR-0005/0006「当前无业务使用框架」；migration §3.7「2.x 升级时清理」。结论：无外部消费者，2.2 破坏性窗口安全。
- **§0.5 四路重扫**（HEAD `ed75b14`）：无 2.1 C* 回归（C0 rebase K6 未新增删除集引用）；§0.5 计数为 import-only，9 类另有 FQN 形式编译引用（已归 SR-1/SR-3a/SR-3b 任务描述）；`ShimInterfaceCompatTest`（6 处 FQN 引用）补入 shim 测试删除清单。
- **§0.4 全量重盘**：`grep -rn '@Deprecated' orion-*/src/main` = 61 个真实注解（r11 更正：精确过滤口径见 ADR §2.3）；§0.4 表经 r10 冻结 14 行（9 原始 + 5 新发现），原始 9 行中 8 行为真注解，第 9 行（`OrionHandlerBeanDefinitionRegistrar` L51）为 JavaDoc 代码分支标记；5 项新发现已补入 §0.4。

## 裁决摘要

| 裁决项 | 裁决 |
| --- | --- |
| 版本窗口 | 2.2 破坏性；SR-0+SR-1 现行，SR-2+ 等 2.1 GA |
| ReceivedEventRepository | 永久留红线，不立项 SPI ADR |
| OutboxEventEntity.getEventType() | 留至 3.0 |
| DomainEvent 19 引用 | 不纳入 SR-1 |
| ReceivedEvent 旧构造 | 删（SR-4a） |
| query-jpa ReadDb/QueryDslHelper | 保留（类级 @Deprecated 真实实现） |
| RedisStream* / Invoker 旧构造 | 删（SR-3a，参数类型为删除集） |
| IntegrationEvent.generateTopic() | 删（SR-3b，宿主红线保留） |
| OutboxRowFixtures.preparedRow | 删（SR-4b，forRemoval=true） |

## 已知遗留

1. **OutboxEventEntity.getEventType() 留至 3.0** - 外部 outbox impl 抽象契约，2.x 不删。**触发清理**：3.0 外部 impl 迁移 ADR 后退役（SR-4a 登记跨任务通用遗留）。
2. **ReceivedEventRepository 永久红线** - SPI 收敛非壳退役，2.x 不动。**触发清理**：未来真实需求时另起独立 SPI 迁移 ADR。
3. **DomainEvent 19 引用可选统一** - 未纳入 SR-1。**触发清理**：日后另起 additive 任务统一到 `api.event.DomainEvent`。

## TDD 证据

N/A - 非编码 ADR 裁决任务，无运行时行为变更。

## Refs

- ADR-0007：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)
- 计划：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-0
- 主 commit：`aa801f7`（ADR-0007 + 冻结 manifest）
- 验收 commit：`48b54e6`
- review followup #1：`01e0476`（SR-3a 编译断链 + 计数 65->61 + 状态/口径）
- 索引同步：`f9c512d`
- 下游：SR-1（additive import 迁移，可启动）-> SR-2 ~ SR-4b（破坏性，2.1 GA 后）


## review followup #1 修复对照（r11）

| 反馈 | 根因 | 修复 |
| --- | --- | --- |
| [P0] SR-3a->SR-3b 编译断链 | `ShimInterfaceCompatTest`/`RedisEventBusTopicResolver*IT`/`EventTypeShimCompatTest` 剩余引用 SR-3a 删除集 event/bus 类型，却分在 SR-3b | 前置到 SR-3a 迁移/删除（plan SR-3a 范围⑦/影响文件/验收⑧）；SR-3b 仅留 legacy @Subscribe 语义（`LegacyCoreSubscribeEvent`/`TopicResolverTest` 不引用 SR-3a 删除集） |
| [P1] @Deprecated 计数 65 不成立 | 65 含假阳（注释行 + `@SuppressWarnings` 注释提及 `@Deprecated`） | 更正为 **61**（精确过滤口径见 ADR §2.3）；r10/r11 注 + 本验收同步 |
| [P1] migration §3.6 getEventType 仍写 2.x | 与 ADR §3.4「留至 3.0」矛盾 | migration line 226 改「留至 3.0（ADR-0007 §3.4）」 |
| [P1] DomainEvent SR-1 口径未回填 | §0.5/§SR-1 仍写「由 SR-0 裁决」 | 回填「SR-0 已裁决不纳入 SR-1（仅 SR-3a implements 连锁必需）」 |
| [P1] 阶段状态矛盾 | plan line5「SR-2 可启动」vs ADR「SR-2+ 等 2.1 GA」；导航「待裁决」 | 统一「SR-1 可启动，SR-2+ 受 2.1 GA 门禁」；导航改「SR-0 已裁决·ADR-0007」 |
| [P2] 验收 OutboxEventRepository 笔误 | `OutboxEventRepository` vs `OutboxEventEntity` | 更正为 `OutboxEventEntity.getEventType()` |

followup commit：见本次 `docs(2x-SR-0): review followup #1` 提交（r11）。


## review followup #2 修复对照（验收摘要同步）

| 反馈 | 修复 |
| --- | --- |
| 验收摘要仍写「计划版本 r9」+「SR-2 可启动」 | line 10 同步 r11 +「SR-1 可启动，SR-2+ 受 2.1 GA 门禁」 |
| 验收项 ③ 仍写「SR-2 可启动」 | line 30 同步当前口径 |
| 证据摘要「§0.4 表 9 行」 | 更正为「14 行（9 原始 + 5 新发现）」对齐 ADR §2.3 |
| Refs 缺 followup commits | 补列 `01e0476` + `f9c512d`（+ `48b54e6`） |

followup commit：见本次 review followup #2 提交。


## review followup #3 修复对照（ADR 同步）

| 反馈/发现 | 修复 |
| --- | --- |
| ADR 状态行（§首）仍写「r9 任务拆解」「SR-2 可启动」 | 同步 r11 +「SR-1 可启动，SR-2+ 受 2.1 GA 门禁」（对齐 plan line 5 + 验收，followup #2 漏 ADR） |
| ADR §2.2 ShimInterfaceCompatTest 仍写「SR-3a/3b」 | 改「前置于 SR-3a 处置以保证删除旧 event/bus 类型后的编译闭合」（对齐 [P0] r11，followup #1 漏 ADR） |

followup commit：`d6a6263`。
