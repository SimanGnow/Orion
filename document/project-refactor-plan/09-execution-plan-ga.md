# 09-GA · 实施计划（2.0-GA 收尾 · 双总线对外发布）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md) · 同级：[`09-execution-plan.md`](./09-execution-plan.md)（P0/P1）· [`09-execution-plan-p2.md`](./09-execution-plan-p2.md)（P2）· [`09-execution-plan-p3.md`](./09-execution-plan-p3.md)（P3 窗口期 additive）· [`09-execution-plan-p3-1a.md`](./09-execution-plan-p3-1a.md)（受控类型合并）
> 驱动文档：[`05-roadmap.md`](./05-roadmap.md) §1（P3 GA 收尾交付物）+ §2（验证标准）· [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3「P3 2.0 GA 收尾」
> 上游裁决：[`adr/0001-event-bus-topology.md`](./adr/0001-event-bus-topology.md)（双总线边界冻结）· [`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md)（总线合并 = 非 2.0 交付，维持 Proposed + §5 门禁）
>
> **状态：草案 v3（已纳入 2026-06-29 计划评审 round 1-2 修订）。** 本文是 09 的 **2.0-GA 收尾**续篇，承接 [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3「P3 2.0 GA 收尾（~3 周）」与 [`05-roadmap.md`](./05-roadmap.md) §1「P3（GA 收尾）：发布 2.0-GA」。**导航挂接待批准后落地**（避免草案阶段悬挂指针）——批准后：① [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3「P3 2.0 GA 收尾」条目补「已细化 → 本文件」指针（保留原条目不动）；② [`../project-refactor-plan.md`](../project-refactor-plan.md) §1 导航补 `09-GA` 行；③ [`05-roadmap.md`](./05-roadmap.md) §1 GA 阶段交付物补本文件链接（§1 已回写「含 P3-1a / 单总线不并入」口径）。
>
> **版本归属（承上游裁决）**：本期交付 **2.0-GA（双总线）**——P0/P1/P2 可靠性闭环 + 模块切分 + 事件元数据，叠加 P3 窗口期 additive（topic 收口 / `@Published` + headers / 契约校验）与 P3-1a 受控类型合并（`IntegrationEvent extends DomainEvent`，API 面层级统一），**形态已功能完整、可对外发布**。**总线合并主线（单总线 + per-channel Outbox + LocalFirst，ADR-0002 §4 阶段三/四）不并入 2.0-GA**，维持 ADR-0002 §5 门禁、列门禁后里程碑（[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.2），为 **2.x 后置主线**；APT / Kafka / NamedAggregate / Reactor 等为 **2.1+ 触发式演进**（[`08-future-evolution.md`](./08-future-evolution.md)）。
>
> **本期范围的关键判断**：[`05-roadmap.md`](./05-roadmap.md) §1 GA 收尾原列三件——`p31` 示例工程拆分、`p32` ArchUnit/enforcer 强制依赖方向、`p33` 性能基线 + 文档。其中 **`p31` 已由 [P1-8](./acceptance/p1-8-split-example.md) 提前交付**（example 拆 domain/application/api/bootstrap）、**`p32` 已由 [P1-1](./acceptance/p1-1-archunit-baseline.md) + [P1-9](./acceptance/p1-9-boundary-hardening.md) 提前交付**（ArchUnit 基线 + 边界守卫强化 + 全 6 新模块 enforcer 规则）。故 GA 收尾**不重复**这两项，**真正剩余工程量集中在**：① 存量红测清零（GA 兼容门禁前置）；② 性能基线 harness（兑现 [P0-9](./acceptance/p0-9-fault-injection-it-suite.md) §已知遗留 1，是 GA 唯一硬骨头）；③ 迁移指南 / 配置参考 / Lint 排查文档（多为既有 acceptance 素材整合）。
>
> **v2 修订**（相对 v1，来自 2026-06-29 计划评审 round 1）：
> - **[P1] 2.0-GA 范围口径统一（P3-1a 并入、P3-3/4 不并入）**：v1 §7 决策 1 称「2.0-GA 含 P3-1a」，但与 [ADR-0004](./adr/0004-event-type-hierarchy-merge.md) §1.1「本步骤不并入 2.0-GA」字面冲突，且 §4「0 类型层级变更」易被误读为「GA 排除 P3-1a」。**裁决统一**：**2.0-GA 包含 P3-1a 类型合并**（已落地链上、纯 API 层级、不动双总线发布模型，排除它意味着从 P3-1a 前的旧基线发版、反而浪费）；**仅单总线合并 P3-3/P3-4 不并入**。「0 类型层级变更」收紧表述为「**GA 收尾期内 0 新增类型层级变更**」（P3-1a 在 GA 收尾之前已落地）。同步回写 [ADR-0004](./adr/0004-event-type-hierarchy-merge.md) §1.1 + [`09-execution-plan-p3-1a.md`](./09-execution-plan-p3-1a.md) §头部 + [`05-roadmap.md`](./05-roadmap.md) §1。见 §7 决策 1/9。
> - **[P1] GA-0 不走删除 shim 路线**：v1 GA-0 把「删除 `core.outbox` shim」列为可选解环方案，与 §4/§5 + ADR-0004 §3「`@Deprecated` 兼容壳保留一个大版本」承诺冲突。**裁决**：GA-0 **只走非破坏性解环**——拆 `outbox.jpa → spring.event` 依赖（走抽象），**不删任何 `@Deprecated` shim**；shim 删除属 2.x 大版本统一退役（GA-2 退役清单），不在 GA。见 §7 决策 5。
> - **[P1] 性能基线区分「CI 不阻塞」与「发布不阻塞」**：v1 把 <50ms/<5s 一律定为非阻塞，弱化了 [`05-roadmap.md`](./05-roadmap.md) §2 的 GA 验证标准。**裁决分层**：benchmark harness **不进 CI 硬门禁**（机器方差，承 P0-9 / ADR-0004 §7）；但 **2.0-GA 发布门禁要求达标，或签发显式 release waiver**（差距分析 + 责任人确认）。见 §5 门禁 + §7 决策 6。
> - **[P2] 兼容 smoke 具体化为专项 fixture/IT**：v1 GA-4 仅「复用 example/IT」，覆盖不到外部 1.x 典型形态。**补**：GA-4 新增**专项兼容 fixture/IT**，覆盖 deprecated converter 装配 + 旧 starter 聚合壳 + 外部直接实现 `api.IntegrationEvent`（default 兜底）+ 历史事件 `event_type` 反序列化四类。见 GA-4 + §7 决策 10。
> - **[P2] GA-4 补 release mechanics 层**：v1 GA-4 提版本号/artifact 发布但缺工程动作。**补**：GA-4 明确 release mechanics——`refactor/p*` 链合并 main 策略、版本定版、打 tag、发布命令、失败回滚预案。见 GA-4 + §7 决策 11。
>
> **v3 修订**（相对 v2，来自 2026-06-29 计划评审 round 2）：
> - **[P1] 修正 starter-all artifactId 误写**：v2 GA-2/GA-4 写 `orion-spring-boot-starter-all`，但**该 artifact 不存在**——真实聚合壳仍是旧 artifactId `orion-spring-boot-starter`（[`orion-spring-boot-starter/pom.xml`](../../orion-spring-boot-starter/pom.xml)，description「Orion Starter All — 聚合 starter-core + jpa + redis」），P1-7 即「保留旧名、承担 starter-all 角色」（[`09-execution-plan.md`](./09-execution-plan.md) §P1-7）。**改**：全文 `orion-spring-boot-starter-all` → 「`orion-spring-boot-starter` 聚合壳（starter-all 角色）」。本期**不新增** `-all` artifact（若要新增，另立发布兼容任务）。见 §7 决策 12。
> - **[P1] GA-0 拆分 GA-0a/GA-0b，#8 不得降级绕过零红门禁**：v2 GA-0 把 #8 解环列「可降级、GA-0 不因此判失败」，与 §0 红线 + §5「全套 IT 零红」门禁冲突——会出现「GA-0 已验收但 `PackageCycleTest` 仍红」。**改**：拆 **GA-0a（修 #9，可先落地解锁 GA-1/2/3）+ GA-0b（修 #8，GA-4 发布前强制门禁）**；删除「降级不判失败」口径——GA-0b 在 `PackageCycleTest` 未绿前**不标 ✅**，非破坏性解环若真不可行则升级为**发布阻塞项**显式上报（不静默放行、不删 shim）。见 §1.1 / GA-0a / GA-0b / §5 门禁 / §7 决策 5。
> - **[P3] 状态/导航滞后修正**：v2 正文已是 v2 修订但状态仍写「草案 v1」——本轮起状态随修订轮次更新（现「草案 v3」）。顶层导航（[`../project-refactor-plan.md`](../project-refactor-plan.md) §1）+ 主执行计划（[`09-execution-plan.md`](./09-execution-plan.md) Chunk 3）的 `09-GA` 指针**维持「批准后挂接」**（草案阶段不挂悬空指针），头部已注明。

---

## 0. 触发条件确认

| 条件 | 状态 | 依据 |
| --- | --- | --- |
| P2 全部完成 | ✅ | [`acceptance/README.md`](./acceptance/README.md) P2-1~P2-11 全 ✅ |
| P3 窗口期 additive 全部完成（P3-0/1b/2a/2b） | ✅ | [`acceptance/README.md`](./acceptance/README.md) P3-0~P3-2b 全 ✅ |
| P3-1a 受控类型合并全部完成（-0/-1/-2/-3） | ✅ | [`acceptance/README.md`](./acceptance/README.md) P3-1a-0~P3-1a-3 全 ✅；[ADR-0004](./adr/0004-event-type-hierarchy-merge.md) Accepted |
| 业务工程已在预发环境跑通（GA 触发条件，09 Chunk 3） | ⏳ | **本期需确认**——GA-4 发布门禁前由业务方反馈坐实 |
| P0-9 + P2-9 故障注入/加固套件保持绿 | ✅ | [`acceptance/p0-9-fault-injection-it-suite.md`](./acceptance/p0-9-fault-injection-it-suite.md) / [`acceptance/p2-9-p2-it-hardening.md`](./acceptance/p2-9-p2-it-hardening.md) |

> **存量红线提示（GA-0 前置）**：当前全量套件存在 **2 处存量红测**（在 base 上即红、非 P3 引入，[`acceptance/README.md`](./acceptance/README.md) §跨任务通用遗留 #8/#9）——`PackageCycleTest` 包循环（#8）与 `EventUpgradeIT` 5 用例 Context 加载失败（#9）。GA 兼容门禁（05 §2「全套测试绿 + 仅切 artifactId 即可启动」）要求套件零红，故二者收口列为前置——**#9 → GA-0a（可先落地）**、**#8 → GA-0b（GA-4 发布前强制门禁，`PackageCycleTest` 未绿不发布）**。

---

## 1. 2.0-GA 收尾目标与范围

2.0-GA 收尾 = **把已功能完整的双总线形态打磨到可对外发布**，不引入任何新链路行为：

1. **套件红线清零（GA-0a + GA-0b）**：清掉两处存量红测使全量 reactor + IT 套件零红——GA 兼容门禁前置。**拆两段**：**GA-0a 修 #9（扫描污染，轻，可先落地解锁 GA-1/2/3）**；**GA-0b 修 #8（包循环，非破坏性解环，GA-4 发布前强制门禁）**——`PackageCycleTest` 未绿前 GA-0b 不标 ✅、不放行发布。
2. **性能基线 harness（GA-1）**：建立 `命令发起 → AFTER_COMMIT < 50ms` 与 `Outbox 补偿 1 万条 < 5s（H2）` 的权威基准设施（05 §2 性能基线、P0-9 §已知遗留 1 延后项），产出基线数值，作为后续回归对照。
3. **迁移指南（GA-2）**：1.x → 2.0-GA 升级路径——starter artifactId 切换、Outbox 数据迁移脚本（聚合既有 `V2_0_0_050~053`）、`@Deprecated` 兼容壳退役清单、事件类型合并（P3-1a）外部实现者迁移说明聚合。
4. **配置参考 + Lint 排查（GA-3）**：`orion.*` 配置项全表 + 默认值 + 作用模块；启动校验器（`PublishedEventContractValidator`）/ 契约校验 / enforcer / ArchUnit 常见报错排查手册。
5. **文档齐全度核验 + 对外发布（GA-4）**：对照 05 §2「文档」与「兼容性」两行逐项核验，兼容性冒烟（业务仅切 starter artifactId 即启动 + 事件历史按 `event_type` 反序列化），发布 2.0-GA。

### 1.1 任务编号 ↔ 05 §2 验证标准 / Chunk 3 交付物映射

| 本文任务 | 对应交付物 / 验证标准 | 性质 | 归属 |
| --- | --- | --- | --- |
| **GA-0a** 修 #9 扫描污染（可先落地） | 05 §2「全套测试绿」前置 | 修复 | 本期 |
| **GA-0b** 修 #8 包循环（非破坏性解环，**GA-4 发布前强制门禁**） | 05 §2「全套测试绿」发布门禁 | 收口 | 本期 |
| **GA-1** 性能基线 harness | 05 §2「性能基线」；P0-9 §遗留 1 | 测试设施 + 基线数值 | 本期 |
| **GA-2** 迁移指南 | Chunk 3「迁移指南」；05 §2「兼容性」 | 文档 | 本期 |
| **GA-3** 配置参考 + Lint 排查 | Chunk 3「配置参考 / Lint 报错排查」 | 文档 | 本期 |
| **GA-4** 文档齐全度核验 + 发布 2.0-GA | Chunk 3「对外发布 2.0-GA」；05 §2「文档」 | 核验 + 发布 | 本期 |
| ~~示例工程拆分~~（roadmap `p31`） | — | — | **已由 P1-8 交付** |
| ~~ArchUnit / enforcer 强制依赖方向~~（roadmap `p32`） | — | — | **已由 P1-1 / P1-9 交付** |
| ~~总线合并 P3-3 / P3-4~~ | ADR-0002 §4 阶段三/四 | 破坏 | **门禁后里程碑（09-P3 §7.2）** |

---

## 2. 任务清单（GA 本期落地任务 6 个 = GA-0a / GA-0b / GA-1 / -2 / -3 / -4 · 范围 / 影响文件 / 验收标准 / 依赖 / 引用，1-3 天粒度）

> 分支 `refactor/ga-{编号}-{kebab}`，验收文档 `acceptance/ga-{编号}-{kebab}.md`，落 commit 即写验收。基线 = `refactor/p3-1a-type-hierarchy-merge` 分支 tip（`refactor/p*` 链式累加、不并 main）。

### GA-0a 修 #9 `EventUpgradeIT` 扫描污染（轻，可先落地）

- **范围**：清掉 [`acceptance/README.md`](./acceptance/README.md) §跨任务通用遗留 #9。**#9 `EventUpgradeIT` 扫描污染**：`EventUpgradeIT` 的 `orion.event.scan-packages=com.orion.it.event` 扫进了 `MetadataResolverTest` 的合成 fixture（`DistributedNoTopicEvent` 等带 `@Published(DISTRIBUTED)` 但缺 topic/`@RegisteredEvent`），触发 `PublishedEventContractValidator` 启动 fail-fast（7 项违例，5 用例 Context 加载失败）。**处置（择一，优先前者）**：把合成 fixture 迁出扫描包（如 `com.orion.it.event.fixture.metadata`），或给 `EventUpgradeIT` 收窄 `scan-packages=com.orion.it.event.upgrade` 隔离扫描范围。**红线**：纯测试 fixture/配置隔离，**不改产品码、不改 Validator 行为**。
- **影响文件**：`orion-integration-test`（`MetadataResolverTest` fixture 迁包 或 `EventUpgradeIT` scan-packages 收窄）；`acceptance/README.md`（§跨任务通用遗留 #9 标注 ✅ 已清理 + 索引行）。
- **验收标准**：①`EventUpgradeIT` 5 用例 Context 正常加载、全绿；②`MetadataResolverTest` 合成 fixture 不再污染其他 IT 的扫描范围（隔离验证）；③产品码 / Validator 行为不变；④P0-9 + P2-9 套件维持绿。
- **依赖**：P3-1a 全部 ✅（已满足）。
- **引用**：[`acceptance/README.md`](./acceptance/README.md) §跨任务通用遗留 #9；05 §2（全套测试绿）。

### GA-0b 修 #8 `PackageCycleTest` 包循环（非破坏性解环 · **GA-4 发布前强制门禁**）

- **范围**：清掉 [`acceptance/README.md`](./acceptance/README.md) §跨任务通用遗留 #8，使 `PackageCycleTest` 绿。**#8 `PackageCycleTest` 包循环** `core→outbox→spring→core`：`core.outbox.DefaultWorkerIdGenerator` 依赖 `outbox.core.port` + `outbox.jpa.DomainEventBatchProcessor` 依赖 `spring.event` + `spring.event` 依赖 `core.event` 成环。**处置（只走非破坏性解环，评审 round1）**：**拆 `outbox.jpa.DomainEventBatchProcessor → spring.event` 这条依赖**——把它依赖的 `spring.event` 类型抽象到 `orion-event-core` / `orion-outbox-core` 端口、令 `outbox.jpa` 改依赖抽象，断开 `outbox→spring` 边即解环。**明确不走删除 `core.outbox` shim 路线**——`core.outbox` 是 `@Deprecated` 兼容壳，§4/§5 + [ADR-0004 §3](./adr/0004-event-type-hierarchy-merge.md) 承诺「兼容壳保留一个大版本」，**删除它属破坏性改动、不在 GA 收尾**（shim 统一退役归 2.x 大版本，登记在 GA-2 退役清单）。**门禁定性（评审 round2）= GA-4 发布前强制门禁，不可降级绕过**：`PackageCycleTest` 未绿前 GA-0b **不标 ✅**、不放行 GA-4 发布（与 §5「全套 IT 零红」一致）。**若非破坏性解环被证明不可行**（抽象切口过大且无非破坏方案）——**不静默降级、不删 shim**，而是**升级为发布阻塞项显式上报**（连同备选方案：要么找到更小非破坏切口、要么把删 shim 作为单独 GA breaking change 立项并更新迁移指南 + 兼容验收）由人裁决，**绝不**以「GA-0 已验收但 `PackageCycleTest` 仍红」蒙混。**红线**：仅消除存量循环，**不改任何运行期行为、不删任何 `@Deprecated` shim**——`WorkerIdGenerator` / `DomainEventBatchProcessor` 双产物逻辑 / 发布模型 / 兼容壳全不动。
- **影响文件**：`orion-outbox-core` / `orion-event-core`（`DomainEventBatchProcessor` 依赖的 `spring.event` 类型抽象为端口）+ `orion-outbox-jpa`（改依赖抽象、断 `outbox→spring` 边）——**不动 `core.outbox` shim**，具体落点实施时按依赖图最小切口定；`acceptance/README.md`（§跨任务通用遗留 #8 标注 ✅ 已清理 + 索引行）。
- **验收标准**：①`PackageCycleTest` 绿、`core↔outbox↔spring` 无包循环（经非破坏性解环）；②全量 `mvn -DskipTests install` + 全套 IT **零红**；③`WorkerIdGenerator` / `DomainEventBatchProcessor` / 发布模型行为不变（既有 IT 回归）；④**无任何 `@Deprecated` shim 被删除**（兼容承诺不破，§4/§5）；⑤P1-1/P1-9 ArchUnit + enforcer 不被破坏（解环新增的端口抽象须过边界规则）；⑥P0-9 + P2-9 套件维持绿；⑦**`PackageCycleTest` 未绿则本任务不得标 ✅**（发布门禁，评审 round2）——解环不可行时按「发布阻塞项上报」处理、不降级。
- **依赖**：P3-1a 全部 ✅（已满足）。与 GA-0a 无依赖、可并行；是 GA-4 的发布前置。
- **引用**：[`acceptance/README.md`](./acceptance/README.md) §跨任务通用遗留 #7/#8；05 §2（全套测试绿）。

### GA-1 性能基线 harness（AFTER_COMMIT < 50ms + Outbox 补偿 1 万条 < 5s）

- **范围**：建立 [`05-roadmap.md`](./05-roadmap.md) §2 性能基线的**权威基准设施**，兑现 [P0-9 §已知遗留 1](./acceptance/p0-9-fault-injection-it-suite.md) 与 [P3-1a-3 验收④](./acceptance/p3-1a-3-converter-deprecation.md) 一直延后的项。两条基线：① **`命令发起 → AFTER_COMMIT < 50ms`**——需完整 `CommandBus` 管道上下文（`orion-spring` + starter，P1-7 拆分后已具备），度量同步命令到事务提交后 AFTER_COMMIT 触发的时延；② **`Outbox 补偿 1 万条 < 5s（H2）`**——批量补偿吞吐基准。**设施定位（关键）**：基准 harness **独立于 CI 回归套件**（P0-9 已裁决「H2 性能基线不适合放入 CI 回归套件」——基准受运行机器影响大、不作硬性绿线），以**可手动/定期运行的独立 benchmark 模块或 profile**承载（如 JMH 或带预热的独立 IT profile，实施时定），产出**基线数值 + 运行方式说明**归档。**门禁分层（评审 round1）**：区分两层——**① CI 不阻塞**：harness 独立于 CI 回归套件，50ms/5s **不作 CI 硬绿线**（机器方差，承 P0-9 / [ADR-0004 §7](./adr/0004-event-type-hierarchy-merge.md)）；**② 发布阻塞**：2.0-GA **发布门禁要求基线达标**（05 §2 验证标准），未达标须**签发显式 release waiver**——差距分析 + 责任人确认 + 后续优化项登记，归档于 GA-4，无 waiver 不发布。即 benchmark 进发布门禁、不进 CI 门禁。
- **影响文件**：`orion-integration-test`（或新建独立 benchmark profile/模块——实施时按「不污染 CI 回归套件」原则定落点）；`acceptance/ga-1-performance-baseline.md`（基线数值 + harness 运行方式 + 度量口径）；如需 BOM 管理 JMH 依赖则补 `orion-bom`（测试设施依赖、非 starter 依赖）。
- **验收标准**：①AFTER_COMMIT 时延 harness 可运行并产出数值，命令发起→AFTER_COMMIT 度量口径明确（含是否含预热）；②Outbox 补偿 1 万条 harness 可运行并产出 H2 耗时数值；③基线数值 + 运行方式归档于验收文档；④harness **不并入 CI 回归套件**、不引入 flaky、不作 P0-9/P2-9 套件硬绿线（CI 不阻塞，设施隔离验证）；⑤基线数值满足 05 §2 目标（<50ms / <5s）则记录达标；**未达标须签发 release waiver**（实际值 + 差距分析 + 责任人 + 后续优化登记）方可进入 GA-4 发布——发布门禁阻塞、无 waiver 不发布（评审 round1）。
- **依赖**：GA-0a（#9 清除后 IT 套件可干净运行，度量不受残留失败干扰；不依赖 GA-0b——包循环不影响运行期度量）。
- **引用**：05 §2（性能基线）；[P0-9 §已知遗留 1](./acceptance/p0-9-fault-injection-it-suite.md)；[P3-1a-3 验收④](./acceptance/p3-1a-3-converter-deprecation.md)（非阻塞口径）。

### GA-2 迁移指南（1.x → 2.0-GA）

- **范围**：产出面向业务方的 **1.x → 2.0-GA 升级指南**，聚合既有素材为单一权威文档。覆盖：① **starter artifactId 切换**——`orion-spring-boot-starter` 聚合壳（**starter-all 角色**，旧 artifactId 保留、等价 1.x 全家桶，[P1-7](./acceptance/p1-7-split-starter.md)；**注：无 `-all` 后缀 artifact**）vs 拆分后 `starter-core/jpa/redis`，业务「仅切 artifactId 即启动」路径；② **Outbox 数据迁移**——既有 `V2_0_0_050~053` 增量 ALTER 脚本（[P2-4](./acceptance/p2-4-event-type-registry-flyway.md) 引入 Flyway，范围 = 既有库升级 Option 1）+ Flyway baseline 默认值（`baseline-on-migrate` / `baseline-version=2.0.0.040`）+ `spring.flyway.enabled` 开关口径；③ **`@Deprecated` 兼容壳退役清单**——`orion-redis` 转发壳、`orion-core.event.data` 别名、`core.outbox` shim（[跨任务遗留 #7/#8](./acceptance/README.md)，GA-0b 不删、留 2.x 退役）、`IntegrationEventConverter`/`Manager`（[P3-1a-3](./acceptance/p3-1a-3-converter-deprecation.md)）、`generateTopic()`/`getTopic()` legacy 路径（[P3-1b](./acceptance/p3-1b-topic-resolver-publish-path.md)）——标注「保留一个大版本、2.x 删除」；④ **事件类型合并迁移说明**——P3-1a-3 已产出的「外部直接实现 `api.IntegrationEvent` 者」编译破坏 + `default getArId/getVersion` 缓解 + null 语义，纳入或链接。**红线**：本任务是**素材整合**，不引入新迁移脚本（本期 0 DB 迁移）、不改兼容期裁决。
- **影响文件**：`doc/`（新建迁移指南，落点对齐既有文档体例——建议 `doc/project-refactor-plan/migration/2.0-ga-upgrade.md` 或并入 05/独立 `doc/migration-guide.md`，实施时定）；`acceptance/ga-2-migration-guide.md`（验收 + 指南索引）；如复用 P3-1a-3 已产出迁移说明则链接而非重写。
- **验收标准**：①starter artifactId 切换路径完整、覆盖 `orion-spring-boot-starter` 聚合壳（starter-all 角色）与拆分三件套；②Outbox 迁移段落与 [P2-4 验收](./acceptance/p2-4-event-type-registry-flyway.md) 口径一致（既有库升级 Option 1 + baseline 默认值 + `flyway.enabled` 开关），无悬挂引用；③`@Deprecated` 退役清单逐项标注退役版本（2.x），与各 acceptance 一致；④事件类型合并迁移说明覆盖编译破坏 + default 缓解 + 语义（链接或纳入 P3-1a-3 产出）；⑤指南可被业务方独立阅读、不依赖内部 acceptance 上下文。
- **依赖**：GA-0a（套件可干净运行后迁移路径可被冒烟坐实）。
- **引用**：05 §2（兼容性）；Chunk 3（迁移指南）；P1-7 / P2-4 / P3-1a-3 / P3-1b 验收。

### GA-3 配置参考 + Lint 报错排查

- **范围**：产出 **`orion.*` 配置参考全表** + **常见启动/构建报错排查手册**。① **配置参考**——逐项列 `orion.*` 配置项（名称 / 默认值 / 作用模块 / 取值约束），重点澄清易踩坑项：`orion.event.scan-packages`（默认空=不扫描，[`OrionEventProperties`](../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/properties/OrionEventProperties.java)）、`orion.jpa.domain-repository`（[跨任务遗留 #1](./acceptance/README.md) 曾因属性名不匹配致测试失败）、`spring.flyway.enabled`（starter-jpa 默认注入 false）；② **Lint / 报错排查手册**——覆盖启动校验器 `PublishedEventContractValidator` fail-fast（缺 `@RegisteredEvent` / `@Published(≠LOCAL)` 缺 topic，[P3-2b](./acceptance/p3-2b-contract-validation.md)）、类型合并 handler 链 fail-fast（`DomainEventHandler<集成事件>`，[P3-1a-2](./acceptance/p3-1a-2-type-hierarchy-merge.md)）、enforcer 依赖违规、ArchUnit 边界违规等常见报错的「症状 → 根因 → 处置」。**红线**：纯文档整合,不改任何配置默认值/校验行为。
- **影响文件**：`doc/`（新建配置参考 + Lint 排查手册,落点对齐迁移指南体例）；`acceptance/ga-3-config-reference.md`（验收 + 文档索引）。
- **验收标准**：①`orion.*` 配置项全表覆盖 starter-core/jpa/redis 三件套对外属性,默认值与 `*Properties` 源码一致；②易踩坑三项（scan-packages 空 / domain-repository 属性名 / flyway.enabled）有专门澄清;③Lint 排查手册覆盖至少启动校验器/handler 链/enforcer/ArchUnit 四类报错的症状-根因-处置;④报错示例与各 acceptance 记录一致、无悬挂引用。
- **依赖**：GA-0a。
- **引用**：Chunk 3（配置参考 / Lint 报错排查）；05 §2（文档）；P3-2b / P3-1a-2 / 跨任务遗留 #1 验收。
- **并行机会**：GA-3 与 GA-2 无强依赖,可与 GA-2 并行起草。

### GA-4 文档齐全度核验 + 对外发布 2.0-GA

- **范围**：① **文档齐全度核验**——对照 [`05-roadmap.md`](./05-roadmap.md) §2「文档」行逐项核对：架构总览（02）/ 模块依赖图（02）/ 事件生命周期（03/10）/ Outbox 状态机（03/04）/ Starter 接入指南（GA-2）/ 迁移指南（GA-2）/ 配置参考（GA-3）/ Lint 排查（GA-3）齐全；② **专项兼容 fixture/IT（评审 round1，替代 v1「仅复用 example/IT」）**——新增模拟「外部 1.x 风格应用迁到 2.0-GA」的兼容 fixture + IT，**覆盖四类外部典型形态**：(a) **deprecated `IntegrationEventConverter` 装配**——业务仍声明 converter，装配不报错、编译可用（[P3-1a-3](./acceptance/p3-1a-3-converter-deprecation.md) 降级路径）；(b) **旧 starter 聚合壳**——经 `orion-spring-boot-starter` 聚合壳（starter-all 角色，旧 artifactId 保留，[P1-7](./acceptance/p1-7-split-starter.md)）启动，仅切 artifactId 不改业务码；(c) **外部直接实现 `api.IntegrationEvent`**——不实现 `getArId/getVersion` 的实现类经 `default` 兜底正常编译 + 运行（[P3-1a-2](./acceptance/p3-1a-2-type-hierarchy-merge.md) 类型合并 default 缓解）；(d) **历史事件 `event_type` 反序列化**——按 P2-4 / P2-10 历史行加载成功。这四类 example/IT 现链路覆盖不到（无 converter 实现、无聚合壳启动入口、无外部 IntegrationEvent 实现），须专项 fixture 坐实兼容承诺；③ **GA 触发条件坐实**——09 Chunk 3「业务工程已在预发环境跑通」由业务方反馈确认；④ **对外发布 2.0-GA + release mechanics（评审 round1 补）**——明确工程动作：(i) **合并策略**——`refactor/p*` 链（当前 tip `refactor/p3-1a-type-hierarchy-merge` + GA 分支）合并 `main` 的方式（squash / merge commit / 链顺序，实施时定）；(ii) **版本定版**——`orion-bom` / 根 `pom.xml` 版本号设为 `2.0.0`（去 SNAPSHOT）；(iii) **打 tag**——`v2.0.0` 标签；(iv) **发布命令**——artifact 发布（`mvn deploy` 到仓库）；(v) **失败回滚预案**——发布失败 / 严重缺陷的版本撤回 + tag 删除 + 回退策略。**红线**：发布的是**双总线 2.0-GA**——不含单总线/per-channel Outbox/LocalFirst（那是门禁后 2.x）；发布说明须明确「总线合并主线推迟、维持 ADR-0002 §5 门禁」，避免外部误期望。
- **影响文件**：`orion-integration-test`（②专项兼容 fixture + IT：converter 装配 / starter-all 入口 / 外部 `api.IntegrationEvent` 实现样例 / 历史事件反序列化）；`doc/`（发布说明 / release notes + release mechanics runbook，落点实施时定）；`pom.xml` / `orion-bom`（④版本定版 `2.0.0`）；`acceptance/ga-4-release.md`（验收 + 文档齐全度核对表 + 兼容 IT 结果 + release mechanics 记录）。
- **验收标准**：①05 §2「文档」8 项逐项核对齐全、有链接；②**专项兼容 IT 四类全绿**——converter 装配不报错 + `orion-spring-boot-starter` 聚合壳仅切 artifactId 启动 + 外部 `api.IntegrationEvent` 实现 default 兜底编译运行 + 历史 `event_type` 反序列化成功；③GA 触发条件「预发跑通」由业务方反馈确认归档；④发布说明明确双总线定位 + 总线合并 2.x 后置 + 门禁声明；⑤**release mechanics 五项就绪**——合并策略 / 版本定版 / tag / 发布命令 / 回滚预案均成文（runbook），版本号去 SNAPSHOT；⑥**GA-0b（#8 包循环）已绿**——`PackageCycleTest` 绿是发布前置硬门禁（评审 round2），未绿不发布；⑦P0-9 + P2-9 + GA 新增套件连跑 5 次零 flaky；⑧性能基线（GA-1）数值已归档，**达标或已签发 release waiver**（发布门禁，承 GA-1 ⑤）。
- **依赖**：GA-1 / GA-2 / GA-3 + **GA-0b（发布前置硬门禁）** 全部完成。
- **引用**：05 §2（验证标准全表）；Chunk 3（对外发布 2.0-GA）；ADR-0001 / ADR-0002（双总线定位 + 门禁）。

---

## 3. 任务依赖与并行机会

```mermaid
flowchart TD
    GA0a[GA-0a 修 #9 扫描污染]
    GA0b[GA-0b 修 #8 包循环 · 发布前强制门禁]
    GA1[GA-1 性能基线 harness]
    GA2[GA-2 迁移指南]
    GA3[GA-3 配置参考 + Lint 排查]
    GA4[GA-4 文档齐全度核验 + 发布 2.0-GA]

    GA0a --> GA1
    GA0a --> GA2
    GA0a --> GA3
    GA1 --> GA4
    GA2 --> GA4
    GA3 --> GA4
    GA0b --> GA4
```

**关键路径**：`GA-0a → GA-1 → GA-4`（性能基线是 GA 唯一硬骨头，且发布前须有基线数值）；**GA-0b 是 GA-4 的并行发布前置硬门禁**（`PackageCycleTest` 未绿不发布）。
**并行机会**：GA-0a 落地后，GA-1（设施）/ GA-2（迁移指南）/ GA-3（配置参考）三者无相互依赖，可并行推进；**GA-0b（#8 解环）与 GA-1/2/3 全程并行**，只需在 GA-4 发布前绿。GA-2 与 GA-3 均为文档整合，可同一人连续起草。
**GA-0a/GA-0b 拆分理由（评审 round2）**：#9（轻、纯测试隔离）先落地解锁后续；#8（包循环解环）单列并定为发布前强制门禁——**不允许「GA-0 已验收但 `PackageCycleTest` 仍红」**，未绿则按发布阻塞项上报（§7 决策 5）。

---

## 4. 数据迁移与兼容（本期：无新增迁移）

> **2.0-GA 收尾为打磨 + 文档 + 基线设施，零新增 Flyway 迁移、零 DB schema 变更、GA 收尾期内零新增类型层级变更、零发布模型变更。**（注：P3-1a 类型合并在 GA 收尾**之前**已落地并并入 2.0-GA；此处「零新增」指 GA 收尾这几个任务本身不再动类型层级——见 §头部 v2 修订 + §7 决策 1/9。）

- 当前 Flyway max = `V2_0_0_053`（[`acceptance/README.md`](./acceptance/README.md) §遗留 2 + 09-P3 §5）；**本期不创建新脚本**，`V2_0_0_054` 仍预留给门禁后 P3-3 的 `channel` 列。
- GA-2 迁移指南**引用聚合**既有 `V2_0_0_050~053` 脚本，不新增。
- **兼容红线（GA 对外承诺）**：① 业务代码不改、仅切 starter artifactId 即可在 2.0-GA 启动（05 §2，GA-4 冲烟坐实）；② 事件历史数据按 `event_type` 反序列化成功（P2-4 / P2-10 已落，GA-4 回归）；③ 全部 `@Deprecated` 兼容壳保留一个大版本、2.x 退役（GA-2 退役清单）；④ 发布模型（双总线 + AFTER_COMMIT，ADR-0001 边界）完全不动。

---

## 5. GA 本期阶段验收门禁

| 检查项 | 要求 |
| --- | --- |
| 测试通过 | 全量 reactor 编译 + 全套 IT **零红**（GA-0a 清 #9 + **GA-0b 清 #8，`PackageCycleTest` 绿是发布前置硬门禁、不可降级绕过**）；P0-9 + P2-9 + GA 新增套件连跑 5 次零 flaky |
| 性能基线（**CI 不阻塞 / 发布阻塞**） | harness 独立于 CI、50ms/5s 不作 CI 硬绿线（机器方差，承 P3-1a-3 / P0-9）；但 **2.0-GA 发布门禁要求达标，未达标须签发 release waiver**（差距分析 + 责任人 + 后续优化登记，归档 GA-4），无 waiver 不发布（评审 round1） |
| 文档齐全 | 05 §2「文档」8 项齐全（架构/依赖图/事件生命周期/Outbox 状态机/Starter 接入/迁移/配置参考/Lint 排查），有链接 |
| 兼容性 | 业务仅切 artifactId 即在 2.0-GA 启动；事件历史按 `event_type` 反序列化成功（GA-4 冲烟 IT 坐实） |
| 依赖方向 | P1-1 / P1-9 / P2-3 / P2-8 / P3 ArchUnit + enforcer 不被破坏；`orion-api` 纯度（仅 JDK + jakarta.validation）；`orion-event-core` 零 Spring / 零 Reactor（GA-0b #8 解环新增端口抽象，须复测全部边界规则） |
| 范围红线 | **0 新增 DB 迁移**；**GA 收尾期内 0 新增类型层级变更**（P3-1a 已并入 2.0-GA、在 GA 收尾前落地）；**不删任何 `@Deprecated` shim**（GA-0b 只走非破坏性解环）；不引入单总线 / `DeliveryRouter` / `channel` 列 / 状态机键扩展 / 发布扇出；不动 `DomainEventBatchProcessor` 双产物逻辑 |
| 发布定位 | 发布说明明确 = 双总线 2.0-GA；总线合并主线（P3-3/4）为 2.x 后置、维持 ADR-0002 §5 门禁 |
| 文档同步 | 每任务落 commit 即写 `acceptance/ga-x-*.md` + 更新 [`acceptance/README.md`](./acceptance/README.md) 索引 + 清理对应 §跨任务遗留行 |

---

## 6. 不在 GA 本期范围

- **总线合并主线（ADR-0002 §4 阶段三/四，破坏性，门禁后）**：单总线 `EventBus.publish(E)` 单入口 + `DeliveryRouter` 扇出 + `channel` 列迁移（`V2_0_0_054`）+ `OutboxEventService` 状态机键 `(eventId, channel)` 扩展 + `DomainEventBatchProcessor` 双产物收敛（P3-3）；LocalFirst + 双层去重（P3-4）。维持 ADR-0002 §5 门禁，触发信号（第二个 broker / 大量本地+对外双发 / Schema 演进压力 / 微服务化，10 §7.3）成立后单独立项。详见 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.2。**2.0-GA 不并入本主线**。
- **`ExternalContractFilter` 落地**：converter「类型必经」→「外部 schema≠内部才插入」随阶段三 P3-3，本期不做（P3-1a-3 已 `@Deprecated` 降级）。
- **`schemaVersion()` 上提事件契约**：维持 `@RegisteredEvent` 锚点不上提（09-P3 §8 #7 / 09-P3-1a §2.4），未来强诉求另行立项。
- **2.1+ 触发式演进**：`orion-compiler` APT 编译期契约校验、`orion-event-bus-kafka`、`NamedAggregate` + 多租户、完整 `DomainEventStream` + batch、Reactor 适配、OpenTelemetry——均由真实需求驱动单独立项，不阻塞 2.0-GA。见 [`08-future-evolution.md`](./08-future-evolution.md) + [`05-roadmap.md`](./05-roadmap.md) §1（2.1+/2.2+）。

---

## 7. 决策记录

1. **GA 收尾 = 双总线 2.0-GA 对外发布**，承接 [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3 + [`05-roadmap.md`](./05-roadmap.md) §1。P0/P1/P2 + P3 窗口期 additive + P3-1a 类型合并完成后形态已功能完整，本期仅打磨 + 文档 + 基线设施，**不引入新链路行为**。
2. **2.0-GA 范围口径（评审 round1 统一）= 含 P3-1a、不含 P3-3/P3-4**。**P3-1a 类型合并并入 2.0-GA**——它已落地 `refactor/p*` 链、纯 API 接口层级、不动双总线发布模型（ADR-0001 边界完整），从 P3-1a 前旧基线发版反而割裂且浪费；**仅单总线合并主线（P3-3 per-channel Outbox / P3-4 LocalFirst）不并入**，维持 ADR-0002 §5 门禁、待触发信号。原 [ADR-0004 §1.1](./adr/0004-event-type-hierarchy-merge.md) / [09-P3-1a §头部](./09-execution-plan-p3-1a.md) 「本步骤不并入 2.0-GA」按本裁决回写为「P3-1a 并入 2.0-GA、单总线合并不并入」。2.0-GA 发布说明须明确此定位。
3. **文档形态 = 独立 `09-execution-plan-ga.md`**（沿袭 P2 / P3 / P3-1a 独立执行计划文件的决策）。批准后挂接主导航 §1 + Chunk 3「P3 2.0 GA 收尾」条目补「已细化 → 本文件」指针（**保留原条目不动**）+ 05 §1 GA 阶段交付物补链接。
4. **roadmap GA 原列项去重**：`p31` 示例工程拆分已由 P1-8 交付、`p32` ArchUnit/enforcer 已由 P1-1/P1-9 交付——GA 收尾**不重复**，仅补真正剩余项（套件清零 + 性能基线 + 迁移/配置/Lint 文档 + 发布）。避免把已完成工作再列为待办。
5. **存量红测拆 GA-0a/GA-0b · #8 不得降级绕过零红门禁（评审 round1 + round2）**：二者在 base 上即红、非 P3 引入（[`acceptance/README.md`](./acceptance/README.md) §跨任务遗留 #8/#9），GA 兼容门禁（05 §2「全套测试绿」）要求套件零红。**round2 拆两段**：**GA-0a 修 #9（扫描污染，轻、纯测试隔离，可先落地解锁 GA-1/2/3）**；**GA-0b 修 #8（包循环）= GA-4 发布前强制门禁**。**#8 只拆 `outbox.jpa → spring.event` 依赖（走抽象），不删 `core.outbox` `@Deprecated` shim**——删 shim 违背「兼容壳保留一个大版本」承诺（§4/§5 + ADR-0004 §3），属 2.x 大版本统一退役、不在 GA。**round2 撤销 v2「可降级、GA-0 不因此判失败」口径**——它会导致「GA-0 已验收但 `PackageCycleTest` 仍红」、绕过零红门禁；改为：`PackageCycleTest` 未绿前 **GA-0b 不标 ✅、不放行 GA-4 发布**；非破坏性解环若真不可行，**升级为发布阻塞项显式上报**（备选：更小非破坏切口 / 或把删 shim 作为单独 GA breaking change 立项 + 更新迁移指南 + 兼容验收）由人裁决，不静默放行、不偷删 shim。
6. **性能基线门禁分层（评审 round1）= CI 不阻塞 / 发布阻塞**：harness **独立于 CI 回归套件**、50ms/5s **不作 CI 硬绿线**（机器方差，承 P3-1a-3 §8 #11 + P0-9 §遗留 1 + ADR-0004 §7）；但 **2.0-GA 发布门禁要求基线达标**（05 §2 验证标准），未达标须**签发显式 release waiver**（差距分析 + 责任人 + 后续优化登记，归档 GA-4），无 waiver 不发布。即 benchmark 进发布门禁、不进 CI 门禁——纠正 v1「一律非阻塞」弱化 GA 验证标准的问题。
7. **本期零破坏红线**：0 新增 DB 迁移、**GA 收尾期内 0 新增类型层级变更**（P3-1a 已并入、在 GA 收尾前落地，决策 2）、0 发布模型变更；**0 `@Deprecated` shim 删除**（决策 5）；全部兼容壳保留一个大版本（GA-2 退役清单标 2.x 退役）；GA-0b #8 解环新增端口抽象须复测 P1-1/P1-9 全部边界规则、不放宽 enforcer/ArchUnit。
8. **GA 触发条件「预发跑通」延至 GA-4 坐实**（09 Chunk 3 触发条件）：本计划其余任务（GA-0a/GA-0b/GA-1~GA-3）不被该条件阻塞，仅发布动作（GA-4 ④）须业务方预发反馈确认后执行。
9. **「0 类型层级变更」表述收紧（评审 round1）**：v1 §4/§5 「0 类型层级变更」易被误读为「GA 排除 P3-1a」，与决策 2 冲突。统一收紧为「**GA 收尾期内 0 新增类型层级变更**」——P3-1a 在 GA 收尾**之前**已落地并并入 2.0-GA，GA 收尾这几个任务本身不再动类型层级。
10. **兼容性 smoke = 专项 fixture/IT（评审 round1）**：纠正 v1「仅复用 example/IT」覆盖不足。GA-4 ② 新增专项兼容 IT，覆盖外部 1.x 四类典型形态——deprecated converter 装配 / `orion-spring-boot-starter` 聚合壳（starter-all 角色）入口 / 外部直接实现 `api.IntegrationEvent`（default 兜底）/ 历史事件 `event_type` 反序列化。这四类现有 example/IT 链路覆盖不到，须专项坐实兼容承诺。
11. **GA-4 含 release mechanics（评审 round1）**：纠正 v1 只提版本号/artifact、缺工程动作。GA-4 ④ 明确五项 runbook——`refactor/p*` 链合并 `main` 策略、版本定版（去 SNAPSHOT → `2.0.0`）、打 `v2.0.0` tag、发布命令、失败回滚预案。发布前须 release mechanics 五项成文。
12. **starter-all artifactId 修正（评审 round2）**：v2 误写 `orion-spring-boot-starter-all`——**该 artifact 不存在**。真实聚合壳是旧 artifactId **`orion-spring-boot-starter`**（[`orion-spring-boot-starter/pom.xml`](../../orion-spring-boot-starter/pom.xml) description「Orion Starter All」），P1-7 即「保留旧名、承担 starter-all 角色、等价 1.x 全家桶」。全文已改为「`orion-spring-boot-starter` 聚合壳（starter-all 角色）」。本期**不新增 `-all` 后缀 artifact**；若确需新增 `-all` 别名 artifact（更贴近语义、便于业务识别），属**独立发布兼容任务**、另行立项，不在 GA 收尾。
