# U7 Terminal Fidelity and Performance Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 收敛 Redis/Kafka 的 Gson codec 与 canonical receive 解码路径，冻结 2.3 终态 API/退役集合，并以真实 Fidelity、事务、启动和性能证据关闭 U7。

**Architecture:** 新增仅依赖 `orion-api`、`orion-event-core` 与 Gson 的 `orion-event-codec-gson`，由共享 decoder 完成 canonical 根解析、公共校验与 typed payload 解码；Redis/Kafka facade 保留原 FQN 和构造器，只负责 broker metadata 校验与 `BrokerPosition`。终态以版本化 manifest、真容器矩阵、固定 harness 的 legacy/candidate 对拍和完整 Reactor 共同验收。

**Tech Stack:** Java 21、Maven Reactor、Gson、JUnit 5、AssertJ、ArchUnit、Spring Boot、Testcontainers（MySQL 8.4 / Redis 7.2 / Kafka）、`javap -public`。

**Design:** [`docs/superpowers/specs/2026-08-21-u7-terminal-fidelity-performance-design.md`](../specs/2026-08-21-u7-terminal-fidelity-performance-design.md)

**Execution constraints:** 实现阶段先使用 `@tdd`；编译错误、环境错误和既有绿基线不得登记为 RED。baseline test-only commit、候选代码 commit、验收/派生文档 commit 必须分开；不得 amend。U6-S2/U6-S3 的历史 TDD 偏差保持原文，不得重写。

---

## File Structure

### New production module

- `orion-event-codec-gson/pom.xml`：声明共享 Gson codec 模块及严格依赖白名单。
- `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/GsonEventJsonCodec.java`：唯一内置 Gson `EventJsonCodec` 实现，保留原构造器和 String SPI 行为。
- `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/TreeEventJsonCodec.java`：package-private tree decode 能力，不扩展公共 SPI。
- `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalReceivedEventDecoder.java`：两阶段 canonical parse/decode 编排与统一异常边界。
- `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/ParsedCanonicalEvent.java`：公共字段、payload tree、origin raw tree 的 parse 结果。
- `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalReceivedEvent.java`：校验后的 metadata、typed `DomainEvent` 与 origin。
- `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalPayloadDecodingException.java`：typed decode 失败上下文和原始 cause。
- `orion-event-codec-gson/src/test/java/com/orion/event/codec/gson/GsonEventJsonCodecTest.java`：String SPI、tree path、升级与 wire bytes。
- `orion-event-codec-gson/src/test/java/com/orion/event/codec/gson/CanonicalReceivedEventDecoderTest.java`：canonical 成功、字段边界、失败顺序和 fallback 矩阵。

### Adapter migration

- `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializer.java`：保留 facade，委托共享 decoder，校验 stream key 并组装 Redis 位点。
- `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializer.java`：保留 facade，委托共享 decoder，校验 topic/key 并组装 Kafka 位点。
- `orion-event-bus-redis/src/test/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializerTest.java`：Redis metadata 顺序与位点。
- `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializerTest.java`：Kafka metadata 顺序与位点。
- `orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveParityTest.java`：双 adapter 的结果、公共异常 class/message/cause 对拍。
- `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/GsonEventJsonCodec.java`：终态删除。
- `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/GsonEventJsonCodec.java`：终态删除。

### Terminal guards and performance

- `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalStructureGuardTest.java`：共享模块存在、旧 codec 消失、adapter 无 Gson/root helper 三个可独立运行的守卫。
- `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalApiManifestGuardTest.java`：重建 `javap -public` 签名并校验 API/退休 manifest。
- `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalManifestSupport.java`：仅供上述 guard 使用的 manifest 读取、源码扫描和 `javap` 规范化工具。
- `orion-integration-test/src/test/resources/u7/terminal-public-api.txt`：来自 clean `3ba0e06` 的稳定公共签名。
- `orion-integration-test/src/test/resources/u7/terminal-retired-types.txt`：排序的 `TYPE<TAB>FQN` 与 `SOURCE<TAB>path` 集合。
- `orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveDecodeBenchmark.java`：固定 fixture、反射 codec、四组场景与统计输出。
- `docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`：覆盖审计、RED/GREEN、baseline/candidate、容器矩阵和 Reactor 计数原始证据。

### Reactor, wiring, active references, and derived docs

- `pom.xml`、`orion-bom/pom.xml`、`orion-event-codec-gson/pom.xml`：reactor、BOM 与新模块依赖边界。
- `orion-event-bus-redis/pom.xml`、`orion-event-bus-kafka/pom.xml`、`orion-integration-test/pom.xml`：以共享 artifact 替换 adapter 直接 Gson，并让测试模块看到新实现。
- `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java`、`orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/OrionEventBusKafkaAutoConfig.java`：默认 bean 改用共享实现，自定义 `EventJsonCodec` 退让语义不变。
- `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`、`AdapterModulesBoundaryTest.java`：新增共享模块边界，移除 adapter 的 `com.google.gson..` 放行。
- 所有 `rg -l 'eventbus\.(redis|kafka)\.codec\.GsonEventJsonCodec'` 命中的活动生产/测试文件：迁移到 `com.orion.event.codec.gson.GsonEventJsonCodec`；历史 acceptance/validation 不倒写。
- `document/project-refactor-plan/02-architecture.md`、`03-abstractions.md`、`adr/0008-unified-event-model-and-bus.md`、`migration/2.3-unified-event-bus-upgrade.md`、`09-execution-plan-2.x-unified-bus.md`：终态架构、迁移与 U7 状态。
- `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u7-terminal-fidelity-performance.md`、`document/project-refactor-plan/acceptance/README.md`：U7 验收和遗留 #10～#12 销账。

---

## Chunk 1: Freeze Test-Only Baselines

### Task 1: Audit the Existing Acceptance Matrix Before Adding Tests

