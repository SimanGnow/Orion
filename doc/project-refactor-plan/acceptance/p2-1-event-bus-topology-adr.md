# P2-1 双总线裁决落档 + Filter 覆盖边界定义（ADR，非编码）

> 分支：`refactor/p2-1-event-bus-topology-adr` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-1
> 裁决产物：[`../adr/0001-event-bus-topology.md`](../adr/0001-event-bus-topology.md)
> 问题来源：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §6/§7 · [`../08-future-evolution.md`](../08-future-evolution.md) §1.1 · [`README.md`](./README.md) §遗留 #2

## 任务摘要

P2 首个任务，**非编码**。把「裁决 A：维持双总线 + AFTER_COMMIT」写成 ADR，**冻结 Filter 链对事件的覆盖边界**（命令/查询/DomainEvent 进程内分发入链，IntegrationEvent 的 Outbox→Redis 发布不入链），并落定 Flyway 终裁（P2-4 正式引入 + 部署策略）。据此冻结 P2-2/P2-3/P2-4 的范围基线。

## 实现摘要

主 commit：`{待填}` docs(adr): P2-1 双总线拓扑 ADR-0001 + Filter 覆盖边界冻结 + Flyway 终裁

### 1. ADR 主体（裁决 + 边界 + Flyway）
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/adr/0001-event-bus-topology.md` | 新增 ADR：§2.1 裁决 A 理由、§2.2 Filter 覆盖边界（含 mermaid 边界图）、§2.3 Flyway 终裁、§3 被否选项 B/C、§4 后续任务范围冻结 |

### 2. 抽象边界回写
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/03-abstractions.md` | §2 末补一行：Filter 链覆盖边界已由 ADR-0001 冻结（事件链仅挂 Tracing+EventDispatcher；IntegrationEvent 发布不入链；副作用 filter `@FilterType` 单一类型） |
| `doc/project-refactor-plan/10-event-model-comparison.md` | §7.2/§7.4/§9 三处「P2-1 ADR」文字引用改为指向 `adr/0001-event-bus-topology.md` 的相对链接；§7.2 补「裁决已落定」说明 |

### 3. 遗留收口
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/acceptance/README.md` | §遗留 #2 Flyway 标注「终裁已定，待 P2-4 引入」，记录 ADR-0001 §2.3 部署策略，触发清理改指 P2-4 |

## 验收清单（来自 09-execution-plan.md §P2-1）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① ADR 记录裁决 A + 理由 + 被否选项 | ✅ | ADR §2.1（裁决 A + 4 条理由）、§3.1（否决 B→P3/P4）、§3.2（否决 C→不纳入） |
| ② Filter 覆盖边界图（命令/查询/DomainEvent 入链，IntegrationEvent 发布不入链） | ✅ | ADR §2.2 覆盖矩阵表 + mermaid 边界图（蓝=入链 / 橙=不入链） |
| ③ ADR 明确 Flyway 终裁（引入 + 部署策略） | ✅ | ADR §2.3：starter-jpa 拉运行时依赖、jpa/outbox-jpa 提供 SQL、baseline-version=V2_0_0_040、三场景 |
| ④ P2-2/P2-3/P2-4 范围据此冻结 | ✅ | ADR §4 范围冻结表（三任务边界逐条钉死） |

## 测试结果

| 项目 | 类型 | 状态 |
| --- | --- | --- |
| 文档交叉引用一致性 | 人工核对 | ✅（10 §7.2/§7.4/§9 ↔ ADR ↔ 03 §2 ↔ README #2 互链可达） |

非编码任务，无单测 / IT。reactor 编译未触及（仅 `doc/` 改动）。

## 已知遗留

1. **ADR-0001 主 commit hash 待回填** — 验收文档「实现摘要」commit 占位 `{待填}`，落 commit 后补。**触发清理**：本任务 commit 即修。

## Refs

- 裁决产物：`doc/project-refactor-plan/adr/0001-event-bus-topology.md`
- 下游冻结：P2-2（命令/查询 Filter 链）、P2-3（事件并入链 + Invoker 迁出）、P2-4（元数据一等化 + Flyway 引入）
- 关联文档：10 §6/§7、08 §1.1、03 §2、06 §3.2(P2)
