# SR-3a Event/Bus Shim Retirement Implementation Plan

> **For agentic workers:** REQUIRED: Use subagent-driven development when subagents are available. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove the approved `core.event` / `core.event.bus` compatibility aliases while retaining the public event behavior and migrating every active consumer to the replacement ports.

**Architecture:** Treat the alias types as a release boundary, not as a refactor-only detail. A repository-source retirement guard supplies the RED/GREEN proof for removal; a standalone P2-3 test preserves default invoker dispatch independently of the deleted compatibility test. Production and test consumers move to `orion-api`, `orion-event-core`, and `orion-event-bus` types; the redline abstractions (`DomainEvent`, `IntegrationEvent`, event-data wrappers, and `ReceivedEventRepository`) remain.

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Spring Boot, Testcontainers (Redis/MySQL fidelity tests).

---

## Scope and fixed decisions

- Design authority: ADR-0007 (Accepted), `09-execution-plan-2.x-shim-retirement.md` §SR-3a, and the user's explicit instruction to advance SR-3a.
- Delete only this event/bus manifest set:
  - `core.event.{Event,EventProcessingStrategy,EventProcessingMode,DomainEventHandler}`
  - `core.event.bus.{EventBus,DomainEventBus,IntegrationEventBus}`
  - `core.event.integration.{IntegrationEventConsumer,IntegrationEventTopicProvider,IntegrationEventTypeResolver}`
  - `core.event.domain.EventHandlerInvoker`
- Keep redline types: `core.event.DomainEvent`, `core.event.integration.IntegrationEvent`, `core.event.data.{EventData,DomainEventData,IntegrationEventData}`, `ReceivedEventRepository`, conversion types.
- Do not remove legacy `core.@Subscribe` resolution or its behavior tests; that is SR-3b. SR-3a only migrates their bus injection types so they compile after alias deletion.

## Public seams under test

1. **Release/API seam:** Java production and test source no longer refers to the deleted manifest types; deleted source files are absent. This is the SR-3a retirement guard and must be observed RED before deletion.
2. **Event dispatch seam:** a pure `api.event.DomainEvent`, without the core abstract base class, is dispatched by the default `event-core` invoker (P2-3).
3. **Bus seams:** fake buses, Redis publish adapter, Spring topic/invoker adapters, and starter injection all use the new ports.
4. **Redis fidelity seam:** listener/recovery use the full constructors with the configured deserializer; behavior remains covered by existing true Redis/MySQL ITs.

## File map

| Responsibility | Files |
| --- | --- |
| Retirement proof | Create `orion-integration-test/src/test/java/com/orion/it/arch/EventBusShimRetirementGuardTest.java`; remove all eight SR-3a carrier entries from `ShimImportMigrationGuardTest.java` |
| P2-3 and redline behavior | Create `orion-integration-test/src/test/java/com/orion/it/event/DefaultInvokerDispatchIT.java` and `orion-integration-test/src/test/java/com/orion/it/event/EventRedlineContractTest.java`; delete `EventTypeShimCompatTest.java` |
| Core alias removal | Delete the eleven manifest source files; modify `DomainEvent.java`, `integration/IntegrationEvent.java`, `data/EventData.java`, `process/{Async,Direct}EventProcessingStrategy.java` |
| Starter and adapters | Modify `CoreEventConfig.java`, `RedisEventBus.java`, `TopicRegistry.java`, `IntegrationEventHandlerInvoker.java`, `RedisStreamListener.java`, `RedisStreamPendingRecoveryScheduler.java` |
| Test support | Modify `Fake{Domain,Integration}EventBus.java` and their tests only as required by new bus imports |
| Integration tests | Modify `StarterAllAggregationShellIT`, `ExternalApiIntegrationEventIT`, `RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT`, `RedisStreamRecoveryIT`, `RedisReplayIdempotencyIT`, `RedisStreamFidelityIT`; delete `ShimInterfaceCompatTest.java` |
| Boundary/build hygiene | Modify `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`, `orion-core/pom.xml`, and `orion-test-support-core/pom.xml` |
| Acceptance | Create `document/project-refactor-plan/acceptance/2x-sr3a-event-bus-shim-retirement.md`; update `acceptance/README.md` and SR plan status/scan evidence as needed |

