# 2.1-C6c Redis Stream 异步投影 Fidelity + #13 装配时序收口 · Design

> 任务：[`../../../doc/project-refactor-plan/09-execution-plan-2.1-cqrs.md`](../../../document/project-refactor-plan/09-execution-plan-2.1-cqrs.md) §3 2.1-C6c（2026-07-26 修订版：纳入跨任务通用遗留 #13，design 门禁升格必须）
> 状态：**r2 已批准**（2026-07-26；r1 全文批准含 §5 过程豁免；r2 = 合并稿，经会话接管裁决）
> 承接：C6a design（`2026-07-25-cqrs-projection-fidelity-design.md`）§8/D4 · `acceptance/README.md` §跨任务通用遗留 #13 · ADR-0005 §2.4/§2.5 · ADR-0006 §2.7 · C3b「Redis 保序 N/A」裁决
>
> **版本源流**：r0 = 并行会话草案（2026-07-26 18:57，待批准，仅 E2E 线 R1–R4）；r1 = brainstorming 批准稿（D1/D2 裁决 + S1–S5 + #13 线）；**r2 = 合并稿**——以 r1 批准的裁决为准，吸收 r0 的 TestApp 白名单、无-Kafka 契约场景（R4→S6）、风险缓解与命令细节。r0 的「不做停-投-续」立场被 r1 批准的 S4 **取代**（单消费组续传，非多 shard 矩阵）。
>
> **裁决记录（决策归用户，2026-07-26）**
> - **D1 IT 落点 = B 拆分双落点**：#13 组合装配回归 + 全量自动发现 `StarterRedisBootIT` → `orion-spring-boot-starter-redis` test 侧（补 testcontainers 基建，镜像 starter-kafka / K6 验收②等级）；端到端 `ProjectionRedisFidelityIT` → `orion-integration-test` 选择性加载（C6b 同款手法）。
> - **D2 #13 修法 = 归并迁移**：消费组件从发布配置迁入 `RedisStreamConsumerAutoConfig`（类级 `@ConditionalOnBean` + `afterName` 单一求值点），完整镜像 Kafka 拓扑（`OrionEventBusKafkaAutoConfig` 仅发布 / `KafkaConsumerAutoConfig` K3-followup#2）。

---

## §1 范围总图

| 线 | 落点 | 产物 | TDD 姿态 |
| --- | --- | --- | --- |
| **#13 收口**：消费装配归并迁移 + `afterName` | `orion-event-bus-redis` 生产代码 + `starter-redis` test 侧 | `StarterRedisBootIT`（全量自动发现，真 Redis+MySQL 容器） | **真业务 RED**：全量发现下消费组件漏装确定性复现（§3-A） |
| **E2E Fidelity**：Redis Stream × 异步投影协同 | `orion-integration-test` 选择性加载 | `ProjectionRedisFidelityIT`（S1–S6） | 既有能力事后回归，豁免见 §5 |

**RED 的确定性依据**：无 `afterName` 时自动配置排序回退字母序，`com.orion.eventbus.redis.config.*` < `com.orion.starter.jpa.OrionJpaStarterAutoConfig`；且发布配置 `@AutoConfigureBefore(OrionAutoConfig)`、starter-jpa `after = OrionAutoConfig`，两条链都保证 Redis 侧条件在 `IntegrationEventConsumer` bean 定义前求值 → 消费组件静默缺席。

**既有链路盘点**（r0 §1 保留）：发布 `RedisEventBus`→XADD；消费 `StreamMessageListenerContainer`+`RedisStreamListener` 手动 ACK；位点 `RedisReceivedIntegrationEventData`（`shard=redis:<streamKey>`、`position=RecordId`）；PEL 失败不 ACK→`RedisStreamPendingRecoveryScheduler` XCLAIM 重投；投影 C5 `IntegrationEventHandlerInvoker`+`JpaProjectionCheckpointStore`+`AsyncProjectionRegistrar`。缺口 = 真容器端到端协同断言 + #13 装配时序。

## §2 归并迁移：bean 账本与兼容口径

### 2.1 迁移账本（10 bean：发布配置 9 + 消费配置 1，另 1 类级注解）

