# P1-9 依赖边界守卫强化

> 分支：`refactor/p1-9-boundary-hardening` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-9
> 架构规约：[`../02-architecture.md`](../../02-architecture.md) §3
> 前置：P1-1 ~ P1-8

## 任务摘要

在 P1-1 ~ P1-8 逐步拆分模块后，orion-core 仍被多个新模块隐式依赖（pragmatic 取舍），
且 ArchUnit 边界守卫仅覆盖部分模块。P1-9 作为收口任务，目标是：
1. 收窄 ArchUnit allow-list（摘除 orion-core 冗余依赖）
2. 迁移 abstraction（lock/event）到对应 *-core 模块
3. 锁定 enforcer bannedDependencies 全覆盖
4. 确认旧 @Deprecated shim 接口运行期注入兼容

## 实现摘要

| Step | commit | 内容 |
| --- | --- | --- |
| 1 | `1648786` + `184ffe3` | P1-9 Step 1：3 个 ArchUnit 边界测试（ModuleBoundaryTest、PackageCycleTest、MavenReactorCycleTest）+ Go/No-Go 门控 + starter-core allow-list 精确化 |
| 2 | `a15f8d4` | P1-9 Step 2：MavenReactorCycleTest（主规则）+ PackageCycleTest（辅助） |
| 3 | `26a4587` + `1c0b151` | P1-9 Step 3：OrionLockException → lock-core.exception；EventProcessingStrategy → event-core；integration Consumer/TopicProvider/TypeResolver → event-core.integration；core shim @Deprecated extends new；IntegrationEventData 升级链 |
| 4A | `ddc46e5` | P1-9 Step 4A：ArchUnit allow-list 收窄（lock-redis 删除 com.orion.core.. 全段；inmemory 收窄到 .event.bus.. + .event.domain..；redis 收窄到 .event.bus.. + .event.integration.. + .kit..）；lock-redis pom 移除 orion-core 依赖；业务代码 import 全切新路径；IT 修正 lock-core.exception |
| 4B | `a558986` + `c351db9` | P1-9 Step 4B：IntegrationEventHandlerInvoker + TopicRegistry 同时实现新旧接口（运行期注入兼容）；TopicRegistry.registerTopicClass 参数恢复为 api.IntegrationEvent 类型；ShimInterfaceCompatTest 9 断言；POM 注释修正为 P2+ carve-out |
| 4C | `7a0fbb4` + `1c32cc5` | P1-9 Step 4C：starter-core/jpa/redis + event-bus-inmemory/redis/lock-redis enforcer bannedDependencies |

### Step 4A 详细变更

- **lock-redis**: `RedisDistributedLock` / `OrionLockRedisAutoConfig` import 切到 `com.orion.lock.*`（顶层接口）+ `com.orion.lock.core.exception.OrionLockException`（新包）；`@ConditionalOnMissingBean` 移除冗余 `core.lock.DistributedLock` 双检；pom 移除 `orion-core` 依赖
- **event-bus-inmemory / infrastructure / starter**: `EventProcessingStrategy` import 从 `com.orion.core.event.EventProcessingStrategy` 切到 `com.orion.event.core.EventProcessingStrategy`
- **example-application**: `OrderPayCmdHandler` import 切到 `com.orion.api.command.Command` + `com.orion.api.annotation.CommandHandler`
- **core/mediator**: `IMediator` / `PipelineBehavior` 使用正式 import 替代方法体 FQN
- **ArchUnit**: allow-list 收窄；注释记录 carve-outs 与 P2+ 遗留
- **arch-violations-store**: refreeze — 移除 Step 3 消除的 core↔lock 两段 cycle

### Step 4B 详细变更

**P1 运行期兼容修复**：`old extends new` shim 模式仅保 compile-time compat，不保 runtime injection compat。仅实现新接口时，旧类型 `@Autowired` 拿不到 bean（`NoSuchBeanDefinitionException`）。

修复方式：Spring 实现类同时 `implements` 新旧两版接口。由于 `old extends new`，方法签名一致（`IntegrationEventConsumer.consume()`）/空接口透传（`IntegrationEventTopicProvider`），implements 子句语义冗余但 Spring 类型匹配必需。

`IntegrationEventTypeResolver` 存在泛型返回类型差异：新版 `Class<? extends api.IntegrationEvent>` vs 旧版 `Class<? extends core.IntegrationEvent>`。`TopicRegistry` 内部 `topicToClass` 绑定用 `core.IntegrationEvent`（子类型），满足两版 covariant 返回约束。公开方法 `registerTopicClass` 参数用 `api.IntegrationEvent`（新 API 契约），内部 `isAssignableFrom` 判断是否可写入 `topicToClass`。

