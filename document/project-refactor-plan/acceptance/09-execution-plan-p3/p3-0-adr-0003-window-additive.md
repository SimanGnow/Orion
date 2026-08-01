# P3-0 立 ADR-0003（窗口期 additive 决策）+ 回写 ADR-0002（ADR，非编码）

> 分支：`refactor/p3-0-adr-0003-window-additive` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p3.md`](../../09-execution-plan-p3.md) §P3-0
> 裁决产物：[`../adr/0003-event-metadata-window.md`](../../adr/0003-event-metadata-window.md)
> 上游裁决：[`../adr/0001-event-bus-topology.md`](../../adr/0001-event-bus-topology.md)（双总线边界冻结）· [`../adr/0002-unified-event-bus-design.md`](../../adr/0002-unified-event-bus-design.md)（统一事件总线设计，维持 Proposed）
> 问题来源：[`../10-event-model-comparison.md`](../../10-event-model-comparison.md) §7.4.2 / §7.4.3 / §7.4.6

## 任务摘要

P3 本期首个任务，**非编码**。把「窗口期 additive 开局」的三条裁决与范围红线写成 ADR-0003（Accepted）：① 默认值红线（`delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`→回退 `event_id`）；② topic 发布路径消费点切换（resolver/headers 优先、`getTopic()` legacy fallback）；③ schemaVersion 校验锚点 = `@Published(≠LOCAL)` 必带 `@RegisteredEvent`，不上提 api。回写 ADR-0002（维持 Proposed，§4 阶段一拆为 additive + 半破坏类型合并，§5 门禁保留给阶段三/四）。同步 02/03/10/05 文档 + 接入主 plan §1 导航 + 09 Chunk 3 指针。据此冻结 P3-1b / P3-2a / P3-2b 的范围基线。

## 实现摘要

主 commit：`2fc83d4` docs(adr): P3-0 立 ADR-0003 窗口期 additive 决策 + 回写 ADR-0002 + 同步 02/03/10/05
验收 commit：`35371c6` docs: 新增 P3-0 验收记录 + 更新 acceptance 索引

### 1. ADR-0003 主体（裁决 + 范围红线 + 后续冻结）
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/adr/0003-event-metadata-window.md` | 新增 ADR（Accepted）：§1 背景定位 + 窗口期实证、§2 三条裁决（默认值红线 / topic 发布路径消费点切换 / schemaVersion 锚点）+ §2.4 范围红线（0 DB 迁移 / 0 类型层级变更 / 业务零强制改动 / 不动发布模型 / 不动双产物逻辑 / legacy `@Deprecated` 兼容）、§3 与 ADR-0002 关系回写要点、§4 与现有文档同步要点、§5 后续任务冻结、§6 Refs |

### 2. ADR-0002 回写（维持 Proposed，阶段一拆分）
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/adr/0002-unified-event-bus-design.md` | 头部补「后续 ADR-0003 Accepted」指针 + 2026-06-21 回写说明；§4 阶段表 P3-1 拆为「additive 部分（ADR-0003 承接）+ 半破坏类型合并（受控步骤 §7.1）」、P3-2 标注 ADR-0003 承接、P3-3 补「依赖受控步骤 §7.1」；§5 门禁补「保留给阶段三/四」说明；§6 Refs 补 ADR-0003 + 09-p3 指针 |

### 3. 架构/抽象/对比/路线图文档同步
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan/02-architecture.md` | §1 Mongo 备注后补「业务模块依赖契约例外」段：对外发布事件模块须同时依赖 `orion-event-core`（取 `@RegisteredEvent`），纠正「业务工程仅引用 orion-api」旧表述在对外发布场景的误导 |
| `doc/project-refactor-plan/03-abstractions.md` | §1 父子签名段补「延后到受控步骤」标注：`IntegrationEvent extends DomainEvent` 是目标签名，P3 本期不动类型层级，合并移出窗口期（§7.1），前置 N1/N3 |
| `doc/project-refactor-plan/10-event-model-comparison.md` | §7.4.6 落地顺序表步骤 1 拆为「additive 半边（本期进行中）+ 半破坏半边（受控步骤 §7.1）」，步骤 2/3 维持门禁后里程碑 |
| `doc/project-refactor-plan/05-roadmap.md` | §1 gantt 补「P3 总线合并窗口期 additive 开局（ADR-0003）」section（4 任务 p3a-p3d）+ 阶段交付物补 P3 窗口期条目（原「GA 收尾」条目不动） |

