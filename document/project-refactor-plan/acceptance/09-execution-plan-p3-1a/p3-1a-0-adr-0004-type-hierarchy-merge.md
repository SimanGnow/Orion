# P3-1a-0 立 ADR-0004（类型合并决策 Accepted）+ 回写 ADR-0002 + 同步 03/10（ADR，非编码）

> 分支：`refactor/p3-1a-type-hierarchy-merge` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p3-1a.md`](../../09-execution-plan-p3-1a.md) §P3-1a-0
> 上游裁决：[`../adr/0001-event-bus-topology.md`](../../adr/0001-event-bus-topology.md)（双总线边界冻结）· [`../adr/0002-unified-event-bus-design.md`](../../adr/0002-unified-event-bus-design.md) §4 阶段一·半破坏部分 · [`../adr/0003-event-metadata-window.md`](../../adr/0003-event-metadata-window.md)（窗口期 additive 决策）
> 性质：**ADR，非编码** —— 立独立 ADR 固化裁决基线 + 回写上游 ADR + 同步抽象/对比文档

## 任务摘要

P3-1a 是 P3 全链路里**第一个非 additive 步骤**（受控半破坏类型合并）。本子任务 P3-1a-0 立 **ADR-0004「事件类型层级合并（`IntegrationEvent extends DomainEvent`）」** 状态 **Accepted**，把 [ADR-0002](../../adr/0002-unified-event-bus-design.md) §4 阶段一·半破坏类型合并从「受控步骤待细化」转为「已细化 → Accepted-可落地」，固化 6 项裁决作为后续 P3-1a-1/-2/-3 的范围基线。同时回写 ADR-0002（§1.2 二次复核实证 + §4 阶段一状态 + §5 门禁回写 + §6 Refs）+ 同步 [03 §1](../../03-abstractions.md) 父子签名 + [10 §7.4.6](../../10-event-model-comparison.md) 落地顺序 + [09-P3 §7.1](../../09-execution-plan-p3.md) 受控步骤定性 + 主导航指针。ADR-0002 整体仍 **Proposed**（破坏性阶段三/四未裁决前不转 Accepted）。

## 实现摘要

主 commit：`9124b2e docs(adr): P3-1a-0 立 ADR-0004 类型合并决策 + 回写 ADR-0002 + 同步 03/10`

### 1. 新增 ADR-0004（Accepted，固化 6 项裁决）

| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md`（新，196 行） | 立 ADR-0004「事件类型层级合并」Accepted · 起草日期 2026-06-28 · 阶段 P3-1a（受控半破坏步骤，2.x 后置主线）。固化 6 项裁决：① **合并边界**（评审 P2 / §8 #10）= 只合 api 接口层级、不合 core 抽象基类；② **签名口径**（N3，评审 P2 / §8 #3）= 合并实际层级 `getArId/getVersion` + `default ...{return null;}` 兜底（null=非聚合集成事件），`schemaVersion()` 不上提、维持 `@RegisteredEvent` 锚点；③ **破坏面定性 = 半破坏**（§8 #4）= 编译破坏（default 缓解）+ N1 投影链 + #6 handler 链两类路由变化；④ **路由收口范围 = 2 处**（§8 #5）= #1 `DomainProjectionRegistrar` 集成事件优先排除 + #6 `EventHandlerRegistrar` handler 链 fail-fast + ArchUnit 守卫；#2~#5 审计确认不改；4 处 `...EventData` 包装路由零改动；⑤ **converter 降级**（§8 #6）= `@Deprecated` 保留装配（0 实现，安全）；⑥ **handler 链边界**（评审 P1 / §8 #9）= P3-3 单总线前禁止 `DomainEventHandler<集成事件子类型>`（注册期 fail-fast + ArchUnit 守卫）。含 §3 范围红线 + §4 与 ADR-0002 关系 + §5 与现有文档同步要点 + §6 后续任务冻结 + §7 性能基线非阻塞裁决 |

### 2. 回写 ADR-0002（整体仍 Proposed）

