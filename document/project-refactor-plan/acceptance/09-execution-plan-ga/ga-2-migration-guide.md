# GA-2 迁移指南（1.x → 2.0-GA）

> 分支：`main`（沿袭 GA-0a/GA-0b/GA-1 链式累加口径） · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-2
> 前置：[GA-0a](./ga-0a-scan-pollution.md)（套件可干净运行后迁移路径可被冒烟坐实）
> 交付物：[`../migration/2.0-ga-upgrade.md`](../../migration/2.0-ga-upgrade.md)（面向业务方的单一权威迁移文档）
> 性质：**素材整合**——0 DB 迁移、0 代码变更、0 兼容期裁决改动，仅聚合既有验收素材

## 任务摘要

产出面向业务方的 **1.x → 2.0-GA 升级指南**，聚合 P1-7 / P2-4 / P2-6 / P2-7 / P3-1a-3 / P3-1b / GA-0b
既有素材为单一权威文档。覆盖：① starter artifactId 切换 ② Outbox 数据迁移（Flyway opt-in + 050–053 增量 ALTER）
③ `@Deprecated` 兼容壳退役清单 ④ 事件类型合并迁移说明 ⑤ Topic 解析迁出构造函数 ⑥ 内部变更（业务无需关心）。

**红线**：本任务是素材整合，不引入新迁移脚本（0 DB 迁移）、不改兼容期裁决（@Deprecated shim 全部保留至 2.x）。

## 实现摘要

### 1. 文档落点：新建 `doc/project-refactor-plan/migration/` 子目录

指南落点 `doc/project-refactor-plan/migration/2.0-ga-upgrade.md`。新建 `migration/` 子目录的决定依据：
- [P3-1a-3 验收 §设计偏差](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md) 明确预留：「如未来需要独立 `migration/` 目录（例如多任务汇总对外发布指南）可再拆出」——本任务正是该预判的兑现。
- [05-roadmap.md §2 文档行](../../05-roadmap.md) 列「迁移指南」为 GA 交付物但未钉路径——`migration/` 子目录符合既有 `acceptance/` / `adr/` 体例。
- 业务方可独立阅读、不依赖内部 acceptance 上下文（验收标准 ⑤）。

### 2. 指南结构（6 节 + TL;DR + 升级动作清单）

| 节 | 内容 | 来源 |
| --- | --- | --- |
| TL;DR | 5 行表格 + 最小迁移路径 | 聚合 |
| ① Starter artifactId 切换 | 旧 artifactId 聚合壳（无 `-all` 后缀）+ 拆分三件套 + Maven 片段 + autoconfig 表 | [P1-7](../09-execution-plan/p1-7-split-starter.md) |
| ② Outbox 数据迁移 | Flyway opt-in 默认值 + 050–053 增量 ALTER 脚本清单 + 升级步骤 + 不迁移影响 + 延后项 | [P2-4](../09-execution-plan-p2/p2-4-event-type-registry-flyway.md) + [P2-6](../09-execution-plan-p2/p2-6-outbox-stream-meta.md) + [P2-7](../09-execution-plan-p2/p2-7-received-event-idempotency.md) |
| ③ @Deprecated 兼容壳退役清单 | 7 子节（3.1–3.7）逐项旧→新映射 + 退役版本 + 退役动作清单 | P1-3/P1-4/P1-6/P2-4/P3-1a-3/P3-1b |
| ④ 事件类型合并迁移说明 | 编译破坏 + default 兜底 + null 语义 + 是否需显式实现决策表（链接 P3-1a-3 而非重写） | [P3-1a-3 §迁移说明](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md) |
| ⑤ Topic 解析迁出构造函数 | TopicResolver + fallback 行为 + 业务无需改动 | [P3-1b](../09-execution-plan-p3/p3-1b-topic-resolver-publish-path.md) |
| ⑥ 内部变更 | TransactionCommittedEventPublisher 端口（GA-0b）+ WorkerIdGenerator 位置 | [GA-0b](./ga-0b-package-cycle-break.md) |
| 升级动作清单 | 6 步推荐顺序（升版本 → opt-in Flyway → 编译 → 启动 → 回归 → 可选清理） | 聚合 |

### 3. 复用而非重写

- **事件类型合并迁移说明**（④）：本指南为链接摘要 + 决策表，详细 4 步升级清单链接到 [P3-1a-3 §迁移说明](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md)——兑现执行计划「如复用 P3-1a-3 已产出迁移说明则链接而非重写」。
- **Flyway 脚本 SQL 全文**：指南仅列脚本清单表（路径 + 内容摘要），不复制 SQL 全文——业务方按路径直查源码即可，避免文档与脚本漂移。

