# Review Follow-up Closure Skill V2 Design

## Context

`1a0ea8d` 的复审结果为 `PARTIALLY CLOSED`。直接改动和回归测试已通过，但仍发现：

- 同一 ADR 的摘要、红线、冻结任务和正文存在新旧口径并存；
- 执行计划只更新了一个“新增 SPI 数量”句子，范围、影响文件和验收条款仍保留旧职责；
- package-info、Javadoc、架构文档与 Java 类型关系不一致，并出现重复标签；
- C3a acceptance、follow-up 续记、README 索引和验证留痕缺失；
- “同事务闭合”未写入 C3a 的可执行验收条件；
- 实施计划复制了完整 skill 和模板正文，形成新的同步面。

现有 skill 已要求全仓传播扫描，但仍主要依赖评审者临场组织搜索，无法强制形成完整的传播拓扑，也没有把可机械检查的结果固化为可复核证据。

## Goals

- 将“权威来源到派生面”的传播拓扑设为整改前置门禁。
- 强制检查权威文档自身的摘要、表格、红线、任务、图示和验收条件，而不只检查被修改段落。
- 将 Java 类型关系、文档措辞和兼容/弃用状态纳入同一契约核对。
- 把 acceptance、索引/hash、follow-up 续记和验证记录纳入闭环条件。
- 增加一个通用、只读、可参数化的一致性扫描脚本，为确定性遗漏生成可持久化证据。
- 防止计划或报告复制完整权威正文而制造新的同步源。

## Non-Goals

- 脚本不判断架构语义，不自动把 finding 标记为 `CLOSED`。
- 不为 C3a 写死类名、目录或术语；项目特定检查由调用方配置。
- 不建立 CI 门禁，不修改 Orion 业务实现和现有 ADR/计划缺陷。
- 不把历史 acceptance 中有意保留的旧术语视为天然错误；检查范围和例外必须显式配置。

## Considered Approaches

### 1. Only Strengthen Prose and the Ledger

改动最小，但仍依赖评审者记得组织所有搜索，不能消除本次“规则存在、执行仍漏项”的失败模式。

### 2. Rules + Ledger + Read-only Evidence Script

在 skill 中增加传播拓扑、文档内部一致性、类型关系、验收追踪和持久化证据门禁；模板承载逐面核对结果；脚本执行禁止词、必需词、精确数量、必需文件和重复 Javadoc 标签检查。

这是选定方案。它自动化确定性检查，同时保留语义裁决的人工责任。

### 3. Orion-specific CI Gate

自动化最强，但会把通用 skill 绑定到 Orion 的目录和命名，并在规则尚未稳定时引入维护成本。本轮不采用。

## Workflow Changes

### 1. Build the Propagation Topology Before Editing

每个架构、契约或术语 finding 必须先列出：

`权威 ADR/规格 -> 文档内部摘要/表格/红线/冻结任务/图示 -> 执行计划范围/影响文件/验收 -> API/Javadoc/package docs -> acceptance/follow-up -> index/hash -> 验证记录`

每个适用面只能处于以下状态之一：

- `CURRENT`：与权威决策一致；
- `HISTORICAL_WITH_FOLLOWUP`：历史正文保持不变，但已有 append-only follow-up 明确纠正；
- `NOT_APPLICABLE`：记录理由；
- `STALE`：仍需整改。

未建立拓扑，或存在未解释的 `STALE`，不得关闭 finding。

### 2. Check Intra-document Consistency

当名称、数量、角色或职责发生变化时，必须扫描权威文件全文，包括标题、引言、摘要、表格、红线、任务清单、图示、结论和交叉引用。局部编辑正确不能证明该文件整体一致。

### 3. Compare Type Model with Prose

契约核对必须记录：

- 文档声明的关系；
- 实际 `extends` / `implements` 关系；
- 独立端口、父子接口、替代、互补、弃用和兼容保留的真实状态；
- 仍指向旧契约的 `@see`、重复 `@param` / `@throws` / `@see` 标签。