### 4. 索引导航接入
| 文件 | 变更 |
| --- | --- |
| `doc/project-refactor-plan.md` | §1 文档导航表补 09-P2 / 09-P3 两行（P3 行指向 09-execution-plan-p3.md + ADR-0003） |
| `doc/project-refactor-plan/09-execution-plan.md` | Chunk 3「P3 2.0 GA 收尾」条目后补「总线合并窗口期 additive 开局」说明段，指向 09-p3 + ADR-0003，原 GA 收尾条目不动 |
| `doc/project-refactor-plan/09-execution-plan-p3.md` | P3 计划文档首次落 git（随本任务首 commit 一并提交，作为 P3-0 基线） |

## 验收清单（来自 09-execution-plan-p3.md §P3-0）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① ADR-0003 Accepted，明确本期 additive 范围 + 三条裁决 + 范围红线 | ✅ | ADR-0003 头部状态 Accepted；§2.1 默认值红线表、§2.2 topic 发布路径消费点切换 + 装配 + 解析规则、§2.3 schemaVersion 锚点 + 业务依赖契约、§2.4 范围红线表（6 条） |
| ② ADR-0002 维持 Proposed，阶段一拆分（additive vs 半破坏）写清，N1/N3 列为类型合并前置 | ✅ | ADR-0002 头部状态仍 Proposed + 2026-06-21 回写说明；§4 阶段表 P3-1 拆分标注 additive（ADR-0003 承接）vs 半破坏（受控步骤 §7.1，前置 N1 `isAssignableFrom` 误分类 / N3 签名口径）；§5 门禁保留给阶段三/四 |
| ③ `@Published(≠LOCAL)` 必带 `@RegisteredEvent` 的锚点裁决写死，明确不上提 api | ✅ | ADR-0003 §2.3：契约校验要求 `@Published(≠LOCAL)` 必带 `@RegisteredEvent`（version 来源），不把版本元数据上提 `orion-api`；已裁决维持现状不迁 `@RegisteredEvent` 到 api |
| ④ `partitionKey` 默认值口径与 P2-6 `stream_id` 一致（arId→event_id） | ✅ | ADR-0003 §2.1 默认值红线表：`partitionKey` 默认 `arId`、取不到回退 `event_id`（对齐 P2-6 `stream_id` 派生口径） |
| ⑤ 03/10/05 口径同步，无悬挂引用 | ✅（review followup 补漏） | 03 §1 父子签名延后标注 + P1-4 落地段「P2 目标签名/留 P2」旧口径已改「目标签名/受控步骤 §7.1」、10 §7.4.6 步骤 1 拆分 + 10 §7.4.1 类型层级行「刻意留 P2 合并」已改「受控步骤 §7.1」、ADR-0001 §2.1「P3-1 才兑现」已改「受控步骤 §7.1 才兑现」、05 §1 gantt + 阶段交付物补 P3 窗口期条目；主 plan §1 导航 + 09 Chunk 3 指针均指向 09-p3 + ADR-0003，互链可达 |
| ⑥ 02 §1 补「对外发布事件模块依赖 `orion-event-core`」例外，旧「业务仅引用 api」表述不再误导 | ✅ | 02-architecture.md §1 Mongo 备注后补「业务模块依赖契约例外（ADR-0003 §2.3 裁决）」段，明确对外发布场景依赖图含 `业务 → orion-api + orion-event-core` |

## 测试结果

| 项目 | 类型 | 状态 |
| --- | --- | --- |
| 文档交叉引用一致性 | 人工核对 | ✅（ADR-0003 ↔ ADR-0002 ↔ 02/03/10/05 ↔ 主 plan §1 ↔ 09 Chunk 3 ↔ 09-p3 互链可达） |
| ADR-0002 状态字段语义 | 人工核对 | ✅（仍 Proposed，未误改「局部 Accepted」；additive 部分由 ADR-0003 承接，破坏部分维持门禁） |

非编码任务，无单测 / IT。reactor 编译未触及（仅 `doc/` 改动）。

## 已知遗留

无。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 09-p3 §P3-0 影响文件未列 `09-execution-plan-p3.md` 本身 | P3 计划文档随 P3-0 首 commit 一并落 git | P3 计划文档此前 untracked，是 P3-0 ADR 工作的基线；用户裁决（2026-06-21）并入 P3-0 分支首 commit，而非单独落 main（沿袭 P2 先例 52e23b1 的变体） |
| 09-p3 §P3-0 影响文件未列 `project-refactor-plan.md` §1 导航行具体形态 | §1 导航表补 09-P2 / 09-P3 两行（P2 行一并补齐，此前导航缺失） | 导航表此前只列 09 主文件、漏 09-p2；补 P3 时顺带补 P2 行，消除悬挂引用 |

## P3 review followup 修复对照