## Chunk 1: Preserve observable behavior and establish RED

### Task 1: Extract P2-3 behavior and retain redline contracts from the shim test

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/event/DefaultInvokerDispatchIT.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/EventRedlineContractTest.java`
- Read: `orion-integration-test/src/test/java/com/orion/it/arch/EventTypeShimCompatTest.java:92-117`

- [ ] **Step 1: Add the independent behavior test using only API/event-core types.**

```java
@Test
void pureApiDomainEventIsDispatchedByDefaultInvoker() {
    DomainEvent event = new PureApiDomainEvent("evt-x", "ar-x");
    DomainEventData<DomainEvent> data = new TestDomainEventData(event);
    EventHandlerInvoker invoker = new EventHandlerInvoker();
    AtomicReference<DomainEvent> handled = new AtomicReference<>();
    invoker.registerHandler(event.getClass(), handled::set);
    invoker.handle(data);
    assertThat(handled.get()).isSameAs(event);
}
```

Use a local nested API-only event/data implementation (or the exact prior anonymous implementations); do not import `com.orion.core.event.*`.

- [ ] **Step 2: Move the retained-redline assertions into a separate contract test before deleting the shim test.**

Keep the following intentional contracts, which are not themselves aliases being retired:

```java
assertThat(com.orion.api.event.data.EventData.class)
        .isAssignableFrom(com.orion.core.event.data.EventData.class);
assertThat(com.orion.api.event.data.DomainEventData.class)
        .isAssignableFrom(com.orion.core.event.data.DomainEventData.class);
assertThat(com.orion.api.event.data.IntegrationEventData.class)
        .isAssignableFrom(com.orion.core.event.data.IntegrationEventData.class);
assertThat(com.orion.core.event.data.EventData.class)
        .isAssignableFrom(com.orion.core.event.data.DomainEventData.class);
assertThat(com.orion.core.event.data.EventData.class)
        .isAssignableFrom(com.orion.core.event.data.IntegrationEventData.class);
assertThat(com.orion.api.event.Event.class)
        .isAssignableFrom(com.orion.core.event.DomainEvent.class);
assertThat(com.orion.api.event.Event.class)
        .isAssignableFrom(com.orion.core.event.integration.IntegrationEvent.class);
```

Also preserve the prior `coreDataInstanceFlowsThroughNewBusPort` assertion under this redline contract test: retained legacy data-wrapper instances must still flow through the new `com.orion.event.bus.DomainEventBus` method signature.

- [ ] **Step 3: Run both transfer tests before deleting their source test.**

Run:
`mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=DefaultInvokerDispatchIT,EventRedlineContractTest -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: GREEN. This is a preservation transfer, not the RED for a new behavior: the behavior is already implemented and previously covered inside a compatibility test.

### Task 2: Add the exact retirement guard and prove RED

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusShimRetirementGuardTest.java`

- [ ] **Step 1: Write a source-level guard that: (a) asserts the eleven manifest source files are absent; (b) scans Java production/test sources, excluding itself and stripped comments, for exact deleted FQNs using lexical token boundaries; (c) checks all three `core.event.Event` dependency edges; (d) performs the manifest-wide §0.5(a3) same-package simple-name scan.**

```java
private static final Set<String> RETIRED_TYPES = Set.of(
    "com.orion.core.event.Event", "com.orion.core.event.EventProcessingStrategy",
    "com.orion.core.event.EventProcessingMode", "com.orion.core.event.DomainEventHandler",
    "com.orion.core.event.bus.EventBus", "com.orion.core.event.bus.DomainEventBus",
    "com.orion.core.event.bus.IntegrationEventBus",
    "com.orion.core.event.integration.IntegrationEventConsumer",
    "com.orion.core.event.integration.IntegrationEventTopicProvider",
    "com.orion.core.event.integration.IntegrationEventTypeResolver",
    "com.orion.core.event.domain.EventHandlerInvoker");
