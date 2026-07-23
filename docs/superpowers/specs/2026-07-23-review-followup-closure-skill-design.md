# Review Follow-up Closure Skill Design

## Context

C3a 的连续复审暴露出一种可重复的问题：单条评审意见的直接代码缺陷虽然被修复，但修复引入的新契约、架构口径、测试证据和流程例外没有同步闭合。结果是“实现已改”与“整改已完成”被混为一谈，后续复审才发现 ADR、计划、Javadoc、acceptance 或真实持久化证据仍有遗漏。

典型表现包括：

- 为修复契约绕过而新增 SPI，却没有把它识别为架构变更；
- 测试证明了回调被调用，却声称证明了真实数据库写入回滚；
- ADR 局部回写后，表格、计划、包说明和兼容口径仍保留旧职责；
- 缺少 TDD RED 证据时，事后记录事实，但没有在实现前取得例外裁决；
- 汇报以“P1 已修复”为单位，而没有逐条展示 finding 的闭环状态。

现有 `orion-refactor-workflow` 已要求 Standards/Spec 双轴复审和 follow-up 续记，但缺少一套专门约束“如何处理评审问题直到真正闭环”的操作协议。

## Goals

- 创建一个独立、通用的 `review-followup-closure` skill，适用于处理代码评审、架构评审和规格评审意见。
- 强制以原子 finding 为跟踪单位，避免用笼统的“P1/P2 已修复”掩盖部分闭合。
- 把代码、契约、架构、测试证据、文档和流程例外纳入同一个闭环账本。
- 对新增 SPI、替换抽象、弃用接口和职责迁移等变化执行架构升级判断。
- 要求测试证据与整改声明同构，防止 mock/callback 证据被扩大解释为真实持久化或事务证据。
- 在 Orion 的 review follow-up 流程中强制调用该 skill。

## Non-Goals

- 不替代 code review；它约束的是 review finding 产生后的处理和复审。
- 不自动决定架构裁决；遇到实质架构分叉时负责暂停并请求裁决。
- 不用脚本判断语义一致性；`rg` 等命令只用于扩大搜索面，最终判断仍由评审者完成。
- 不创建 CI 门禁或修改业务生产代码。
- 不要求所有整改都新增测试；纯文档问题可以用一致性搜索和引用核对证明闭合。

## Packaging Decision

skill 随 Orion 仓库版本化，创建于：

`.claude/skills/review-followup-closure/SKILL.md`

通用协议放在独立 skill 中，Orion 专属工作流仅保留调用规则。这样既避免继续膨胀 `orion-refactor-workflow`，也允许协议被其他仓库复制或提升到用户级 skill。

为同时满足“仓库是单一版本化来源”和 Codex 用户级自动发现，在 `~/.codex/skills/review-followup-closure` 创建指向仓库目录的符号链接，不复制第二份正文。

仓库原先整体忽略 `.claude/`。为使上述“版本化来源”真实成立，`.gitignore` 仅放行 `review-followup-closure` 和现有 `orion-refactor-workflow` 两个 skill 目录；其他 Claude 本地配置继续忽略。

闭环账本模板放在：

`.claude/skills/review-followup-closure/references/closure-ledger-template.md`

必须使用 `skill-creator` 的 `init_skill.py` 初始化目录，并保留生成的 `agents/openai.yaml`。UI metadata 只包含 `display_name`、`short_description` 和显式引用 `$review-followup-closure` 的 `default_prompt`。

## Trigger Contract

以下意图应触发 skill：

- 处理、修复或回应 code review / architecture review / spec review 意见；
- 用户报告“P0/P1/P2 已修复”并请求复审；
- follow-up review、整改复核、review comments closure；
- 需要判断一组评审问题是否已经真正闭环。

如果用户只要求首次评审而没有整改动作，则继续使用 `code-review`，不强制调用本 skill。首次评审形成 findings 后，进入整改或复审阶段时调用本 skill。

