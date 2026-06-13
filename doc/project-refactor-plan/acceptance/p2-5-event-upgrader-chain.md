# P2-5 EventUpgrader + 事件 Schema 升级链（API + 纯 Java 默认 + fake codec 测试）

> 分支：`refactor/p2-5-event-upgrader-chain` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-5
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §5
> 依赖：P2-4（`EventTypeRegistry.findUpgrader` 签名）

## 任务摘要

落地事件 Schema 升级链（**只做 upgrader API + registry 查找 + fake codec 测试，不改生产序列化路径**）：定型 `EventUpgrader` 契约 + 新增 `EventUpgraderFactory`（`orion-event-core`，纯 Java）；实现 P2-4 留空的 `EventTypeRegistry.findUpgrader(type, from, to)`——按 `(eventType, fromVersion)` 分组、串成 `from→to` 复合升级链；时序照搬 Wow「先按 `schema_version` 升级 JSON 中间态、再 `resolve` 反序列化」。用 `orion-test-support-core` 的 fake codec + 升级断言 DSL 端到端验证。生产 Redis/Outbox 反序列化接入升级链留 **P2-8**。

## 实现摘要

主 commit：`c1979d8 feat(event): P2-5 EventUpgrader 升级链 + EventTypeRegistry.findUpgrader 落地`

### 1. EventUpgrader 契约 + 工厂（`orion-event-core`，纯 Java / 零 Spring）

| 文件 | 变更 |
| --- | --- |
| `event/core/registry/EventUpgrader.java` | P2-4 占位接口定型：新增 `eventType()` + `fromVersion()`（单步模型：升 `fromVersion → fromVersion+1`）；保留 `upgrade(json)`（JSON 中间态）+ `order()`（同步 tie-break） |
| `event/core/registry/EventUpgraderFactory.java` | 新增：`eventType→fromVersion→升级器` 索引；`findUpgrader(type,from,to)` 收集 `[from,to)` 区间升级器按 `(version, order)` 串成私有 `ChainEventUpgrader` 复合体；无适用升级器返回空 |
| `event/core/registry/DefaultEventTypeRegistry.java` | 新增 `(allowedPackages, EventUpgraderFactory)` 构造器；`findUpgrader` 委托工厂；旧构造器 → 空工厂（保持 P2-4 空行为） |
| `event/core/registry/EventTypeRegistry.java` | `findUpgrader` javadoc 更新（P2-5 已实现） |

### 2. Spring 装配（`orion-spring-boot-starter-core`）

| 文件 | 变更 |
| --- | --- |
| `starter/autoconfigure/EventTypeRegistryConfig.java` | 新增 `@Bean EventUpgraderFactory`（从所有 `EventUpgrader` bean 经 `ObjectProvider` 构造）；`eventTypeRegistry` bean 改为注入该工厂 |

### 3. 测试支撑（`orion-test-support-core`，无 JPA/Redis）

| 文件 | 变更 |
| --- | --- |
| `test/event/FakeEventJsonCodec.java` | 假 codec：事件 JSON ↔ Map（`GsonKit`），验证升级链端到端，不引入生产 codec（P2-8） |
| `test/event/EventUpgradeAssert.java` | 升级断言 DSL：`forRegistry(registry).upgradeAndDecode(type,from,to,json)` / `hasNoUpgrader(...)` |

## 验收清单（来自 09-execution-plan-p2.md §P2-5）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① `v1` 旧 JSON 经升级器变 `v2` 后 fake codec 成功解析 | ✅ | `EventUpgradeChainTest#v1JsonUpgradedToV2IsDecodable` |
| ② 无升级器时原样返回 | ✅ | `EventUpgradeChainTest#noUpgraderReturnsOriginalJson`、`EventTypeRegistryTest#findUpgraderReturnsEmptyWhenNoUpgraderRegistered` |
| ③ 多级升级（v1→v2→v3）按 order 顺序应用 | ✅ | `EventUpgradeChainTest#multiLevelUpgradeAppliedInVersionOrder`（v1 设 `trail=1`、v2 追加 `-2` → `1-2` 证明顺序） |
| ④ 升级只作用 JSON 中间态，不触碰 typed 对象 | ✅ | `EventUpgradeChainTest#upgradeOperatesOnJsonIntermediateWithoutTypedResolution`（未注册类型仍可升级，`resolve` 独立抛错） |
| ⑤ ArchUnit 验证 `orion-event-core` 不依赖 Spring | ✅ | `CoreModulesBoundaryTest`（event-core 仅 api+slf4j+lombok） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `EventUpgradeChainTest`（integration-test） | 纯逻辑单测 | 4 | ✅ |
| `FakeEventJsonCodecTest`（test-support-core） | 单测 | 2 | ✅ |
| `EventTypeRegistryTest`（integration-test） | 纯逻辑单测 | 9 | ✅ |
| `EventTypeRegistryConfigTest`（starter-core，含升级器工厂 bean） | ApplicationContextRunner | 3 | ✅ |
| `mvn -pl orion-test-support-core test` | 单测 | 12 | ✅ |
| `mvn -pl orion-spring-boot-starter-core test` | Spring slice | 12 | ✅ |
| `mvn -pl orion-integration-test test`（全量回归 + 边界 + 新 IT） | ArchUnit + Testcontainers IT | 99 | ✅ |
| `mvn -DskipTests install` | 全量 reactor 编译 + enforcer | reactor | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「按 `(eventType, fromVersion)` 注册，`@Order` 排序」 | **单步升级模型**：升级器声明 `fromVersion`（升 `fromVersion→fromVersion+1`），链由 `version` 升序为主序、`order()` 为同 version tie-break | 版本号即天然链序，比纯 `@Order` 手工排序更鲁棒；`order()` 仅处理同一 `fromVersion` 多升级器（罕见）。满足验收 ③「v1→v2→v3 顺序」 |
| `findUpgrader` 返回升级链 | 返回单个 `Optional<EventUpgrader>`（私有 `ChainEventUpgrader` 复合体，按序 `upgrade`） | 对齐 03 §5 / P2-4 既定签名 `Optional<EventUpgrader>`；复合体内部串链，调用方无感 |

## 已知遗留

1. **升级链完整性不校验** — `findUpgrader` 按收集到的区间升级器应用（lenient）；若 `[from,to)` 中间缺一环，按现有升级器尽力升级、不报错。**触发清理**：[P2-9](../09-execution-plan-p2.md) 集成加固可加链完整性/版本连续性断言。
2. **生产 codec 未接入升级链** — P2-5 仅以 fake codec 端到端验证。**触发清理**：[P2-8](../09-execution-plan-p2.md) `EventJsonCodec` 在 `decode(byte[], eventType, version)` 反序列化前调用 `findUpgrader().upgrade()` + `resolve()`，替换 fake codec 联测。
3. **`EventUpgrader` 单步语义无运行期强约束** — 约定每个升级器升一个版本，工厂不校验其 `upgrade` 实际产出版本。**触发清理**：P2-9 联测或后续可在 codec 接入点按 `schema_version` 校验。

## Refs

- 主 commit：`c1979d8 feat(event): P2-5 EventUpgrader 升级链 + EventTypeRegistry.findUpgrader 落地`
- 计划：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-5 · 抽象：[`../03-abstractions.md`](../03-abstractions.md) §5 · 参考 Wow `event/upgrader/*.kt`
- 下游：P2-8（生产 codec 接入升级链 + 替换 fake codec）· P2-9（升级端到端 IT 加固）