```

Use the repository-root discovery pattern from `ShellModuleRetirementGuardTest`; retain string literals while stripping comments so reflective references are included, and exclude only the guard's own source file. FQN matching must use lexical token boundaries, e.g. `(?<![\\w$])` + `Pattern.quote(fqn)` + `(?![\\w$])`, so `core.event.Event` does not falsely match retained `EventStore`.

The three explicit edges are: `DomainEvent implements ..., Event`; `IntegrationEvent`'s import and `implements ..., Event`; and `EventData<T extends Event>`'s import/bound. The §0.5(a3) scan also examines every deleted type's own package for simple-name `extends`, `implements`, and generic-bound references; it is not limited to those three known edges.

- [ ] **Step 2: Run the guard before production edits.**

Run:
`mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=EventBusShimRetirementGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: RED because the manifest files and active compatibility references still exist. Record the exact failure list for the acceptance document.

## Chunk 2: Migrate core and adapter ports, then remove aliases

### Task 3: Close the `core.event.Event` dependency chain

**Files:**
- Modify: `orion-core/src/main/java/com/orion/core/event/DomainEvent.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/data/EventData.java`
- Verify: `orion-core/src/main/java/com/orion/core/event/data/{DomainEventData,IntegrationEventData}.java`

- [ ] **Step 1: Remove only the old `Event` edge from the two redline base classes.**

```java
public abstract class DomainEvent implements com.orion.api.event.DomainEvent { }
public abstract class IntegrationEvent implements com.orion.api.event.IntegrationEvent { }
```

Remove the core `Event` import from `IntegrationEvent`; preserve its topic behavior and legacy `@Subscribe` fallback for SR-3b.

- [ ] **Step 2: Change the retained legacy event-data wrapper's bound to the API interface.**

```java
import com.orion.api.event.Event;
public interface EventData<T extends Event> extends com.orion.api.event.data.EventData<T> { }
```

Keep `DomainEventData` and `IntegrationEventData` as retained wrappers; confirm their existing generic bounds remain valid via compilation.

- [ ] **Step 3: Run core compilation and wrapper tests.**

Run:
`mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-core -am test`

Expected: GREEN before deleting aliases.

### Task 4: Migrate active production consumers to new ports

**Files:**
- Modify: `orion-core/src/main/java/com/orion/core/event/process/{Async,Direct}EventProcessingStrategy.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/integration/{TopicRegistry,IntegrationEventHandlerInvoker}.java`
- Modify: `orion-test-support-core/src/main/java/com/orion/test/eventbus/Fake{Domain,Integration}EventBus.java`

- [ ] **Step 1: Change imports/declared bean types to the matching new ports.**

```java
// strategies
import com.orion.event.core.EventProcessingStrategy;
// starter bean
public EventHandlerInvoker eventHandlerInvoker() { return new EventHandlerInvoker(); }
// Redis/fakes
import com.orion.event.bus.IntegrationEventBus; // or DomainEventBus
```

- [ ] **Step 2: Remove only old-interface `implements` clauses from `TopicRegistry` and `IntegrationEventHandlerInvoker`; retain their new interfaces and all behavior.**

```java
public class TopicRegistry implements IntegrationEventTopicProvider,
        IntegrationEventTypeResolver, ApplicationListener<ContextRefreshedEvent> { }
public class IntegrationEventHandlerInvoker implements IntegrationEventConsumer { }
```

At the same time rewrite their stale Javadocs: they must no longer claim dual-interface injection compatibility. Preserve references to redline `core.IntegrationEvent`, `ReceivedEventRepository`, and legacy `@Subscribe` behavior where they describe behavior still owned by SR-3b.