**Files:**
- Create: `docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`
- Read: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md:481`
- Read: `docs/superpowers/specs/2026-08-21-u7-terminal-fidelity-performance-design.md:357`
- Read: existing tests under `orion-integration-test/src/test/java/com/orion/it/event/`, `outbox/`, `redis/`, `kafka/`

- [ ] **Step 1: Create the coverage audit table without claiming execution results**

Start the ledger with source SHA `3ba0e06`, design commit `a99b33c`, JDK/Docker status fields set to `NOT RUN`, and these rows:

```markdown
| Requirement | Existing evidence | Gap | Action |
| --- | --- | --- | --- |
| LOCAL / rollback | `DistributedDomainEventOutboxIT#unannotatedAggregateEventKeepsLocalDeliveryEquivalentAfterCommit`, `#rolledBackAggregateEventWritesNoSnapshotAndDoesNotInvokeTheLocalHandler` | audit | reuse or name exact missing assertion |
| DISTRIBUTED Redis canonical | `DistributedDomainEventOutboxIT#publishedPureDomainEventTravelsThroughOutboxRedisCanonicalWireSiblingHandlerAndReceipt` | audit | reuse or fill |
| LOCAL_FIRST Redis/Kafka | `DistributedDomainEventOutboxIT#localFirstWritesBothRowsAndSameConsumerExecutesOnceAcrossLocalAndRedis`, `KafkaLocalFirstFidelityIT#localFirstRoundTripPreservesKafkaOriginAndExecutesSameConsumerOnce` | audit | reuse or fill |
| receipt identity/concurrency | `LocalFirstSharedReceiptIT#concurrentFirstArrivalExecutesOneHandlerAndRetrySkipsCleanly` and sibling methods | audit | reuse or fill |
| transaction rollback | `RepositoryConstructorReceiptTransactionIT#repositoryConstructorRollsBackReceiptAndHandlerEffectBeforeRetry`, `LocalFirstSharedReceiptIT#handlerFailureRollsBackReceiptAndSideEffectButOuterMarkerCommits` | audit | reuse or fill |
| target mismatch | `DistributedDomainEventOutboxIT#storedTargetMismatchParksOnlyTheExactDistributedRowWithoutRedisIo` | audit | reuse or fill |
| capability/startup | `LocalFirstCapabilityAutoConfigIT#starterJpaProvidesCanonicalCapabilityAutoConfiguration`, `#canonicalCapabilityFailsClosedUnlessTheCompleteSharedTopologyIsProvable`, `LocalFirstDisabledCapabilityJpaIT#unscannedLocalFirstFailsBeforeRealJpaWriterWhenCapabilityIsDisabled`, `StarterKafkaDualBrokerFailFastTest#failsFastWhenRedisAndKafkaBothOnClasspath` | audit | reuse or fill |
| Redis recovery / Kafka DLT | `OutboxLeaseRecoveryIT#killDashNineRestartRecoversProcessingViaWorkerRegistry`, `#workerBClaimsAfterLeaseExpired`, `OutboxStartupAutoConfigIT#killDashNinePredecessorIsRecoveredAndRepublishedWithinFiveSeconds`, `KafkaDltErrorHandlerAssemblyTest#errorHandlerAssemblesUnderBootKafkaAutoConfiguration`, `#errorHandlerAbsentWhenDltDisabled`, `KafkaDltProducerLifecycleTest#dltProducerHolderDestroyedOnContextClose` | audit | reuse or fill |
```

- [ ] **Step 2: Inspect every referenced assertion and replace each `audit` cell**

Use `COVERED` only when the named method asserts the U7 field/transition itself. Otherwise write a concrete gap such as `Kafka typed upgrade has no broker round-trip assertion`; do not infer coverage from a class name.

- [ ] **Step 3: Run only the non-container Gate 0 baseline and record it as existing green evidence**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=RedisReceiveShapeTest,KafkaReceiveShapeTest,GsonEventJsonCodecTest,NeutralWireEnvelopeParityTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false clean test
```

`clean` removes stale reports from every selected/required reactor module before execution. Expected reports: Redis shape 2, Kafka shape 2, codec 9, wire parity 1, EventBus retirement 6, Deprecated retirement 9; aggregate exactly `29 tests, 0 failures, 0 errors, 0 skipped`. Assert that these are the only six `TEST-*.xml` files produced, then sum their attributes rather than using a single Maven module summary. If the current source produces a different count, stop and reconcile the source/test selection before editing code; do not rewrite the design baseline.

- [ ] **Step 4: Leave the ledger uncommitted until the final documentation commit**

The baseline source/test commit must remain test-only. The ledger will later receive commit SHAs, blob hashes and raw results, then enter the final documentation commit.

### Task 2: Add Independently Runnable Terminal Structure and Manifest Guards

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalStructureGuardTest.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalApiManifestGuardTest.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalManifestSupport.java`
- Create: `orion-integration-test/src/test/resources/u7/terminal-public-api.txt`
- Create: `orion-integration-test/src/test/resources/u7/terminal-retired-types.txt`
- Read: `orion-integration-test/src/test/java/com/orion/it/arch/U5IntegrationRetirementGuardTest.java`
- Read: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusRetirementGuardTest.java`
- Read: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`

- [ ] **Step 1: Write three focused structure-guard methods**

Use repository-relative file/POM/source checks and no imports from the future module:

```java
@Test
void sharedGsonCodecModuleExists() {
    assertThat(root.resolve("orion-event-codec-gson/pom.xml")).exists();
    assertThat(read(root.resolve("pom.xml")))
            .contains("<module>orion-event-codec-gson</module>");
}

@Test
void adapterSpecificGsonCodecsAreRetired() {
    assertThat(root.resolve(REDIS_LEGACY_CODEC)).doesNotExist();
    assertThat(root.resolve(KAFKA_LEGACY_CODEC)).doesNotExist();
    assertThat(load(REDIS_LEGACY_FQN)).isNull();
    assertThat(load(KAFKA_LEGACY_FQN)).isNull();
}