## 验收清单（来自 [09-GA §GA-2](../../09-execution-plan-ga.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① starter artifactId 切换路径完整、覆盖 `orion-spring-boot-starter` 聚合壳（starter-all 角色）与拆分三件套 | ✅ | 指南 §① 含：旧 artifactId 聚合壳（无 `-all` 后缀，[orion-spring-boot-starter/pom.xml](../../../orion-spring-boot-starter/pom.xml) 印证）+ 选项 A（保持旧 artifactId）/ 选项 B（拆分三件套）Maven 片段 + autoconfig 装配位置表 |
| ② Outbox 迁移段落与 P2-4 验收口径一致（既有库升级 Option 1 + baseline 默认值 + `flyway.enabled` 开关），无悬挂引用 | ✅ | 指南 §② 含：Flyway opt-in 默认值表（`enabled=false` / `baseline-on-migrate=true` / `baseline-version=2.0.0.040`，源自 `OrionFlywayDefaultsEnvironmentPostProcessor`）+ 050–053 增量 ALTER 脚本清单（路径 + 内容摘要，与 P2-4/P2-6/P2-7 验收一致）+ 升级步骤（Option 1）+ 已有 `flyway_schema_history` 库的处理 + 「不启用 Flyway 的风险」（明确既有库使用 JPA 事件链时 Flyway opt-in 是必要迁移路径——`V2_0_0_050` 的 RENAME COLUMN 不被 `ddl-auto=update` 执行，历史行 `event_kind=null` 致 `JpaOutboxEventMapper` 抛"事件种类不能为空"；`ddl-auto=validate/none` 直接启动失败）+ 延后项（空库纯 Flyway 全量推迟） |
| ③ `@Deprecated` 退役清单逐项标注退役版本（2.x），与各 acceptance 一致 | ✅ | 指南 §③ 7 子节（3.1–3.7）逐项含：旧类型 → 新位置映射 + 来源验收 + 退役版本（全部 2.x）。覆盖：3.1 orion-redis 转发壳（P1-6）/ 3.2 core.event.data 别名（P1-4）/ 3.3 core.outbox shim（P1-3/P1-4，跨任务遗留 #7/#8）/ 3.4 IntegrationEventConverter/Manager（P3-1a-3）/ 3.5 generateTopic/getTopic（P3-1b）/ 3.6 OutboxEventEntity.getEventType（P2-4）/ 3.7 其他别名集群。末尾附「退役动作清单（2.x 升级时）」4 步 |
| ④ 事件类型合并迁移说明覆盖编译破坏 + default 缓解 + 语义（链接或纳入 P3-1a-3 产出） | ✅ | 指南 §④ 含：变更（sibling → subtype 代码片段）+ 编译破坏（受控半破坏）+ default 兜底缓解 + null 语义表 + 「是否需要显式实现？」决策表 + 链接到 P3-1a-3 §迁移说明（含 4 步升级清单 + converter 降级影响）——链接而非重写 |
| ⑤ 指南可被业务方独立阅读、不依赖内部 acceptance 上下文、无悬挂引用 | ✅ | 指南自包含：TL;DR 表 + 最小迁移路径 + 每节含背景/变更/业务需做什么 + 升级动作清单 6 步推荐顺序。验收链接放每节末尾「> 来源」行，业务方可选读。无「见某某内部 ticket」「承某某 P0-x」等内部黑话作为必需上下文。无悬挂 markdown 链接——原 §升级动作清单第 4 步的前向链接 `ga-3-config-reference.md`（GA-3 未落地）已改为链接到 [09-execution-plan-ga.md §GA-3](../../09-execution-plan-ga.md) 计划段 + GA-0a fallback |
| ⑥ 0 DB 迁移、0 代码变更、0 兼容期裁决改动（红线） | ✅ | 本任务仅新增 2 个文档文件（`migration/2.0-ga-upgrade.md` + 本验收文档）+ 更新 README 索引。无 .java / .sql / .xml（除 README.md）改动。`git diff --stat` 印证 |

## 验证