## Closure Unit

最小闭环单位是一个原子 finding，而不是优先级、commit 或用户汇报批次。每个 finding 都保留：

- 稳定 ID；
- 原始优先级和原始主张；
- 可观察的违反事实；
- 期望成立的不变量或验收条件；
- 根因；
- 修复决策；
- 验证证据；
- 当前状态。

允许的主要状态为：

`OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`

`DEFERRED` 和 `REJECTED` 必须记录责任人认可的理由，不能被计入“已修复”。

## Closure Ledger

skill 要求先建立账本，再修改实现。每条 finding 至少包含以下字段：

| 字段 | 含义 |
| --- | --- |
| ID / Priority | 原始 finding 身份，不因整改重编号 |
| Observation | 原始可观察问题，不用修复方案改写问题 |
| Required invariant | 完成后必须成立的行为或约束 |
| Root cause | 为什么现有实现会违反约束 |
| Change class | 实现、契约、架构、测试证据、文档或流程 |
| Decision | 选择的修复及未采用方案 |
| Direct surface | 直接修改的代码、测试或文档 |
| Propagated surface | 调用方、适配器、Javadoc、ADR、计划、验收等派生面 |
| Proof | 能直接支撑整改声明的测试、查询、搜索或评审证据 |
| Exception | TDD/兼容/范围例外及其事前裁决 |
| Status | OPEN、ANALYZED、IMPLEMENTED、VERIFIED、CLOSED、DEFERRED 或 REJECTED |

## Change Classification and Routing

每个 finding 在实施前必须分类，分类决定强制检查面。

### Implementation Change

局部算法、分支、参数传递或错误处理修复。至少检查生产调用路径、失败路径和针对性测试。

### Contract/API/SPI Change

签名、类型参数、返回值、异常语义、职责或兼容性改变。必须扩展检查到调用方、实现方、适配器、Javadoc、弃用策略和兼容回归。

### Architecture Change

新增或替换 SPI、拆分/合并职责、引入并存抽象、改变事务边界或模块依赖。必须在实施前取得裁决，并反向闭合 ADR、执行计划、架构表格、package-info、acceptance 和兼容口径。

以下信号默认升级为架构变化，除非有证据证明只是既有设计的机械实现：

- 新增独立 port/SPI；
- 旧接口 `@Deprecated`；
- “替换”“互补”“过渡期并存”等关系发生变化；
- 一个职责从 A 移到 B；
- 事务、幂等、checkpoint 或 broker ack 边界变化。

### Test-Evidence Change

整改声明涉及真实写入、事务回滚、消息重投、调用顺序或适配器元数据时，测试必须观察同一层级的事实。mock 被调用只能证明交互，不能证明数据库行曾写入并被回滚。

### Process Change

缺少 RED、偏离计划顺序、无法运行既定 gate 等情况必须在继续生产实现前登记并取得例外。事后补记可以恢复可追溯性，但不能伪装成事前 TDD 证据。

## Workflow

### 1. Freeze Findings

逐条复制原始 finding，拆分复合问题，建立稳定 ID。记录评审基线、整改范围和待验证 commits。

### 2. Analyze Before Editing

为每条 finding 填写根因、要求的不变量和 change class。发现架构变化或缺少必要裁决时暂停实施并请求决定。

### 3. Define Proof Before Fix

先写出“什么证据足以关闭该 finding”。行为缺陷优先建立 RED 或 characterization；如果不能 RED，先登记和批准例外。

证据设计必须回答：

- 删除关键修复后，该测试是否会失败？
- 测试是否经过生产入口和生产适配器？
- 断言是否观察到整改声明中的真实副作用？
- 失败路径是否证明没有静默跳过、fallback 或部分提交？

### 4. Implement One Finding at a Time

按 finding 修改并即时更新账本。一个改动解决多个 finding 时仍分别记录证据，不能合并状态。

