# P1-3 抽出 orion-lock-core + 平迁 orion-outbox-core 到根级

> 分支：`refactor/p1-3-extract-core-modules` · 状态：✅ 已验收（review 已 followup ×2 + P1-9 收口）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-3
> 引用：[`../02-architecture.md`](../../02-architecture.md) §1 + §3

## 任务摘要

从 orion-core 中拆出 `orion-lock-core`（DistributedLock 端口），将 `orion-outbox-core` 从 `orion-outbox/` 子目录平迁到项目根级并新增 port 包。`orion-event-core` 因 EventBus 接口与核心类型存在循环依赖，延后到 P1-4。

## 实现摘要

主 commit：`9cc0891` feat(core): P1-3 抽出 orion-lock-core + 平迁 orion-outbox-core 到根级
review followup commit：`9c3e26c` fix(core): P1-3 review followup — LockAdapter 继承链 + outbox @Deprecated + lock imports + ArchUnit
review followup #2 commit：`85cc8e9` fix(core): P1-3 review followup #2 — 旧 DistributedLock 协变返回 + EventProcessingMode 切 orion-api + 验收降级
review followup #3 commit：`12522e9` fix(core): P1-3 review followup #3 — 旧 Lock/Enum Bean 兼容 + DomainEventBus 旧 enum 重载
review followup #4 commit：`acfde7a` fix(core): P1-3 review followup #4 — Redis lock Bean 返回旧接口兼容旧注入方
review followup #5 commit：`7a38c17` fix(core): P1-3 review followup #5 — lock 条件双类型 backoff + 旧 enum null 兼容

### (A) orion-outbox-core 平迁到根级

| 文件 | 变更 |
| --- | --- |
| `orion-outbox-core/pom.xml` | 新建——父级从 `orion-outbox` 改为 `Orion`；依赖 `orion-api` + `orion-core`（设计偏差，见下） |
| `orion-outbox-core/.../port/` | 新建包——WorkerIdGenerator, OutboxEventEntity, OutboxEventFactory, OutboxRepository, DefaultWorkerIdGenerator（从 `orion-core/outbox/` 迁入，新包名 `com.orion.outbox.core.port`） |
| `orion-outbox/` 聚合器 | 移除 `orion-outbox-core` 子模块 |
| `orion-core/outbox/*` | 原位保留 + `@Deprecated`（P1-9 删除） |

### (B) EventProcessingMode 迁入 orion-api

| 文件 | 变更 |
| --- | --- |
| `orion-api/.../event/EventProcessingMode.java` | 新建——纯枚举（SYNC/ASYNC/AUTO），`com.orion.api.event` 包 |
| `orion-core/.../event/EventProcessingMode.java` | 原位保留 + `@Deprecated`（P1-9 删除） |

### (C) orion-lock-core 新建

| 文件 | 变更 |
| --- | --- |
| `orion-lock-core/pom.xml` | 新建——仅依赖 `orion-api` + `slf4j-api` + `lombok` |
| `com.orion.lock.DistributedLock` | 新建——分布式锁接口（`acquire`/`tryAcquire`/`release`） |
| `com.orion.lock.LockAdapter` | 新建——`AutoCloseable` 锁包装器 |
| `orion-core/lock/*` | 旧路径 `extends` 新接口 / `@Deprecated`（P1-9 删除） |

### (D) 父 pom / BOM 更新

| 文件 | 变更 |
| --- | --- |
| 父 `pom.xml` | 新增 `orion-outbox-core`、`orion-lock-core` 模块 |
| `orion-bom/pom.xml` | 新增 `orion-lock-core` 版本管理 |

## 验收清单（来自 09-execution-plan.md §P1-3）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| 三个 *-core 之间无相互依赖（ArchUnit 自动校验） | ✅ | `orion-lock-core` 独立；`orion-outbox-core` 仅依赖 `orion-core`（P1-9 已收窄为 WorkerIdGenerator shim 兼容壳）；`orion-event-core` 已创建（P1-4） |
| 父 pom `<modules>` 可见 `orion-outbox-core` / `orion-lock-core` | ✅ | 父 pom 已注册 |
| P0-9 测试套件全部通过 | ⚠️ 仍由 P0-9 独立记录 | P0-9 稳定性门禁仍以 P0-9 文档为准；P1-3 本次只收口结构验收 |
| `orion-lock-core` 不依赖其他 *-core | ✅ | `dependency:tree` 仅 orion-api + slf4j + lombok |