@Test
void adaptersContainNoGsonOrCanonicalRootHelpers() {
    assertThat(adapterPoms()).allSatisfy(pom -> assertThat(read(pom))
            .doesNotContain("<artifactId>gson</artifactId>"));
    assertThat(adapterJavaSources()).allSatisfy(source -> assertThat(stripComments(read(source)))
            .doesNotContain("com.google.gson")
            .doesNotContain("JsonParser.parseString")
            .doesNotContain("requiredText(JsonObject")
            .doesNotContain("optionalText(JsonObject"));
}
```

Exclude `target`, `.git`, `.idea`, `graphify-out`, `node_modules`, the new guard itself, historical docs, acceptance and validation evidence from source scans.

- [ ] **Step 2: Run each structure method separately and capture three genuine RED results**

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=U7TerminalStructureGuardTest#sharedGsonCodecModuleExists \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Repeat for `adapterSpecificGsonCodecsAreRetired` and `adaptersContainNoGsonOrCanonicalRootHelpers`. Expected: each run fails on its own business assertion, not compilation/environment setup. Record all three failures in the ledger.

- [ ] **Step 3: Generate the public API manifest from clean `3ba0e06` artifacts**

Create a temporary detached worktree at an explicit `mktemp -d` path, compile `orion-api` and `orion-event-core` on `3ba0e06`, run `javap -public` over exactly the packages listed in design §10.3, then normalize by removing artifact paths, `Compiled from` lines, blank lines and non-semantic whitespace; sort by FQN and signature. First line:

```text
# source=3ba0e06; tool=javap -public; normalized=sorted-fqn-signature-no-path-no-compiled-from
```

Copy only the deterministic manifest into `terminal-public-api.txt`, remove the temporary worktree with `git worktree remove <exact-path>`, and run generation twice to assert byte identity.

- [ ] **Step 4: Generate the retired manifest as two independent sets**

Read the existing guard declarations and union their FQN sets and source-path sets independently:

- reflect `RETIRED_TYPES` and `RETIRED_SOURCE_FILES` from `U5IntegrationRetirementGuardTest`;
- reflect `RETIRED_TYPES` and `RETIRED_SOURCE_FILES` from `DeprecatedManifestRetirementGuardTest`;
- for `EventBusRetirementGuardTest`, reflect `EVENT_BUS_FQN`, `OLD_TRANSPORT_FQN`, `OLD_MISMATCH_FQN`, and explicitly add the four paths that its assertions require absent:
  `orion-event-core/src/main/java/com/orion/event/bus/EventBus.java`,
  `orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java`,
  `orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java`,
  `orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeEventBus.java`.

Then add:

```text
TYPE	com.orion.eventbus.kafka.codec.GsonEventJsonCodec
TYPE	com.orion.eventbus.redis.codec.GsonEventJsonCodec
SOURCE	orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/GsonEventJsonCodec.java
SOURCE	orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/GsonEventJsonCodec.java
```

Sort records lexically. Do not synthesize a one-to-one TYPE/SOURCE pairing.

- [ ] **Step 5: Implement the terminal manifest guard**

`U7TerminalManifestSupport` must expose package-private helpers for: reading comment-prefixed manifests, invoking the JDK `javap` executable, normalizing signatures, reflecting the two existing private retired lists plus the three named `EventBusRetirementGuardTest` FQN constants, contributing the four explicit EventBus source paths above, scanning active production Java/resources/POM files, and loading a class without throwing. `U7TerminalApiManifestGuardTest` must have separate methods for:

```java
@Test void supportedPublicApiMatchesFrozenManifest();
@Test void retiredManifestContainsEveryExistingGuardEntry();
@Test void retiredSourcesAndTypesAreAbsent();
@Test void activeProductionFilesContainNoRetiredFqn();
@Test void productionSourceStillContainsNoDeprecatedDeclaration();
```

The first two methods must be GREEN on the baseline commit. The absence/zero-reference methods are intentional RED until the two old codec classes and active references are deleted; run them individually and record the expected violations.

### Task 3: Freeze the Legacy Receive Benchmark Harness

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveDecodeBenchmark.java`
- Verify: `orion-integration-test/pom.xml:208-248`

- [ ] **Step 1: Implement one byte-stable benchmark harness**

The class must require both system properties, reflect the shared constructor shape, create one `DefaultEventTypeRegistry` and one v1->v2 `EventUpgrader`, and exercise actual `RedisReceivedEventDeserializer` / `KafkaReceivedEventDeserializer` facades. Use a fixed Gson fixture serializer unrelated to the codec under test to prebuild 256 canonical bodies outside timed loops.

```java
private static EventJsonCodec codec(String property, EventUpgraderFactory upgraders,
                                    EventTypeRegistry registry) throws Exception {
    String fqn = System.getProperty(property);
    if (fqn == null || fqn.isBlank()) {
        throw new IllegalArgumentException("missing required system property: " + property);
    }
    return (EventJsonCodec) Class.forName(fqn)
            .getConstructor(EventUpgraderFactory.class, EventTypeRegistry.class)
            .newInstance(upgraders, registry);
}
```

Cover the Cartesian product `redis|kafka x 1KiB|16KiB x latest|v1-to-v2`. Each case performs 10 unreported warmup batches and 9 measured batches; use 10,000 iterations for 1 KiB and 2,000 for 16 KiB. Sort the 9 `ns/op` values and report values, median, ops/s, min/max and `(max-min)/median*100` without a threshold assertion.

- [ ] **Step 2: Prove default tests do not select the benchmark**

Run both commands and compare their effective Surefire includes:

```bash
mvn -q -pl orion-integration-test -DskipTests help:effective-pom \
  -Doutput=orion-integration-test/target/u7-effective-default.xml
mvn -q -pl orion-integration-test -DskipTests -Pbenchmark help:effective-pom \
  -Doutput=orion-integration-test/target/u7-effective-benchmark.xml
```

Expected: default includes only `*Test`, `*Tests`, `*IT`; `benchmark` includes only `*Benchmark`. Modify `orion-integration-test/pom.xml` only if the two generated effective POMs disprove that isolation; keep generated files under `target/` and do not commit them. Do not introduce JMH or a default CI threshold.

- [ ] **Step 3: Commit the test-only baseline**

Run `git diff --check`, then use `git status --short` and `git ls-files --others --exclude-standard` to include untracked files in the scope audit. Stage only the named harness, guard and resource paths; after staging, require `git diff --cached --name-only` to contain only those paths and any strictly necessary test-profile adjustment. Then commit:

```bash
git add orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalStructureGuardTest.java \
  orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalApiManifestGuardTest.java \
  orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalManifestSupport.java \
  orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveDecodeBenchmark.java \
  orion-integration-test/src/test/resources/u7
git commit -m "test(2.3-U7): 冻结终态 manifest 与接收性能基线"
```

Add `orion-integration-test/pom.xml` only if Step 2 proved a profile change necessary. Do not add the validation ledger to this commit.

- [ ] **Step 4: Run and archive the legacy baseline on that exact commit**

Run the design §8.1 command with:

```text
orion.benchmark.redis-codec-class=com.orion.eventbus.redis.codec.GsonEventJsonCodec
orion.benchmark.kafka-codec-class=com.orion.eventbus.kafka.codec.GsonEventJsonCodec
```

Record commit SHA, `git hash-object orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveDecodeBenchmark.java`, Java version, machine/OS, JVM flags, all raw batch values and medians in the uncommitted ledger. This is measurement evidence, not TDD RED.

---

## Chunk 2: Build the Shared Codec and Decoder

### Task 4: Add the Isolated Gson Codec Module

**Files:**
- Create: `orion-event-codec-gson/pom.xml`
- Create: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/GsonEventJsonCodec.java`
- Create: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/TreeEventJsonCodec.java`
- Create: `orion-event-codec-gson/src/test/java/com/orion/event/codec/gson/GsonEventJsonCodecTest.java`
- Modify: `pom.xml:10-37`
- Modify: `orion-bom/pom.xml:328-440`
- Modify: `orion-integration-test/pom.xml:142-153`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/AdapterModulesBoundaryTest.java`

- [ ] **Step 1: Re-run the first structure RED on the committed baseline**

Run the exact Task 2 command for `U7TerminalStructureGuardTest#sharedGsonCodecModuleExists`. Expected: FAIL because `orion-event-codec-gson/pom.xml` and the root `<module>` entry are absent. Save the assertion text in the ledger.

- [ ] **Step 2: Add the minimal Maven module and dependency boundaries**