| Bean / 注解 | 现在（`OrionEventBusRedisAutoConfig`） | 迁移后 | 说明 |
| --- | --- | --- | --- |
| `redisStreamProperties`（`@Primary`） | 发布配置 | **留** | 共享；壳双类型注入语义不动 |
| `stringRedisTemplate` / `redisStreamService` / `eventJsonCodec` / `redisEventBus` | 发布配置 | **留** | 发布侧 + 共享基础设施；`@AutoConfigureBefore(OrionAutoConfig)` 抢先 NoOp 语义不动 |
| `redisStreamListener` | 发布配置（bean 级 `@ConditionalOnBean(IntegrationEventConsumer)`） | **迁**消费配置 | #13 求值点 1；bean 级条件上移类级后删除 |
| `redisStreamPendingRecoveryScheduler` | 发布配置 | **迁**消费配置 | 保留 bean 级 `@ConditionalOnMissingBean` + `@ConditionalOnBean(IntegrationEventTopicProvider)` + `@ConditionalOnProperty(recovery.enabled)`；`IntegrationEventConsumer` 条件由类级承接 |
| `deadLetterPublisher` | 发布配置 | **迁**消费配置 | 仅 recovery 消费链使用；`@ConditionalOnMissingBean` 原样保留 |
| `integrationEventDeserializer` | 发布配置 | **迁**消费配置 | 仅 listener/recovery 使用；`@ConditionalOnMissingBean` 原样保留 |
| `listenerContainer` | 消费配置 | 留 | 原位；bean 级 `@ConditionalOnBean` 上移类级后删除 |
| `@EnableScheduling` | 发布配置类级 | **迁**消费配置类级 | 模块内唯一 `@Scheduled` = recovery scheduler |

### 2.2 消费配置目标形态

```java
@AutoConfiguration(after = OrionEventBusRedisAutoConfig.class,
        afterName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig") // 字符串引用，不引入模块依赖（镜像 KafkaConsumerAutoConfig K3-followup#2）
@ConditionalOnBean(IntegrationEventConsumer.class) // 类级，单一求值点
@EnableScheduling
public class RedisStreamConsumerAutoConfig { ... }
```

发布配置 Javadoc 同步改写为「仅装配发布侧 + 共享基础设施 bean」（对齐 `OrionEventBusKafkaAutoConfig` 自述），两类 Javadoc 记录 #13 与本 design 引用。

### 2.3 兼容口径（验收文档如实登记，C1–C4）

- **C1** 同 jar 内两配置全量发现场景（starter-redis / starter-all / 壳 `orion-redis` 正常用法）：bean 可用性不变。
- **C2** 精确 `@ImportAutoConfiguration` / exclude 单个配置类的用法：bean 归属改变。**已核实的精确引用面**（spec review 逐类确认）：`it/event` 六 IT（`ExternalApiIntegrationEventIT`、`PublishedTopicPublishIT`、`PublishedMissingTopicFailFastIT`、`RedisEventBusTopicResolverStandaloneIT/StarterCoreIT/StubIT`，均精确 import 发布配置）+ `it/projection/AsyncProjectionAutoConfigIT`（对两配置类是精确 **exclude**，FQN 字符串，类名不变 → 零调整；plan review 勘误，原记「双 import」有误）——逐一核对；保持绿：`orion-redis` 壳（`OrionRedisAutoConfig` 仅 @Import 发布配置，壳版消费配置不参与自动发现）、`ShimInterfaceCompatTest`、`it.redis.*` 套件、starter-redis 既有 2 个装配单测。
- **C3** 纯发布方应用：不再出现无用的 `DeadLetterPublisher`/`IntegrationEventDeserializer` bean，不再被动 `@EnableScheduling`（行为变更但无害；业务方若依赖该副作用开自有 `@Scheduled` 属隐性耦合，登记风险 R2）。
- **C4** `RedisStreamConsumerAutoConfig` 构造注入 `RedisStreamProperties`：来源仍为发布配置（`after` 保证），不变。

## §3 StarterRedisBootIT + starter-redis 基建（镜像 starter-kafka）

### 3.1 pom 基建

- `skip.testcontainers=true` 默认属性 + profile 开关（`-Dskip.testcontainers=false` 启用 BootIT；slice 单测始终运行）——逐行镜像 starter-kafka pom 注释风格。
- test 依赖：`spring-boot-starter-test`、`testcontainers-junit-jupiter`、`spring-boot-testcontainers`、Redis 容器用 `GenericContainer`（镜像口径对齐 `it.fixture.RedisContainerFixture`）、`orion-spring-boot-starter-jpa` + `mysql-connector-j` + `testcontainers-mysql`（真 invoker / `received_event` / Flyway）。

### 3.2 断言组