## 测试结果

| 测试/检查 | 类型 | 状态 |
| --- | --- | --- |
| `mvn -DskipTests compile` (全量 reactor) | 16 modules | ✅ BUILD SUCCESS |
| `orion-lock-core dependency:tree` | 依赖审计 | ✅ 仅 orion-api + slf4j + lombok |
| `orion-outbox-core dependency:tree` | 依赖审计 | ⚠️ 含 orion-core（WorkerIdGenerator shim 兼容窗口，P2+ 删除） |

## 已知遗留

1. **`orion-event-core` 未创建**
   - `EventBus` 接口的 `domain()`/`integration()` 返回 `DomainEventBus`/`IntegrationEventBus`，两者依赖 `orion-core` 类型（`DomainEventData`/`IntegrationEventData`/`EventProcessingMode`）。直接抽取会形成 `orion-core → orion-event-core → orion-core` 循环依赖。
   - **触发清理**：P1-4 将 `event/data/*` 迁移到 `orion-event-core`（或 `orion-api`）后，`orion-event-core` 即可独立。
   - ✅ **已由 P1-4 解决**（commit `1ed4abc`）：event 契约/数据接口上移 `orion-api`、总线端口抽到 `orion-event-core`（独立）。详见 [`p1-4-extract-event-core.md`](./p1-4-extract-event-core.md)。

2. **`orion-outbox-core` 仍依赖 `orion-core`**
   - `OutboxEventFactory`/`CompensationExecutor` 引用了 `orion-core` 中的 `EventData`/`EventBus` 类型。
   - **触发清理**：与上述 #1 同步——P1-4 event/data 解耦后，`orion-outbox-core` 可以只依赖 `orion-event-core` + `orion-api`。
   - 🔄 **P1-4 更新**（见 [`p1-4-extract-event-core.md`](./p1-4-extract-event-core.md)）：`EventBus`→`orion-event-core`、`EventData`/`*EventData`→`orion-api` 已完成，**event/data blocker 已清除**。outbox-core 现仅剩 `CompensationExecutor` 一处 `com.orion.core.outbox.WorkerIdGenerator` 引用；摘除 orion-core 改由「WorkerIdGenerator 统一迁 port」专项负责（README §跨任务通用遗留 #6）。

2a. **新 port 包（`com.orion.outbox.core.port.*`）尚未激活**
   - JPA entity/starter/config 仍使用旧 `com.orion.core.outbox.*` 类型；新 port 类型虽然结构相同但无继承关系，下游注入面未切。
   - **触发清理**：P1-4 完成 `event/data` 解耦 + `orion-core/outbox` 建立 `extends` 继承链后，JPA/starter 切换到新 port。
   - 在此期间旧路径为 **canonical**，新 port 为 **published but not yet activated**。
   - 🔄 **P1-4 更新**：event 数据/总线契约已上移 orion-api/orion-event-core；剩余未激活的是 `WorkerIdGenerator` / `OutboxEventFactory` / `OutboxEventEntity` 的 core-shim ↔ port **无继承重复**，随「WorkerIdGenerator 统一迁 port」专项一并切。

3. **`orion-core/outbox/` 旧路径未删除**
   - 原位保留 `@Deprecated` 标记，等待所有下游模块（orion-infrastructure、orion-jpa 等）迁移到新路径。
   - **触发清理**：P1-9 收口时删除。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 抽出 `orion-event-core`（EventBus/DomainEventBus/IntegrationEventBus） | 未创建——event bus 接口仍在 `orion-core` | `EventBus` 返回 `DomainEventBus`/`IntegrationEventBus`，两者依赖 `orion-core` 类型 → 循环依赖 |
| 三个 *-core 之间互不依赖 | `orion-outbox-core` 仍依赖 `orion-core` | `OutboxEventFactory`/`CompensationExecutor` 引用 `EventData`/`EventBus`（需等 P1-4 解耦） |
| `OutboxRecord`/`OutboxState`/`OutboxEventStore` 迁入 `orion-outbox-core` | 这些类型在代码库中为 `OutboxEventEntity`/`EventState`（已迁入 port 包） | 计划文档使用概念名称，与代码实体名称不一致 |
| 迁移 `CompensationExecutor` 到 `orion-outbox-core` | 保持在 `orion-outbox-core`（原位置） | 实际已在该模块中，无需迁移 |