Insert `orion-event-codec-gson` after `orion-event-core` in the root reactor and add `com.orion:orion-event-codec-gson:${project.version}` to the Orion BOM. Its POM has compile dependencies only on `orion-api`, `orion-event-core`, and `com.google.code.gson:gson`; test dependencies only on JUnit Jupiter and AssertJ. Add an enforcer execution with `searchTransitive=false`, deny-all then allow exactly those five artifacts. Add `orion-event-codec-gson` as a test-scope dependency of `orion-integration-test` so ArchUnit imports real shared-module bytecode; do not rely on a not-yet-migrated adapter to provide it transitively.

Add `ArchitectureRules.EVENT_CODEC_GSON_ALLOWED_PACKAGES` with only:

```java
"com.orion.event.codec.gson..",
"com.orion.api..",
"com.orion.event.core..",
"com.google.gson..",
"java.."
```

Add `AdapterModulesBoundaryTest#eventCodecGsonOnlyAllowedDeps` importing `com.orion.event.codec.gson`. This rule must reject Spring, Redis, Kafka, JPA, Mongo, Outbox and starter dependencies without listing each one as an allow-list exception.

- [ ] **Step 3: Add the relocated codec and internal tree capability**

Copy the two legacy implementations' common behavior into one public `GsonEventJsonCodec`. Preserve both constructors and the String SPI byte-for-byte semantics. Add only this package-private internal interface:

```java
interface TreeEventJsonCodec {
    Object decodeToLatest(JsonElement payload, String eventType, int fromVersion);
}
```

Implement its no-upgrade branch without creating a payload String:

```java
int targetVersion = registry.latestVersion(eventType).orElse(fromVersion);
if (targetVersion <= fromVersion) {
    Class<?> type = registry.resolve(eventType, targetVersion);
    return GSON.fromJson(payload, type);
}
EventTypeRegistry.ResolvedRead resolved =
        registry.resolveForRead(eventType, fromVersion, payload.toString());
return GSON.fromJson(resolved.json(), resolved.type());
```

Before this algorithm, throw the existing eventType-bearing `IllegalStateException` when registry is null. Do not modify `EventJsonCodec` or `EventUpgrader`.

- [ ] **Step 4: Write codec behavior and temporary three-way wire parity tests**

In the new module test, port the existing encode/decode/upgrade tests and add direct tree-path tests for latest/no-upgrade, v1->v2 upgrade, missing registry and missing upgrade link. In `orion-integration-test/src/test/java/com/orion/it/event/GsonEventJsonCodecTest.java`, temporarily instantiate the new, Redis legacy and Kafka legacy implementations for the same fixture and assert exact String equality for:

```java
new SampleEvent("a&b=c", 100, Instant.parse("2026-01-02T03:04:05Z"));
new DateSample(Date.from(Instant.parse("2026-01-02T03:04:05Z")));
```

Build `DateSample` by parsing the literal `2026-01-02 03:04:05` with a non-lenient `SimpleDateFormat("yyyy-MM-dd HH:mm:ss")` in the JVM's current default timezone, then require all three codecs and `GsonKit` to equal the fixed literal `{"when":"2026-01-02 03:04:05"}`. For `SampleEvent`, require all three codecs and `GsonKit` to equal `{"name":"a&b=c","amount":100,"occurredAt":"2026-01-02T03:04:05Z"}`. These fixed oracles prove `disableHtmlEscaping`, ISO `Instant`, and date formatting even if all three codec copies share the same defect. Temporary legacy imports are permitted only until Task 8 deletes the old classes; record the passing test output before replacing them with stable golden-wire assertions.

- [ ] **Step 5: Run the new module tests and module boundary**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson,orion-integration-test -am \
  -Dtest=GsonEventJsonCodecTest,AdapterModulesBoundaryTest#eventCodecGsonOnlyAllowedDeps,U7TerminalStructureGuardTest#sharedGsonCodecModuleExists \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: shared-module guard GREEN, all codec/parity tests GREEN, boundary GREEN. Run `mvn -q ... -pl orion-event-codec-gson -am verify -DskipTests` and require the enforcer to pass. Do not migrate either adapter yet; both old receive paths must still compile and their existing tests remain green.

### Task 5: Drive Canonical Root Parsing with Field-Level RED/GREEN

**Files:**
- Create: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalReceivedEventDecoder.java`
- Create: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/ParsedCanonicalEvent.java`
- Create: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalReceivedEvent.java`
- Create: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalPayloadDecodingException.java`
- Create: `orion-event-codec-gson/src/test/java/com/orion/event/codec/gson/CanonicalReceivedEventDecoderTest.java`

- [ ] **Step 1: Add compile-only API skeletons after the module-existence GREEN**

Use public final classes/records because adapter modules consume them, but keep `TreeEventJsonCodec` package-private and exclude the whole package from the supported API manifest. Freeze these signatures:

```java
public final class CanonicalReceivedEventDecoder {
    public CanonicalReceivedEventDecoder(EventJsonCodec codec);
    public ParsedCanonicalEvent parse(String json);
    public CanonicalReceivedEvent decode(ParsedCanonicalEvent parsed);
}

public final class ParsedCanonicalEvent {
    // package-private constructor receives metadata plus payload/origin trees
    public String eventId();
    public Instant timestamp();
    public String eventType();
    public int schemaVersion();
    public String topic();
    public String partitionKey();
    JsonElement payloadTree();
    JsonElement originConsumerIdTree();
}

public record CanonicalReceivedEvent(
        String eventId, Instant timestamp, String eventType, int schemaVersion,
        String topic, String partitionKey, String originConsumerId,
        DomainEvent payload) {}
```

`ParsedCanonicalEvent` uses a package-private constructor so only the shared parser creates it; only the six broker-facing metadata accessors are public, while both Gson tree accessors remain package-private. Constructors reject null codec/parsed with `Objects.requireNonNull`. Method bodies may throw `UnsupportedOperationException("not implemented")` solely to let behavior tests compile; do not add parsing behavior before RED.

- [ ] **Step 2: Write the canonical success and structural validation tests**

Add tests for valid input, unknown extra root fields, absent/null/valid origin, and a table-driven failure matrix. The matrix must cover null/blank body, invalid JSON, non-object root; missing/null/wrong-type/blank `eventId`, `timestamp`, `eventType`, `topic`, `partitionKey`; invalid timestamp; missing/null/non-number/fractional/non-positive/int-overflow `schemaVersion`; missing/null/non-object payload.

Assert exact messages from design §7.1. Include accepted numeric spellings `1`, `1.0`, `1e0`; reject `"1"`, `true`, `1.5`, `0`, `-1`, `2147483648`. For parse failures, use a codec double that fails the test if called, proving parse does not decode payload.

- [ ] **Step 3: Run the parse tests and observe the intended RED**

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson -am \
  -Dtest=CanonicalReceivedEventDecoderTest#parsesCanonicalMetadata,CanonicalReceivedEventDecoderTest#rejectsMalformedCanonicalFields \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: FAIL at `UnsupportedOperationException: not implemented`, with tests compiling and fixtures valid. Record method names and assertion context.

