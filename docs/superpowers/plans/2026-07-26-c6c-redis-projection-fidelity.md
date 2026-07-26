# 2.1-C6c Redis Stream 异步投影 Fidelity + #13 装配时序收口 · Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 收口跨任务遗留 #13（Redis 消费装配时序 + 归并迁移到单一消费配置）并交付 Redis Stream 异步投影端到端 Fidelity IT（S1–S6）。

**Architecture:** 双落点（design D1）：#13 归并迁移 + 全量自动发现 `StarterRedisBootIT` 落 `orion-spring-boot-starter-redis`；E2E `ProjectionRedisFidelityIT` 落 `orion-integration-test` 选择性加载。修法 = 归并迁移（design D2，Kafka 镜像拓扑）。

**Tech Stack:** Java 21 / Spring Boot 3.3.6 AutoConfiguration / Testcontainers（GenericContainer Redis 7.2 + MySQL 8.4）/ JUnit 5 + AssertJ + Awaitility。

**Spec:** `docs/superpowers/specs/2026-07-26-c6c-redis-projection-fidelity-design.md`（r2 已批准；本计划节引用均指该文件）

**环境硬前提（每条 mvn 命令前必须）：**

```bash
export JAVA_HOME="$HOME/.sdkman/candidates/java/21.0.9-amzn"   # shell 默认 17，会编译失败
```

**分支：** `refactor/2.1-c6c-redis-projection-fidelity`（已在，base `f999a63`，design commit `cd049d9`）。

**模板文件（写测试时对照，不要凭空造 API）：**
- 全量发现消费 TestApp + OutboxJpa 旁路 mock：`orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/AsyncProjectionCheckpointResumeIT.java`（`startApp()` 属性集 L219-238、mock 五件套 L290-313、checkpoint JPQL L240-265）
- Redis 翼接线 + PEL/runOnce 范式：`orion-integration-test/src/test/java/com/orion/it/redis/RedisStreamFidelityIT.java`（属性键 L60-65、fixture L70-77、事件三件套 L186-237）
- pom profile 骨架：`orion-spring-boot-starter-kafka/pom.xml`（`skip.testcontainers` 属性 L19-21、surefire includes + `testcontainers-it` profile L128 起）
- C6b 读模型/QueryHandler fixture 形态：`orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/ProjectionFidelityIT.java`

## File Structure

| 动作 | 文件 | 职责 |
| --- | --- | --- |
| Modify | `orion-spring-boot-starter-redis/pom.xml` | testcontainers 基建（属性/依赖/surefire/profile，镜像 starter-kafka） |
| Create | `orion-spring-boot-starter-redis/src/test/java/com/orion/starter/redis/StarterRedisBootIT.java` | #13 断言组 A（RED→GREEN）+ B + 冒烟 |
| Modify | `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java` | 摘 4 bean + `@EnableScheduling`，Javadoc 改「仅发布侧 + 共享」 |
| Modify | `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/RedisStreamConsumerAutoConfig.java` | 承接 4 bean + 类级条件 + `afterName` + `@EnableScheduling` |
| Modify | `orion-integration-test/.../it/projection/AsyncProjectionAutoConfigIT.java` 等 sweep 命中文件 | C2 引用面调整（§6） |
| Create | `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/ProjectionRedisFidelityIT.java` | S1–S6（唯一测试类，方法级顺序） |
| Create | `doc/project-refactor-plan/acceptance/2.1-c6c-redis-projection-fidelity.md` | 验收记录（§6 模板） |
| Modify | `doc/project-refactor-plan/acceptance/README.md` | 索引行 + #13 销账 |

---

## Chunk 1: #13 线（starter-redis 基建 → RED → 归并迁移 GREEN → sweep）

### Task 1: starter-redis pom 测试基建

**Files:** Modify: `orion-spring-boot-starter-redis/pom.xml`