```bash
# 1. 指南可被独立阅读——检查无悬挂引用（所有 ../acceptance/*.md 链接指向既有文件）
ls doc/project-refactor-plan/acceptance/09-execution-plan/p1-7-split-starter.md \
   doc/project-refactor-plan/acceptance/09-execution-plan-p2/p2-4-event-type-registry-flyway.md \
   doc/project-refactor-plan/acceptance/09-execution-plan-p2/p2-6-outbox-stream-meta.md \
   doc/project-refactor-plan/acceptance/09-execution-plan-p2/p2-7-received-event-idempotency.md \
   doc/project-refactor-plan/acceptance/09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md \
   doc/project-refactor-plan/acceptance/09-execution-plan-p3/p3-1b-topic-resolver-publish-path.md \
   doc/project-refactor-plan/acceptance/09-execution-plan-ga/ga-0b-package-cycle-break.md
# → 全部存在

# 2. 红线——0 代码/SQL改动
git diff --stat HEAD~1 -- '*.java' '*.sql' 'orion-*/pom.xml'
# → 空（本 commit 仅 .md 改动）

# 3. 素材一致性——Flyway 默认值与源码一致
grep -A2 'spring.flyway.enabled' orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionFlywayDefaultsEnvironmentPostProcessor.java
# → defaults.put("spring.flyway.enabled", "false");
#   defaults.put("spring.flyway.baseline-on-migrate", "true");
#   defaults.put("spring.flyway.baseline-version", "2.0.0.040");
```

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「落点对齐既有文档体例——建议 `doc/project-refactor-plan/migration/2.0-ga-upgrade.md` 或并入 05/独立 `doc/migration-guide.md`，实施时定」 | 采用 `doc/project-refactor-plan/migration/2.0-ga-upgrade.md`（新建 `migration/` 子目录） | P3-1a-3 验收 §设计偏差已预判「如未来需要独立 `migration/` 目录（例如多任务汇总对外发布指南）可再拆出」——本任务正是该预判的兑现；05 §2 列「迁移指南」为交付物但未钉路径，`migration/` 子目录符合既有 `acceptance/` / `adr/` 体例；并入 05 会让路线图文档过长，独立 `doc/migration-guide.md` 脱离 `project-refactor-plan` 上下文不利追溯 |
| 「事件类型合并迁移说明纳入或链接 P3-1a-3 产出」 | 采用**链接摘要 + 决策表**，详细 4 步升级清单链接到 P3-1a-3 §迁移说明 | P3-1a-3 验收已含完整迁移说明（67–128 行），重写违反「单一来源原则」；指南提供决策表（是否需显式实现）+ 链接，业务方按需深读 |
| 「Outbox 迁移段落」 | 指南列脚本清单表（路径 + 内容摘要），**不复制 SQL 全文** | SQL 全文在源码（`db/migration/V2_0_0_0{50,51,52,53}__*.sql`），复制到指南会引入漂移风险；业务方按路径直查源码即可 |

## 已知遗留

1. **GA-3 配置参考已落地**——指南 §升级动作清单第 4 步原为前向链接（GA-3 未落地时改为链接到 09 计划段 + GA-0a fallback）。GA-3 落地后已回填为正式链接 [`配置参考 §② 启动校验`](../../migration/2.0-ga-config-reference.md#②-启动校验)，本遗留项闭合。
2. **2.x 退役时点未定**——§③ 全部 `@Deprecated` shim 标注「退役版本：2.x」，但 2.x 发布时点未在 05 路线图钉死。本指南仅承诺「2.0-GA 期间全部保留」，2.x 升级时再按「退役动作清单」清理。
3. **空库纯 Flyway 全量推迟**——§② 延后项，需 baseline CREATE 脚本 + 全应用 `ddl-auto=validate/none`，非 2.0-GA 范围（承 [P2-4 §设计偏差](../09-execution-plan-p2/p2-4-event-type-registry-flyway.md)）。

## Refs

- 计划章节：[09-GA §GA-2](../../09-execution-plan-ga.md)
- 路线图：[05 §2 兼容性 / 文档](../../05-roadmap.md)
- 交付物：[migration/2.0-ga-upgrade.md](../../migration/2.0-ga-upgrade.md)
- 前置：[GA-0a](./ga-0a-scan-pollution.md)（套件可干净运行后迁移路径可被冒烟坐实）
- 素材来源：[P1-7](../09-execution-plan/p1-7-split-starter.md) / [P2-4](../09-execution-plan-p2/p2-4-event-type-registry-flyway.md) / [P2-6](../09-execution-plan-p2/p2-6-outbox-stream-meta.md) / [P2-7](../09-execution-plan-p2/p2-7-received-event-idempotency.md) / [P3-1a-3](../09-execution-plan-p3-1a/p3-1a-3-converter-deprecation.md) / [P3-1b](../09-execution-plan-p3/p3-1b-topic-resolver-publish-path.md) / [GA-0b](./ga-0b-package-cycle-break.md)
- ADR：[ADR-0004 事件类型合并](../../adr/0004-event-type-hierarchy-merge.md)