- **A（#13 RED→GREEN，主证据）**：全量自动发现（真实排序器；**不用**手工 `@ImportAutoConfiguration` 指定顺序——会掩盖时序缺陷）+ starter-jpa 在场 → 断言 `listenerContainer`、`redisStreamListener`、`redisStreamPendingRecoveryScheduler` 在场。**修复前此断言确定性红**（§1 依据），修复后绿。TestApp 最小 fixture：`IntegrationEventTopicProvider`（scheduler/container 在场断言的前提）+ JPA 实体扫描；**禁止手注 `IntegrationEventConsumer` fixture**——该 bean 必须只经 starter-jpa 自动配置提供，否则 RED 消失。全量发现消费侧镜像先例 = `AsyncProjectionCheckpointResumeIT`（starter-kafka；`StarterKafkaBootIT` 是发布侧 runner，非本断言组镜像）。
- **B（正向边界）**：无 starter-jpa（无 `IntegrationEventConsumer`）切片 → 消费组件优雅缺席、发布组件（`RedisEventBus` 抢先 NoOp）仍在——「按需激活」既有语义不破。
- **冒烟**：publish → 真容器消费 → `received_event` 落行（证装配可用；不与 §4 深度场景重复）。

## §4 ProjectionRedisFidelityIT 场景冻结（S1–S6）

**唯一测试类** `com.orion.it.cqrs.fidelity.ProjectionRedisFidelityIT`（与 `ProjectionFidelityIT` 分文件，避免同 ctx 双 broker）。复用 `MySqlContainerFixture` / `RedisContainerFixture`；投影/invoker/store 经生产装配，**禁手写三关键 bean 替身**（C6b 红线沿用）。

**TestApp AutoConfig 白名单**（r0 D2 吸收）：

| 动作 | 配置 |
| --- | --- |
| 生产发现 | `@EnableAutoConfiguration`：C5 invoker / `JpaProjectionCheckpointStore` / `AsyncProjectionRegistrar` |
| Redis 翼 | `@ImportAutoConfiguration({ RedisAutoConfiguration, OrionEventBusRedisAutoConfig, RedisStreamConsumerAutoConfig })` |
| 排除 | `OrionEventBusKafkaAutoConfig`、`KafkaConsumerAutoConfig`、`KafkaTopicAdminAutoConfig`（守卫 bean 注册于第一个，不加载即不实例化）、OutboxJpa（旁路 mock 同 C6b）、Redisson、Mongo、WebMvc |
| 业务 fixture | `Projection` bean、`TopicProvider`/`TypeResolver`、`IMediator`+`@QueryHandler`、JPA 读模型实体 |

场景（S1–S3 ≈ r0 R1–R3；S4/S5 为 r1 批准新增；S6 = r0 R4）：

- **S1 主链路**：publish → Redis Stream 真容器 → 真 `IntegrationEventHandlerInvoker`（`@Transactional` + `received_event`）→ 异步投影 → JPA 读模型 → 真 `IMediator`+`QueryHandler` 读回；checkpoint `(projection, redis:<streamKey>)` 落 RecordId。
- **S2 幂等**：同 event 重投 → `Projection.on` 仅 1 次；`received_event` UK 兜底；checkpoint RecordId `<ms>-<seq>` 单调守卫生效；读模型仍 1 行。
- **S3 失败→PEL→恢复协同**（对齐 C6b S5 语义）：`Projection.on` 首次抛错 → 不 XACK → `runOnce()` XCLAIM 重投 → 成功 ACK；checkpoint 精确 = 该 RecordId，失败期间不推进。
- **S4 停-投-续**（对齐 C6b S7；单消费组续传，非多 shard 矩阵）：停 container → 积 backlog → 重启 `lastConsumed` 续传 → 波① 不重投影，checkpoint 与消费组位点一致。
- **S5 DLQ 边界**：`maxDeliveryCount` 超限转 DLQ → 投影不再触发、checkpoint 不推进（P0-7 范式与投影协同的 Redis 特有语义）。
- **S6 无-Kafka 装配契约**（r0 R4）：ctx 断言无 Kafka consumer 装配 bean 且启动未触发双 broker 守卫。

禁止项（C6a design 口径沿用）：禁 H2 / 内存 fake / mock broker / mock 唯一约束。

## §5 过程口径（豁免批准记录）

- **#13 部分**：标准 RED→GREEN（§3-A 为业务 RED，非 mutation、非环境错误）。
- **归并迁移**：结构 refactor（bean 定义原样搬迁），由 §3 双断言 + 既有 `RedisStreamFidelityIT` / `RedisStreamRecoveryIT` / 壳测试回归兜底。
- **S1–S6**：验证 C3a/C3b/C5/P0-7 既有已验收能力，**事后回归豁免**——替代验证 = 真容器端到端断言；**r1 批准即含此流程豁免批准**（镜像 C6b §4.1 先例），验收文档「设计偏差记录」如实登记。
- mutation characterization **不得**记为业务 RED（C5 followup#2 口径沿用）。

## §6 验收映射、sweep 清单与风险

**spec 验收标准 → design 落点**：① 本 design（无 TBD）；② §3-A；③ S2；④ S3（+S5）；⑤ S1/S4 读侧；⑥ §4 白名单 + §3 模块隔离 + S6；⑦ §8 精确命令；⑧ acceptance + 索引 + README #13 销账。