- [ ] **Step 4: Implement one-pass root parsing and exact errors**

`parse` must:

1. reject null/blank before Gson;
2. call `JsonParser.parseString` exactly once and wrap `JsonParseException` as `IllegalArgumentException("canonical envelope must be valid JSON", cause)`;
3. require a JSON object;
4. validate strings with `JsonPrimitive.isString()` rather than coercing numbers/booleans;
5. parse timestamp with `Instant.parse`, retaining `DateTimeParseException` as cause;
6. parse schema text through `new BigDecimal(...).intValueExact()` and require positive;
7. require payload object;
8. save origin raw tree without validating its type or blankness.

Return `ParsedCanonicalEvent`; do not call codec/upgrader and do not construct `ReceivedEventEnvelope`.

- [ ] **Step 5: Re-run parse GREEN and source-shape checks**

Re-run Step 3. Expected: both methods GREEN. Then use `rg -n 'JsonParser.parseString' orion-event-codec-gson/src/main/java` and require exactly one production call in `CanonicalReceivedEventDecoder`.

### Task 6: Drive Typed Decode, Cause Preservation, and Origin Ordering

**Files:**
- Modify: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalReceivedEventDecoder.java`
- Modify: `orion-event-codec-gson/src/main/java/com/orion/event/codec/gson/CanonicalPayloadDecodingException.java`
- Modify: `orion-event-codec-gson/src/test/java/com/orion/event/codec/gson/CanonicalReceivedEventDecoderTest.java`

- [ ] **Step 1: Add typed decode and ordering tests before implementation**

Cover:

- built-in tree path at latest version and v1->v2 upgrade;
- custom `EventJsonCodec` String fallback receives `payload.toString()` exactly once;
- registry missing, unknown type, missing upgrade link, upgrader failure, Gson failure, custom codec failure;
- non-`DomainEvent` result;
- origin absent/null/string success and number/boolean/blank rejection;
- `typed decode failure + invalid origin` returns the typed failure and does not expose origin error.

For registry missing assert:

```java
assertThatThrownBy(() -> decoder.decode(parsed))
        .isInstanceOf(CanonicalPayloadDecodingException.class)
        .hasMessage("canonical payload decode failed: eventType=order.created, schemaVersion=1")
        .hasCauseInstanceOf(IllegalStateException.class)
        .cause().hasMessageContaining("eventType=order.created");
```

For a non-domain decoded object assert the unwrapped message `canonical payload must decode to DomainEvent: eventType=order.created, schemaVersion=1`.

- [ ] **Step 2: Run the typed subset and observe RED**

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson -am \
  -Dtest=CanonicalReceivedEventDecoderTest#decodesBuiltInTreePath,CanonicalReceivedEventDecoderTest#fallsBackToStringCodec,CanonicalReceivedEventDecoderTest#preservesTypedDecodeCause,CanonicalReceivedEventDecoderTest#validatesOriginOnlyAfterTypedDecode \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: FAIL because `decode` still throws `UnsupportedOperationException`, not because test registration/fixtures are broken.

- [ ] **Step 3: Implement the typed boundary with one wrapping point**

Use:

```java
Object decoded;
try {
    decoded = codec instanceof TreeEventJsonCodec treeCodec
            ? treeCodec.decodeToLatest(parsed.payloadTree(), parsed.eventType(), parsed.schemaVersion())
            : codec.decodeToLatest(parsed.payloadTree().toString(), parsed.eventType(), parsed.schemaVersion());
} catch (RuntimeException cause) {
    throw new CanonicalPayloadDecodingException(
            "canonical payload decode failed: eventType=" + parsed.eventType()
                    + ", schemaVersion=" + parsed.schemaVersion(), cause);
}
if (!(decoded instanceof DomainEvent payload)) {
    throw new IllegalArgumentException(
            "canonical payload must decode to DomainEvent: eventType=" + parsed.eventType()
                    + ", schemaVersion=" + parsed.schemaVersion());
}
String origin = optionalOriginAfterDecode(parsed.originConsumerIdTree());
return new CanonicalReceivedEvent(/* parsed metadata */, origin, payload);
```

Do not catch the non-domain or origin validation errors in the typed wrapper. `CanonicalPayloadDecodingException` extends `IllegalArgumentException` and preserves the original exception object as `getCause()`.

- [ ] **Step 4: Run the complete shared-module suite GREEN**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson -am test
```

Expected: all `GsonEventJsonCodecTest` and `CanonicalReceivedEventDecoderTest` methods GREEN. Record exact Surefire XML totals. Do not commit yet; production/POM/tests stay together for the candidate code commit after adapter migration and terminal verification.

---

## Chunk 3: Migrate Adapters and Enforce the Terminal Shape

### Task 7: Drive Redis and Kafka Facades from Broker-Specific RED Tests

**Files:**
- Create: `orion-event-bus-redis/src/test/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializerTest.java`
- Create: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializerTest.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveParityTest.java`
- Modify: `orion-event-bus-redis/pom.xml`
- Modify: `orion-event-bus-kafka/pom.xml`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializer.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializer.java`

- [ ] **Step 1: Add the shared module as a transitional adapter dependency**

Add compile dependency `com.orion:orion-event-codec-gson` to both adapter POMs and temporarily allow it alongside direct Gson in each enforcer list. This is the only Task 7 production change allowed before the facade RED: old adapter codec classes and direct Gson remain present, so existing receive behavior still compiles while new tests can instantiate the shared codec. Task 8 removes the temporary direct Gson side of this overlap.

- [ ] **Step 2: Add Redis facade tests**

Use `RedisStreamProperties` default `event:stream:` prefix and a registry-backed shared codec. Assert a valid canonical body produces metadata-identical `ReceivedEventEnvelope`, typed payload, and:

```java
assertThat(envelope.brokerPosition())
        .isEqualTo(new BrokerPosition(
                "redis:event:stream:orders", "1710000000000-0",
                BrokerPosition.Kind.REDIS_RECORD_ID));
```

Add exact mismatch assertion `Redis stream key does not match canonical topic`. For `metadata mismatch + codec failure`, inject a codec whose `decodeToLatest` increments a counter then throws; require the mismatch message and counter `0`. For `payload shape error + metadata mismatch`, require shared `payload must be a JSON object`, proving parse precedes broker validation.

- [ ] **Step 3: Add Kafka facade tests**

Use a `KafkaEventBusProperties` topic prefix `prod.` and `ConsumerRecord<>("prod.orders", 3, 42L, "aggregate-1", body)`. Assert logical topic/key validation, typed payload and:

```java
assertThat(envelope.brokerPosition())
        .isEqualTo(new BrokerPosition(
                "kafka:prod.orders:3", "42",
                BrokerPosition.Kind.KAFKA_OFFSET));
```