- [x] **Step 1.1** 镜像 `orion-spring-boot-starter-kafka/pom.xml` 补四段（保持该 pom 注释风格）：
  1. `<properties>` 加 `<skip.testcontainers>true</skip.testcontainers>`（注释同 kafka L19-21，改写为 `StarterRedisBootIT`）。
  2. test 依赖：`spring-boot-starter-test`、`org.testcontainers:testcontainers`（GenericContainer 用 core，Redis 无专属模块）、`testcontainers-junit-jupiter`、`testcontainers-mysql`、`spring-boot-testcontainers`、`com.orion:orion-spring-boot-starter-jpa`、`com.mysql:mysql-connector-j`（全部 `<scope>test</scope>`；版本走 BOM，不写 version）。
  3. surefire 默认 includes 仅 `**/*Test.java`/`**/*Tests.java` + `testcontainers-it` profile（`skip.testcontainers=false` 激活时追加 `**/*IT.java`）——两段整体镜像 kafka pom `<build>`/`<profiles>`。
  4. enforcer allow-list **必须**更新：`enforce-starter-redis-deps`（starter-redis pom L37-64 已存在）includes 追加上述六个新 test 坐标（对照 kafka enforcer includes L91-119 先例）；漏加会在 Step 1.2 的 install（verify 阶段）自曝。
- [x] **Step 1.2** 验证 reactor 无损：

```bash
mvn -pl orion-spring-boot-starter-redis -am install -DskipTests -q
```

Expected: BUILD SUCCESS。
- [x] **Step 1.3** Commit：`git add orion-spring-boot-starter-redis/pom.xml && git commit -m "test(2.1-C6c): starter-redis testcontainers 基建（镜像 starter-kafka）"`

### Task 2: StarterRedisBootIT 断言组 A —— #13 业务 RED

**Files:** Create: `orion-spring-boot-starter-redis/src/test/java/com/orion/starter/redis/StarterRedisBootIT.java`

- [x] **Step 2.1** 写测试类（先只写断言组 A + 类骨架）。要点（勿偏离，design §3.2）：
  - **全量自动发现**：TestApp = `@SpringBootConfiguration @EnableAutoConfiguration`（镜像 `AsyncProjectionCheckpointResumeIT.TestApp`，含 OutboxJpa 旁路 mock 五件套 + `orion.outbox.enabled=false`）。**禁止** `@ImportAutoConfiguration` 指定顺序；**禁止**手注 `IntegrationEventConsumer` bean（必须只由 starter-jpa 提供，否则 RED 消失）。
  - fixture 仅：`IntegrationEventTopicProvider`（`() -> Set.of(TOPIC)`）+ `IntegrationEventTypeResolver` + JPA 属性（`spring.jpa.hibernate.ddl-auto=update`、`orion.jpa.domain-repository=com.orion.starter.redis.__no_domain__`）。
  - 容器：`GenericContainer` Redis（镜像/端口对照 `RedisContainerFixture`）+ `MySQLContainer`（对照 ResumeIT L82-83）；属性 `spring.data.redis.host/port` + `spring.datasource.*` 经 `SpringApplicationBuilder.properties(...)`（ResumeIT `startApp()` 形态）。

```java
@Test
@DisplayName("2.1-C6c #13：全量自动发现下消费组件必须在场（修复前确定性红）")
void fullDiscoveryAssemblesRedisConsumerComponents() {
    try (ConfigurableApplicationContext ctx = startApp()) {
        assertThat(ctx.getBeanNamesForType(
                org.springframework.data.redis.stream.StreamMessageListenerContainer.class))
                .as("listenerContainer：afterName 缺失时条件早于 starter-jpa 求值 → 静默缺席")
                .isNotEmpty();
        assertThat(ctx.getBeanNamesForType(com.orion.eventbus.redis.RedisStreamListener.class))
                .isNotEmpty();
        assertThat(ctx.getBeanNamesForType(
                com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler.class))
                .isNotEmpty();
    }
}
```

- [x] **Step 2.2** 观察 RED（这是 #13 的业务 RED，记录进验收 TDD 证据表）：

```bash
mvn -pl orion-spring-boot-starter-redis -am test -Dskip.testcontainers=false -Dtest=StarterRedisBootIT -Dsurefire.failIfNoSpecifiedTests=false
```

