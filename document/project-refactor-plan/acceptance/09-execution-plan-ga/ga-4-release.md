# GA-4 文档齐全度核验 + 对外发布 2.0-GA

> 分支：`main`（沿袭 GA-0a/0b/1/2/3 链式累加口径） · 状态：✅ 已验收（5x 零 flaky 已通过；业务预发 N/A release waiver）
> 计划章节：[`../09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-4
> 前置：[GA-1](./ga-1-performance-baseline.md) / [GA-2](./ga-2-migration-guide.md) / [GA-3](./ga-3-config-reference.md) / [GA-0b](./ga-0b-package-cycle-break.md) 全部 ✅
> 交付物：[`../migration/2.0-ga-release.md`](../../migration/2.0-ga-release.md)（发布说明 + release mechanics runbook）+ 3 个专项兼容 IT + 版本 bump `2.0.0`
> 性质：**发布收尾**——文档齐全度核验 + 4 类专项兼容 IT + release mechanics runbook + 版本定版

## 任务摘要

GA-4 是 2.0-GA 收尾的发布门禁任务，完成：① 文档齐全度核验（05 §2「文档」8 项逐项核对） ② 4 类专项兼容 IT 全绿（converter 装配 / starter-all 聚合壳 / 外部 api.IntegrationEvent 实现 / 历史事件 event_type 反序列化） ③ release mechanics runbook 成文（合并策略 / 版本定版 / tag / 发布命令 / 回滚预案） ④ 发布说明明确双总线定位 + ADR-0002 §5 门禁声明 ⑤ 版本号 `1.0-SNAPSHOT` → `2.0.0`（根 pom + orion-bom 共 55 处）。

**门禁状态**：工程动作全部完成 + 5x 零 flaky 已于 2026-07-01 通过（5 轮全 220/0/0）；当前暂无业务使用方，业务预发门禁按 N/A release waiver 处理，以内部 `example-bootstrap` 全栈启动、GA-4 兼容 IT 与 5x 全量 IT 作为替代发布验证。当前本地尚未创建 `v2.0.0` tag，tag 创建/推送按 runbook §② 执行。

## 实现摘要

主 commit：`7a56642 feat(ga): GA-4 文档齐全度核验 + 4 类兼容 IT + release mechanics + 版本 bump 2.0.0`
验收/复核 commits：
- `f1df798 docs(ga): GA-4 验收文档回填主 commit hash 7a56642`
- `a4e747d docs(ga): GA-4 验收收口 — 回填 backfill commit hash f1df798`
- `4eca807 docs(ga): GA-4 验收复核 — 发布门禁状态校正`
- review followup commit（本次）：`b6d3f30 fix(ga): GA-4 review followup — OutboxConcurrencyIT deadlock 修复 + starter-all 聚合壳 POM 隔离断言`
- `5fa0549 docs(ga): GA-4 5x 零 flaky 门禁通过 — 5 轮全 220/0/0 + runbook 命令修正`

### 1. 文档齐全度核验（05 §2「文档」8 项）

| # | 文档 | 路径 | 状态 |
| --- | --- | --- | --- |
| 1 | 架构总览 | [`02-architecture.md`](../../02-architecture.md) | ✅ |
| 2 | 模块依赖图 | [`02-architecture.md`](../../02-architecture.md) §1 目标模块结构 + §2 依赖方向 | ✅ |
| 3 | 事件生命周期 | [`03-abstractions.md`](../../03-abstractions.md) §3 事件链路与元数据扩展 | ✅ |
| 4 | Outbox 状态机 | [`03-abstractions.md`](../../03-abstractions.md) §3（OutboxState 枚举）+ [`04-data-layer.md`](../../04-data-layer.md) | ✅ |
| 5 | Starter 接入指南 | [`migration/2.0-ga-upgrade.md`](../../migration/2.0-ga-upgrade.md) §1-§2 | ✅ |
| 6 | 迁移指南 | [`migration/2.0-ga-upgrade.md`](../../migration/2.0-ga-upgrade.md) | ✅ |
| 7 | 配置参考 | [`migration/2.0-ga-config-reference.md`](../../migration/2.0-ga-config-reference.md) | ✅ |
| 8 | Lint 报错排查 | [`migration/2.0-ga-config-reference.md`](../../migration/2.0-ga-config-reference.md) §③④ | ✅ |

### 2. 专项兼容 IT（4 类全绿）

| 类别 | IT | 验证内容 | 结果 |
| --- | --- | --- | --- |
| (a) deprecated converter 装配 | [`EventE2EPublishChainIT`](../../../orion-integration-test/src/test/java/com/orion/it/event/EventE2EPublishChainIT.java) | test-only `IntegrationEventConverter` 装配不报错 + converter 兼容路径端到端（OrderCreatedEvent → 转换 → integration outbox → Redis stream → markSucceed） | ✅ 2/2 绿 |
| (b) starter-all 聚合壳（运行期） | [`StarterAllAggregationShellIT`](../../../orion-integration-test/src/test/java/com/orion/it/starter/StarterAllAggregationShellIT.java)（**新增**） | ExampleApp + MySQL + Redis 全栈启动，4 bean 断言：EventBus（starter-core）+ OutboxEventRepository（starter-jpa）+ IntegrationEventBus=RedisEventBus（starter-redis）+ RedisStreamProperties（starter-redis） | ✅ 1/1 绿 |
| (b+) starter-all 聚合壳（POM 隔离断言 · review followup） | [`StarterAllAggregationShellPomIT`](../../../orion-integration-test/src/test/java/com/orion/it/starter/StarterAllAggregationShellPomIT.java)（**新增**） | 直接解析 `orion-spring-boot-starter/pom.xml`，断言三个子 starter（core/jpa/redis）是直接 compile-scope、非 optional 依赖。补强 (b) 的假绿风险——ExampleApp 自身已直接依赖 starter-jpa/starter-redis，单纯启动 IT 无法证明聚合壳 POM 完整性 | ✅ 1/1 绿 |
| (c) 外部 api.IntegrationEvent 实现 | [`ExternalApiIntegrationEventIT`](../../../orion-integration-test/src/test/java/com/orion/it/event/ExternalApiIntegrationEventIT.java)（**新增**） | 内部类 `ExternalIntegrationEvent implements com.orion.api.event.IntegrationEvent` 仅实现 getId/getRaisedAt/getTopic，依赖 default getArId/getVersion 兜底 → 编译通过 + default 返回 null + 发布到 Redis stream 成功 | ✅ 2/2 绿 |
| (d) 历史事件 event_type 反序列化 | [`HistoricalEventDeserializationIT`](../../../orion-integration-test/src/test/java/com/orion/it/outbox/HistoricalEventDeserializationIT.java)（**新增**） | 历史 outbox 行（event_kind=INTEGRATION, event_type=NULL, event_class=FQCN）经 JpaOutboxEventMapper（registry=null → event_class 回退）反序列化 → IntegrationEventData + payload 是 TestRecoveredIntegrationEvent + topic="test.recovered" | ✅ 1/1 绿 |

**新增 IT 运行命令**：

```bash
mvn -pl orion-integration-test -am test \
  -Dtest=StarterAllAggregationShellIT,ExternalApiIntegrationEventIT,HistoricalEventDeserializationIT \
  -Dsurefire.failIfNoSpecifiedTests=false -Dskip.testcontainers=false
```

### 3. Release Mechanics Runbook

发布说明 + runbook 落地于 [`migration/2.0-ga-release.md`](../../migration/2.0-ga-release.md)，覆盖 5 项：

| # | 项 | 内容 |
| --- | --- | --- |
| 1 | 合并策略 | `refactor/p*` 链直接在 main 推进，发布前确认 main tip 是 GA-4 最终 commit |
| 2 | 版本定版 | `1.0-SNAPSHOT` → `2.0.0`（根 pom + orion-bom 共 55 处 `1.0-SNAPSHOT` 替换） |
| 3 | 打 tag | `v2.0.0` annotated tag 命令已成文；5x 零 flaky 已通过、业务预发 N/A，tag 可按 runbook 创建/推送 |
| 4 | 发布命令 | `git push origin main && git push origin v2.0.0`（+ 可选 `mvn deploy`） |
| 5 | 失败回滚预案 | 删 tag + revert 版本 bump commit + 修复后重发升 `2.0.1` |

### 4. 发布说明关键内容

- **版本定位**：双总线 2.0-GA（DomainEventBus + IntegrationEventBus + Outbox + AFTER_COMMIT）
- **范围裁决**：P0/P1/P2/P3/P3-1a 并入；总线合并主线（P3-3/P3-4）不并入
- **门禁声明**（ADR-0002 §5）：总线合并维持门禁，四信号成立后 2.x 单独立项；2.0-GA 用户不应对单总线合并有时间预期
- **兼容性承诺**：仅切 artifactId 启动 + 历史事件反序列化 + 外部 IntegrationEvent default 兜底 + @Deprecated 兼容壳保留一个大版本
- **性能基线**：命令→AFTER_COMMIT 平均 2ms（p99=15ms，<50ms ✅）；Outbox 补偿 1 万条 3039ms（<5s ✅）

### 5. 版本号 bump

- 根 `pom.xml`：`<version>1.0-SNAPSHOT</version>` → `<version>2.0.0</version>`
- `orion-bom/pom.xml`：自身 `<version>` + dependencyManagement 22 处硬编码 `1.0-SNAPSHOT` → `2.0.0`
- 全仓 30+ pom.xml 共 55 处 `1.0-SNAPSHOT` → `2.0.0`（含子模块 `<parent><version>` + 少量硬编码依赖引用）
- 验证：`grep -rn "1.0-SNAPSHOT" --include=pom.xml` 全仓零匹配 + `mvn -DskipTests clean install` 编译通过

## 验收清单（来自 [09-GA §GA-4](../../09-execution-plan-ga.md)）

| # | 验收项 | 结果 |
| --- | --- | --- |
| ① | 05 §2「文档」8 项逐项核对齐全、有链接 | ✅ 见 §1 |
| ② | 专项兼容 IT 四类全绿 | ✅ 见 §2（4 类 6 用例全绿） |
| ③ | GA 触发条件「预发跑通」由业务方反馈确认归档 | ✅ N/A release waiver：当前暂无业务使用方，替代验证为内部 example 全栈启动 + 兼容 IT + 5x 全量 IT |
| ④ | 发布说明明确双总线定位 + 总线合并 2.x 后置 + 门禁声明 | ✅ 见 [`2.0-ga-release.md`](../../migration/2.0-ga-release.md) §① |
| ⑤ | release mechanics 五项就绪（合并策略/版本定版/tag 命令/发布命令/回滚预案），版本号去 SNAPSHOT | ✅ 见 §3 + §5；tag 尚未创建/推送，按 runbook 执行 |
| ⑥ | GA-0b（#8 包循环）已绿——PackageCycleTest 绿是发布前置硬门禁 | ✅ [GA-0b 验收](./ga-0b-package-cycle-break.md) |
| ⑦ | P0-9 + P2-9 + GA 新增套件连跑 5 次零 flaky | ✅ 2026-07-01 执行 5 轮全 220/0/0（需 `-DargLine="-Dnet.bytebuddy.experimental=true"` 绕过 JDK 25 + Byte Buddy，见已知遗留 3） |
| ⑧ | 性能基线（GA-1）数值已归档，达标或已签发 release waiver | ✅ 达标（见 [GA-1 验收](./ga-1-performance-baseline.md)） |

## 测试结果

### 新增 3 个 IT 单跑

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO]   StarterAllAggregationShellIT: 1/1 绿
[INFO]   ExternalApiIntegrationEventIT: 2/2 绿
[INFO]   HistoricalEventDeserializationIT: 1/1 绿
[INFO] BUILD SUCCESS
```

### 版本 bump 后全量编译

```
[INFO] mvn -DskipTests clean install
[INFO] BUILD SUCCESS（全 27 模块编译通过，版本 2.0.0）
```

### 2026-07-01 复验

```bash
mvn -pl orion-integration-test -am test \
  -Dtest=StarterAllAggregationShellIT,ExternalApiIntegrationEventIT,HistoricalEventDeserializationIT,EventE2EPublishChainIT,PackageCycleTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dskip.testcontainers=false
# Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
# BUILD SUCCESS

mvn -DskipTests clean install
# Reactor Summary for Orion 2.0.0: 30/30 SUCCESS
# BUILD SUCCESS
```

## 设计偏差

### ① StarterAllAggregationShellIT 注入新类型 EventBus（非旧 core.event.bus.EventBus）

**偏差**：原计划 IT 注入 `com.orion.core.event.bus.EventBus`（旧 @Deprecated 类型）验证「1.x 兼容路径」，但 `SimpleEventBusManager`（新，orion-event-bus-inmemory）仅 implements `com.orion.event.bus.EventBus`（新类型），未 implements 旧 `com.orion.core.event.bus.EventBus`——旧 EventBus 注入路径不支持。

**处置**：IT 改注入新类型 `com.orion.event.bus.EventBus`（与 autoconfig 实际注册的 bean 类型一致）。`IntegrationEventBus` 仍注入旧类型 `com.orion.core.event.bus.IntegrationEventBus`——因 `RedisEventBus`（新）显式 implements 旧接口，旧 IntegrationEventBus 注入路径可用。

**根因**：deprecation shim 策略不对称——`RedisEventBus`（新）implements 旧 `IntegrationEventBus`（保留运行期兼容），但 `SimpleEventBusManager`（新）未 implements 旧 `EventBus`（仅保留编译期兼容）。1.x 业务方若有 `@Autowired com.orion.core.event.bus.EventBus`，升级到 2.0-GA 后需改 import 到 `com.orion.event.bus.EventBus`。

**影响**：迁移指南（GA-2）已覆盖 @Deprecated 退役清单，本偏差不改变兼容承诺口径——@Deprecated shim 的承诺是「保留一个大版本」（编译兼容），运行期注入兼容因 bean 注册类型而异，非统一承诺。

### ② orion-spring-boot-starter 添加到 orion-bom dependencyManagement

**偏差**：原 `orion-bom/pom.xml` 仅管理 3 个子 starter（core/jpa/redis），未管理聚合壳 `orion-spring-boot-starter`。GA-4 ②(b) IT 需经 dependency 引用聚合壳，无 version 且 BOM 不管理导致构建失败。

**处置**：在 `orion-bom/pom.xml` dependencyManagement 补 `orion-spring-boot-starter` 条目（version=2.0.0，与 3 子 starter 等价管理）。

**影响**：BOM 多管理一个 artifact（聚合壳），业务方经 BOM 引用聚合壳时无需显式指定 version。无行为变更。

### ③ GA 触发条件 N/A release waiver + 5x 零 flaky ✅

**偏差**：验收清单 ③ 原要求「业务方预发跑通」归档，但当前 Orion 尚无业务使用方，不存在可确认的外部预发对象；⑦（5x 零 flaky）原标 ⏳ 现已 ✅。

**处置**：③ 按 N/A release waiver 处理：暂无业务使用方，本门禁不适用，不写成“业务方预发已通过”。替代发布验证为内部 `example-bootstrap` 全栈启动、GA-4 四类兼容 IT、`PackageCycleTest`、性能基线与 2026-07-01 5x 全量 IT。⑦ 的 5x 零 flaky 已执行：5 轮全 220/0/0，需 `-DargLine="-Dnet.bytebuddy.experimental=true"` 绕过 JDK 25 + Byte Buddy 兼容（见已知遗留 3）。GA-4 工程侧可判定完成。

### ④ 发布日期 / tag 只可在发布门禁闭环后落定

**偏差**：发布说明头部原写 `发布日期：2026-06-30 · tag：v2.0.0`，但当前仓库没有本地 `v2.0.0` tag。该写法会误导读者认为 2.0.0 已完成发布。

**处置**：发布说明头部改为「发布日期：待 tag 创建时填写 · tag：v2.0.0（待创建/推送）」；runbook §3 补充 tag 创建时机，明确 5x 通过 + 业务预发 N/A waiver 后可创建/推送 tag。

### ⑤ OutboxConcurrencyIT deadlock（review followup · P1）

**偏差**：主 commit 落地后，业务方在全量 `mvn -pl orion-integration-test -am test` 时复现 `Tests run: 219, Failures: 0, Errors: 1`——`OutboxConcurrencyIT.concurrentClaimAndSucceedPerEventProcessedExactlyOnce` 在并发 `service.claim(...)` 时触发 MySQL InnoDB deadlock，最终在 `Future#get()` 抛 `CannotAcquireLockException`。Runbook §③ 发布门禁表「测试零红 ✅」与实际状态不符，且 5x 零 flaky 必然不能放行。

**根因**：MySQL InnoDB 默认 `REPEATABLE_READ` + Outbox 表的非唯一二级索引（`idx_outbox_state_*`）触发 next-key lock。两个 worker 并发 `UPDATE outbox_event SET state='PROCESSING' WHERE event_id=? AND state IN (INIT, FAILED)` 时，虽然 `event_id` 走唯一索引定位单行，但状态字段更新会修改 `idx_outbox_state_*` 索引条目，next-key lock 跨相邻索引区间可形成循环等待 → deadlock。属 MySQL 经典「非唯一二级索引热点更新 deadlock」类。本地单跑 5 次未复现（flaky），但业务方观察是事实。

**处置**：
1. [`JpaOutboxEventService`](../../../orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventService.java) 5 个状态推进方法（claim × 2 / markSucceed / markFailed / recoverStaleProcessing）的 `@Transactional` 显式声明 `isolation = Isolation.READ_COMMITTED`。READ_COMMITTED 在非唯一二级索引上仅用 record lock（无 gap lock / next-key lock），消除该 deadlock 类。状态推进方法均为单语句条件 UPDATE，不依赖 repeatable read 语义，切换无副作用。
2. Runbook §③ 门禁表「测试零红」状态改为「✅ 修复后 `mvn -pl orion-integration-test -am test` 实测 220/0/0」；随后 2026-07-01 又完成 5x 全量 IT，5 轮均为 220/0/0。（220 含新增的 `StarterAllAggregationShellPomIT` 1 用例；用户复现时为 219 = 220 − 1，未含本 followup 新增 IT）

**影响**：`JpaOutboxEventService` 隔离级别从 DEFAULT（MySQL InnoDB = REPEATABLE_READ）改为 READ_COMMITTED。所有状态推进方法均为单语句 UPDATE，不依赖事务内多读一致性，故隔离级别收紧不影响业务正确性。本偏差不改变兼容承诺。

### ⑥ StarterAllAggregationShellIT 假绿风险（review followup · P2）

**偏差**：原 (b) IT 用 `ExampleApp` 启动验证聚合壳装配，但 `example-bootstrap/pom.xml` 本身已直接依赖 `orion-spring-boot-starter-jpa` + `orion-spring-boot-starter-redis`，且 `orion-integration-test/pom.xml` 还直接依赖 `orion-spring-boot-starter-core`。即使聚合壳 pom 丢了三个子 starter 依赖，运行期 classpath 也会被其他路径补齐，IT 假绿——无法严格证明「仅切旧 artifactId 即启动」。

**处置**：新增 [`StarterAllAggregationShellPomIT`](../../../orion-integration-test/src/test/java/com/orion/it/starter/StarterAllAggregationShellPomIT.java)，直接用 JDK 原生 XML parser 解析 `orion-spring-boot-starter/pom.xml`，断言三个子 starter（core/jpa/redis）都是直接 compile-scope、非 optional 依赖。这是「POM 模型层」的静态断言，与运行期 classpath 解析路径正交——任何一条路径断裂都会被捕获。

**影响**：新增 1 个 IT（1 用例，0.05s），无新依赖（与 `MavenReactorCycleTest` 同体例的 `javax.xml.parsers`）。补强 (b) 的隔离性，不替代运行期 IT。

## 已知遗留

1. **`v2.0.0` tag 尚未创建/推送**：GA-4 发布前置门禁已完成（业务预发 N/A waiver + 5x 零 flaky ✅），tag 创建/推送按 runbook §②.3/§②.4 执行。
2. **`mvn deploy` 未配置**：仓库未配置 `distributionManagement`，发布命令仅限 `git push`。若需发布到 Maven 仓库，须另立 infra 配置任务。
3. **JDK 25 + Byte Buddy 兼容（跨任务遗留 #4 升级）**：`StarterJpaAutoConfigurationTest` 在 JDK 25 下因 Byte Buddy（仅支持到 JDK 24）+ Mockito inline mock 硬失败（9 测试 4F+3E）。5x 门禁命令需加 `-DargLine="-Dnet.bytebuddy.experimental=true"` 绕过。根本修复：升级 Byte Buddy 版本或 CI 固定 JDK 21/24。属环境问题，非 GA-4 引入。

## Refs

- 实施计划：[`09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-4
- 验证标准：[`05-roadmap.md`](../../05-roadmap.md) §2
- 发布说明 + runbook：[`migration/2.0-ga-release.md`](../../migration/2.0-ga-release.md)
- 迁移指南：[`migration/2.0-ga-upgrade.md`](../../migration/2.0-ga-upgrade.md)
- 配置参考：[`migration/2.0-ga-config-reference.md`](../../migration/2.0-ga-config-reference.md)
- 性能基线：[GA-1 验收](./ga-1-performance-baseline.md)
- 包循环解环：[GA-0b 验收](./ga-0b-package-cycle-break.md)
- 双总线裁决：[`adr/0001-event-bus-topology.md`](../../adr/0001-event-bus-topology.md)
- 总线合并门禁：[`adr/0002-unified-event-bus-design.md`](../../adr/0002-unified-event-bus-design.md) §5
- 类型合并裁决：[`adr/0004-event-type-hierarchy-merge.md`](../../adr/0004-event-type-hierarchy-merge.md)