Retain `Kafka record must not be null`. Add topic mismatch and key mismatch cases with exact shared adapter message `Kafka record does not match canonical topic/key`; both must prevent codec invocation. Add payload-shape-before-metadata ordering as on Redis.

- [ ] **Step 4: Add cross-adapter result and exception parity tests**

`CanonicalReceiveParityTest` must feed equivalent logical metadata to both facades and compare eventId/timestamp/eventType/schemaVersion/topic/partitionKey/origin/payload while asserting only `BrokerPosition` differs. Parameterize all shared invalid inputs from design §7.1 and assert equal exception class, exact message, cause class and cause message. Include the three combined-priority cases:

```text
metadata mismatch + unknown typed payload -> adapter mismatch, codec not called
typed decode failure + invalid origin      -> CanonicalPayloadDecodingException
payload shape failure + metadata mismatch  -> payload must be a JSON object
```

Do not require Redis/Kafka mismatch messages to equal each other; each remains adapter-specific.

- [ ] **Step 5: Run adapter/parity RED before changing facades**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=RedisReceivedEventDeserializerTest,KafkaReceivedEventDeserializerTest,CanonicalReceiveParityTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: assertions for strict common validation, error parity and/or codec short-circuit fail against duplicated old parsers. A failure solely because the test expected old adapter mismatch text to be shared is a bad test, not valid RED.

- [ ] **Step 6: Replace facade internals without changing their public entry points**

Keep both class FQNs, public constructors and `deserialize` method signatures. Each constructor creates one `CanonicalReceivedEventDecoder` from the injected codec. Implement this order:

```java
ParsedCanonicalEvent parsed = decoder.parse(body);
validateBrokerMetadata(parsed, brokerInput); // adapter-specific, no codec
CanonicalReceivedEvent decoded = decoder.decode(parsed);
return ReceivedEventEnvelope.canonical(
        decoded.eventId(), decoded.timestamp(), decoded.eventType(), decoded.schemaVersion(),
        decoded.topic(), decoded.partitionKey(), decoded.originConsumerId(), decoded.payload(),
        brokerPosition);
```

Redis validates `properties.buildStreamKey(parsed.topic())` against `streamKey`; Kafka strips only a leading configured prefix, then compares logical topic and record key. Delete each facade's `parseRoot`, `requiredText`, `optionalText` helpers and all Gson imports. Do not alter listener/recovery/error-handler behavior.

- [ ] **Step 7: Run the same selection GREEN**

Re-run Step 5. Expected: all adapter and parity tests GREEN with exact cause assertions. Then append `RedisReceiveShapeTest,KafkaReceiveShapeTest` to the same `-Dtest` selection and require both GREEN. Run `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -DskipTests test-compile` to prove `DistributedDomainEventOutboxIT` and `KafkaLocalFirstFidelityIT` still compile against the unchanged facade constructors. Expected: exit code 0 / Maven `BUILD SUCCESS`; no test execution is claimed for this compile-only check.

### Task 8: Rewire the Default Codec and Retire Both Legacy Implementations

**Files:**
- Modify: `orion-event-bus-redis/pom.xml`
- Modify: `orion-event-bus-kafka/pom.xml`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/OrionEventBusRedisAutoConfig.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/OrionEventBusKafkaAutoConfig.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaEventBus.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/RedisStreamConsumerAutoConfig.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/codec/EventJsonCodec.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`
- Modify: active tests returned by the migration search below
- Delete: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/GsonEventJsonCodec.java`
- Delete: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/GsonEventJsonCodec.java`

- [ ] **Step 1: Re-run the two remaining terminal-structure RED methods**

Run Task 2's method-specific commands for `adapterSpecificGsonCodecsAreRetired` and `adaptersContainNoGsonOrCanonicalRootHelpers`. Expected: the first fails on two files/loadable FQNs; the second fails on adapter POM Gson declarations even though root helpers have already disappeared.

- [ ] **Step 2: Replace adapter dependencies and auto-config imports**

In both adapter POMs, remove direct `com.google.code.gson:gson` and its enforcer allow-list entry; retain the `com.orion:orion-event-codec-gson` dependency added in Task 7. In both `OrionEventBus*AutoConfig`, import `com.orion.event.codec.gson.GsonEventJsonCodec`; retain `@ConditionalOnMissingBean` and the same optional `EventUpgraderFactory`/`EventTypeRegistry` constructor arguments.

Remove stale “adapter self-hosts Gson” comments from `KafkaEventBus`, `RedisStreamConsumerAutoConfig`, `EventJsonCodec`, both POMs and `ArchitectureRules`. Remove `com.google.gson..` from both adapter ArchUnit allow lists; add `com.orion.event.codec.gson..` only through the existing `com.orion.event..` allowance, without broker cross-dependencies.

- [ ] **Step 3: Migrate every active source/test reference before deleting classes**

Run:

```bash
rg -l 'com\.orion\.eventbus\.(redis|kafka)\.codec\.GsonEventJsonCodec|import com\.orion\.eventbus\.(redis|kafka)\.codec\.GsonEventJsonCodec' \
  --glob '*.java' --glob 'pom.xml' \
  --glob '!orion-integration-test/src/test/java/com/orion/it/arch/U7Terminal*.java' .
```

This command is the migration set and deliberately excludes the U7 terminal guard/support files that must name retired FQNs. Expected active migration set includes `EventUpgradeIT`, `KafkaLocalFirstFidelityIT`, both `AsyncProjection*IT`, `ProjectionRedisFidelityIT`, the three Kafka assembly/lifecycle tests, `GsonEventJsonCodecTest`, `NeutralWireEnvelopeParityTest`, both auto-configs and `KafkaEventBus`. Change only the migration set to `com.orion.event.codec.gson.GsonEventJsonCodec` and update current-state comments. Do not edit the excluded U7 guard constants, historical acceptance, validation ledgers or old execution-plan snapshots.

Replace Task 4's temporary three-way parity assertions with stable assertions against the shared codec plus the same fixed `GsonKit`/literal oracle. Preserve the recorded temporary test output in the U7 ledger so legacy equivalence remains auditable after class deletion.

- [ ] **Step 4: Delete both old codec sources with no shim**

Delete exactly the two files listed above. Do not leave forwarding classes, `@Deprecated` aliases, relocation metadata or reflection fallback. Add the new shared artifact to any example module only if an example directly imports the implementation; consumers depending only on an adapter continue receiving it transitively.

- [ ] **Step 5: Run structure, dependency and active-reference GREEN checks**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson,orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=U7TerminalStructureGuardTest,AdapterModulesBoundaryTest,CanonicalReceivedEventDecoderTest,RedisReceivedEventDeserializerTest,KafkaReceivedEventDeserializerTest,CanonicalReceiveParityTest,GsonEventJsonCodecTest,NeutralWireEnvelopeParityTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: all selected tests GREEN. Then run both adapter `verify -DskipTests` to execute their enforcer rules. Finally run the `rg` command from Step 3: production/POM output must be empty; test output may contain the old FQNs only in `U7TerminalStructureGuardTest`, `U7TerminalApiManifestGuardTest`/support and an existing retirement guard if explicitly used by its contract.

### Task 9: Verify Default-Bean Override Semantics and Terminal Manifests

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/event/GsonEventJsonCodecAutoConfigTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalApiManifestGuardTest.java` only if a baseline-normalization defect is proven
- Verify: `orion-integration-test/src/test/resources/u7/terminal-public-api.txt`
- Verify: `orion-integration-test/src/test/resources/u7/terminal-retired-types.txt`