> review 时间：2026-06-21 · 修复落点：03 §1 P1-4 落地段 + 10 §7.4.1 类型层级行 + ADR-0001 §2.1 + 本验收 md（主 commit hash 回填 + 验收项⑤验证描述更新）

### P2 旧口径残留：03 §1 P1-4 落地段 + 10 §7.4.1 + ADR-0001 §2.1 仍提「留 P2 / P3-1 才兑现」

**反馈**：03-abstractions.md §1 P1-4 落地段（原 line 38-39）仍写 `DomainEvent`/`IntegrationEvent` 为「P2 目标签名」、「合并按 10 留 P2」；10 §7.4.1 类型层级行（原 line 179）仍写「刻意留 P2 合并」；ADR-0001 §2.1（line 38）仍写「P3-1 才兑现的演进目标」。三处与 P3-0 新增的「P3 本期不动类型层级、父子合并移到受控步骤 §7.1」冲突，且「P3-1」已拆分为 P3-1b（additive）+ 受控步骤 §7.1（半破坏），原指向不存在的任务编号，令验收项⑤「03 口径同步」不完全成立。

**根因**：P3-0 主 commit 只在 03 §1 父子签名段补了「延后到受控步骤」标注，未同步清理 P1-4 落地段的旧「P2」措辞；10 §7.4.1 与 ADR-0001 §2.1 的类型层级口径引用未一并回写。P3-1 拆分（v8 修订）后，旧「P3-1 才兑现」指向失效。

**修复**：
- 03 §1 P1-4 落地段：「P2 目标签名」→「目标签名，父子合并延后到受控步骤 §7.1，P2/P3 本期均不动类型层级」；「合并按 10 留 P2」→「合并移到受控步骤 §7.1，不再提『留 P2』」。
- 10 §7.4.1 类型层级行：「刻意留 P2 合并」→「P1-4 落地刻意保持 sibling；父子合并移到受控步骤 §7.1（ADR-0003 §2.4 范围红线）」。
- ADR-0001 §2.1：「P3-1 才兑现的演进目标」→「受控步骤 §7.1 才兑现的演进目标（ADR-0002 §4 阶段一拆分；ADR-0003 §2.4 范围红线）」，「P2 不做类型合并」→「P2/P3 本期均不做类型合并」。ADR-0001 §5 勘误 E2 行保留历史快照不动（workflow Step 5 原段落保留原则）。
- p1-4 / p2-1 验收记录里的「留 P2」「P3-1 演进目标」是历史验收快照，按 workflow「验收 md 不改写历史段落」原则不动。

### P3 验收记录主 commit 占位符未回填

**反馈**：本验收 md line 15 仍 `主 commit：{pending}`，但主 commit 实际已是 `2fc83d4`、验收 commit `35371c6`。先前 python `s.replace('main commit：\`{pending}\`',...)` 回填未命中——文件用中文「主 commit」，replace 模式用了英文「main commit」。

**根因**：回填脚本字符串模式与文件实际用词不一致（中英文混用未核对），replace 静默失败未报错。

**修复**：line 15 改 `主 commit：\`2fc83d4\` ...` + 新增 `验收 commit：\`35371c6\` ...`；Refs 段补两 commit hash。验收项⑤验证描述更新为「review followup 补漏」并补全 03 P1-4 落地段 + 10 §7.4.1 + ADR-0001 §2.1 三处修正记录。

## Refs

- 主 commit：`2fc83d4`（ADR-0003 + ADR-0002 回写 + 02/03/10/05 同步 + 09-p3 落 git + 主 plan/09 索引）
- 验收 commit：`35371c6`（本验收 md + acceptance/README.md 索引）
- review followup commit：`24f7399`（03 §1 P1-4 落地段 + 10 §7.4.1 + ADR-0001 §2.1 旧口径清理 + 验收 md hash 回填 + followup 段）
- 裁决产物：`doc/project-refactor-plan/adr/0003-event-metadata-window.md`
- 上游裁决：`doc/project-refactor-plan/adr/0001-event-bus-topology.md`（双总线边界冻结）· `doc/project-refactor-plan/adr/0002-unified-event-bus-design.md`（维持 Proposed）
- 下游冻结：P3-1b（topic 迁出 → `TopicResolver` 接生产点）、P3-2a（`@Published` + headers + 默认值红线）、P3-2b（对外契约校验 ArchUnit + 启动扫描）
- 关联文档：02 §1（依赖契约例外）、03 §1（父子签名延后 + P1-4 落地段旧口径清理）、10 §7.4.1/§7.4.2/§7.4.3/§7.4.6、05 §1（P3 窗口期 section）、主 plan §1（导航）、09 Chunk 3（P3 槽位指针）
