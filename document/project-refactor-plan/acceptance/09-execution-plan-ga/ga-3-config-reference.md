# GA-3 配置参考 + Lint 报错排查手册

> 分支：`main`（沿袭 GA-0a/0b/1/2 链式累加口径） · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-3
> 前置：[GA-0a](./ga-0a-scan-pollution.md)（套件可干净运行后配置项可被冒烟坐实）
> 交付物：[`../migration/2.0-ga-config-reference.md`](../../migration/2.0-ga-config-reference.md)（面向业务方的配置参考 + Lint 排查手册）
> 性质：**纯文档整合**——0 配置默认值变更、0 校验行为改动（红线）

## 任务摘要

产出面向业务方的 **`orion.*` 配置参考全表** + **常见启动/构建报错排查手册**。覆盖：① 三件套对外属性全表（7 个 `@ConfigurationProperties` 源类 + 1 个旧 Redis `Properties` 转发壳 + Flyway 默认值） ② 启动校验（`PublishedEventContractValidator` 3 条 fail-fast 规则 + `EventHandlerInvoker` 集成事件 handler 链 fail-fast） ③ Lint（Maven enforcer allow-list + ArchUnit 14 个测试类 + `FreezingArchRule` 冻结基线） ④ 7 类常见报错的症状-根因-处置。

**红线**：纯文档整合，不改任何配置默认值/校验行为。

## 实现摘要

主 commit：`12c29e4 docs(ga): GA-3 配置参考 + Lint 报错排查手册`
验收回填 commit：`b3f9525 docs(ga): GA-3 验收文档回填主 commit hash 12c29e4`
验收收口 commit：`65ab431 docs(ga): GA-3 验收收口 — 配置类计数与测试数校正`

### 1. 文档落点：`migration/2.0-ga-config-reference.md`（与 GA-2 迁移指南同目录）

指南落点 `doc/project-refactor-plan/migration/2.0-ga-config-reference.md`。与 GA-2 迁移指南（`migration/2.0-ga-upgrade.md`）同目录，承执行计划「落点对齐迁移指南体例」要求。姊妹文档互链。

### 2. 指南结构（4 节 + TL;DR + Refs）