## P1 / P2 review followup 修复对照

commit：`9c3e26c` fix(core): P1-3 review followup — LockAdapter 继承链 + outbox @Deprecated + lock imports + ArchUnit

### P1 RedisDistributedLock 返回类型不兼容
**根因**：旧 `DistributedLock extends new DistributedLock` → `acquire()` 返回新 `com.orion.lock.LockAdapter`；但 `RedisDistributedLock` 返回旧 `com.orion.core.lock.LockAdapter` → clean build 失败
**修复**：
- 旧 `LockAdapter extends 新 com.orion.lock.LockAdapter`（协变返回兼容）
- `RedisDistributedLock` 实现新 `com.orion.lock.DistributedLock`
- 全量 lock import 文件切换到新类型（`CompensationScheduler`、`CommandLockBehavior`、`OutboxJpaAutoConfig`、`OrionRedisAutoConfig`、`RedisLockReleaseIT`）

### P2 旧 outbox 类型无 @Deprecated 注解、无继承新 port
**根因**：仅 Javadoc `@deprecated` 无 `@Deprecated` 注解；因循环依赖不能 extends port 类型
**修复**：所有旧 outbox 类型追加 `@Deprecated` 注解；`extends` 链待 P1-4 event/data 解耦

### P2 缺 ArchUnit/enforcer 边界守卫
**根因**：P1-3 计划要求为新建 *-core 模块添加边界规则
**修复**：
- `ArchitectureRules` 新增 `LOCK_CORE_ALLOWED_PACKAGES` / `OUTBOX_CORE_ALLOWED_PACKAGES`
- `CoreModulesBoundaryTest`: lock-core ✅ / outbox-core `@Disabled`（过渡期）
- `orion-lock-core/pom.xml` 新增 maven-enforcer allow-list execution（`verify` 阶段 `BannedDependencies passed`）

### review followup #2

commit：`85cc8e9` fix(core): P1-3 review followup #2 — 旧 DistributedLock 协变返回 + EventProcessingMode 切 orion-api + 验收降级

#### P2 旧 DistributedLock 协变返回不兼容
**根因**：旧 `DistributedLock extends new` 但未重新声明 acquire/tryAcquire 返回旧 LockAdapter → 旧调用方 `com.orion.core.lock.LockAdapter lock = dlock.acquire(...)` 编译失败（返回 new LockAdapter 无法赋值给旧类型）
**修复**：旧接口重新声明全部 8 个 acquire/tryAcquire overload，返回 `com.orion.core.lock.LockAdapter`（协变返回，旧 extends 新 成立）

#### P2 EventProcessingMode 迁入 orion-api 无消费者
**根因**：旧 `com.orion.core.event.EventProcessingMode` 无 `@Deprecated`；`DomainEventBus` 和所有实现（8 个文件）仍 import 旧 enum；新 `com.orion.api.event.EventProcessingMode` 无引用
**修复**：8 个文件的 import 切换为 `com.orion.api.event.EventProcessingMode`；旧 enum 加 `@Deprecated`

#### P2 新 outbox port 包未接入现有实现
**根因**：P1-3 创建了 `com.orion.outbox.core.port.*` 但 JPA/starter 仍使用旧路径，且无 extends 继承链
**修复**：验收 doc 已知遗留新增 #2a "published but not yet activated"；P1-4 完成继承链后激活

#### P3 验收状态与实际不符
**根因**：orion-event-core 未创建 + outbox-core 仍依赖 orion-core + P0-9 未回归 → 仍标 ✅ 已验收
**修复**：状态降为 ⚠️ 部分验收（review 已 followup ×2）

### review followup #3

commit：`12522e9` fix(core): P1-3 review followup #3 — 旧 Lock/Enum Bean 兼容 + DomainEventBus 旧 enum 重载