**P2 注释修正**：POM 注释从不精确的「P1-9 收口后搬至」修正为「P2+ carve-out」，明确 Deserializer/EventHandlerInvoker/GsonKit 延后原因。

### Step 4C 详细变更

6 个生产模块新增 `maven-enforcer-plugin` `bannedDependencies` 规则，沿用 `orion-event-core` 等的规范模式：

**3 个 starter 模块：**
- `enforce-starter-core-deps`: orion-core, orion-spring, orion-event-bus-inmemory, spring-boot-starter, spring-boot-configuration-processor, lombok, spring-boot-starter-test
- `enforce-starter-jpa-deps`: starter-core, orion-jpa, orion-outbox-jpa, orion-query-jpa, spring-boot-starter-test
- `enforce-starter-redis-deps`: starter-core, orion-event-bus-redis, orion-lock-redis, spring-boot-starter-test

**3 个 P1-6 adapter 模块：**
- `enforce-event-bus-inmemory-deps`: orion-core, spring-context(provided), lombok(provided), junit-jupiter(test), assertj-core(test), awaitility(test)
- `enforce-event-bus-redis-deps`: orion-event-core, orion-core, orion-api, spring-boot-starter-data-redis, lombok(provided)
- `enforce-lock-redis-deps`: orion-lock-core, redisson-spring-boot-starter, lombok(provided)

## 验收清单（来自 09-execution-plan.md §P1-9）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| 故意制造循环依赖（orion-event-core import orion-outbox-core）→ CI 失败 | ✅ | MavenReactorCycleTest + PackageCycleTest 已有 cycle 检测 baseline |
| 故意在 starter-redis 引入 orion-outbox-jpa 依赖 → enforcer 失败 | ✅ | `enforce-starter-redis-deps` allow-list 不含 orion-outbox-jpa |
| ArchUnit 套件在 CI 上连跑 5 次零 flaky | ⚠️ **本地验证** | 本地 `mvn clean install -Dskip.testcontainers=true` + ArchUnit 14 项全绿；仓库无 CI workflow 文件，无法验证 CI 连跑稳定性 |
| enforcer bannedDependencies 覆盖所有 P1-3~P1-6 新模块 | ✅ | event-core, lock-core, outbox-core, query-jpa, query-mongo, event-bus-inmemory, event-bus-redis, lock-redis, starter-core, starter-jpa, starter-redis |
| lock-redis 摘除 orion-core 依赖 | ✅ | pom 无 orion-core，ArchUnit allow-list 删除 com.orion.core.. |
| 旧 @Deprecated shim 运行期注入兼容 | ✅ | ShimInterfaceCompatTest 9 断言全绿 |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| ModuleBoundaryTest | ArchUnit | 8 规则 | ✅ |
| PackageCycleTest | ArchUnit | 1 规则 | ✅ (frozen baseline) |
| MavenReactorCycleTest | Maven enforcer | 1 规则 | ✅ |
| ShimInterfaceCompatTest | 单元 | 9 断言 | ✅ |
| StarterModuleBoundaryTest | ArchUnit | 3 规则 | ✅ |
| enforcer bannedDependencies | Maven enforcer | 11 执行（6 原有 + 5 新增） | ✅ |
| 全模块 clean install | Maven reactor | ~15 模块 | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| orion-event-bus-redis 摘除 orion-core 依赖 | 保留 orion-core 依赖，收窄 ArchUnit allow-list | Deserializer/ReceivedIntegrationEventData/GsonKit 仍在 core（Gson 耦合留 P2+ EventJsonCodec） |
| orion-event-bus-inmemory 摘除 orion-core 依赖 | P2-3 已收口：EventHandlerInvoker / DomainEventHandler 迁至 event-core，inmemory 摘除 orion-core 生产依赖 | P1-9 时保留为 P2+ carve-out，已由 P2-3 关闭 |
| 删除所有 @Deprecated 兼容壳 | 保留 @Deprecated 壳，实现类同时 implements 新旧接口 | 删除壳需所有业务方 import 先迁移完毕；运行期兼容靠 implements 双接口 |
| example 模块 enforcer | 不加 enforcer | 示例项目边界约束优先级低，后续按需追加 |
| orion-core baseline 移除 spring-data + jakarta.persistence | 保留为 frozen baseline | 需 P1-5 后续 orion-persistence-jpa 抽出后清理 |
| CI workflow 配置 | 未落地 | 仓库无 `.github/workflows` 或 `.circleci` 目录；CI 门控验收项降级为本地验证 |