Expected: **FAIL** —— `listenerContainer`（或三者之一）`isNotEmpty` 断言失败。失败必须是断言失败而非启动异常；若启动异常，先修 TestApp 属性/mock（那是环境错误，不算 RED）。
- [x] **Step 2.3** Commit（RED 入库，本仓惯例允许 RED commit 与 GREEN 同 commit——若沿用「测试+实现一并提交」惯例则跳过本步，验收表记命令输出即可）。

### Task 3: 归并迁移 + afterName —— GREEN

**Files:** Modify: `OrionEventBusRedisAutoConfig.java`、`RedisStreamConsumerAutoConfig.java`（路径见 File Structure）

- [x] **Step 3.1** `OrionEventBusRedisAutoConfig`：删除 `redisStreamListener` / `redisStreamPendingRecoveryScheduler` / `deadLetterPublisher` / `integrationEventDeserializer` 四个 @Bean 方法与类级 `@EnableScheduling`（及失效 import）；保留 `redisStreamProperties`（@Primary）/ `stringRedisTemplate` / `redisStreamService` / `eventJsonCodec` / `redisEventBus` 与 `@AutoConfigureBefore`；类 Javadoc 改「仅装配发布侧 + 共享基础设施 bean（消费组件见 RedisStreamConsumerAutoConfig，2.1-C6c #13 归并）」。**bean 方法体逐字搬迁，不改实现**（design §5「原样搬迁」；含各自 `@ConditionalOnMissingBean` 等 bean 级注解，唯一删除项 = 被类级承接的 `@ConditionalOnBean(IntegrationEventConsumer)`）。
- [x] **Step 3.2** `RedisStreamConsumerAutoConfig`：类级注解改为

```java
@Slf4j
@AutoConfiguration(after = OrionEventBusRedisAutoConfig.class,
        afterName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig")
@ConditionalOnBean(IntegrationEventConsumer.class)
@EnableScheduling
@RequiredArgsConstructor
```

  迁入四个 @Bean 方法（Javadoc 随行搬迁 + 注明「2.1-C6c #13 自 OrionEventBusRedisAutoConfig 迁入」）；`listenerContainer` 删 bean 级 `@ConditionalOnBean`（类级承接）；scheduler 保留 `@ConditionalOnMissingBean` + `@ConditionalOnBean(IntegrationEventTopicProvider.class)` + `@ConditionalOnProperty(recovery.enabled)`；DLQ/deserializer 保留 `@ConditionalOnMissingBean`。类 Javadoc 补 afterName 时序机理段（逐字镜像 `KafkaConsumerAutoConfig` L45-52 的 followup#2 说明，替换类名）。
- [x] **Step 3.3** GREEN（与 Step 2.2 同命令）：

```bash
mvn -pl orion-spring-boot-starter-redis -am test -Dskip.testcontainers=false -Dtest=StarterRedisBootIT -Dsurefire.failIfNoSpecifiedTests=false
```

Expected: PASS。
- [x] **Step 3.4** 模块回归：

```bash
mvn -pl orion-event-bus-redis,orion-redis -am test
```

Expected: PASS（orion-redis 壳模块 `RedisStreamPropertiesCompatTest` 绿。注意：`ShimInterfaceCompatTest` 在 orion-integration-test 的 `it.arch` 包，本命令**不**覆盖，壳兼容首证在 Task 9.1 全量回归；壳测试红了→按 spec R1 就地修引用，不扩范围）。
- [x] **Step 3.5** Commit：`fix(redis): 2.1-C6c #13 消费装配归并迁移 + afterName（镜像 KafkaConsumerAutoConfig 拓扑）+ StarterRedisBootIT RED→GREEN`

### Task 4: 断言组 B + 冒烟 + sweep

**Files:** Modify: `StarterRedisBootIT.java`；sweep 命中文件

- [x] **Step 4.1** 断言组 B（新增测试方法，**独立 ctx、不引 starter-jpa 的 bean**——用 `@EnableAutoConfiguration(excludeName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig")` 或第二个无 starter-jpa mock 的 TestApp）：断言无 `IntegrationEventConsumer` 时 `StreamMessageListenerContainer`/`RedisStreamListener`/scheduler **缺席**且 `RedisEventBus` 在场（`IntegrationEventBus` 类型 bean 是 `RedisEventBus` 非 NoOp）。Run 同 Step 3.3 命令 → PASS。
- [x] **Step 4.2** 冒烟（组 A ctx 内追加）：`eventBus.publish(...)`（fixture 事件三件套镜像 `RedisStreamFidelityIT` L186-237）→ Awaitility 断言 `received_event` 表 1 行（`JdbcTemplate`/`EntityManager` 查询）。Run → PASS。
- [x] **Step 4.3** sweep（spec §2.3 C2 已核实清单）：