- [ ] **Step 3: Remove approved deprecated constructors and migrate every in-repository call to the full/new signature.**

```java
new RedisStreamListener(consumer, redisTemplate, properties, typeResolver, deserializer);
new RedisStreamPendingRecoveryScheduler(redisTemplate, topics, consumer,
        properties, dlqPublisher, typeResolver, deserializer);
new IntegrationEventHandlerInvoker(repository, "explicit-consumer-id");
```

For test-only consumers use stable, descriptive IDs; do not retain an overload merely for test convenience. Use `"__default__"` specifically for `RedisEventBusTopicResolverStubIT` and `RedisStreamFidelityIT` to preserve the deleted overload's semantics. In `RedisStreamRecoveryIT` and `RedisReplayIdempotencyIT`, pass an explicit `IntegrationEventDeserializer(new GsonEventJsonCodec())` to the full listener/recovery constructors (reuse the existing `deserializer` in replay) so their old default-codec behavior remains equivalent.

- [ ] **Step 4: Make direct module dependencies and documentation truthful.**

Add direct `orion-event-core` dependency to `orion-test-support-core/pom.xml` because fake buses now import its event-bus ports; do not rely on a transitive dependency. Update the obsolete shim-oriented comment in `orion-core/pom.xml` to describe the remaining event-core dependency rather than a retired compatibility relationship.

- [ ] **Step 5: Run focused adapter and fake tests.**

Run:
`mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-test-support-core,orion-spring,orion-event-bus-redis,orion-spring-boot-starter-core -am test`

Expected: GREEN.

### Task 5: Delete manifest aliases atomically after all call sites compile

**Files:**
- Delete: the eleven files enumerated in “Scope and fixed decisions”.

- [ ] **Step 1: Delete the manifest classes/interfaces; do not delete redline classes or data wrappers.**
- [ ] **Step 2: Tighten architecture policy to match the removal.**

Remove `com.orion.core.event.bus..` from `ArchitectureRules.EVENT_BUS_REDIS_ALLOWED_PACKAGES` and rewrite the accompanying “residual shim” comment/Javadoc. The boundary rule must no longer allow an already-retired package.

- [ ] **Step 3: Compile the dependent reactor slice to discover any unlisted active reference.**

Run:
`mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-core,orion-event-bus-redis,orion-spring,orion-spring-boot-starter-core,orion-test-support-core -am test`

Expected: GREEN; any old-type compilation error is a scope-owned migration, not an exception to defer to SR-3b.

## Chunk 3: Migrate/remove compatibility tests and prove behavior

### Task 6: Migrate retained integration tests and remove deleted-shim tests

**Files:**
- Modify: `StarterAllAggregationShellIT.java`, `ExternalApiIntegrationEventIT.java`
- Modify: `RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT.java`
- Modify: `RedisStreamRecoveryIT.java`, `RedisReplayIdempotencyIT.java`, `RedisStreamFidelityIT.java`
- Delete: `orion-integration-test/src/test/java/com/orion/it/arch/EventTypeShimCompatTest.java`
- Delete: `orion-integration-test/src/test/java/com/orion/it/arch/ShimInterfaceCompatTest.java`

- [ ] **Step 1: Use `com.orion.event.bus.IntegrationEventBus` for retained test injection.**

Keep the legacy `@Subscribe` scenarios intact, since they are explicitly owned by SR-3b; only their removed bus-type injection must change now.

Remove the now-false old-type injection comments and `@SuppressWarnings("deprecation")` annotations from `StarterAllAggregationShellIT` and `ExternalApiIntegrationEventIT`. State the intended 2.2 source-breaking contract instead; do not retain “1.x code unchanged” claims.

- [ ] **Step 2: Use the full listener/recovery constructors and explicit invoker consumer IDs in every remaining direct test construction.**