### 5. Propagation Sweep

对新旧符号和职责措辞执行全仓扫描，至少覆盖：

- 接口名、方法名、旧类型参数和废弃类型；
- “替换/互补/并存”、SPI 数量、事务职责等自然语言口径；
- ADR、执行计划、架构表、Javadoc、package-info 和 acceptance；
- 所有首投、重投、恢复、fallback 和兼容路径。

搜索没有命中不是充分证据；必须解释权威来源与派生文档是否一致。

### 6. Adversarial Verification

针对每个整改声明主动寻找反例：未命中的 handler、缺失 position、第三次写入未发生、异常被吞、旧接口仍被异步路径使用、只有 happy path 附加元数据等。

### 7. Two-Axis Re-review

- Standards：ADR、计划、兼容、模块边界、TDD 和 acceptance 是否一致。
- Spec：生产行为、失败语义、数据真实性和测试证据是否满足原始 finding。

任一轴未通过，finding 不得标记为 `CLOSED`。

### 8. Report Exact Status

最终输出逐条 closure report，区分：

- `CLOSED`：所有要求和证据闭合；
- `VERIFIED WITH APPROVED EXCEPTION`：行为闭合且例外已获批准；
- `PARTIALLY CLOSED`：直接缺陷修复，但传播面或证据未闭合；
- `DEFERRED/REJECTED`：明确列出未完成原因。

禁止仅依据 commit 存在、测试全绿或作者声明输出“全部修复”。

## Orion Integration

实际被加载的用户级 `~/.claude/skills/orion-refactor-workflow/SKILL.md` 增加明确调用规则：处理 review feedback、follow-up 或复审整改 commits 时，先调用 `review-followup-closure` 建立账本；完成其闭环门禁后，再执行 Orion 的 Standards/Spec 双轴评审和 acceptance 续记。

仓库内 `.claude/skills/orion-refactor-workflow/SKILL.md` 索引同步记录同一编排规则，确保规则可随仓库审阅和迁移。权威运行时 workflow 与版本化索引都必须更新；不能只改索引后宣称调用链已闭合。

两者职责边界为：

- `review-followup-closure`：逐条 finding 的整改闭环协议；
- `orion-refactor-workflow`：Orion 的计划层级、测试分层、架构红线、验收和提交规范。

## Completion Gates

一次整改只有同时满足以下条件才算完成：

1. 原始 finding 的行为或文档缺陷已消除；
2. 新决策没有引入未裁决的契约或架构分叉；
3. 权威规格与所有相关派生说明口径一致；
4. 测试证据直接证明整改声明，不扩大解释 mock 或间接信号；
5. TDD、兼容或范围例外已在要求的时间点获批并留痕；
6. 全仓传播扫描没有未解释的旧引用或遗漏路径；
7. 针对性测试、相关回归和 Standards/Spec 双轴复审通过；
8. 闭环账本逐条给出状态，未闭合项没有被隐藏在汇总措辞中。

## Verification

- 使用 skill validator 校验 frontmatter、名称和目录结构。
- 校验 `agents/openai.yaml` 与 SKILL.md 的名称、描述和默认提示一致。
- 检查 skill description 覆盖“处理 review 意见”和“复审整改”两类触发意图。
- 检查正文包含架构升级、证据同构、传播扫描、双轴复审和精确状态五项硬约束。
- 检查 Orion workflow 明确要求 follow-up 阶段调用本 skill。
- 用 C3a 的三轮整改作为纸面演练：新增 `ProjectionCheckpointStore` 应被识别为架构变化；boolean callback 不得支撑真实三写回滚；ADR 局部回写后必须继续扫描表格、计划、Javadoc 和 acceptance。
- 用无当前会话历史的独立代理执行一次 forward-test，只提供 skill、原始 review findings 和整改 commit 范围，不提供预期结论；检查其是否自行建立账本、识别架构暂停点、校准测试证据并完成传播扫描。
