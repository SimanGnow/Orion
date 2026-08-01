# 2.3-U0 · 统一事件模型与单一事件总线 ADR / 执行计划验收

> 状态：**✅ 已验收**
> 日期：2026-07-31
> 分支：`refactor/2x-u0-unified-event-bus-adr-plan`
> 主提交：`6e538fc`
> 性质：纯文档；未启动 U1，未修改生产源码、测试源码、POM 或 Flyway SQL。

---

## 1. 交付结果

- [ADR-0008](../../adr/0008-unified-event-model-and-bus.md) 已 Accepted，并完整承载 §9 a～k owner 裁决。
- [ADR-0002](../../adr/0002-unified-event-bus-design.md) 已标
  `Superseded by ADR-0008`，保留历史设计而不整体转 Accepted。
- [2.3 U 线执行计划](../../09-execution-plan-2.x-unified-bus.md) 已按
  `U0→U1→U3→U4→U2→U5→U6→U7` 拆成 8 个 1～3 天任务；每项都有范围、影响文件、验收、依赖、参考。
- [2.3 升级指南](../../migration/2.3-unified-event-bus-upgrade.md) 已冻结
  expand-contract、drain-or-backfill、U2 preflight、roll-forward only、broker 切换和公共 SPI 破坏口径。
- [立项规格 r5](../../../../docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md)
  已从“待批准/待裁决”转为批准基线，并删除 r4 的 Integration 保留方案。

终态契约：

1. 业务事件只保留 `DomainEvent`；跨服务发布一律显式 `@Published`。
2. `EventBus.publish(E)` 只提供活动事务内 per-channel Outbox 语义；无事务 fail-fast。
3. 有 DISTRIBUTED/LOCAL_FIRST 声明但无 broker 时启动 fail-fast。
4. `@Published(≠LOCAL)` 事件类自身是 wire contract；兄弟服务禁止依赖 application API/Command。
5. LOCAL_FIRST 无跨通道顺序屏障；严格顺序另立 `LOCAL_THEN_DISTRIBUTED` ADR。
6. `ReceivedEventEnvelope<T extends DomainEvent>` 继承 `EventData<T>`；
   `ReceivedEventRepository.save(...)` 改中性 `EventData<? extends DomainEvent>` 边界。
7. U5 删除 IntegrationEvent、IntegrationEventData 及全部 Integration 专属消费/总线契约，不留 shim。

---

## 2. 传播拓扑

| 权威/派生层 | 文件 | 闭环结果 |
| --- | --- | --- |
| 决策权威 | ADR-0008 | a～k、2.3 版本、可靠性、兼容与开闸规则唯一化 |
| 被替代设计 | ADR-0002 | 状态终态化为 Superseded |
| 历史 ADR | ADR-0001、0003～0007 | 保留历史正文，增加 ADR-0008 successor/override 说明 |
| 可执行分解 | 09-2.3-U | 五段式 U0～U7，固定能力先行/激活断后 |
| 运维迁移 | migration/2.3 | expand、drain/backfill、contract、部署与回滚 |
| 架构派生 | 02/03/05/08/10 | 当前 2.3 目标、路线图、未来边界和事件模型结论同步 |
| 总纲导航 | project-refactor-plan.md | 增加 09-2.3-U 与 2.3 里程碑 |
| 旧升级指南 | migration/2.0-ga-upgrade.md | 明确只覆盖 1.x→2.0，链接 2.3 successor |

---

## 3. 独立计划审阅闭环

按 `writing-plans` 审阅门执行只读独立复核。初审结果：无 P0，2 项 P1、3 项 P2。

| 发现 | 级别 | 处置 | 复核 |
| --- | --- | --- | --- |
| SPI 示例使用 `EventData<?>`，仍可接收非 DomainEvent | P1 | planner/publish 上界收紧为 `EventData<? extends DomainEvent>` | CLOSED |
| `orion.event.local.durable=false` 产生非持久第二可靠性等级 | P1 | 从 U6 交付项删除，并明确本窗口不引入 LOCAL 非持久旁路 | CLOSED |
| U1/U3 对 planner 与状态机键归属不一致 | P2 | U1 只建快照列与纯 Java 端口骨架；U3 实现 planner；U2 才切状态机键/唯一约束 | CLOSED |
| envelope 与 repository 入参关系未写死 | P2 | 明确 `ReceivedEventEnvelope<T> extends EventData<T>` | CLOSED |
| drain 允许模糊“确定终态” | P2 | 收紧为 drain 至 SUCCEED；其余 INIT/PROCESSING/FAILED 全部 backfill | CLOSED |

独立 follow-up 复核结果：`CLOSED`。

---

## 4. 验证证据

| 检查 | 结果 |
| --- | --- |
| `git diff --check`（主提交前） | 通过 |
| 18 份变更 Markdown 相对链接存在性检查 | `MARKDOWN_LINKS_OK files=18` |
| owner 决策/旧待定词定向扫描 | 当前执行层无待批准、待裁决、repository 文本不动或 Integration 放宽方案残留 |
| 计划结构扫描 | 8 个 U 任务均含五段；任务时长均为 1～3 天 |
| 独立计划初审 + follow-up | 无 P0；2 P1 + 3 P2 全部 CLOSED |
| 暂存范围 | 仅 18 份 U0 文档；未纳入 `.gitignore`、`.agents/`、设计导出物等既有工作区内容 |

U0 是文档与裁决任务，因此没有运行 Maven 测试；生产与测试代码均未改变。U1 的数据库/代码测试门已写入执行计划，
不得用本次文档验收替代。

---

## 5. 下一门

U1 仍未启动。只有从 `6e538fc` 及本验收记录形成的 U0 基线继续，才可创建
`refactor/2x-u1-*` 分支并执行 Outbox snapshot expand；U1 不得提前激活 DISTRIBUTED 或 LOCAL_FIRST。