```bash
grep -rn "OrionEventBusRedisAutoConfig\|RedisStreamConsumerAutoConfig" --include='*.java' orion-*/ | grep -v "orion-event-bus-redis/src/main"
```

  逐个命中判定：精确 import 发布配置且依赖被迁 bean（listener/scheduler/DLQ/deserializer）→ 补 import `RedisStreamConsumerAutoConfig`；只用发布 bean → 不动。预期命中约 14 个文件：`it/event` 六 IT（仅用发布侧则零改）、`AsyncProjectionAutoConfigIT`（对两配置类是**双 exclude**（FQN 字符串）非双 import，类名不变 → 零改）、`RedisStreamFidelityIT`（双 import，零改）、C6b `ProjectionFidelityIT`（8 处 exclude FQN 字符串，零改）、`EventUpgradeIT`（仅 Javadoc 提及，零改）、orion-redis 壳 src/main（R1 保持不动）、starter-redis 既有 2 个 slice 单测（其断言的是发布-only ctx 下消费组件**缺席**，归并后语义不变，零改）。
- [x] **Step 4.4** IT 模块回归：

```bash
mvn -pl orion-integration-test -am test -Dtest='com.orion.it.redis.*IT,com.orion.it.event.*IT' -Dsurefire.failIfNoSpecifiedTests=false
# 执行期勘误：必须带 -am（或先 install 改动模块）——无 -am 从 ~/.m2 解析 orion-* jar，
# stale jar 会让自动装配候选静默缺类（AsyncProjectionAutoConfigIT 误红实录，见验收）
```

Expected: PASS。
- [x] **Step 4.5** Commit：`test(2.1-C6c): StarterRedisBootIT 断言组 B + 冒烟 + C2 引用面 sweep`

## Chunk 2: E2E 线（ProjectionRedisFidelityIT S6 → S1 → S2 → S3 → S4 → S5）

### Task 5: TestApp + S6 无-Kafka 装配契约

**Files:** Create: `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/ProjectionRedisFidelityIT.java`

- [x] **Step 5.1** 类骨架（`@TestMethodOrder(OrderAnnotation.class)`，容器 `RedisContainerFixture.newContainer()` + `MySqlContainerFixture` 复用；`@DirtiesContext(AFTER_CLASS)`）。TestApp 按 spec §4 白名单：`@SpringBootConfiguration` + `@EnableAutoConfiguration(excludeName = { OrionEventBusKafkaAutoConfig、KafkaConsumerAutoConfig、KafkaTopicAdminAutoConfig 的 FQN, MongoAutoConfiguration/MongoDataAutoConfiguration, `org.redisson.spring.starter.RedissonAutoConfigurationV2`（**必须是 V2**——registered auto-config 实名，C6b ProjectionFidelityIT L77/L1047 同款；写 `RedissonAutoConfiguration` 会异常或排除失效）, WebMvcAutoConfiguration })` + OutboxJpa 旁路 mock 五件套与属性（镜像 ResumeIT；`orion.outbox.enabled=false`、`orion.jpa.domain-repository=__no_domain__`、`spring.jpa.hibernate.ddl-auto=update`）+ Redis 属性（`spring.data.redis.host/port` + `orion.redis.stream.consumer-group=c6c-fidelity`、`max-delivery-count=3`、`recovery.min-idle-time-ms=200`、`recovery.scan-interval-ms=300000`）。fixture：`C6cRedisEvent extends IntegrationEvent`（`@Subscribe(TOPIC)`，带 `arId`）、`C6cRedisEventData implements IntegrationEventData`、JPA 读模型实体 `C6cRedisReadRow`（id=eventId, payload 列）、`C6cRedisProjection implements Projection<C6cRedisEvent>`（`EntityManager.persist/merge` upsert + `AtomicInteger` 计数 + `shouldFail` 开关）、`GetC6cRowQuery` + `@QueryHandler` bean（经 `EntityManager` 查行；读侧形态对照 `ProjectionFidelityIT`）。**禁止**手注 invoker/checkpoint store/registrar 替身（三者必须来自生产自动装配）。属性另加 `spring.sql.init.mode=never`（+ driver-class-name，对照 C6b ProjectionFidelityIT L600-607——example-bootstrap 在 IT test classpath，防 spec R3 yaml 泄漏，预烘焙不等「起不来再修」）。（偏差注记：spec §4 白名单的 `@ImportAutoConfiguration` Redis 翼在此实现为纯全量发现 + excludeName——event-bus-redis 两配置均在 `AutoConfiguration.imports`，自动发现即达，且混用两注解不推荐；壳 `OrionRedisAutoConfig` 被顺带发现无害——其 lock bean 有 `@ConditionalOnBean(RedissonClient)` 门。）
- [x] **Step 5.2** S6：