### 4. Require an Acceptance Trace

当仓库定义了 acceptance 流程时，闭环证据必须包含：

- 当前任务 acceptance 文件；
- 对历史 acceptance 的 append-only follow-up；
- README/索引状态及要求的 hash；
- 实际运行命令和结果的持久化记录。

聊天中的瞬时验证信息不能替代仓库要求的验收留痕。

### 5. Calibrate Summary Claims

“单一契约”“全部同步”“全部修复”等全称声明，需要传播拓扑所有适用面完成，并且一致性扫描无未解释失败。编译和行为测试不能单独证明文档或契约同步。

### 6. Avoid Duplicated Authority

实施计划应引用权威 skill、模板或规格，并记录精确编辑意图和验证命令；除非独立执行确有必要，不复制完整权威正文。无法避免复制时，复制品必须进入传播拓扑。

## Read-only Evidence Script

创建：

`.claude/skills/review-followup-closure/scripts/consistency_sweep.py`

脚本使用 Python 标准库，接收仓库根目录和 JSON 配置，不写入仓库。配置支持：

- `text_checks`
  - `forbid`：指定 glob 中正则匹配数必须为 0；
  - `require`：匹配数必须至少达到 `min_count`；
  - `exact`：匹配数必须等于 `count`。
- `required_paths`
  - 指定 glob 至少匹配 `min_count` 个文件，用于 acceptance、索引或验证记录存在性检查。
- `javadoc_duplicate_tags`
  - 使用稳定 `id`，在指定 Java glob 中检查单个 Javadoc block 内重复的 `@param`、`@throws`、`@return` 和 `@see` 键。
- `exclude`
  - 排除 `.git`、构建产物和显式历史范围。

每个 text、required-path 和 Javadoc 检查必须有非空、全局唯一的稳定 `id`。输出逐项 `PASS` / `FAIL`、匹配位置和汇总；存在失败时退出码为 1，配置错误时为 2。脚本输出是 ledger 的 evidence，不是 closure verdict。

配置文件可临时创建在 `/private/tmp`，避免把某次 C3a 的术语固化进通用 skill。

## Ledger Changes

`closure-ledger-template.md` 新增：

- Propagation Topology 表；
- Intra-document Consistency 清单；
- Type Relationship Check 表；
- Acceptance Trace；
- Claim-to-Proof Threshold；
- Consistency Sweep Command/Result；
- Persisted Verification Evidence；
- Canonical Source / Duplicated Derived Surface。

## Files

- Modify `.claude/skills/review-followup-closure/SKILL.md`
- Modify `.claude/skills/review-followup-closure/references/closure-ledger-template.md`
- Create `.claude/skills/review-followup-closure/scripts/consistency_sweep.py`
- Create `.claude/skills/review-followup-closure/scripts/test_consistency_sweep.py`
- Create `docs/superpowers/plans/2026-07-23-review-followup-closure-v2.md`
- Create `docs/superpowers/validation/2026-07-23-review-followup-closure-v2-forward-test.md`

`agents/openai.yaml` 的触发范围已经覆盖整改和复审，不需要修改。

## Verification

- 用 `unittest` 覆盖 forbid/require/exact、required path、排除规则、重复 Javadoc 标签、退出码和只读行为。
- 用 skill validator 校验更新后的目录。
- 用临时 fixture 运行脚本的通过与失败场景。
- 用无本轮预期结论的干净上下文前向测试复审 `1a0ea8d`，确认 skill 能引导评审者发现：
  - ADR/执行计划内部的新旧口径；
  - 类型模型与 prose 不一致；
  - 重复 Javadoc 标签；
  - acceptance/index/验证留痕缺失；
  - “全部同步”声明证据不足。
- 将前向测试 prompt、结果摘要、评估和一致性扫描命令固化到
  `docs/superpowers/validation/2026-07-23-review-followup-closure-v2-forward-test.md`。
- 检查计划仅引用权威正文，没有再次内嵌完整 skill 或模板。