**实现期 sweep 清单**：全仓检索两配置类的 `@ImportAutoConfiguration` / `AutoConfigurations.of` / exclude 引用点并逐一调整。已核实引用面见 §2.3 C2（重点 = `it/event` 六 IT + `AsyncProjectionAutoConfigIT`）；C6b `ProjectionFidelityIT` 仅以 exclude FQN 字符串引用两配置类（类名不变 → 零调整，§7-3 自洽）。

**风险**（r0 §4 + r1 合并）：

| 风险 | 缓解 |
| --- | --- |
| R1 壳兼容：壳版消费配置 `extends` 新类，迁移后会继承新增 @Bean 方法而类级 `@ConditionalOnBean` 不被继承（当前全仓零显式 import 壳消费配置者，仅备后患） | sweep 兜底；壳测试红了就地修，不扩范围 |
| R2 `@EnableScheduling` 迁移的隐性副作用依赖（C3） | 验收文档登记，不做兼容垫片 |
| R3 example-bootstrap yaml 泄漏 DB/Redis 凭据 | CLI/`@DynamicPropertySource` + `sql.init.mode=never`（对齐 C6b S7） |
| R4 invoker 与 Redis listener 重复注册 Projection | 仅生产 `AsyncProjectionRegistrar`；禁止 IT 再 `registerHandler` 手写投影 |
| R5 S3 flaky（min-idle） | `orion.redis.stream.recovery.min-idle-time-ms` 调低 + 显式 `runOnce()`（对齐 `RedisStreamFidelityIT`） |

## §7 明确不做

1. Redis 保序场景（C3b 裁决：单消费者天然有序，N/A 记录不测）。
2. Kafka 保序 / 多 partition / Mongo 异构重复证据（C6b S8/S5 已证）。
3. 改 C6b `ProjectionFidelityIT` 或 CMD-FIDELITY/CMD-GATE 类表；5x 门禁（可选 ×3 记入 acceptance，非硬线——r0 口径保留）。
4. 新建 `orion-projection-redis` / 改生产 SPI；`orion.eventbus.broker` 选择属性（ADR-0005 §2.5 红线）。
5. 双重解析（遗留 #10）与 codec fake 收敛（#12）——归 event-core SPI 演进任务，不搭车。
6. Event store / rebuild（ADR-0006 §2.5）。

## §8 精确命令（实现期冻结最终形态）

```bash
# JDK 21（sdkman 21.0.9-amzn）
# ① CMD-STARTER-REDIS：#13 RED/GREEN + BootIT（starter-redis）
mvn -pl orion-spring-boot-starter-redis -am test -Dskip.testcontainers=false
# ② CMD-REDIS-FIDELITY：E2E 聚焦（r0 D5 形态保留）
mvn -pl orion-integration-test -am test \
  -Dtest=com.orion.it.cqrs.fidelity.ProjectionRedisFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false
# ③ 回归兜底（redis 模块 + 壳 + 既有套件）
mvn -pl orion-event-bus-redis,orion-redis,orion-integration-test -am test
# ④ 全量 reactor
mvn -DskipTests install && mvn test
```

首绿后锁 `Tests run: N`；②可选 ×3 同命令零 flaky 记入 acceptance。

## §9 实现顺序（r0 D6 扩展）

1. ~~切分支~~ `refactor/2.1-c6c-redis-projection-fidelity` **已在**（base = C6b tip `f999a63`）。
2. 提交本 design + 09/README 修订（`docs(2.1-C6c)`）。
3. #13 线：starter-redis pom 基建 → `StarterRedisBootIT` 断言组 A（观察 RED）→ 归并迁移 + `afterName`（GREEN）→ 断言组 B + 冒烟 → sweep（§6）。
4. E2E 线：TestApp（§4 白名单）→ S6 契约 → S1 → S2 → S3 → S4 → S5。
5. 聚焦绿 + 回归兜底 + acceptance `2.1-c6c-redis-projection-fidelity.md` + README 索引 + #13 销账。

## Refs

- 执行计划 §3 C6c（2026-07-26 修订）· C6a design D4/§8 · C6b acceptance §已知遗留 1
- `RedisStreamFidelityIT` / `RedisStreamRecoveryIT`（`it/redis/`）/ `RedisReplayIdempotencyIT`（`it/event/`）
- `KafkaConsumerAutoConfig`（K3-followup#2 `afterName` 镜像）· `OrionEventBusKafkaAutoConfig`（发布侧自述）
- `acceptance/README.md` §跨任务通用遗留 #13 · ADR-0005 §2.4/§2.5 · ADR-0006 §2.7