```java
@Test @Order(0)
void s6_noKafkaAssemblyContract() {
    assertThat(ctx.getBeanNamesForType(com.orion.eventbus.kafka.KafkaEventBus.class)).isEmpty();
    assertThat(ctx.containsBean("kafkaBrokerExclusivityGuard")).isFalse();
}
```

（`KafkaEventBus` 类字面量可用——orion-event-bus-kafka 在 IT test classpath；断言的是 **bean 缺席**。）
- [x] **Step 5.3** Run（下文 CMD-REDIS-FIDELITY，全 chunk 复用）：

```bash
mvn -pl orion-integration-test -am test -Dtest=com.orion.it.cqrs.fidelity.ProjectionRedisFidelityIT -Dsurefire.failIfNoSpecifiedTests=false
```

Expected: S6 PASS（ctx 起得来 = 白名单正确；起不来先修 excludes/mocks，属环境调试非 RED）。
- [x] **Step 5.4** Commit：`test(2.1-C6c): ProjectionRedisFidelityIT 骨架 + S6 无-Kafka 装配契约`

### Task 6: S1 主链路 + S2 幂等（事后回归，spec §5 豁免已批）

- [x] **Step 6.1** S1：`eventBus.publish(data)` → Awaitility：投影计数=1、`C6cRedisReadRow` 落库、`mediator.send(new GetC6cRowQuery(eventId))` 命中、checkpoint 行 `(C6cRedisProjection, "redis:" + streamKey)` 且 position = 实际 RecordId（用 `StringRedisTemplate` `XRANGE` 取尾 RecordId 对拍；checkpoint JPQL 镜像 ResumeIT L240-265）。Run → PASS。
- [x] **Step 6.2** S2：对同 eventId 再 publish 一条同 `eventId` 的 envelope（Redis 无 broker 级去重，直接二次 publish 即重投等价）→ 投影计数仍 1、读模型仍 1 行（`received_event` UK 生效）、checkpoint 单调（新 RecordId > 旧，正常推进；断言不回退）。Run → PASS。
- [x] **Step 6.3** Commit：`test(2.1-C6c): S1 主链路 + S2 幂等（Redis→invoker→投影→QueryHandler→checkpoint）`

### Task 7: S3 失败→PEL→恢复协同

- [x] **Step 7.1** S3（范式 = `RedisStreamFidelityIT` L157-184 + checkpoint 断言）：`projection.shouldFail=true` → publish → 等投影被调 ≥1（invoker 事务回滚：`received_event` 无行、checkpoint 未推进、读模型无行——三者显式断言）→ `shouldFail=false` + sleep 250ms → `recoveryScheduler.runOnce()` → 成功：计数 +1、读模型 1 行、checkpoint = 该消息 RecordId、`XPENDING` 为空（已 ACK）。Run → PASS。
- [x] **Step 7.2** Commit：`test(2.1-C6c): S3 失败不推进 + PEL 恢复重投与投影/checkpoint 协同`

### Task 8: S4 停-投-续 + S5 DLQ 边界

