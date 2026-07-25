# 2.1-C4 设计：一致性两正交轴 + 读侧 QueryHandler 打通

> 状态：用户批准方案 A（2026-07-25）  
> 依赖：C2 ✅ + C3b ✅  
> 计划：`09-execution-plan-2.1-cqrs.md` §3 C4 · ADR-0006 §2.6 / §2.8 / §2.9

## 1. 目标

验证并固化：

1. **同事务强一致**（`LOCAL` + `IN_TRANSACTION`）：命令提交后立刻经 `IMediator` + `QueryHandler` 读到读模型（无滞后）。
2. **AFTER_COMMIT 最终一致**（`LOCAL` + `AFTER_COMMIT`）：命令提交后投影再跑；投影失败**不**回滚已提交写模型；成功后经同一 QueryHandler 读回。
3. **无 `ProjectionConsistency` enum**（代码契约断言）。
4. **读侧不引新抽象**（`Query` / `QueryHandler` / `IMediator`，不建 ProjectionRepository）。
5. **前向兼容锚点**：Javadoc 标明 ADR-0002 路径 B delivery 元数据 + 反向耦合风险。

## 2. 方案 A（批准）

| 做 | 不做 |
| --- | --- |
| 同步通道两条 IT（成功读回 + AFTER_COMMIT 失败写模型存活） | 新 SPI / ProjectionConsistency |
| 契约测试：classpath 无 ProjectionConsistency；两 phase 枚举存在 | 异步全量 Fidelity（C6b） |
| 补齐前向兼容 Javadoc（若缺） | Redis/Kafka 新容器套件 |
| 验收 + 索引 | starter 封装（C5） |

C2 已有：`ProjectionDispatchPhase`、`InTransactionProjectionDispatcher`、`DomainProjectionRegistrar` phase 路由、`ProjectionRollbackIT`（失败回滚）。  
C4 补齐：**成功路径 + QueryHandler 读侧 + AFTER_COMMIT 行为差**。

## 3. 测试设计

### 3.1 `ConsistencyQueryHandlerIT`（MySQL TC）

| 用例 | 路径 | 断言 |
| --- | --- | --- |
| `inTransaction_success_queryHandlerSeesReadModel` | register IN_TRANSACTION → 命令提交 → `mediator.send(FindReadModelQuery)` | 立即返回 eventId；读模型 count=1；写模型 count=1 |
| `afterCommit_success_queryHandlerSeesReadModel` | register AFTER_COMMIT → 命令提交 → Awaitility → QueryHandler | 写模型先提交；投影后读回 |
| `afterCommit_projectionFails_writeModelSurvives` | AFTER_COMMIT 投影抛错 | 写模型 count=1；读模型 count=0（失败不回滚写模型） |

**AFTER_COMMIT 装配（IT 内等价生产时机）**：

- `DomainEventBatchPublisher` 在事务内 `publishEvent(DomainEventTransactionCommittedEvent)`（跳过 Outbox claim，聚焦派发时机）。
- `@TransactionalEventListener` + `REQUIRES_NEW` 监听器调用 `EventHandlerInvoker.handle`（镜像 EventPublisherListener → bus → invoker 的 AFTER_COMMIT 时机；Outbox 状态机归既有 P0 IT）。

### 3.2 `C4ConsistencyContractTest`

- `ProjectionConsistency` 类型不存在（Class.forName 失败）。
- `ProjectionDispatchPhase` 含 `IN_TRANSACTION`、`AFTER_COMMIT` 恰好两值。
- 可选：扫描 projection-core 源不出现 `enum ProjectionConsistency`。

## 4. 文档 / 锚点

- `ProjectionDispatchPhase` / `package-info` / `InTransactionProjectionDispatcher`：确认 ADR-0002 路径 B + 反向耦合已写；缺则补。
- acceptance `2.1-c4-consistency-queryhandler.md` + README 索引。

## 5. 验收映射

| 计划验收 | 证据 |
| --- | --- |
| ① 同事务强一致 + QueryHandler | IT #1 |
| ② AFTER_COMMIT 最终一致 + 失败不回滚写模型 | IT #2/#3 |
| ③ 无单一 consistency enum | ContractTest |
| ④ Mediator+QueryHandler 无新查询抽象 | IT 仅经 IMediator.send |
| ⑤ 前向兼容锚点 | Javadoc 核对 |

## 6. 非目标

5x flaky、异步 Fidelity 六场景、starter 形态 → C5/C6a/C6b。
