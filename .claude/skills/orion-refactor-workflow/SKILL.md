---
name: orion-refactor-workflow
description: 索引指向 ~/.claude/skills/orion-refactor-workflow/SKILL.md，便于在 Orion 项目内直接发现。Orion 重构开发流程：计划分章、P0/P1 任务粒度、双层测试、acceptance 验收记录、review followup 续记。
metadata:
  type: reference
---

# Orion 重构开发流程（项目内索引）

完整流程定义在用户级 skill：`~/.claude/skills/orion-refactor-workflow/SKILL.md`。

当本仓库内任务匹配以下任一信号时调用：
- P0/P1 任务编号
- 重构 / 可靠性 / Outbox / Redis Stream / Testcontainers IT 关键字
- 写验收文档、补 followup、处理 review 反馈

调用方式：在 Claude Code 内 `/orion-refactor-workflow`。

## Review 整改编排

处理 review feedback、follow-up 或复审整改 commits 时，必须先调用 `review-followup-closure`，建立逐条 finding 闭环账本并完成其门禁；随后再按完整 Orion workflow 执行 Standards/Spec 双轴复审和 acceptance 续记。

首次评审仍由 `code-review` 承担；`review-followup-closure` 不替代首次 finding 发现。
