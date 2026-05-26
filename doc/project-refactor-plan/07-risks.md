# 07 · 风险与对策

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`05-roadmap.md`](./05-roadmap.md) · [`06-issue-mapping.md`](./06-issue-mapping.md)

本文档汇总 2.0 重构的主要风险与对策。每条风险都标注**触发条件**与**缓解动作**，以便评审与回顾。

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| 模块大幅切分破坏当前业务依赖 | 升级成本高 | 旧 starter 保留为别名 + Maven `relocation` 提示；提供升级脚本 |
| `stream_id`/`sequence_no` 仅落库未消费 | 字段闲置看起来浪费；写入仍有实际代价 | 文档明确为 2.1+ 启用预留位（**低侵入而非零成本**）；2.0 落地范围明确：①生成规则——`stream_id = commandId`（命令存在时）或 `event_id`（无命令上下文），`sequence_no` 从 0 起单调递增；②历史数据回填——`UPDATE outbox_event SET stream_id = event_id, sequence_no = 0 WHERE stream_id IS NULL`；③列允许 NULL，避免老应用写入失败；④`idx_outbox_stream` 在数据回填后再加；⑤集成测试断言字段写入正确；2.1+ 启用 stream 化时无需再做数据迁移 |
| 基础 API 保持同步签名，部分用户希望响应式 | 业务方需要自行包装 `CompletableFuture` | 在文档中给出"同步 + `CompletableFuture.supplyAsync`"模板；2.1+ 提供官方 `orion-reactive-*` 模块 |
| 评审决议把 compiler/NamedAggregate/Kafka 推到 2.1+ 后被业务方频繁要求 | 范围蔓延回流 | [`../project-refactor-plan.md`](../project-refactor-plan.md) §1.1 明确"不做什么"清单；每次评估请求时检查是否真的有 ≥2 个业务接入点 |
| 测试支撑提前到 P0 可能拖慢可靠性修复 | 短期内修复进度变慢 | P0 只交付"骨架 + 关键场景"（发布失败、锁失效、并发抢占），完整覆盖在 P2 |
| `Filter` 改为同步签名后异步处理能力下降 | 高并发命令场景吞吐 | Filter 内部可用线程池实现异步（`CompletableFuture.runAsync`）；端到端响应式由 2.1+ `orion-reactive-*` 提供 |
| `Kafka` 等新适配引入 partition/语义差异 | exactly-once 失败 | SPI 规定 `Acknowledgement` 语义，实现层各自满足；提供 `ConsumerSemantics` 文档约束（2.1+ 引入时落地） |