| 节 | 内容 | 来源 |
| --- | --- | --- |
| TL;DR | 4 行总结（配置项/启动校验/Lint/易踩坑） | 聚合 |
| ① 配置参考全表 | 7 个 `@ConfigurationProperties` 源类逐项（属性/类型/默认值/说明）+ 1 个旧 Redis `Properties` 转发壳说明 + Flyway 默认值 + ExampleApp 示例 | 源码直查 |
| ② 启动校验 | `PublishedEventContractValidator`（3 条规则 + 扫描范围 fallback 语义 + 可复用 ArchUnit 规则）+ `EventHandlerInvoker`（集成事件 handler 链 fail-fast） | [P3-2b](../09-execution-plan-p3/p3-2b-contract-validation.md) + [P3-1a-2](../09-execution-plan-p3-1a/p3-1a-2-type-hierarchy-merge.md) |
| ③ Lint / 构建报错排查 | Maven enforcer（bannedDependencies allow-list + 12 模块级配置）+ ArchUnit（14 测试类 + `FreezingArchRule` 冻结基线 + 更新步骤） | 源码 + [GA-0b](./ga-0b-package-cycle-break.md) |
| ④ 常见报错排查 | 7 类（scan-packages 递归 / domain-repository 属性名 / flyway.enabled 默认 / H2 JSON 双重编码 / @ConditionalOnMissingBean 不退让 / FreezingArchRule 基线更新 / DomainEventHandler<集成事件> 被拒）症状-根因-处置 | [GA-0a](./ga-0a-scan-pollution.md) / [跨任务 #1](../README.md) / [GA-2](./ga-2-migration-guide.md) / [GA-1](./ga-1-performance-baseline.md) / [GA-0b](./ga-0b-package-cycle-break.md) / [P3-1a-2](../09-execution-plan-p3-1a/p3-1a-2-type-hierarchy-merge.md) |

### 3. 配置项全表覆盖（7 个 `@ConfigurationProperties` 源类 + 1 个 Redis 兼容壳 + 1 个 EnvironmentPostProcessor）

| Prefix | 类 | 暴露模块 | 属性数 |
| --- | --- | --- | --- |
| `orion` | `OrionProperties` | starter-core | 9（event-bus.* + event-store.*） |
| `orion.event` | `OrionEventProperties` | starter-core | 2（allowed-packages + scan-packages） |
| `orion.event.topic-registry` | `TopicRegistryProperties` | starter-core | 2 |
| `aurora.event.async` | `AsyncEventBusProperties` | starter-core | 4（**legacy typo prefix**） |
| `orion.jpa` | `OrionJpaProperties` | starter-jpa（经 orion-jpa） | 2（enabled + domain-repository） |
| `orion.outbox.scheduler` | `OutboxSchedulerProperties` | starter-jpa（经 orion-outbox-jpa） | 8 |
| `orion.redis.stream` | `RedisStreamProperties` | starter-redis（经 orion-event-bus-redis） | 11（含 recovery.* 子节） |
| `orion.redis.stream` | `com.orion.redis.config.properties.RedisStreamProperties`（`@Deprecated` 转发壳） | 旧 `orion-redis` 聚合壳 | 0 新属性（从新 primary bean 复制同一组配置） |
| `spring.flyway.*` | `OrionFlywayDefaultsEnvironmentPostProcessor` | starter-jpa | 3（enabled / baseline-on-migrate / baseline-version） |

### 4. 易踩坑三项专门澄清

| 易踩坑 | 澄清内容 | 指南位置 |
| --- | --- | --- |
| `scan-packages` 空 | `OrionEventProperties` 空 = 不扫描；但 `PublishedEventContractValidator` 空 fallback 到 `AutoConfigurationPackages`（语义不同）+ 递归扫子包 | §1.1 + §2.1 + §6.1 |
| `domain-repository` 属性名 | 正确名 `orion.jpa.domain-repository`（单数 kebab-case），非 `*-base-packages`（历史错误名静默禁用扫描） | §1.2 + §6.2 |
| `flyway.enabled` 默认 | `false`（opt-in），既有库用 JPA 事件链时必须 `=true`，否则 `V2_0_0_050` RENAME 不执行致历史行 `event_kind=null` | §1.2 + §6.3 |

额外澄清 1 项：`aurora.event.async` prefix legacy typo（非 `orion.event.async`）。

## 验收清单（来自 [09-GA §GA-3](../../09-execution-plan-ga.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① `orion.*` 配置项全表覆盖 starter-core/jpa/redis 三件套对外属性，默认值与 `*Properties` 源码一致 | ✅ | 指南 §① 含 7 个 `@ConfigurationProperties` 源类 + 1 个旧 Redis `Properties` 转发壳 + 1 个 EnvironmentPostProcessor，逐项列属性/类型/默认值/说明。默认值全部源自源码字段初始化器（如 `OrionEventProperties.scanPackages = new ArrayList<>()`、`OutboxSchedulerProperties.fixedDelay = 30000`、`RedisStreamProperties.streamKeyPrefix = "event:stream:"`、`OrionFlywayDefaultsEnvironmentPostProcessor` 三项 `addLast` 默认值） |
| ② 易踩坑三项（scan-packages 空 / domain-repository 属性名 / flyway.enabled）有专门澄清 | ✅ | 指南 §1.1 `⚠️ 易踩坑`（scan-packages 递归扫子包）+ §1.2 `⚠️ 易踩坑`（domain-repository 属性名 + flyway.enabled opt-in）+ §④ 6.1/6.2/6.3 三类报错排查专项。额外澄清 `aurora.event.async` legacy typo（§1.1） |
| ③ Lint 排查手册覆盖至少启动校验器/handler 链/enforcer/ArchUnit 四类报错的症状-根因-处置 | ✅ | 指南 §③ Maven enforcer（§3.1 症状-根因-处置）+ ArchUnit（§3.2 边界违规 + §3.3 FreezingArchRule 基线更新）+ §④ 7 类报错排查（含启动校验器 §6.1/6.7 + handler 链 §6.7 + enforcer §3.1 + ArchUnit §6.6）。四类全覆盖 + 额外 3 类（flyway/H2 JSON/@ConditionalOnMissingBean） |
| ④ 报错示例与各 acceptance 记录一致、无悬挂引用 | ✅ | 指南 §④ 7 类报错全部链接到对应验收（GA-0a / 跨任务 #1 / GA-2 / GA-1 / GA-0b / P3-1a-2）+ Refs 段列全部素材来源。无悬挂 markdown 链接——配置参考 §Refs 的 `ga-3-config-reference.md` 自指（本文件已存在），GA-2 迁移指南的前向链接已在 GA-3 落地后回填为正式链接 |
| ⑤ 红线：纯文档整合，不改任何配置默认值/校验行为 | ✅ | 本任务仅新增 2 个文档文件（`migration/2.0-ga-config-reference.md` + 本验收文档）+ 更新 README 索引 + 回填 GA-2 前向链接。无 .java / .sql / .xml（除 README.md）改动。`git diff --stat` 印证 |

## 验证

```bash
# 1. 配置项默认值与源码一致——抽查 3 个关键属性
grep -n 'scanPackages\|allowedPackages' orion-spring-boot-starter-core/src/main/java/com/orion/starter/properties/OrionEventProperties.java
# → private List<String> allowedPackages = new ArrayList<>();
#   private List<String> scanPackages = new ArrayList<>();

grep -n 'domainRepository\|enabled' orion-jpa/src/main/java/com/orion/jpa/config/properties/OrionJpaProperties.java
# → private boolean enabled = true;
#   private List<String> domainRepository = new ArrayList<>();

grep -n 'spring.flyway' orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionFlywayDefaultsEnvironmentPostProcessor.java
# → defaults.put("spring.flyway.enabled", "false");
#   defaults.put("spring.flyway.baseline-on-migrate", "true");
#   defaults.put("spring.flyway.baseline-version", "2.0.0.040");

# 2. 红线——0 代码/SQL/配置改动
git diff --stat HEAD~1 -- '*.java' '*.sql' 'orion-*/pom.xml' 'orion-*/src/main/resources/application*.yml'
# → 空（本 commit 仅 .md 改动）

# 3. 无悬挂引用——配置参考链接的验收文档全部存在
ls doc/project-refactor-plan/acceptance/{p3-2b-contract-validation,p3-1a-2-type-hierarchy-merge,ga-0a-scan-pollution,ga-0b-package-cycle-break,ga-1-performance-baseline,ga-2-migration-guide}.md
# → 全部存在

# 4. GA-2 前向链接已回填
grep -n 'ga-3-config-reference' doc/project-refactor-plan/migration/2.0-ga-upgrade.md
# → 应有正式 markdown 链接（不再是"待落地"纯文本）
```

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「落点对齐迁移指南体例——建议 `doc/project-refactor-plan/migration/` 或独立 `doc/config-reference.md`」 | 采用 `migration/2.0-ga-config-reference.md`（与 GA-2 迁移指南同目录） | 执行计划明示「落点对齐迁移指南体例」；GA-2 已建 `migration/` 子目录且 P3-1a-3 预判兑现；姊妹文档互链，业务方可配套阅读；独立 `doc/config-reference.md` 脱离 `project-refactor-plan` 上下文不利追溯 |
| 「配置项全表」 | 含 1 个非 `orion.*` prefix 的 `aurora.event.async`（legacy typo） | 该属性类确属 starter-core 对外暴露，虽 prefix 是历史 typo 但业务方仍需知道——指南标注 `⚠️ Legacy typo` 提示 2.x 改名 |
| 「启动校验器」 | 额外澄清 `PublishedEventContractValidator` 的 `scan-packages` 空 fallback 语义（与 `OrionEventProperties` 本身"空 = 不扫描"不同） | 验收口径要求"易踩坑项专门澄清"；两者空语义不同是 P3-2b review followup 的关键发现，业务方配置时易混淆 |

## 已知遗留

1. **`aurora.event.async` prefix legacy typo**——指南标注 `⚠️ Legacy typo`，2.x 统一改名为 `orion.event.async`。当前不改名（避免破坏既有业务配置），但业务方需知道正确 prefix。
2. **ArchUnit `FreezingArchRule` 冻结基线未清零**——`PackageCycleTest` 仍冻结 1 个 `core→outbox→core` 循环（`@Deprecated` `WorkerIdGenerator` shim，2.x 退役后清零）；`ModuleBoundaryTest` 仍冻结 `orion-core` 禁 Spring Data / JPA。P1-9 收口计划移除 `freeze(...)` wrapper 让所有违例硬 fail，未在本期范围。
3. **`orion.event-bus.*` / `orion.event-store.*` 与 `orion.event.*` prefix 分离**——`OrionProperties`（`orion` prefix + `EventBus`/`EventStore` 静态内部类）与 `OrionEventProperties`（`orion.event` prefix）是两个不同的属性类，业务方易混淆。指南 §1.1 注释提醒，但未合并（合并属 2.x 配置收敛）。

## Refs

- 计划章节：[09-GA §GA-3](../../09-execution-plan-ga.md)
- 路线图：[05 §2 文档](../../05-roadmap.md)
- 交付物：[migration/2.0-ga-config-reference.md](../../migration/2.0-ga-config-reference.md)
- 前置：[GA-0a](./ga-0a-scan-pollution.md)
- 素材来源：[P3-2b](../09-execution-plan-p3/p3-2b-contract-validation.md) / [P3-1a-2](../09-execution-plan-p3-1a/p3-1a-2-type-hierarchy-merge.md) / [GA-0a](./ga-0a-scan-pollution.md) / [GA-0b](./ga-0b-package-cycle-break.md) / [GA-1](./ga-1-performance-baseline.md) / [GA-2](./ga-2-migration-guide.md) / [跨任务遗留](../README.md)
- ADR：[ADR-0003 事件元数据窗口](../../adr/0003-event-metadata-window.md) / [ADR-0004 事件类型合并](../../adr/0004-event-type-hierarchy-merge.md)