- [ ] **Step 1: Add four real auto-configuration context tests**

Use `ApplicationContextRunner` with `AutoConfigurations.of(OrionEventBusRedisAutoConfig.class)` plus a mocked `RedisConnectionFactory`; for Kafka use `AutoConfigurations.of(OrionEventBusKafkaAutoConfig.class)`, a mocked `KafkaTemplate`, and `FilteredClassLoader("com.orion.eventbus.redis")` so the intentional dual-broker guard does not fire. For each adapter assert:

```java
// no user codec
assertThat(context).hasSingleBean(EventJsonCodec.class);
assertThat(context.getBean(EventJsonCodec.class))
        .isExactlyInstanceOf(com.orion.event.codec.gson.GsonEventJsonCodec.class);

// with user codec bean
assertThat(context).hasSingleBean(EventJsonCodec.class);
assertThat(context.getBean(EventJsonCodec.class)).isSameAs(customCodec);
```

Do not assert a bean by the concrete shared type in the override case; `EventJsonCodec` remains the only supported extension point.

- [ ] **Step 2: Run auto-config and terminal manifest tests**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=GsonEventJsonCodecAutoConfigTest,U7TerminalApiManifestGuardTest,U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: API signatures exactly equal the `3ba0e06` manifest; retired TYPE/SOURCE sets include all three old guards plus both codec entries; every retired source/FQN is absent; active production Java/resources/POMs have zero retired FQN; production Deprecated set remains empty; all four context scenarios GREEN.

- [ ] **Step 3: Run the complete focused U7 correctness selection**

Run the design §9 focused command exactly. Expected: every shared/adapter/parity/structure test GREEN and zero skips. Record the per-report totals in the ledger. Do not update the frozen public or retired manifest to make an unexpected candidate difference pass; diagnose and fix code/normalization instead.

---

## Chunk 4: Prove Fidelity, Performance, and Completion

### Task 10: Close the Real-Container Acceptance Matrix Without Duplicate Tests

**Files:**
- Modify: `docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`
- Modify existing tests only where Task 1 recorded an assertion-level gap
- Create a new `*IT.java` only if no existing class has the correct fixture/ownership boundary

- [ ] **Step 1: Record the real environment before container execution**

Record `git rev-parse HEAD`, `java -version`, `mvn -version`, `docker version`, `docker info`, and the resolved MySQL/Redis/Kafka image tags from the three fixture classes. A Docker/network/image failure is environment evidence, never a RED or a pass.

- [ ] **Step 2: Run the Redis/MySQL domain, receipt, transaction and concurrency group**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DistributedDomainEventOutboxIT,LocalFirstSharedReceiptIT,RepositoryConstructorReceiptTransactionIT,OutboxDeliveryWriterTransactionIT,LocalFirstCapabilityAutoConfigIT,LocalFirstDisabledCapabilityJpaIT,OutboxConcurrencyIT,OutboxLeaseRecoveryIT,OutboxStartupAutoConfigIT,RedisNeutralPublisherFidelityIT,ProjectionRedisFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false clean test
```

Because `clean` removes stale reports first, require exactly one fresh class report for each of the eleven named tests and no selected class missing. Expected: all eleven reports have zero failures/errors/skips. The assertions must collectively prove LOCAL, DISTRIBUTED, LOCAL_FIRST, canonical typed payload/topic/type/schema/partition/position, same/different consumer receipt behavior, concurrent first-consume arbitration, handler and repository rollback, ACK-after-success, target mismatch, complete/incomplete/ambiguous capability startup, disabled capability, and Redis PEL recovery/DLQ. Record per-class totals and map each requirement to exact methods in the ledger.

- [ ] **Step 3: Run the Kafka fidelity and failure-closure group**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test,orion-spring-boot-starter-kafka -am \
  -Dtest=KafkaLocalFirstFidelityIT,KafkaNeutralPublisherFidelityIT,KafkaTopicProvisionerIT,KafkaDltErrorHandlerAssemblyTest,KafkaDltProducerLifecycleTest,KafkaCanonicalDltFidelityIT,StarterKafkaDualBrokerFailFastTest \
  -Dsurefire.failIfNoSpecifiedTests=false clean test
```

Because `clean` removes stale reports first, require exactly one fresh class report for each of the seven named tests and no selected class missing. Expected: all seven reports have zero failures/errors/skips and prove canonical Kafka publish/consume, typed upgrade and metadata/position, receipt before offset commit, real retry/DLT recovery plus assembly/lifecycle, topic provisioning and dual-broker startup fail-fast. Record exact methods and totals.

- [ ] **Step 4: Add only evidence that the audit still shows missing**

For a missing assertion on behavior already present, add the narrow assertion/test and record its first run as an added regression baseline, not fabricated RED. If the new assertion exposes a real U7-scoped defect, preserve the failing assertion as RED, implement the smallest fix, rerun the same method GREEN, then rerun Steps 2-3. Do not mock Redis/Kafka/MySQL semantics and do not add tests for cells already marked `COVERED`.

- [ ] **Step 5: Freeze the candidate code diff and run all focused correctness tests once more**

Run `git diff --check`, `git status --short`, and review every production/POM/test path against this plan. Re-run Chunk 3 Task 9 Step 3 plus all gap tests from Step 4. Expected: all GREEN, zero skips, no unrelated files. Keep ledger/acceptance/architecture/migration files unstaged for the later docs commit.

### Task 11: Measure Candidate Performance and Create the Code Commit

**Files:**
- Verify: `orion-integration-test/src/test/java/com/orion/it/event/CanonicalReceiveDecodeBenchmark.java`
- Modify: shared codec/decoder production code only if a threshold is exceeded
- Modify: `docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`

- [ ] **Step 1: Prove the harness is unchanged from baseline**

Compare `git hash-object` for `CanonicalReceiveDecodeBenchmark.java` with the baseline blob recorded in Task 3. Expected: exact equality. If it differs, restore the baseline harness content before measuring; do not “improve” the candidate harness.

- [ ] **Step 2: Run a working-tree candidate preflight with the shared FQN**