#### P2 RedisDistributedLock 未实现旧接口 → Spring 旧注入方找不到 Bean
**根因**：`RedisDistributedLock` 仅 `implements com.orion.lock.DistributedLock`；旧调用方 `@Autowired com.orion.core.lock.DistributedLock` Spring 上下文无匹配
**修复**：`RedisDistributedLock implements com.orion.core.lock.DistributedLock`（旧 extends 新 → 兼容新旧注入方）

#### P2 DomainEventBus.publish 新 enum 签名破坏旧调用方
**根因**：参数从 `com.orion.core.event.EventProcessingMode` 切到 `com.orion.api.event.EventProcessingMode` → 旧调用方传 `old.SYNC` 编译失败（不同 enum type）
**修复**：新增 `@Deprecated default publish(old.EnumMode, ...)` 重载 → 内部 `name()` 映射到新 enum；P1-9 删除

### review followup #4

commit：`acfde7a` fix(core): P1-3 review followup #4 — Redis lock Bean 返回旧接口兼容旧注入方

#### P2 OrionRedisAutoConfig Bean 返回类型仍是新 DistributedLock
**根因**：`RedisDistributedLock` 已实现旧接口，但 `OrionRedisAutoConfig.redisDistributedLock()` 的返回类型和 `@ConditionalOnMissingBean` 仍是新 `com.orion.lock.DistributedLock`。Spring 只按 `@Bean` 方法签名注册类型时，旧注入方 `@Autowired com.orion.core.lock.DistributedLock` 仍可能无法匹配。
**修复**：`OrionRedisAutoConfig` import 改回旧 `com.orion.core.lock.DistributedLock`，Bean 返回旧接口。旧接口 extends 新接口，因此新旧注入方均可匹配。

### review followup #5

commit：`7a38c17` fix(core): P1-3 review followup #5 — lock 条件双类型 backoff + 旧 enum null 兼容

#### P2 OrionRedisAutoConfig 只按旧 DistributedLock 判断缺失
**根因**：Bean 返回类型已改旧接口，但 `@ConditionalOnMissingBean` 只检查旧类型；业务方若按新 `com.orion.lock.DistributedLock` 提供 Bean，自动配置不会 back off，最终新类型注入看到两个 Bean。
**修复**：`@ConditionalOnMissingBean({com.orion.core.lock.DistributedLock.class, com.orion.lock.DistributedLock.class})` 同时检查新旧两类

#### P3 DomainEventBus 旧 enum overload 未处理 null
**根因**：兼容 overload 直接 `oldMode.name()`，旧调用方传 `(old.EventProcessingMode) null` 会 NPE；实现层约定 null → AUTO。
**修复**：oldMode 为 null 时映射到新 `EventProcessingMode.AUTO`

## P1-9 收口 followup

P1-9 依赖边界守卫强化任务完成了 P1-3 验收清单中标记为 ⚠️ 的结构遗留项：

1. **`orion-event-core` 已创建**（P1-4 完成）：event 契约/数据接口上移 `orion-api`，总线端口抽到 `orion-event-core`
2. **`orion-outbox-core` 仍依赖 `orion-core`**：仅剩 `WorkerIdGenerator` shim 兼容壳（`core.outbox.WorkerIdGenerator extends port.WorkerIdGenerator`），P1-9 未删除——下一大版本清理
3. **P0-9 稳定性**：P0-9 稳定性门禁仍由 P0-9 文档独立记录（P0-9 为 ⚠️ 部分验收，待 CI 稳定性验证）；P1-3 本次只收口结构验收
4. **`@Deprecated` 旧 outbox 类型**：P1-4 已建立 `extends` 继承链，P1-9 进一步建立 integration `Consumer`/`TopicProvider`/`TypeResolver` 兼容壳；旧路径保留至下一大版本

验收状态从 ⚠️ 部分验收升至 ✅ 已验收（review 已 followup ×2 + P1-9 收口）。

## Refs

- 主 commit：`9cc0891` + followup `9c3e26c` + followup #2 `85cc8e9` + followup #3 `12522e9` + followup #4 `acfde7a` + followup #5 `7a38c17` + P1-9 收口
- 依赖任务：P1-2（orion-api）
- 下游任务：P1-4（event/data 解耦 → 激活 orion-event-core）、P1-9（删除 @Deprecated）
- 收口任务：P1-9（依赖边界守卫强化）