- [ ] **Step 3: Delete tests whose only contract is old shim assignability, after the standalone P2-3 test is green.**

- [ ] **Step 4: Run the affected test suites, with containers enabled for fidelity tests.**

Run:
`env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dskip.testcontainers=false -Dtest=DefaultInvokerDispatchIT,EventRedlineContractTest,StarterAllAggregationShellIT,ExternalApiIntegrationEventIT,RedisEventBusTopicResolverStandaloneIT,RedisEventBusTopicResolverStarterCoreIT,RedisEventBusTopicResolverStubIT,RedisStreamRecoveryIT,RedisReplayIdempotencyIT,RedisStreamFidelityIT -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: GREEN. If Docker/Testcontainers availability blocks execution, record it as environment evidence and still run the non-container guard/unit suites.

Run the starter-redis composition/boot tests too, because `RedisStreamConsumerAutoConfig` already uses only new SPIs and must still satisfy `@ConditionalOnBean(IntegrationEventConsumer.class)` after the invoker drops its old interface:

`env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-spring-boot-starter-redis -am -Dskip.testcontainers=false -Dtest=StarterRedisAutoConfigurationTest,StarterRedisCoreCompositionTest,StarterRedisBootIT -Dsurefire.failIfNoSpecifiedTests=false test`

### Task 7: Turn the retirement guard GREEN and perform the four-route scan

**Files:**
- Modify: `ShimImportMigrationGuardTest.java` to remove all SR-3a carrier entries.
- Test: `EventBusShimRetirementGuardTest.java`

- [ ] **Step 1: Re-run the exact guard that was RED.**

Before the run, remove these eight paths from `CARRIER_WHITELIST`: `RedisEventBus`, `StarterAllAggregationShellIT`, all three `RedisEventBusTopicResolver*IT`, `ExternalApiIntegrationEventIT`, and both fake buses. Keep the SR-3b-owned `LegacyCoreSubscribeEvent` entry. Update the guard's Javadoc to make that ownership split explicit.

Run:
`mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=EventBusShimRetirementGuardTest,ShimImportMigrationGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: GREEN.

- [ ] **Step 2: Run and record the §0.5 four routes with reproducible roots and token-safe patterns.**

Use the exact manifest FQNs and `(?<![\\w$])...(?![\\w$])` token boundaries. Record separate outputs for:
1. **(a1) compile references:** `*.java` under every module `src/main` and `src/test` (imports, FQN code references);
2. **(a3) simple-name edges:** each deleted type's own package directory, matching `extends`, `implements`, and generic bounds, including the three retained `Event`-chain files;
3. **(b) string/reflection/config:** `src/main/resources`, `src/test/resources`, `pom.xml`, and Java string literals for `Class.forName`, configuration, JPQL, or other exact FQN strings;
4. **(c)/(d):** redline type references and comments/docs as separate review-only output, never folded into the required-zero routes.

Expected: deleted-type compile and reflection/string routes are empty. Redline references are reviewed, comments are not blockers.

- [ ] **Step 3: Run the full reactor verification.**

Run:
`env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install`

Expected: exit 0.

## Chunk 4: Acceptance and commits

### Task 8: Record SR-3a acceptance after all gates are green

**Files:**
- Create: `document/project-refactor-plan/acceptance/2x-sr3a-event-bus-shim-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md` only for factual status/scan evidence updates

- [ ] **Step 1: Record the design authority, exact deletion manifest, redline preservation, all test results, and the RED/GREEN commands/results.**
- [ ] **Step 2: Update the acceptance index with the implementation and documentation commit hashes.**
- [ ] **Step 3: Make intentional commits: code/tests first, then acceptance/index documentation.**

Suggested commit messages:

```text
refactor(2x-SR-3a): 退役 core event/bus 别名并迁移活跃调用方
docs(2x-SR-3a): 新增验收记录并更新退役索引
```
