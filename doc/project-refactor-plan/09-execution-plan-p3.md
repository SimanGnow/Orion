# 09-P3 · 实施计划（P3 可执行任务清单 · 总线合并的分阶段启动）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md) · 同级：[`09-execution-plan.md`](./09-execution-plan.md)（P0/P1）· [`09-execution-plan-p2.md`](./09-execution-plan-p2.md)（P2）
> 驱动文档：[`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md) §4（分阶段落地）· [`10-event-model-comparison.md`](./10-event-model-comparison.md) §7.4 · [`03-abstractions.md`](./03-abstractions.md) §1/§4 · [`08-future-evolution.md`](./08-future-evolution.md) §1
> 上游裁决：[`adr/0001-event-bus-topology.md`](./adr/0001-event-bus-topology.md)（双总线边界冻结，P3-3 前不推翻）
> 参考实现：[`01-references.md`](./01-references.md) §2（Wow）· §1（eventuate-tram）
>
> **状态：草案 v9（已纳入 2026-06-20 计划评审 round 1-8 修订）。** 本文是 09 的 P3 续篇，承接 ADR-0002（统一事件总线设计）的分阶段落地。批准后：① 09 Chunk 3 P3 槽位补「总线合并里程碑 + 链接」指针（保留原「GA 收尾」条目不动）；② 补 [`../project-refactor-plan.md`](../project-refactor-plan.md) §1 导航行。
>
> **版本归属（用户裁决，2026-06-19）**：总线合并为 **2.x 后置**主线，遵循 ADR-0002「非 2.0 交付」定位。**2.0-GA 仍按双总线收尾发布**；原路线图 P3「2.0 GA 收尾」（性能基线 / 迁移指南 / 配置参考 / 发布 2.0-GA）作为**独立里程碑**，不并入本文档（见 §7）。
>
> **本期范围（用户裁决 Plan B，2026-06-20）**：**窗口期只做纯 additive 三任务**——topic 解析收口（`TopicResolver` 接生产调用点）+ 元数据载体（`@Published` + headers）+ 对外契约校验。**`IntegrationEvent extends DomainEvent` 类型合并移出窗口期**，单列为受控半破坏步骤（§7.1）；破坏性的单总线 / per-channel Outbox / LocalFirst（ADR-0002 §4 阶段三/四）保留门禁后里程碑（§7.2）。
>
> **v2 修订**（相对 v1，来自 2026-06-20 计划评审）：
> - **[P1] 类型合并移出窗口期（Plan B）**：原 v1 把 `IntegrationEvent extends DomainEvent`（阶段一）当「非破坏」放入窗口期。评审证伪——`api.DomainEvent.getArId()`/`getVersion()` 为抽象方法，会破坏外部直接实现 `api.IntegrationEvent` 的用户代码（编译），且合并后 `DomainEvent.class.isAssignableFrom(...)` 路由会把集成事件误分类（见 §7.1 N1）。本期回归真正 additive；类型合并单列受控步骤（§7.1）。
> - **[P1] TopicResolver 接生产调用点**：原 v1 只迁移 topic「解析位置」，未改消费点——`RedisEventBus.publish` 仍读 `payload.getTopic()`（[`RedisEventBus.java`](../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java) 发布路径），resolver 会成死代码。P3-1b 范围补「发布路径优先走 resolver/headers、`getTopic()` 仅 legacy fallback」。
> - **[P2] ADR 不用「局部 Accepted」**：改为**新增 ADR-0003（窗口期 additive 决策）Accepted**，ADR-0002 维持 Proposed（阶段一类型合并重标为半破坏受控步骤）。P3-0 范围相应调整。
> - **[P2] schemaVersion 校验锚点定死**：`@Published` 无 version 字段、版本元数据在 `@RegisteredEvent(type, version)`（[`RegisteredEvent.java`](../../orion-event-core/src/main/java/com/orion/event/core/registry/RegisteredEvent.java)，`orion-event-core`，非 api）。裁决：契约校验**要求 `@Published(delivery≠LOCAL)` 必带 `@RegisteredEvent`**（schemaVersion 由其提供），**不把版本元数据上提 orion-api**（避免 event-core→api 移动 + 维持 api 纯度）。`schemaVersion()` 上提事件契约的方案与类型合并一并评估（§7.1）。
> - **[P2] `partitionKey` 默认值对齐 P2-6**：`partitionKey` 默认 `arId`、**取不到回退 `event_id`**（复刻 P2-6 `stream_id` 派生口径，[`p2-6 验收`](./acceptance/p2-6-outbox-stream-meta.md)），消除集成事件无 `arId` 时的 null 污染。
>
> **v3 修订**（相对 v2，来自 2026-06-20 计划评审 round 2）：
> - **[P1] `TopicResolver` 模块边界可执行化**：v2「复用 `IntegrationEventTopicProvider` + `TopicRegistry`」越界——`TopicRegistry` 在 `orion-spring`（Spring 适配 + 旧 core 兼容接口 + `ApplicationListener`），而 event-core enforcer 仅允许 `orion-api`+slf4j+lombok（[`orion-event-core/pom.xml`](../../orion-event-core/pom.xml)）；且 `IntegrationEventTopicProvider.getTopics()` 是 topic 枚举、非 per-event 解析。改：`TopicResolver` 接口 + 纯 Java 默认实现在 event-core（仅读 `api.annotation.Subscribe` + 类名兜底），legacy `core` `@Subscribe` + `TopicRegistry` 在 spring/starter-core 以适配器装饰。见 P3-1b + §8 #13。
> - **[P1] 契约校验默认不漏扫**：v2 启动 fail-fast 若复用 `orion.event.scan-packages`（默认空=不扫描，[`OrionEventProperties.java`](../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/properties/OrionEventProperties.java)）则默认应用扫不到任何事件、形同虚设。改：**ArchUnit 规则为权威守卫**（构建期、不依赖 scan-packages），启动校验器扫描范围为空时回退 `AutoConfigurationPackages`（仓内 [`OrionHandlerBeanDefinitionRegistrar`](../../orion-spring/src/main/java/com/orion/spring/scan/OrionHandlerBeanDefinitionRegistrar.java) 已有先例）。见 P3-2b + §8 #14。
> - **[P2] 登记业务依赖契约**：`@Published`（api）与 `@RegisteredEvent`（event-core）分属两模块——「对外发布事件」业务模块须依赖 `orion-event-core`，「只发本地」仅需 `orion-api`。**已裁决维持现状**（不迁 `@RegisteredEvent` 到 api），显式登记此契约（§8 #7）。
> - **[P3] 修正 test-support-core 依赖表述**：v2「仅依赖 api/event-core」与现状不符——其 [`pom.xml`](../../orion-test-support-core/pom.xml) 仍依赖 `orion-core`/Gson/AssertJ/JUnit。改为「本任务新增 DSL **不引入 starter 依赖**」，现有依赖不在本任务清理范围。
>
> **v4 修订**（相对 v3，来自 2026-06-20 计划评审 round 3）：
> - **[P1] redis adapter standalone 不破坏**：v3「`RedisEventBus.publish` 改走注入的 `TopicResolver`」若做成强制构造注入，单独依赖 `orion-event-bus-redis`（无 starter-core，[`OrionEventBusRedisAutoConfig`](../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java) 自有 auto-config）时无 resolver bean → 启动破坏。改：`ObjectProvider<TopicResolver>` + `@ConditionalOnMissingBean` 兜底 event-core `DefaultTopicResolver`（adapter 已依赖 event-core）。见 P3-1b 验收⑦ + §8 #15。
> - **[P2] ArchUnit 权威面收窄**：v3「ArchUnit 扫描全部 `@Published`」对外部业务仓不成立——ArchUnit 是 `importPackages` 指定包（[`CoreModulesBoundaryTest`](../../orion-integration-test/src/test/java/com/orion/it/arch/CoreModulesBoundaryTest.java)），只守本仓。改：本仓 CI 以 ArchUnit 为权威，外部业务靠启动校验器 + test-support-core 导出的可复用 `ArchRule`。见 P3-2b + §8 #14。
> - **[P2] 修内部残留旧口径**：§4「与 P2 衔接」仍写「P3-1b 复用 `IntegrationEventTopicProvider`」，与 v3「不复用」矛盾，改为「同层协作但不复用」。
> - **[P3] P3-0 影响文件补 02-architecture.md**：依赖契约（对外发布须依赖 event-core）是 02 §1「业务仅引用 api」的例外，须回写 02，原 P3-0 影响文件漏列。
>
> **v5 修订**（相对 v4，来自 2026-06-20 计划评审 round 4）：
> - **[P1] redis fallback 改对象级、不注册 bean**：v4 用 `@ConditionalOnMissingBean(TopicResolver.class)` 在 redis auto-config 注册兜底 bean——但其 `@AutoConfigureBefore(OrionAutoConfig)`（[`OrionEventBusRedisAutoConfig.java`](../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java) 第 36 行）会抢先注册，令 starter-core 的 legacy/`TopicRegistry` 装饰 resolver 退让、starter-redis 只剩默认 resolver。改：redis auto-config 不注册 bean，`RedisEventBus` 持 `ObjectProvider<TopicResolver>` 在 publish 时惰性 `getIfAvailable(DefaultTopicResolver::new)`（非构造期解析）。见 P3-1b 验收⑦⑧ + §8 #15。
> - **[P1] 明确 topic 解析优先级**：v4 未写 `@Published.topic` 与 `@Subscribe`/类名的优先级。定死：`@Published.topic` > `@Subscribe` > 类名 > legacy `getTopic()`。见 P3-1b/P3-2a + §8 #16。
> - **[P2] test-support-core 补 ArchUnit 依赖**：导出可复用 `ArchRule` 需 `archunit` 依赖（当前仅 [`orion-integration-test/pom.xml`](../../orion-integration-test/pom.xml) 有，test-support-core 无）。P3-2b 影响文件补 `orion-test-support-core/pom.xml`，新增的是测试支撑库依赖、非 starter 依赖（版本归 orion-bom）。
>
> **v6 修订**（相对 v5，来自 2026-06-20 计划评审 round 5）：
> - **[P1] topic 优先级：类名不得先于 legacy `@Subscribe`**：v5 链「api `@Subscribe` > 类名 > legacy getTopic()」在 standalone redis（无 starter-core 装饰器）下，event-core 默认 resolver 的类名兜底总返回值、`getTopic()`（唯一识别 legacy `core.@Subscribe`，[`IntegrationEvent.java`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java) 第 45 行）永不执行，致 legacy 自定义 topic 被类名覆盖。改：链为 `@Published.topic > api.@Subscribe > legacy core.@Subscribe > 类名`，默认 resolver 把 legacy+类名 tail 委托 `getTopic()`。见 P3-1b 验收⑨ + §8 #16。
> - **[P1] @Published.topic 接入 TopicResolver 本身**：v5「MetadataResolver 前置 @Published.topic」会让发布路径（`RedisEventBus→TopicResolver`）取不到——改为 `@Published.topic` 接入 `TopicResolver`，headers 与发布路径同源。见 P3-2a。
> - **[P2] ArchUnit 坐标/BOM 对齐**：导出 main-API `ArchRule` 需 compile 级 `com.tngtech.archunit:archunit`（核心库），而 BOM 当前仅管 `archunit-junit5`（[`orion-bom/pom.xml`](../../orion-bom/pom.xml)）。P3-2b 影响文件补：test-support-core 加核心 `archunit`（compile）+ `orion-bom` 补其 dependencyManagement（与 junit5 同版本）。
>
> **v7 修订**（相对 v6，来自 2026-06-20 计划评审 round 6）：
> - **[P3] TopicResolver 默认实现描述补 `@Published.topic`**：P3-1b 模块边界句原只写「读 `api.@Subscribe` + `getTopic()` 兜底」，未提 `@Published.topic`，易误读为 `@Published.topic` 仅作用 metadata header、不参与 Redis stream topic 决策。补：默认实现读 `api.@Published.topic`（最高，P3-2a 接入）/ `api.@Subscribe`，legacy `core.@Subscribe` + 类名经 `getTopic()` fallback；`@Published.topic` 经 `TopicResolver` 参与 stream topic 决策。范围/影响文件已同步（§8 #16 不变）。
>
> **v8 修订**（相对 v7，来自 2026-06-20 计划评审 round 7）：
> - **[P1] 修任务顺序编译矛盾**：v7 让 P3-1b 默认 resolver 读 `api.@Published.topic`，但 `@Published` 是 P3-2a 才引入、依赖图 P3-1b→P3-2a——P3-1b 引用未存在注解无法编译。改：**P3-1b 只实现 `api.@Subscribe` + `getTopic()` legacy 支**，`@Published.topic` 最高级由 P3-2a 扩展同一 `TopicResolver` 接入；`@Published.topic` 相关验收归 P3-2a。见 P3-1b/P3-2a + §8 #13/#16。
> - **[P2] 跨进程 topic 红线 vs fallback 链消歧**：10 §7.4.2「对外必显式 `@Published(topic)`」与 fallback 链冲突。裁决：**fallback 链只服务 legacy 非 `@Published` 事件**；`@Published(delivery≠LOCAL)` 必显式 `@Published.topic`、空则 fail-fast、不回退（10 §7.4.2 红线不动）。见 §8 #16 + P3-2a/P3-2b。
> - **[P2] `RedisEventBus` 构造器兼容**：新增 `ObjectProvider<TopicResolver>` 不改旧 3 参 public 构造器——保留旧构造器（委托空 provider）+ 新增 4 参供 auto-config。见 §8 #17。
> - **[P3] 同步决策 #13 旧口径**：#13 仍写「读 api.annotation.Subscribe + 类名兜底」，与 #16/正文不一致，已同步。
>
> **v9 修订**（相对 v8，来自 2026-06-20 计划评审 round 8）：
> - **[P3] 红线表述收紧（new vs legacy）**：P3-2b 红线与 §8 #8 原写「跨进程必显式 `@Published`，绝不静默走分布式」（绝对口径），与保留的 legacy 非 `@Published` 事件 `getTopic()` 分布式兼容路径（§8 #16②）字面冲突，验收易把 legacy fallback 误判违规。改：红线收窄为「**新模型 / 新业务事件**跨进程必显式 `@Published(topic)`；**legacy `IntegrationEvent` 兼容路径为显式例外、仅保留一个大版本**（随 `generateTopic()` `@Deprecated` 退役）」。10 §7.4.2 北极星不动。

---

## 0. 触发条件确认

| 条件 | 状态 | 依据 |
| --- | --- | --- |
| P2 全部完成（ADR-0002 §5 门禁①） | ✅ | [`acceptance/README.md`](./acceptance/README.md) P2-1~P2-11 全 ✅ |
| P0-9 故障注入套件保持绿（连跑 5 次零 flaky） | ✅ | [`acceptance/p0-9-fault-injection-it-suite.md`](./acceptance/p0-9-fault-injection-it-suite.md) |
| P2-9 加固套件保持绿 | ✅ | [`acceptance/p2-9-p2-it-hardening.md`](./acceptance/p2-9-p2-it-hardening.md) |
| 窗口期任务为纯 additive（无破坏、无需触发信号） | ✅ | 本期三任务（topic 收口 / `@Published` / 契约校验）均 additive + opt-in，见 §1 / §6 |

> **窗口期实证**：全仓 **0 个 `IntegrationEvent` 业务子类、0 个 `IntegrationEventConverter` 实现**（2026-06-19 代码复核确认仍成立），对照 ADR-0002 §1.2 记录的 12 个 `DomainEvent` 子类。当前是合并阻力最低的窗口期——一旦业务批量使用 converter / 集成事件，迁移成本随用例数线性上涨。**但「阻力低」不等于「非破坏」**：类型合并仍会破坏已发布 api 契约的外部直接实现者 + 改变 `isAssignableFrom` 路由（§7.1），故移出窗口期受控进行。

---

## 1. P3 本期目标与范围

P3 本期 = **总线合并的「窗口期 additive 开局」**，只做不改任何现有行为、对业务零强制的铺垫，**不动发布模型**（双总线 + AFTER_COMMIT 维持，ADR-0001 边界在 P3-3 前不推翻）、**不动类型层级**（`IntegrationEvent` 仍 sibling）：

1. **topic 解析收口（ADR-0002 §4 阶段一的 additive 部分）**：把 topic 推断从 `core.event.integration.IntegrationEvent` 构造函数迁出为 `TopicResolver`，**并把发布路径的 topic 消费点切到 resolver/headers**（`getTopic()` 降级 legacy fallback），使 resolver 真正生效。不动类型层级。
2. **元数据载体（ADR-0002 §4 阶段二）**：`@Published` 注解 + 最小事件 headers 载体（routing 元数据）；默认值红线（`delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`→回退 `event_id`，10 §7.4.2 + P2-6 口径）。**仅声明 + 解析为 headers，不接发布扇出**。
3. **对外契约校验（ADR-0002 §4 阶段二）**：ArchUnit + 启动扫描，兑现 10 §7.4.3「不靠类型、靠声明 + 静态/启动校验」，补回路径 B 丢失的「误发到 MQ」防护。

### 1.1 任务编号 ↔ ADR-0002 §4 阶段映射

| 本文任务 | ADR-0002 §4 阶段 | 性质 | 归属 |
| --- | --- | --- | --- |
| **P3-0** 立 ADR-0003 + 回写 ADR-0002 | —（门禁裁决） | 非编码 | 本期 |
| **P3-1b** topic 迁出构造函数 → `TopicResolver`（接生产点） | 阶段一 类型收敛（additive 部分） | additive | 本期 |
| **P3-2a** `@Published` 注解 + 事件 headers 载体 + 默认值红线 | 阶段二 元数据载体 | additive | 本期 |
| **P3-2b** 对外事件契约校验（ArchUnit + 启动扫描） | 阶段二 元数据载体 | additive | 本期 |
| **P3-1a** `IntegrationEvent extends DomainEvent` + invoker/`isAssignableFrom` 收口 | 阶段一 类型收敛（破坏部分） | **半破坏** | **受控步骤（§7.1）** |
| ~~P3-3 单总线 + per-channel Outbox~~ | 阶段三 | 破坏 | **门禁后里程碑（§7.2）** |
| ~~P3-4 LocalFirst + 双层去重~~ | 阶段四 | 破坏 | **门禁后里程碑（§7.2）** |

> **阶段一被拆分**：ADR-0002 §4 的「阶段一 类型收敛」内含两类改动——topic 迁出（additive）+ 类型父子合并（半破坏）。Plan B 把 additive 部分（P3-1b）留在窗口期、破坏部分（P3-1a）移到受控步骤。落地 10 §7.4.6 步骤 1 时同步拆分：**元数据载体 + topic 解析两个 additive 半边在本期完成；「单一事件类型」延到 §7.1**。

收口 [`10-event-model-comparison.md`](./10-event-model-comparison.md) §7.4.6 落地顺序步骤 1 的 additive 半边。**不做**（本期边界，见 §7）：`IntegrationEvent extends DomainEvent` 类型合并、单一 `EventBus.publish(E)` 入口、`DeliveryRouter` 扇出、`channel` 列迁移、`OutboxEventService` 状态机键扩展、`DomainEventBatchProcessor` 双产物收敛、LocalFirst 双投递。

---

## 2. 参考项目可借鉴点（带文件出处）

> Wow 提供「单一事件对象 + 注解声明跨进程意图 + LocalFirst」范本（API 面）；eventuate 提供「事件即对外、Outbox 为真相源」工程证据（可靠性面）。Orion **本期只取「topic 解析迁出 + 元数据声明 + 契约校验」三个 additive 面**，类型合并与发布模型合并均推迟（§7）。逐文件核实记录见 ADR-0002 §3。

| 借鉴点 | 参考载体 | 关键签名/字段 | Orion 落点 |
| --- | --- | --- | --- |
| topic 解析迁出构造函数 | 10 §7.4.1（topic 硬编码在 `generateTopic()`） | 由元数据/路由解析替代 | **P3-1b**（本期） |
| 注解声明跨进程意图 | Wow LocalFirst + metadata；ADR-0002 §2.2 | `@Published(delivery, topic)`，默认 LOCAL 零配置 | **P3-2a**（本期） |
| 元数据路由（header 而非类型） | Wow `MetadataSearcher.isLocal()` | header 标记决定通道，运行时可覆盖 | **P3-2a**（本期，解析不扇出） |
| 事件元数据模型 + 默认值 | Wow `EventMetadata.kt`；10 §7.4.2 | `delivery/mode/partitionKey/topic` + 默认值红线 | **P3-2a**（本期） |
| 事件即对外的契约稳定性 | eventuate `DomainEvent` marker；10 §7.4.3 | 对外事件字段须契约稳定 | **P3-2b**（本期） |
| 单一事件类型（无类型分流） | Wow `wow-core/.../event/DomainEventBus.kt` | 仅 `DomainEvent`，三形态仅差异 | P3-1a（**受控步骤 §7.1**） |
| converter 降级为可选 | ADR-0002 §2.6 / §7.4.5 | 「类型必经」→「外部 schema≠内部才插入」 | P3-1a（**受控步骤 §7.1**） |

**关键取舍**：① Wow 全响应式——Orion 维持**同步签名**（03 文档头红线），本期不引入 Reactor。② Wow 单总线 + 元数据扇出——本期**只做元数据声明 + topic 解析，不做扇出**（扇出 = 门禁后 P3-3 的 `DeliveryRouter`）。③ eventuate「全 Outbox / 本地也走 broker」——不抄（ADR-0001 否决 C，AFTER_COMMIT 低延迟红线，05 §2）。

---

## 3. 任务清单（P3 本期落地任务 4 个 = P3-0 / P3-1b / P3-2a / P3-2b · 范围 / 影响文件 / 验收标准 / 依赖 / 引用，1-3 天粒度）

> 分支 `refactor/p3-{编号}-{kebab}`，验收文档 `acceptance/p3-{编号}-{kebab}.md`，落 commit 即写验收。

### P3-0 立 ADR-0003（窗口期 additive 决策）+ 回写 ADR-0002（ADR，非编码）

- **范围**：新增 **ADR-0003「事件元数据载体 + topic 解析收口（窗口期 additive）」**，状态 **Accepted**，承接本期三任务（topic 解析收口 / `@Published` + headers / 契约校验）的裁决：① 默认值红线（`delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`→回退 `event_id`）；② topic 发布路径消费点切换（resolver/headers 优先、`getTopic()` legacy fallback）；③ schemaVersion 校验锚点 = `@Published(≠LOCAL)` 必带 `@RegisteredEvent`，不上提 api；④ 本期范围红线（不动发布模型 / 不动类型层级 / 0 DB 迁移 / 全 additive+opt-in）。**回写 [ADR-0002](./adr/0002-unified-event-bus-design.md)**：维持 **Proposed**；§4 阶段一拆为「additive 部分（本期 ADR-0003）+ 半破坏类型合并（受控步骤 §7.1，重标严重度 + 列 N1/N3 前置）」；§5 门禁保留给阶段三/四。回写 03 §1（父子签名标注「延后到受控步骤，本期不动类型层级」）、10 §7.4.6（步骤 1 additive 半边进行中）、05 路线图（P3 槽位补总线合并条目）。
- **影响文件**：新增 [`adr/0003-event-metadata-window.md`](./adr/0003-event-metadata-window.md)；改 [`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md)（§4 阶段一拆分 + §5 措辞）；[`02-architecture.md`](./02-architecture.md) §1（补「对外发布事件模块依赖 `orion-event-core`」例外，纠正「业务仅引用 api」旧表述/依赖图）；[`03-abstractions.md`](./03-abstractions.md) §1；[`10-event-model-comparison.md`](./10-event-model-comparison.md) §7.4.6；[`05-roadmap.md`](./05-roadmap.md) §1；本文件接入 [`../project-refactor-plan.md`](../project-refactor-plan.md) §1 + [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3 指针。
- **验收标准**：①ADR-0003 Accepted，明确本期 additive 范围 + 三条裁决 + 范围红线；②ADR-0002 维持 Proposed，阶段一拆分（additive vs 半破坏）写清，N1（`isAssignableFrom` 误分类）/N3（签名口径）列为类型合并前置；③`@Published(≠LOCAL)` 必带 `@RegisteredEvent` 的锚点裁决写死，明确不上提 api；④`partitionKey` 默认值口径与 P2-6 `stream_id` 一致（arId→event_id）；⑤03/10/05 口径同步，无悬挂引用；⑥**02 §1 补「对外发布事件模块依赖 `orion-event-core`」例外**，旧「业务工程仅引用 orion-api」表述/依赖图不再误导（依赖契约见 §8 #7）。
- **依赖**：P2 全部 ✅（已满足）。
- **引用**：ADR-0002 §4/§5；ADR-0001（边界冻结）；10 §7.3/§7.4；P2-6 派生口径。

### P3-1b topic 迁出构造函数 → `TopicResolver`（接生产调用点）

- **范围**：把 `core.event.integration.IntegrationEvent` 构造函数内 `generateTopic()`（解析 `@Subscribe` / 默认类名推断，[`IntegrationEvent.java`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java) 第 20 行 `this.topic = generateTopic()`）迁出为独立 **`TopicResolver`** 解析策略（10 §7.4.2）。**模块边界（修正 v2 越界缺陷）**：`TopicResolver` 接口 + 纯 Java 默认实现落 `orion-event-core`，**P3-1b 默认实现只读 `api.@Subscribe` + `getTopic()` fallback**（legacy `core.@Subscribe`→类名，修正 v5 类名抢先缺陷，见 §8 #16）（event-core enforcer 仅允许 `orion-api` + slf4j + lombok，[`orion-event-core/pom.xml`](../../orion-event-core/pom.xml)）。**`@Published.topic` 不在 P3-1b**——`@Published` 由 P3-2a 引入，届时 P3-2a **扩展本 `TopicResolver`** 把 `@Published.topic` 接为最高优先级（**经同一 `TopicResolver` 参与 Redis stream topic 决策、非仅 metadata header**），避免 P3-1b 反向编译依赖未存在的注解（修正 v7 任务顺序矛盾）。**不复用 `TopicRegistry`**——它在 `orion-spring`、实现旧 `core` 兼容接口 + `ApplicationListener`（Spring 适配层，event-core 引它即越界 + 触发 enforcer）；现有 `IntegrationEventTopicProvider.getTopics()` 是 topic 枚举、非 per-event 解析，形态不符，亦不复用。旧 `core.application.annotation.@Subscribe` 解析 + 既有 `TopicRegistry` 在 `orion-spring`/starter-core 以**适配器装饰** event-core 默认 resolver。**解析规则（两支，§8 #16）**：**`@Published` 事件**——topic = `@Published.topic`，`delivery≠LOCAL` 必非空、否则 fail-fast（P3-2b），**不回退** `@Subscribe`/类名（遵 10 §7.4.2「对外必显式 topic」红线）；**legacy 非 `@Published` 事件**——topic = `getTopic()`（api `@Subscribe`→legacy `core.@Subscribe`→类名，**类名最内层、绝不先于 legacy**）。P3-1b 实现 legacy 支；`@Published` 支由 P3-2a 接入。**关键（修正 v1 死代码缺陷）**：把**发布路径的 topic 消费点**从 `RedisEventBus.publish` 的 `event.getPayload().getTopic()`（[`RedisEventBus.java`](../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java) 第 45 行 `buildStreamKey(...getTopic())`）切换为**优先 `TopicResolver` 解析**，`getTopic()` 降级为 legacy fallback（旧子类构造器仍写 `topic` 字段，resolver 取不到时回退）。**装配（修正 v3→v5 ordering 缺陷）**：redis auto-config **不注册** fallback `TopicResolver` bean——因其 `@AutoConfigureBefore(OrionAutoConfig)`（[`OrionEventBusRedisAutoConfig.java`](../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java) 第 36 行）会**抢先**于 starter-core，使其 legacy/`TopicRegistry` 装饰 resolver 因 `@ConditionalOnMissingBean` 退让、starter-redis 只剩默认 resolver。改为：`RedisEventBus` 新增带 **`ObjectProvider<TopicResolver>`** 的构造器，**publish 时惰性** `getIfAvailable(DefaultTopicResolver::new)`（**非构造期**解析——确保 starter-core 后注册的装饰 resolver 在 publish 时可见），再无则 `getTopic()`；**保留旧 3 参构造器**（内部委托空 provider，旧 public 签名零破坏，§8 #17），auto-config 用新构造器。既保仅加载 redis auto-config 也能启动发布，又保 starter-redis 下仍用装饰 resolver。**保持同步签名、零 Reactor**。topic 本期仍是 `IntegrationEvent` 契约字段——只迁「解析 + 消费」，不改「类型层级」。
- **影响文件**：`orion-event-core`（新 `integration/TopicResolver` 接口 + P3-1b 纯 Java 默认实现，**仅依赖 `orion-api`**：读 `api.@Subscribe` + `getTopic()` fallback（legacy `core.@Subscribe`→类名，§8 #16）；**`@Published.topic` 不在 P3-1b、由 P3-2a 扩展接入**，过 event-core enforcer）；`orion-event-bus-redis`（`RedisEventBus` **新增带 `ObjectProvider<TopicResolver>` 的构造器**、publish 时惰性 `getIfAvailable(DefaultTopicResolver::new)`→`getTopic()` fallback；**保留旧 3 参构造器**（`redisStreamService`/`properties`/`codec`，内部委托空 provider，public 签名零破坏，§8 #17），auto-config 用新构造器；`OrionEventBusRedisAutoConfig` **不注册** TopicResolver bean，避免 `@AutoConfigureBefore` 抢占 starter-core 装饰 resolver）；`orion-spring`（`TopicRegistry` 改为 `TopicResolver` 的 Spring 适配装饰器，补 legacy `core.application.annotation.@Subscribe`）；`orion-core`（`event/integration/IntegrationEvent.java` 构造函数 `generateTopic` 私有路径 `@Deprecated` + 降级回退）；`orion-spring-boot-starter-core`（`TopicResolver` 链装配 bean）；`orion-integration-test`（解析迁移 + 发布路径消费点回归用例）。
- **验收标准**：①`@Subscribe` 自定义 topic / 默认类名推断在 `TopicResolver` 下与旧构造函数等价（对拍单测）；②**`RedisEventBus` 发布 stream key 实际来自 `TopicResolver`**（注入打桩 resolver 改变 topic → stream key 随之变；证明非死代码）；③旧子类不接 resolver 时 `getTopic()` fallback 仍解析正确（`RedisStreamFidelityIT` 回归）；④新旧 `@Subscribe`（`api.annotation` 走 event-core 默认 resolver / `core.application.annotation` 走 spring 适配装饰器）均命中；⑤同步签名、无 Reactor 依赖引入；⑥`orion-event-core` 的 `TopicResolver` 默认实现 enforcer 通过（仅 `orion-api` + slf4j + lombok），未引入 `orion-spring` / `TopicRegistry`（ArchUnit + enforcer）；⑦**仅加载 `OrionEventBusRedisAutoConfig`（无 starter-core）也能启动并发布**——`ObjectProvider.getIfAvailable(DefaultTopicResolver::new)` 对象级兜底，redis auto-config 不注册 resolver bean、无 bean 缺失（auto-config 切片测试）；⑧**starter-redis 场景 publish 实际用 starter-core 装饰 resolver**（含 legacy core `@Subscribe`），不被 redis 默认抢占（惰性解析回归 IT）；⑨**standalone redis（无 starter-core）+ legacy `core.@Subscribe` 自定义 topic → 解析为自定义 topic、不回退类名**（修正 v5 类名抢先缺陷的切片测试）。
- **依赖**：P3-0。
- **引用**：10 §7.4.2（topic 来源迁移）；ADR-0002 §4 阶段一（additive 部分）；ADR-0003；03 §1。

### P3-2a `@Published` 注解 + 事件 headers 载体 + 默认值红线

- **范围**：在 `orion-api` 落地 **`@Published(delivery, topic, mode)`** 注解 + `delivery` 枚举（`LOCAL`/`DISTRIBUTED`/`LOCAL_FIRST`）+ 最小**事件 headers 载体**（03 §1 `Message<H,P>` / `MessageHeaders` 仍是草案、未进代码——本任务只落地承载 routing 元数据的最小 `MessageHeaders` 事件子集，**不做完整 `Message<H,P>` 重构**，避免范围蔓延）。`MetadataResolver`（纯 Java，`orion-event-core`）把 `@Published` 解析为 headers；**把 `@Published.topic` 最高优先级接入 `TopicResolver` 本身**（而非仅在 MetadataResolver 内前置——否则发布路径 `RedisEventBus→TopicResolver` 取不到 `@Published.topic`，评审 round5 补漏），topic header 与发布路径取自同一 `TopicResolver`，优先级链见 §8 #16。**默认值红线（10 §7.4.2 + P2-6 口径）**：`delivery` 默认 `LOCAL`、`mode` 默认 `AUTO`（复用 `api.event.EventProcessingMode`）、`partitionKey` 默认 `arId`、**取不到回退 `event_id`**（对齐 P2-6 `stream_id` 派生，化解集成事件无 `arId` 的 null 污染）、**`@Published` 事件 `topic` 仅 `delivery≠LOCAL` 时需要，且必显式 `@Published.topic`、不回退 `@Subscribe`/类名（10 §7.4.2 红线，缺失 fail-fast 交 P3-2b）；legacy 非 `@Published` 事件仍走 `getTopic()` 链**。**关键约束**：零元数据事件解析结果行为等价今日纯 `DomainEvent`；**`@Published` 仅声明 + 解析为 headers，本期不接发布扇出**（扇出 = 门禁后 P3-3 `DeliveryRouter`）。
- **影响文件**：`orion-api`（`annotation/Published.java` + `event/Delivery.java` 枚举 + `event/MessageHeaders.java` 最小载体 / `messaging` 包；**仅 JDK + jakarta.validation，过 enforcer/ArchUnit api 纯度**）；`orion-event-core`（`MetadataResolver`：`@Published` → headers，纯 Java、零 Spring）；`orion-spring-boot-starter-core`（`MetadataResolver` bean 注册）；`orion-test-support-core`（新增 headers 断言 DSL，**不引入 starter 依赖**；其现有 `orion-core`/Gson/AssertJ/JUnit 依赖不在本任务清理范围）；`orion-integration-test`（默认值红线用例）。
- **验收标准**：①零元数据事件解析出 `delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`（默认值红线单测）；②有 `arId` → `partitionKey=arId`，无 `arId`（集成事件）→ 回退 `event_id`（对齐 P2-6，非 null）；③`@Published(delivery=DISTRIBUTED, topic="order")` 正确解析为 headers；同时存在 `@Subscribe`/类名时 `@Published.topic` 优先级最高（解析链 §8 #16 对拍单测）；④`@Published(delivery=LOCAL)` 不需 topic、`@Published(delivery≠LOCAL)` 必有**显式** `@Published.topic`（不回退 @Subscribe/类名，10 §7.4.2 红线，缺失 fail-fast）；⑤headers 解析**不触发任何发布扇出**（发布模型未动，IT 回归）；⑥`orion-event-core` 零 Spring / 零 Reactor、`orion-api` 纯度不破（ArchUnit）。
- **依赖**：P3-1b（`TopicResolver` 复用）。
- **引用**：10 §7.4.2（元数据模型 + 默认值红线）；ADR-0002 §2.2 / §2.3 / §4 阶段二；ADR-0003；03 §1；P2-6（`partitionKey` 回退口径）。

### P3-2b 对外事件契约校验（ArchUnit + 启动扫描）

- **范围**：兑现 10 §7.4.3「近期（P3 起）用 ArchUnit + 运行期启动扫描」——**不靠类型，靠声明 + 静态/启动校验**：标 `@Published(delivery≠LOCAL)` 的事件须满足契约稳定性。**可判定规则（修正 v1 模糊）**：① 字段类型不得引用聚合/领域内部类型（具体规则：字段类型不在 `*.domain..` / 不是 `AggregateRoot` 子类型 / 不是 JPA 实体，须为值对象/DTO/JDK 类型）；② **必须同时标注 `@RegisteredEvent`**（schemaVersion 锚点，P2-③ 裁决——`@Published` 自身无 version 字段，版本来自 `@RegisteredEvent.version()`）；③ **`delivery≠LOCAL` 必有非空 `@Published.topic`**（不回退 @Subscribe/类名，10 §7.4.2「对外必显式 topic」红线）。**红线（评审 round7 收紧）**：**新模型 / 新业务事件**跨进程发布必显式 `@Published(topic)`，绝不允许「不写元数据就悄悄走分布式」（默认 LOCAL 已由 P3-2a 保证，本任务加校验兜底）；**legacy `IntegrationEvent`（无 `@Published`）走 `getTopic()` 的分布式兼容路径是显式例外、仅保留一个大版本**（随 `generateTopic()` / 旧 `domain()/integration()` 同步 `@Deprecated` 退役），验收时不得据红线判其违规。**APT（`orion-compiler`）编译期即时校验维持 2.1+**（10 §7.4.3 / 08），本期只做 ArchUnit + 启动扫描。**扫描口径（修正 v2 默认漏扫 + v3 权威面收窄）**：**本仓 CI 以 ArchUnit 为权威**——但 ArchUnit 是 `importPackages(...)` 指定包模式（[`CoreModulesBoundaryTest`](../../orion-integration-test/src/test/java/com/orion/it/arch/CoreModulesBoundaryTest.java)），只覆盖 Orion 自身 + example + IT，**不自动覆盖外部业务仓**，且不依赖 `orion.event.scan-packages`。**外部业务靠启动校验器**为主，并由 `orion-test-support-core` 导出**可复用 `@Published` 契约 `ArchRule`** 供业务自接入构建期校验。启动校验器扫描范围：`scan-packages` 非空时用之，**为空时回退 `AutoConfigurationPackages.get(...)`**（应用主包，复刻仓内 [`OrionHandlerBeanDefinitionRegistrar`](../../orion-spring/src/main/java/com/orion/spring/scan/OrionHandlerBeanDefinitionRegistrar.java) 既有用法），使默认 Spring Boot 应用即生效（[`OrionEventProperties.java`](../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/properties/OrionEventProperties.java) 默认空=不扫描）；两者皆缺则启动校验降级 no-op。**不改 P2-4 `RegisteredEventRegistrar` 默认空=不扫描的注册语义**（校验器扫描范围与注册器解耦）。
- **影响文件**：`orion-integration-test`（ArchUnit 规则：`@Published(≠LOCAL)` 事件字段契约稳定性 + 必带 `@RegisteredEvent`，**本仓 import 包范围**）；`orion-spring-boot-starter-core`（启动期 `PublishedEventContractValidator`：扫描 `@Published` 事件，校验字段规则 + `@RegisteredEvent` 存在性，违例 fail-fast；与 P2-4 `RegisteredEventRegistrar` 同模块、可共用扫描）；`orion-test-support-core`（新增契约校验断言 DSL + **导出可复用 `@Published` 契约 `ArchRule`** 供外部业务自接入；**`pom.xml` 新增 `com.tngtech.archunit:archunit`（核心库，compile scope——ArchRule 暴露在 main API，消费者编译期需要）**；**`orion-bom` 补 `com.tngtech.archunit:archunit` dependencyManagement**（当前 BOM 仅管 `archunit-junit5` 1.4.0，[`orion-bom/pom.xml`](../../orion-bom/pom.xml)，须加核心 `archunit` 同版本对齐）——均测试支撑库依赖、**非 starter 依赖**；`archunit-junit5`（JUnit5 集成）仍留 `orion-integration-test`（test scope）；现有 `orion-core`/Gson 等依赖不在本任务清理范围）。
- **验收标准**：①`@Published(DISTRIBUTED)` 事件字段引用聚合/领域内部类型 → ArchUnit（构建期，不依赖 scan-packages）+ 启动扫描报错；②`@Published(≠LOCAL)` 缺 `@RegisteredEvent` **或 `@Published.topic` 空** → ArchUnit 构建期失败 + 启动 fail-fast（topic 不回退 @Subscribe/类名，10 §7.4.2 红线）；③`scan-packages` 为空的默认 Spring Boot 应用，启动校验器回退 `AutoConfigurationPackages` 仍扫到应用内 `@Published` 事件（不漏扫）；④纯 `LOCAL`（零元数据）事件不受校验约束（窗口期零配置体验不破坏）；⑤校验仅作用声明期/启动期，不改发布模型（IT 回归）；⑥并入 P0-9 + P2-9 套件连跑 5 次零 flaky；⑦`orion-test-support-core` 导出的可复用 `ArchRule` 能被外部模块 import 守护自身 `@Published` 事件（在 IT 中用 example/IT 事件验证可复用性）。
- **依赖**：P3-2a。
- **引用**：10 §7.4.3（编译期防护等价补偿）；ADR-0002 §2.6；ADR-0003；P2-4（`@RegisteredEvent` / `EventTypeRegistry`）；08（APT 2.1+）。

---

## 4. 任务依赖与并行机会

```mermaid
flowchart TD
    P30[P3-0 立 ADR-0003 + 回写 ADR-0002]
    P31b[P3-1b topic 迁出 → TopicResolver 接生产点]
    P32a[P3-2a @Published 注解 + headers 载体 + 默认值红线]
    P32b[P3-2b 对外事件契约校验 ArchUnit + 启动扫描]

    P30 --> P31b
    P31b --> P32a
    P32a --> P32b
```

**并行机会有限**：本期是「窗口期 additive 开局」的短线性链——P3-2b 的 ArchUnit 规则可与 P3-2a 的 `MetadataResolver` 并行起草，最终在 P3-2a 落地后联测。
**关键路径**：`P3-0 → P3-1b → P3-2a → P3-2b`。
**与 P2 的衔接**：P3-1b 与 P1-4 的 integration 抽象同层协作，但**不复用 `IntegrationEventTopicProvider`**（它是 topic 枚举、非 per-event resolver，见 §8 #13）；P3-2a `partitionKey` 复用 P2-6 派生口径；P3-2b 复用 P2-4 `@RegisteredEvent` / `EventTypeRegistry` + starter-core 扫描器。

---

## 5. 数据迁移与兼容（本期：无）

> **本期 P3-1b / P3-2 为类型解析 + 元数据载体（additive）改造，零 Flyway 迁移、零 DB schema 变更、零类型层级变更。**

- 当前 Flyway max = `V2_0_0_053`（已扫描确认：`orion-jpa` 至 `053`、`orion-outbox-jpa` 至 `052`）。
- 下一个迁移脚本编号 **`V2_0_0_054` 预留给门禁后 P3-3 的 `channel` 列**（per-channel Outbox，见 §7.2），本期不创建。
- **兼容红线（本期真正零破坏）**：①`@Published` / `delivery` 枚举 / headers 全 additive，未标注事件维持今日纯 `DomainEvent` 行为（opt-in）；②`TopicResolver` 接管发布路径但 `getTopic()` 保 legacy fallback，旧子类零改动；③`generateTopic()` 构造器路径 `@Deprecated` 编译可用；④**类型层级不动**（`IntegrationEvent` 仍 sibling），不触发外部 api 实现者破坏（破坏面集中到受控步骤 §7.1）；⑤发布模型（双总线 + AFTER_COMMIT）完全不动，IT 回归保证语义不变。

---

## 6. P3 本期阶段验收门禁

| 检查项 | 要求 |
| --- | --- |
| 测试通过 | P0-9 + P2-9 套件 + P3 新增 IT 全绿；连跑 5 次零 flaky |
| 兼容性（本期全 additive） | **业务零强制改动**（`@Published` opt-in；未标注事件行为不变）；`getTopic()` / `generateTopic()` legacy 路径 `@Deprecated` 编译可用；**类型层级不动、无外部 api 实现者破坏**；发布模型行为不变（双总线 + AFTER_COMMIT IT 回归） |
| topic 收口生效 | `RedisEventBus` 发布 stream key 实际来自 `TopicResolver`（非死代码，P3-1b 验收②） |
| 依赖方向 | P1-1 / P1-9 / P2-3 / P2-8 ArchUnit + enforcer 不被破坏；`orion-event-core` 零 Spring / 零 Reactor；`orion-api` 纯度（仅 JDK + jakarta.validation）；`orion-test-support-core` 不拉 starter |
| 性能基线 | 命令发起到 AFTER_COMMIT < 50ms 不退化（05 §2） |
| 范围红线 | **0 DB 迁移**；**0 类型层级变更**；不动 `DomainEventBatchProcessor` 双产物逻辑；不加 `channel` 列；不引入 `DeliveryRouter` / 发布扇出 |
| 文档同步 | 改动 03 / 10 接口须同 PR 更新；每任务落 commit 即写 `acceptance/p3-x-*.md` + 更新索引 |

---

## 7. 不在 P3 本期范围

### 7.1 受控半破坏步骤（ADR-0002 §4 阶段一·类型合并，移出窗口期）

> **已细化 → [`09-execution-plan-p3-1a.md`](./09-execution-plan-p3-1a.md)**（受控类型合并实施计划，4 任务 + ADR-0004）。下方为原受控步骤定性与前置清单，细化后口径以 09-P3-1a 为准。
>
> **2026-06-28**：[ADR-0004](./adr/0004-event-type-hierarchy-merge.md) **Accepted**——半破坏类型合并裁决固化（合并实际层级 `getArId/getVersion` + `default` 兜底 + 只合 api 不合 core + `schemaVersion()` 不上提 + 路由收口 2 处 + handler 链 fail-fast + converter 降级）。P3-1a-0/-1/-2/-3 按 ADR-0004 §6 范围基线落地中。

> **P3-1a `IntegrationEvent extends DomainEvent` 类型合并**。评审（2026-06-20）证伪「非破坏」定性，移出窗口期单列受控步骤——它是阶段三单总线的前置（单一 `EventBus.publish(E)` 需统一事件类型），但**不必等 §7.2 触发信号**，可在窗口期之后择机进行，前提是显式对待破坏面。立项时单独立 ADR + 迁移说明，前置清单：

- **破坏面一（编译）**：`api.DomainEvent.getArId()`/`getVersion()` 为抽象方法，外部直接实现 `api.event.IntegrationEvent` 的用户代码会编译失败。**缓解**：`api.IntegrationEvent` 重声明 `default getArId(){return null;}` / `default getVersion(){return null;}`，消编译破坏；语义（null 表非聚合集成事件）需在 ADR 写清。
- **破坏面二（路由静默变化，N1）**：合并后 `IntegrationEvent IS-A DomainEvent`，`orion-spring/.../event/domain/DomainProjectionRegistrar.java:49` 的 `DomainEvent.class.isAssignableFrom(paramType)` 会把集成事件误纳入领域投影。**前置审计**：所有对**事件类型**做 `instanceof DomainEvent` / `DomainEvent.class.isAssignableFrom(...)` 的站点（`DomainProjectionRegistrar`、`IntegrationEventConversionManager:120` 等），确认合并后分类正确（集成事件优先判定）。注：基于 `...EventData` 包装类型的路由（`OutboxEvent` / `CompensationExecutor` / `EventPublisherListener` / `AsyncEventProcessingStrategy`）不受影响（数据包装类仍 sibling）。
- **签名口径（N3）**：03 §1 理想签名是 `DomainEvent { eventType(); int schemaVersion(); }`，实际接口是 `getArId(); Long getVersion()`（**聚合版本 ≠ schema 版本**）。立项时定：合并的是**实际**层级（`getArId/getVersion`），并决定是否顺势把轻量 `default int schemaVersion(){return 1;}` 上提事件契约（若上提，则 P2-③ 的 schemaVersion 锚点可从 `@RegisteredEvent` 迁到契约——与本步骤一并评审，窗口期不动）。
- **`partitionKey` 语义**：合并后集成事件仍可能无 `arId`，`partitionKey` 维持 P3-2a 的「arId→event_id 回退」即可，不因合并引入 null。
- **converter 降级**：`IntegrationEventConverter` / `IntegrationEventConversionManager` 标 `@Deprecated`（0 实现，安全），`ExternalContractFilter` 真正落地随阶段三。

### 7.2 门禁后里程碑（ADR-0002 §4 阶段三/四，破坏性，待触发）

> 维持 Proposed + ADR-0002 §5 门禁；触发信号成立后单独立项细化。

- **P3-3 单总线 + per-channel Outbox**：`EventBus.publish(E)` 单入口（废 `domain()`/`integration()`，旧接口留 `@Deprecated` shim 一个大版本）；`DeliveryRouter` 按 headers 扇出（LOCAL / DISTRIBUTED / LOCAL_FIRST）；`channel` 列迁移（`V2_0_0_054`：加列 NULL → 按 `event_kind` 回填 `CASE WHEN INTEGRATION THEN 'REDIS' ELSE 'LOCAL'` → 收紧非空 → `idx_event_id` 唯一索引降级为 `uk_outbox_event_channel(event_id, channel)`）；`OutboxEventService` 状态机键由 `eventId` 扩展为 `(eventId, channel)`（现 `JpaOutboxEventService` / `OutboxEventRepository` / `EventPublisherListener` / `CompensationExecutor` 均以 `eventId` 为键）；`DomainEventBatchProcessor` 不再按类型拆两条产物。**前置：受控步骤 §7.1（类型合并）**。
- **P3-4 LocalFirst + 双层去重**：header 快路径（`local_handled`）+ `(consumer_id, event_id)` 兜底（P2-7 已落）；`orion.event.local.durable` 谱系开关。依赖 P3-3 + P2-7。
- **门禁（ADR-0002 §5）**：①P2 全部 ✅（已满足）；②P3-3 per-channel 状态语义经评审（迁移脚本 + 回滚预案 + 历史行 `channel` 回填 IT + `LOCAL_FIRST` 双行可插入验证）；③性能基线复测（AFTER_COMMIT < 50ms 不退化、`uk_outbox_event_channel` 前导列点查无回退）。
- **触发信号（10 §7.3）**：第二个 broker（Kafka/RabbitMQ）/ 大量「本地+对外」双发 / Schema 演进压力 / 转向微服务。

### 7.3 2.0-GA 收尾（独立里程碑，不并入本文档 —— 用户裁决「2.x 后置」）

性能基线测试、迁移指南、配置参考、Lint 报错排查、对外发布 **2.0-GA（双总线）**。见 [`05-roadmap.md`](./05-roadmap.md) §1 与 [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3「P3 2.0 GA 收尾」条目（保留原条目不动）。

### 7.4 2.1+（触发式演进）

`OutboxPublisherPipeline` + `LeaderElection`（polling-only 模式）；`orion-event-bus-kafka`（验证 SPI 收敛收益）；APT（`orion-compiler`）编译期契约校验。见 [`08-future-evolution.md`](./08-future-evolution.md) 与 [`02-architecture.md`](./02-architecture.md) §1.1。

---

## 8. 决策记录

1. **P3 = 总线合并（ADR-0002 §4）**；**本期仅窗口期 additive 三任务**——topic 解析收口（P3-1b）+ 元数据载体（P3-2a）+ 对外契约校验（P3-2b）。`IntegrationEvent extends DomainEvent` 类型合并（阶段一破坏部分）**移出窗口期**为受控步骤（§7.1）；破坏性阶段三/四保留门禁后里程碑（§7.2）。（**用户裁决 Plan B，2026-06-20**）
2. **版本归属 = 2.x 后置**。总线合并为 2.0-GA 之后的 2.x 主线；2.0-GA 先发双总线；原路线图 P3「GA 收尾」作为独立里程碑**不并入本文档**（**用户裁决，2026-06-19**），遵循 ADR-0002「非 2.0 交付」。
3. **文档形态 = 独立 `09-execution-plan-p3.md`**（沿袭 P2 §8 决策 #2）。09 Chunk 3 P3 槽位补「总线合并里程碑 + 链接」指针，**保留原「GA 收尾」条目不动**；补 `project-refactor-plan.md` §1 导航行。
4. **ADR 形态 = 新增 ADR-0003 Accepted（窗口期 additive），ADR-0002 维持 Proposed**（P3-0）。否决「ADR-0002 改局部 Accepted」（单状态字段歧义）。ADR-0002 §4 阶段一在回写中拆为「additive 部分（ADR-0003）+ 半破坏类型合并（§7.1）」。（评审 P2-④）
5. **本期非破坏红线（Plan B 下真正零破坏）**：**0 DB 迁移、0 类型层级变更、业务零强制改动**（additive + opt-in）、不动发布模型（双总线 + AFTER_COMMIT，ADR-0001 边界在 P3-3 前不推翻）、不动 `DomainEventBatchProcessor` 双产物逻辑、legacy 路径 `@Deprecated` 兼容。破坏面集中到受控步骤 §7.1。
6. **topic 收口接生产调用点（评审 P1-②）**：P3-1b 把 `RedisEventBus.publish` 的 topic 消费点从 `payload.getTopic()` 切到 `TopicResolver` 优先、`getTopic()` legacy fallback，确保 resolver 非死代码（验收②打桩证明）。
7. **schemaVersion 校验锚点（评审 P2-③）**：契约校验要求 `@Published(delivery≠LOCAL)` **必带 `@RegisteredEvent`**（version 来源），**不把版本元数据上提 orion-api**（避免 event-core→api 移动、维持 api 纯度）。`schemaVersion()` 上提事件契约的方案与类型合并一并评审（§7.1 N3）。**业务依赖契约（评审 round2-③）**：`@Published` 在 `orion-api`、`@RegisteredEvent` 在 `orion-event-core`——故「只发本地事件」业务模块仅需 `orion-api`，「对外发布事件」业务模块须**同时依赖 `orion-event-core`**（取 `@RegisteredEvent`）。本期**显式登记此依赖契约**（02 §1「业务仅引用 api」在对外发布场景的例外）。**已裁决（用户，2026-06-20）：维持现状——对外发布模块依赖 `orion-event-core`（取 `@RegisteredEvent`），不把 `@RegisteredEvent` 迁到 `orion-api`**（避免 event-core→api 标记迁移 + shim，符合 N6）。api-only 方案不再作为 P3 待评估项，仅在未来出现强诉求时另行立项。
8. **默认值红线（10 §7.4.2 + P2-6；评审 round7 收紧）**：`delivery=LOCAL` / `mode=AUTO` / `partitionKey=arId`→**取不到回退 `event_id`**（对齐 P2-6 `stream_id` 派生，消除集成事件 null 污染，评审 N2）。**新模型 / 新业务事件**跨进程必显式 `@Published(topic)`、绝不静默走分布式；**legacy `IntegrationEvent`（无 `@Published`）的 `getTopic()` 分布式兼容路径是显式例外、仅保留一个大版本**（随 `generateTopic()` `@Deprecated` 退役），不按红线判违规（topic 解析两支见 #16）。
9. **契约稳定类型可判定规则（评审 N5）**：`@Published(≠LOCAL)` 事件字段类型不得在 `*.domain..` / 不得是 `AggregateRoot` 子类型 / 不得是 JPA 实体，须为值对象/DTO/JDK 类型；P3-2b 据此落 ArchUnit + 启动扫描。
10. **模块边界（评审 N6）**：`@Published` / `Delivery` / `MessageHeaders` 落 `orion-api`（仅 JDK + jakarta.validation，过 enforcer）；`MetadataResolver` 落 `orion-event-core`（纯 Java 零 Spring）；断言 DSL 落 `orion-test-support-core`（**本任务新增 DSL 不引入 starter 依赖**；现有 `orion-core`/Gson 等依赖不在本任务清理范围）；启动校验器落 `orion-spring-boot-starter-core`（与 `RegisteredEventRegistrar` 同模块共用扫描）。
11. **headers 载体最小化（避免范围蔓延）**：03 §1 `Message<H,P>` 维持草案；P3-2a 仅落地承载 routing 元数据的最小 `MessageHeaders` 事件子集，不做完整 `Message` 重构。
12. **类型合并前置审计（评审 N1，归 §7.1）**：受控步骤须审计对**事件类型**做 `instanceof/isAssignableFrom DomainEvent` 的站点（`DomainProjectionRegistrar:49` 等）；基于 `...EventData` 包装类型的路由不受影响。
13. **`TopicResolver` 模块边界（评审 round2-① · round5/6/7 修订）**：`TopicResolver` 接口 + 纯 Java 默认实现落 `orion-event-core`，仅依赖 `orion-api`；**P3-1b 默认实现读 `api.@Subscribe` + `getTopic()` fallback**（legacy `core.@Subscribe`→类名，§8 #16），**`@Published.topic` 不在 P3-1b、由 P3-2a 扩展接入最高优先级**（经同一 resolver 参与 stream topic 决策）。过 event-core enforcer（`orion-api`+slf4j+lombok）。**不复用** Spring 层 `TopicRegistry`（`orion-spring`，含 `ApplicationListener` + 旧 core 接口）与形态不符的 `IntegrationEventTopicProvider.getTopics()`（topic 枚举非 per-event 解析）；legacy `core.application.annotation.@Subscribe` 由 spring/starter-core 适配器装饰补齐。`RedisEventBus`（已依赖 event-core）消费该接口。
14. **契约校验扫描口径（评审 round2-② + round3-②收窄）**：**本仓 CI 以 ArchUnit 为权威**——但 ArchUnit 是 `importPackages` 指定包模式（`CoreModulesBoundaryTest`），只覆盖 Orion 自身 + example + IT，**不自动覆盖外部业务仓**；**外部业务靠启动校验器**为主，`orion-test-support-core` 另导出可复用 `@Published` 契约 `ArchRule` 供业务自接入。启动校验器 `scan-packages` 为空时回退 `AutoConfigurationPackages`（仓内 `OrionHandlerBeanDefinitionRegistrar` 已有先例），保默认 Spring Boot 应用生效；不改 P2-4 `RegisteredEventRegistrar` 默认空=不扫描的注册语义。
15. **redis adapter standalone 不破坏 + 不抢占 starter-core resolver（评审 round3-① → round4-① 修正）**：redis auto-config `@AutoConfigureBefore(OrionAutoConfig)`（第 36 行），若注册 `@ConditionalOnMissingBean(TopicResolver.class)` 默认 bean 会**抢先**、令 starter-core 装饰 resolver 退让。改为：redis auto-config **不注册** TopicResolver bean；`RedisEventBus` 持 `ObjectProvider<TopicResolver>`、**publish 时惰性** `getIfAvailable(DefaultTopicResolver::new)`（非构造期，确保后注册的装饰 resolver 可见），再无则 `getTopic()`。standalone 启动发布 + starter-redis 用装饰 resolver 两场景验收。
16. **topic 解析规则（评审 round4-② → round5-① → round6-② 修正，分两支非单链）**：① **`@Published` 事件**：topic = `@Published.topic`；`delivery≠LOCAL` 必非空、否则 fail-fast（P3-2b），**不回退** `@Subscribe`/类名（遵 10 §7.4.2「跨进程必显式 topic」红线，杜绝「不写 topic 就按类名悄悄走分布式」）。② **legacy 非 `@Published` 事件**：topic = `getTopic()`（api `@Subscribe`→legacy `core.@Subscribe`→类名，[`IntegrationEvent#getTopic`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)），维持现状；**类名最内层、绝不先于 legacy `@Subscribe`**（否则 standalone redis legacy 自定义 topic 被类名覆盖）。落点：P3-1b 实现 legacy 支；P3-2a 接入 `@Published` 支（经同一 `TopicResolver` 参与 stream topic 决策、非仅 header）。`MetadataResolver` 的 topic header 与发布路径取自同一 `TopicResolver`。
17. **`RedisEventBus` 构造器兼容（评审 round6-③）**：现 `@RequiredArgsConstructor` 3 个 final 依赖（`redisStreamService`/`properties`/`codec`，[`RedisEventBus.java`](../../orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java) 第 24 行）。新增 `ObjectProvider<TopicResolver>` **不**经 `@RequiredArgsConstructor` 加 final 字段（会改 public 构造器签名、破 additive 红线）；改为**保留旧 3 参构造器**（内部委托空 provider→`DefaultTopicResolver`/`getTopic()`）+ **新增 4 参构造器**供 auto-config。旧签名零破坏。