- [x] **Step 8.1** S4（两 ctx 范式镜像 ResumeIT，Redis 版）。**隔离硬前提**：S4 专用 topic + 专用 consumer-group + 专用 TestApp 变体（其 `TopicProvider` 只返回 S4 topic）——类级 ctx 的 container 是同 group 竞争消费者，共用 topic/group 会把「停机期」消息即时吃掉（`received_event` 共库去重后无法挽回），backlog 永不成立；C6b 同题解法 = `ProjectionFidelityIT` S7 专用 ResumeTestApp（L168/L1302）。流程：ctx1（S4 TestApp）消费波① → 关 ctx1 → **直连** `StringRedisTemplate`（独立构造，不取 ctx bean）向 S4 stream XADD 停机期 envelope → 起 ctx2 → 断言：波① 计数不变（不重投影）、停机期各 1 次、checkpoint = 停机期 RecordId、S4 消费组 `XPENDING` 空。方法内自管两段 ctx（`SpringApplicationBuilder`，对照 ResumeIT `startApp()`），类级 ctx 不动。Run → PASS。
- [x] **Step 8.2** S5：`shouldFail=true` 持续 → publish → 反复 `runOnce()`（sleep > min-idle 间隔）直至投递次数达 `max-delivery-count=3` → 断言：DLQ stream（`streamKey + ".dlq"`）长度 1、原 stream `XPENDING` 空（已转移 ACK）、投影不再被调（计数封顶）、checkpoint 未推进、读模型无行。Run → PASS。
- [x] **Step 8.3** 全套件连跑：CMD-REDIS-FIDELITY → S1–S6 全 PASS，锁定 `Tests run: 6`。可选 ×3 同命令零 flaky（记入 acceptance，非硬线）。
- [x] **Step 8.4** Commit：`test(2.1-C6c): S4 停-投-续 + S5 DLQ 边界 — ProjectionRedisFidelityIT S1–S6 全绿`

## Chunk 3: 收口（回归 + acceptance + 索引）

### Task 9: 回归兜底 + 验收文档

- [x] **Step 9.1** 回归三连（spec §8 ③④）：

```bash
mvn -pl orion-event-bus-redis,orion-redis,orion-integration-test -am test
mvn -pl orion-spring-boot-starter-redis,orion-spring-boot-starter-kafka -am test   # 双 starter slice 互不回归
mvn -DskipTests install -q && mvn test    # 全量 reactor（spec §8 ④ 原样，K6/C6b「reactor 零红」口径；不得省略 mvn test）
```

Expected: 全 PASS；记录各套件 `Tests run` 数。
- [x] **Step 9.2** 写 `doc/project-refactor-plan/acceptance/2.1-c6c-redis-projection-fidelity.md`（orion-refactor-workflow §6 模板）：任务摘要 / 实现摘要（分「#13 归并迁移」「StarterRedisBootIT」「ProjectionRedisFidelityIT」三小节 + 影响文件表）/ 验收清单对照 09-cqrs §3 C6c ①–⑧ / 测试结果表 / **TDD 证据表**（#13 = Step 2.2 RED + Step 3.3 GREEN 命令与输出；S1–S6 = 事后回归豁免，design §5 已批，记入设计偏差记录）/ 兼容口径 C1–C4 与 R1–R5 处置 / 已知遗留。
- [x] **Step 9.3** `acceptance/README.md`：「已落地任务」表加 2.1-C6c 行（✅ 已验收 + commit hash 列）；§跨任务通用遗留 **#13 销账**（条目标 ✅ + 注 `2.1-C6c 收口`，格式镜像同节条目 14 的 ✅ 收口写法；保留原文不改写——追加惯例）。
- [x] **Step 9.4** Commit：`docs(2.1-C6c): 验收记录 + README 索引 + 遗留 #13 销账`；随后按仓惯例 hash 回填 commit。

---

**执行纪律**：一次只推进一个 Step；容器类失败先区分「断言失败 vs 环境失败」（Docker 未起 / 端口冲突 = 环境，不得记 RED）；每个 GREEN 用与 RED 完全相同的命令。若实现中发现必须改生产 SPI 或触碰 Kafka 配置 → 停下回 spec（红线，design §7-4）。