Run the design §8.1 benchmark command with both properties set to `com.orion.event.codec.gson.GsonEventJsonCodec`. Use the same machine, JDK 21, JVM flags, fork settings and no concurrent builds. Calculate `(candidateMedian - legacyMedian) / legacyMedian * 100` for each of 8 adapter/payload/mode combinations.

Expected: latest/no-upgrade regression `<= 15%`; v1->v2 regression `<= 20%`. If any row exceeds its limit, optimize only the shared parse/decode hot path, rerun shared/adapter/parity correctness first, then rerun the entire candidate benchmark. A written waiver is not allowed.

- [ ] **Step 3: Stage and commit only candidate code/POM/tests**

Use `git status --short`, `git ls-files --others --exclude-standard`, then stage the root/BOM/module POMs, shared production/tests, adapter production/tests, migrated active tests, terminal guards/resources and benchmark baseline files already tracked from Task 3 as applicable. Explicitly leave `docs/superpowers/validation/**`, acceptance, architecture, ADR, migration and execution-plan changes unstaged.

Run `git diff --cached --check` and inspect `git diff --cached --name-status`. Commit:

```bash
git commit -m "refactor(2.3-U7): 收敛 canonical 接收编解码终态"
```

- [ ] **Step 4: Re-run candidate benchmark on the exact code commit**

Require a clean code scope (`git diff --quiet` may ignore the uncommitted ledger, so inspect `git status` and verify only docs remain). Record the code commit SHA and rerun the exact Step 2 command. Require the harness blob and all thresholds to match the preflight conclusion; archive all raw batches/medians and comparisons in the ledger.

If the exact-commit run fails a threshold, make a separate `fix(2.3-U7): ...` code follow-up after correctness tests; never amend the measured commit. The new final code SHA must receive a fresh benchmark and all later validation.

### Task 12: Run Full Reactor and Independent Standards/Spec Review

**Files:**
- Modify: `docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`
- Reference: `docs/superpowers/plans/2026-07-29-sr-4b-a-terminal-manifest-baseline.md:432-535`

- [ ] **Step 1: Run the fixed full-Reactor command on the final code SHA**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install
```

Expected: exit 0 / `BUILD SUCCESS`. Copy the one-off JDK `SurefireTotals.java` parser from the referenced plan lines 432-535 unchanged into a repository-external `mktemp -d` directory, run it against this repository root, and archive its TSV in the ledger. Require one TOTAL row and `failures=0`, `errors=0`, `skipped=0`; report every direct root reactor module, including zero-test aggregators. Do not use the `orion-integration-test` Maven summary as a Reactor total.

- [ ] **Step 2: Dispatch independent Standards and Spec reviews**

Use `@code-review` for the fixed range `a99b33c..HEAD` with Standards focus: repository conventions, dependency boundaries, public API compatibility, TDD evidence identity, error/cause fidelity, benchmark integrity, no unrelated churn. Dispatch a separate spec reviewer with the approved design and this implementation plan, focusing on data-flow order, tree fallback, broker semantics, terminal manifests, auto-config override, container matrix and thresholds.

Each reviewer must return explicit PASS/Approved or concrete P0-P2 findings. Record the inputs and verbatim conclusions in the ledger.

- [ ] **Step 3: Close every P0-P2 finding through the review-followup workflow**

If either review reports P0-P2, invoke `@review-followup-closure`, create a finding ledger row (`finding -> root cause -> code/test/doc -> evidence`), add an assertion-level RED where behavior is defective, and use a new code follow-up commit. Re-run affected focused/container tests; if production hot-path code changed, rerun the candidate benchmark; then rerun the full Reactor and both independent reviews. Do not mark U7 accepted while any P0-P2 remains open.

### Task 13: Reconcile Derived Documentation and Commit Acceptance Separately

**Files:**
- Modify: `document/project-refactor-plan/02-architecture.md`
- Modify: `document/project-refactor-plan/03-abstractions.md`
- Modify: `document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Create: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u7-terminal-fidelity-performance.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md`
- Modify current example/config files only if the terminal search finds adapter-specific codec references

- [ ] **Step 1: Update architecture, abstraction, ADR and migration facts**

Document the new `orion-event-codec-gson -> orion-event-core + orion-api + Gson` edge, adapter -> shared module edges, two-stage receive flow and broker-only responsibilities. Mark the shared package internal and `EventJsonCodec` as the sole extension SPI. In the 2.3 guide, give an executable migration table from both deleted old FQNs to `com.orion.event.codec.gson.GsonEventJsonCodec`, require the `com.orion:orion-event-codec-gson` artifact for direct instantiation, and explain that ordinary adapter/default-bean consumers need no bean-type change.

Do not create or restore an HTML architecture diagram. Preserve historical diagrams/acceptance text as dated evidence; add terminal sections rather than rewriting history.

- [ ] **Step 2: Close execution status and cross-task leftovers accurately**

Change the U7 execution-plan status to complete only after Tasks 10-12 pass. In acceptance README:

- add a U7 row with design, plan, baseline test, final code/follow-up and final docs hashes;
- close #10 with shared tree decode and benchmark evidence;
- mark #11 and #12 closed by U5, with U7 final audit confirmation, rather than falsely attributing their deletion to U7;
- leave U6-S2/U6-S3 rows and historical TDD deviation wording byte-for-byte unchanged.

Run `rg` over current architecture/migration/example/config sources for both old codec FQNs and “adapter self-hosts Gson” wording. Expected: no current-state claim remains; hits are allowed only in clearly labelled historical snapshots, manifests and validation/acceptance evidence.

- [ ] **Step 3: Write the U7 acceptance record from recorded evidence**

Use the Orion acceptance template. Include exact commit hashes, affected modules, every §U7 acceptance item, RED/GREEN table, container class/method totals, baseline/candidate raw performance table and percentages, full-Reactor per-module/TOTAL table, Standards/Spec review conclusions, and a zero/open finding statement. State explicitly that legacy benchmark is not RED and any added existing-behavior test is a regression baseline.

- [ ] **Step 4: Validate docs and commit them alone**

Run link/path searches, `rg` terminal terminology checks, and:

```bash
git diff --check -- \
  document/project-refactor-plan \
  docs/superpowers/validation/2026-08-21-u7-terminal-fidelity-performance-ledger.md
```

Inspect `git status --short` and stage only the files listed in Task 13. Commit:

```bash
git commit -m "docs(2.3-U7): 验收统一事件总线终态"
```

- [ ] **Step 5: Perform the final clean-state audit**

Run `git status --short --branch`, `git log --oneline --reverse a99b33c..HEAD`, terminal manifest/focused tests, and verify the final code SHA is the one benchmarked and fully built. Expected commit order: approved design `a99b33c` -> reviewed plan -> test-only baseline -> code commit(s) -> documentation acceptance. Report U7 complete only when the worktree is clean and every completion gate in design §11.3 is evidenced.