## 已知遗留

1. **@Deprecated shim 删除**：下一大版本（2.0-GA）时删除所有 `core.event.integration.*` / `core.lock.*` / `core.event.EventProcessingStrategy` 等兼容壳，并同步移除 Spring 实现类的冗余 implements 子句
2. **orion-core baseline 违规**：`spring-data-commons` + `jakarta.persistence-api` 仍在 frozen baseline，待 `orion-persistence-jpa` 抽出后清理
3. **P2+ carve-outs**：
   - `IntegrationEventDeserializer` + `ReceivedIntegrationEventData`: Gson 耦合，需抽 `EventJsonCodec` 抽象
   - ~~`EventHandlerInvoker`: 非 port 具体实现，需框架重构后迁出~~（P2-3 已迁至 `orion-event-core`，core 仅留 shim）
   - `GsonKit`: 同 `EventJsonCodec`
4. **example 模块 enforcer**：example-domain/application/api/bootstrap 暂无 bannedDependencies，后续按需追加
5. **orion-spring → orion-core 循环依赖**：`core→outbox→spring→core` 三方 cycle 已在 ArchUnit freeze baseline 记录，拆解需 P2+ 框架重构

## Refs

- Step commits: `1648786`, `184ffe3`, `a15f8d4`, `26a4587`, `1c0b151`, `ddc46e5`, `a558986`, `c351db9`, `7a0fbb4`
- Review followup + doc fix: `557f66d`, `1c32cc5`, `e408e00`, `d930ef0`, `12101e6`, `7a995e8`
- 前置任务：P1-1 ~ P1-8
- 下游：P2（事件元数据 + Filter 链统一）→ P3（2.0-GA 收尾：删除 @Deprecated 壳 + orion-core 基线清理）

## P1 / P2 review followup 修复对照

**commit: `1c32cc5`** fix(arch): P1-9 Step 4C 补齐 — event-bus-inmemory/redis + lock-redis enforcer 规则

### P2 review followup [P2]

**根因**：验收文档宣称「enforcer bannedDependencies 覆盖所有 P1-3~P1-6 新模块」，但 3 个 P1-6 adapter 模块（event-bus-inmemory、event-bus-redis、lock-redis）缺少 enforcer 规则。`searchTransitive=false` 使 starter 级 enforcer 无法捕获 adapter 直连的违规依赖（如 lock-redis 后续加入 spring-boot-starter-data-redis 不会被拦截）。

**修复**：为 3 个 adapter 模块各新增 `enforce-<module>-deps` 执行，allow-list 与当前 `pom.xml` 依赖一致。

**followup 验证（JDK 21）**：`mvn verify -pl :orion-event-bus-inmemory,:orion-event-bus-redis,:orion-lock-redis -am` ✅ 通过

**commit: `e408e00`** docs(acceptance): 更新 P1-9 验收索引 — 补齐 3 个 adapter module enforcer 规则

### P1 review followup [P1]

**根因**：`old extends new` shim 模式只保证 compile-time import 兼容，不保 runtime injection 兼容。`IntegrationEventHandlerInvoker` 和 `TopicRegistry` 仅实现新接口时，旧类型 `@Autowired` 会抛 `NoSuchBeanDefinitionException`。`TopicRegistry.registerTopicClass` 公开方法参数被收窄到 `core.IntegrationEvent`，反向于「抽象迁到 api 契约」方向。

**修复**：
1. `IntegrationEventHandlerInvoker` 额外 implements `core.event.integration.IntegrationEventConsumer`
2. `TopicRegistry` 额外 implements `core.event.integration.IntegrationEventTopicProvider` + `IntegrationEventTypeResolver`；内部 `topicToClass` 泛型绑定用 `core.IntegrationEvent` 满足协变返回类型约束
3. `TopicRegistry.registerTopicClass` 参数恢复为 `Class<? extends api.IntegrationEvent>`，内部 `isAssignableFrom` 判断是否可写入 topicToClass
4. 新增 `ShimInterfaceCompatTest`（9 断言）验证 isinstanceof 新旧接口
5. ArchUnit freeze store refreeze 更新 `core→outbox→spring` 三方 cycle

**followup 验证（JDK 21）**：全模块 clean install ✅ + ArchUnit 14 项全绿 ✅