| 章节 | 变更 |
| --- | --- |
| `adr/0002-unified-event-bus-design.md` §1.2 | 补 2026-06-26 二次复核实证：`api.IntegrationEvent` 业务子类 **0 个**（19 个集成事件全部在测试源）、`IntegrationEventConverter` 实现 **0 个**、`api.DomainEvent` 业务子类 4 个（Order*）；类型敏感站点 6 处（需改 2 处：#1 `DomainProjectionRegistrar` + #6 `EventHandlerRegistrar`）+ 4 处包装路由（零改动） |
| §4 阶段一·半破坏部分 | 状态由「受控步骤待细化（09-P3 §7.1）」改为「**已细化 → [ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted + [09-P3-1a](../../09-execution-plan-p3-1a.md) 4 任务可落地**」。阶段一·additive 部分已由 ADR-0003 承接（P3-1b 落地）。ADR-0002 整体仍 Proposed |
| §5 门禁 | 回写：阶段一·半破坏类型合并已由 ADR-0004 Accepted 承接，其前置清单（N1 路由收口 + N3 签名口径 + 破坏面缓解）由 ADR-0004 §2 固化，**无需本 §5 门禁**。本门禁仍只保留给阶段三/四 |
| §6 Refs | 补 ADR-0004（Accepted，承接 §4 阶段一·半破坏类型合并，P3-1a 受控步骤）+ 09-P3-1a 链接 |

### 3. 同步抽象/对比/计划文档

| 文件 | 变更 |
| --- | --- |
| `03-abstractions.md` §1 | 父子签名（`IntegrationEvent extends DomainEvent`）标注「**已合并实际层级 `getArId/getVersion`，`IntegrationEvent` 以 `default ...{return null;}` 兜底（语义 null=非聚合集成事件）；`schemaVersion()` 维持 `@RegisteredEvent` 锚点不上提**」。原「延后到受控步骤，本期不动类型层级」标注更新为「受控步骤已立项 → ADR-0004 Accepted」 |
| `10-event-model-comparison.md` §7.4.6 | 步骤 1「单一事件类型」半破坏半边标注「**已立项落地中 → ADR-0004 Accepted + 09-P3-1a 4 任务**」 |
| `09-execution-plan-p3.md` §7.1 | 顶部补「ADR-0004 Accepted」状态 |
| `09-execution-plan-p3-1a.md` 状态头 | 由「草案 v1（待计划评审）」改为「**已批准（ADR-0004 Accepted，2026-06-28）**」 |
| `project-refactor-plan.md` §1 导航 | `09-P3-1a` 行更新链接描述为「受控类型合并 + ADR-0004 Accepted」 |

## 验收清单（来自 [09-P3-1a §P3-1a-0](../../09-execution-plan-p3-1a.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① ADR-0004 Accepted，裁决（合并实际层级 + 只合 api 不合 core + schemaVersion 不上提 + #6 handler 链 P3-3 前禁止 + converter 降级）+ 破坏面缓解写清 | ✅ | [ADR-0004](../../adr/0004-event-type-hierarchy-merge.md) §2 六项裁决（§2.1 合并边界 / §2.2 签名口径 / §2.3 破坏面定性 + 缓解三路径 / §2.4 路由收口 2 处 / §2.5 converter 降级 / §2.6 handler 链边界）+ §3 范围红线（明确不做 + 兼容红线） |
| ② 签名口径裁决（合并实际层级、schemaVersion 不上提）明确，开放子裁决若评审反转则连带锚点迁移已注明 | ✅ | ADR-0004 §2.2 末段：「本步骤唯一开放子裁决：若评审认为 `schemaVersion()` 应上提，则连带把 P2-③ 锚点从 `@RegisteredEvent` 迁到契约——须在 P3-1a-0 一并定。当前裁决为**不上提**。」 |
| ③ ADR-0004 固化 #6 裁决：`DomainEventHandler<集成事件子类型>` 在 P3-3 前禁止（fail-fast + ArchUnit），明确「集成事件 handler 仍用 `IntegrationHandler`」 | ✅ | ADR-0004 §2.6「裁决：P3-3 单总线前禁止 `DomainEventHandler<集成事件子类型>`」+ 「集成事件 handler 维持 `IntegrationHandler`」+ P3-1a-2 落地两项（注册期 fail-fast + ArchUnit 守卫） |
| ④ ADR-0002 §4 阶段一半破坏部分状态更新、整体仍 Proposed | ✅ | [ADR-0002 §4](../../adr/0002-unified-event-bus-design.md) 阶段一·半破坏部分标注「2026-06-28 回写：已细化 → ADR-0004 Accepted + 09-P3-1a 4 任务可落地」；§4 末段「本 ADR 整体仍 Proposed——破坏性阶段三/四未裁决前不转 Accepted」 |
| ⑤ 03/10 口径同步、无悬挂引用 | ✅ | [03 §1](../../03-abstractions.md) 父子签名段 + [10 §7.4.6](../../10-event-model-comparison.md) 步骤 1 半破坏半边均更新为 ADR-0004 Accepted 状态；ADR-0004 §5 同步要点表逐条列文档同步点 |
| ⑥ §7.1 + 主导航指针挂接 | ✅ | [09-P3 §7.1](../../09-execution-plan-p3.md) 顶部补「ADR-0004 Accepted」+ [project-refactor-plan.md §1](../../../project-refactor-plan.md) 导航行 `09-P3-1a` 更新为「受控类型合并 + ADR-0004 Accepted」 |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| ADR-0004 固化裁决基线 | 与计划一致——6 项裁决（合并边界 / 签名口径 / 破坏面定性 / 路由收口 / converter 降级 / handler 链边界）全部写入 ADR-0004 §2 | 无偏差 |
| 回写 ADR-0002 §4 阶段一状态 | 与计划一致——§1.2 实证回填 + §4 阶段一状态更新 + §5 门禁回写 + §6 Refs 补 ADR-0004 | 计划要求「§5 门禁」回写——实际补的是「半破坏类型合并无需本门禁」的澄清（门禁仍只保留给阶段三/四），与计划无冲突 |
| 同步 03 §1 / 10 §7.4.6 | 与计划一致 | 无偏差 |
| 09-P3 §7.1 + 主导航指针 | 与计划一致 | 无偏差 |

## 已知遗留 / 后续

1. **ADR-0004 §2.2 唯一开放子裁决**：`schemaVersion()` 是否上提 api 契约。当前裁决为**不上提**（维持 `@RegisteredEvent` 锚点）。若 P3-1a-2/-3 实施中发现强诉求，须回写 ADR-0004 + 连带迁移 P2-③ 锚点。**触发**：P3-1a-2/-3 评审。
2. **ADR-0002 整体仍 Proposed**：阶段三/四（单总线 + DeliveryRouter + channel 列 + LocalFirst）未裁决，ADR-0002 不转 Accepted。**触发**：[09-P3 §7.2](../../09-execution-plan-p3.md) 门禁信号成立后单独立项。

## Refs

- 主 commit：`9124b2e docs(adr): P3-1a-0 立 ADR-0004 类型合并决策 + 回写 ADR-0002 + 同步 03/10`
- 新增 ADR：[ADR-0004](../../adr/0004-event-type-hierarchy-merge.md)（Accepted，2026-06-28）
- 回写 ADR：[ADR-0002](../../adr/0002-unified-event-bus-design.md) §1.2 / §4 / §5 / §6
- 同步文档：[03 §1](../../03-abstractions.md) / [10 §7.4.6](../../10-event-model-comparison.md) / [09-P3 §7.1](../../09-execution-plan-p3.md) / [project-refactor-plan.md §1](../../../project-refactor-plan.md)
- 上游裁决：[ADR-0001](../../adr/0001-event-bus-topology.md)（双总线边界冻结）· [ADR-0003](../../adr/0003-event-metadata-window.md)（窗口期 additive 决策，本步骤承其后）
- 后续任务：[P3-1a-1](./p3-1a-1-routing-audit.md)（前置路由审计 + 特征化测试，已验收）/ P3-1a-2（类型合并 + 路由收口）/ P3-1a-3（converter 降级 + 回归 IT）
