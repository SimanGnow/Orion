# U4 Neutral Consumption and Receipt Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make U3 canonical pure `DomainEvent` messages consumable on Redis and Kafka through neutral typed dispatch, receipts, broker positions, and asynchronous checkpoints while distributed routing remains closed.

**Architecture:** Add an immutable neutral receive kernel in `orion-event-core`, share one `DomainEventHandler` registry between local and broker invokers, and keep broker-only envelope handlers separate. Redis and Kafka use strict canonical body decoding with a temporary legacy Integration branch; the receipt-aware Spring invoker owns the JPA transaction and the adapters ACK only after it returns.

**Tech Stack:** Java 21, Maven reactor, Spring Boot 3, Spring transactions/JPA, Redis Streams, Kafka, Gson-backed `EventJsonCodec`, JUnit 5, AssertJ, Mockito, Testcontainers MySQL/Redis/Kafka, ArchUnit.

**Authoritative design:** [`../specs/2026-08-01-u4-neutral-consumption-receipts-design.md`](../specs/2026-08-01-u4-neutral-consumption-receipts-design.md)

---

## Execution precondition

Run this plan only from a dedicated `refactor/2x-u4-neutral-consumption-receipts` worktree based on U3 commit
`3a08038`. The primary workspace currently contains unrelated staged acceptance-file moves; do not execute any commit
step there. Before every commit, require `git status --short` to contain only the current task's paths and inspect
`git diff --cached --name-only`. If isolation cannot be created, stop before production changes instead of clearing,
unstaging, or committing the user's unrelated index state.

Java test compilation errors are never RED evidence. When a new public type does not yet exist, first use a compiling
reflection/architecture shape test (`Class.forName`, method inspection, dependency scan) that fails an assertion. After
the minimal type skeleton makes that shape test green, add compiling behavioral tests and observe assertion failures
before implementing validation or orchestration.

Before Task 1, add the approved design and this plan to the isolated worktree and commit only these two files:

```bash
git add docs/superpowers/specs/2026-08-01-u4-neutral-consumption-receipts-design.md \
  docs/superpowers/plans/2026-08-01-u4-neutral-consumption-receipts.md
git commit -m "docs(2.3-U4): design neutral consumption and receipts"
```

## Chunk 1: Neutral receive kernel and shared payload dispatch

### Task 1: Add neutral envelope, position, consumer, handler, and topic ports

**Files:**

- Modify: `orion-api/src/main/java/com/orion/api/event/DomainEvent.java`
- Modify: `orion-event-core/pom.xml`
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/BrokerPosition.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventEnvelope.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventConsumer.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventHandler.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/EventTopicProvider.java`
- Create: `orion-event-core/src/test/java/com/orion/event/core/receive/NeutralReceiveContractShapeTest.java`
- Create: `orion-event-core/src/test/java/com/orion/event/core/receive/ReceivedEventEnvelopeTest.java`
- Create: `orion-event-core/src/test/java/com/orion/event/core/receive/BrokerPositionTest.java`

- [ ] **Step 1: Add test dependencies and write a compiling shape RED**

Add test-scoped JUnit 5 and AssertJ dependencies to `orion-event-core` and its enforcer allow-list. The first test must
not import absent production types. Use `Class.forName` and reflection to assert the five neutral contract FQNs, record
components, generic bounds, and `DomainEvent#getArId()/getVersion().isDefault()`.

- [ ] **Step 2: Run shape RED**

```bash
mvn -pl orion-event-core -am -Dtest=NeutralReceiveContractShapeTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then fail an assertion/`ClassNotFoundException` because the neutral contract is
absent. This is behavioral shape evidence, not a compilation RED.

- [ ] **Step 3: Add the minimal public skeleton and make the shape test GREEN**

Create the contracts with the approved signatures and trivial factories/accessors sufficient for reflection. Make
`DomainEvent#getArId()` and `getVersion()` default to `null`. Run the shape RED command and require PASS.

- [ ] **Step 4: Write compiling behavioral RED tests for the neutral values**

Cover these exact assertions:

```java
assertThat(BrokerPosition.kafka("orders", 2, 41L).shard())
        .isEqualTo("kafka:orders:2");
assertThat(BrokerPosition.redis("event:orders", "171-3").position())
        .isEqualTo("171-3");

ReceivedEventEnvelope<TestDomainEvent> envelope = ReceivedEventEnvelope.canonical(
        "evt-1", timestamp, "order.created", 2, "orders", "order-1", null,
        event, BrokerPosition.kafka("orders", 0, 7));
assertThat(envelope.getPayload()).isSameAs(event);
assertThat(envelope.getEventId()).isEqualTo("evt-1");
```

Also prove canonical construction rejects blank metadata, non-positive version, null position/payload/timestamp, and
`eventId != payload.getId()`, while `legacy(...)` preserves a historical ID mismatch and permits a null position for
old direct invoker calls. Verify default `DomainEvent#getArId()/getVersion()` return `null` for non-aggregate fixtures.

- [ ] **Step 5: Run behavioral RED**

Run:

```bash
mvn -pl orion-event-core -am -Dtest=ReceivedEventEnvelopeTest,BrokerPositionTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then fail assertions because factories/validation/position derivation are not yet
implemented.

- [ ] **Step 6: Implement the neutral contract behavior**

Use this public shape:

```java
public record BrokerPosition(String shard, String position, Kind kind) {
    public enum Kind { KAFKA_OFFSET, REDIS_RECORD_ID }
    public static BrokerPosition kafka(String topic, int partition, long offset) { ... }
    public static BrokerPosition redis(String streamKey, String recordId) { ... }
}

public record ReceivedEventEnvelope<T extends DomainEvent>(
        String eventId,
        Instant timestamp,
        String eventType,
        int schemaVersion,
        String topic,
        String partitionKey,
        String originConsumerId,
        T payload,
        BrokerPosition brokerPosition) implements EventData<T> {
    public static <T extends DomainEvent> ReceivedEventEnvelope<T> canonical(...) { ... }
    public static <T extends DomainEvent> ReceivedEventEnvelope<T> legacy(...) { ... }
    @Override public String getEventId() { return eventId; }
    @Override public Instant getTimestamp() { return timestamp; }
    @Override public T getPayload() { return payload; }
}

@FunctionalInterface
public interface ReceivedEventConsumer {
    void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope);
}

@FunctionalInterface
public interface ReceivedEventHandler<E extends DomainEvent> {
    void handle(ReceivedEventEnvelope<E> envelope);
}

public interface EventTopicProvider {
    Set<String> getTopics();
}
```

- [ ] **Step 7: Run GREEN and the event-core module suite**

Run the RED command again, then:

```bash
mvn -pl orion-event-core -am test
```

Expected: all selected tests and the module suite pass.

- [ ] **Step 8: Commit**

```bash
git add orion-api/src/main/java/com/orion/api/event/DomainEvent.java \
  orion-event-core/pom.xml \
  orion-event-core/src/main/java/com/orion/event/core/receive \
  orion-event-core/src/test/java/com/orion/event/core/receive
git commit -m "feat(2.3-U4): add neutral received-event contracts"
```

### Task 2: Make `DomainEventHandler` the shared payload registration surface

**Files:**

- Create: `orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerRegistry.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/DomainEventHandlerTypeResolver.java`
- Create: `orion-event-core/src/test/java/com/orion/event/core/domain/EventHandlerRegistryTest.java`
- Modify: `orion-event-bus-inmemory/src/test/java/com/orion/eventbus/inmemory/InMemoryEventBusTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/DomainProjectionRegistrarMergeRegressionTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventHandlerTypeGuardTest.java`

- [ ] **Step 1: Write compiling shape and old-guard RED tests**

Make `EventHandlerRegistryTest` initially use reflection to require the new registry FQN and public methods without
importing it. Change the existing Integration-subtype guard characterizations to expect successful registration; those
tests compile against the old invoker and fail by observing its current `IllegalStateException`.

- [ ] **Step 2: Run the first RED**

```bash
mvn -pl orion-event-core,orion-integration-test -am \
  -Dtest=EventHandlerRegistryTest,DomainProjectionRegistrarMergeRegressionTest,DomainEventHandlerTypeGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and run; reflection cannot find the registry and existing production still rejects Integration
subtypes.

- [ ] **Step 3: Add a minimal registry skeleton, remove the old guard, and make shape tests GREEN**

Create the registry/method signatures and delegate existing invoker registration without yet implementing shared
ordering/dispatch. Run Step 2 and require PASS for shape/guard cases.

- [ ] **Step 4: Write behavioral RED tests for shared exact-type dispatch**

Prove that one registry:

- resolves `DomainEventHandler<E>` generic types;
- dispatches pure `DomainEvent` and existing `IntegrationEvent` subtypes without the old P3 guard;
- preserves `@Order` sorting;
- is shared by two `EventHandlerInvoker` instances without duplicate registration;
- accepts `EventData<? extends DomainEvent>`, including `ReceivedEventEnvelope`.

- [ ] **Step 5: Run behavioral RED**

```bash
mvn -pl orion-event-core,orion-event-bus-inmemory,orion-integration-test -am \
  -Dtest=EventHandlerRegistryTest,InMemoryEventBusTest,DomainProjectionRegistrarMergeRegressionTest,DomainEventHandlerTypeGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then fail assertions for shared dispatch, ordering, or envelope dispatch.

- [ ] **Step 6: Implement and wire the registry behavior**

`EventHandlerRegistry` owns the map and ordering. `EventHandlerInvoker` becomes a small local-envelope facade:

```java
public final class EventHandlerRegistry {
    public void registerHandler(DomainEventHandler<?> handler) { ... }
    public void registerHandler(Class<? extends DomainEvent> type, DomainEventHandler<?> handler) { ... }
    public void dispatch(DomainEvent event) { ... }
}

public class EventHandlerInvoker {
    private final EventHandlerRegistry registry;
    public EventHandlerInvoker() { this(new EventHandlerRegistry()); }
    public EventHandlerInvoker(EventHandlerRegistry registry) { ... }
    public void registerHandler(DomainEventHandler<?> handler) { registry.registerHandler(handler); }
    public void handle(EventData<? extends DomainEvent> eventData) { registry.dispatch(eventData.getPayload()); }
}
```

Remove the Integration subtype registration rejection and replace its characterization tests with unified-handler
expectations.

- [ ] **Step 7: Run GREEN and local-bus regression**

Run the RED command again and confirm all selected suites pass.

- [ ] **Step 8: Commit**

```bash
git add orion-event-core/src/main/java/com/orion/event/core/domain \
  orion-event-core/src/test/java/com/orion/event/core/domain \
  orion-event-bus-inmemory/src/test/java/com/orion/eventbus/inmemory/InMemoryEventBusTest.java \
  orion-integration-test/src/test/java/com/orion/it/event/DomainProjectionRegistrarMergeRegressionTest.java \
  orion-integration-test/src/test/java/com/orion/it/arch/DomainEventHandlerTypeGuardTest.java
git commit -m "refactor(2.3-U4): unify payload handler registry"
```

## Chunk 2: Neutral receipt transaction and JPA persistence

### Task 3: Add the neutral repository port additively

**Files:**

- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventRepository.java`
- Create: `orion-event-core/src/test/java/com/orion/event/core/receive/ReceivedEventRepositoryShapeTest.java`

- [ ] **Step 1: Write a compiling reflection RED**

Without importing the absent type, require `com.orion.event.core.receive.ReceivedEventRepository` to expose exactly
`save(EventData<? extends DomainEvent>, String)` and `exists(String, String)`, and verify its source/package has no
Integration reference.

- [ ] **Step 2: Run RED**

```bash
mvn -pl orion-event-core -am -Dtest=ReceivedEventRepositoryShapeTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: the test compiles/runs and fails to find the neutral FQN.

- [ ] **Step 3: Add the port and run GREEN**

```java
public interface ReceivedEventRepository {
    void save(EventData<? extends DomainEvent> eventData, String consumerId);
    boolean exists(String consumerId, String eventId);
}
```

Do not delete or bridge the old interface in this additive commit; all call sites migrate and the old FQN is deleted
atomically in Task 4.

- [ ] **Step 4: Commit**

```bash
git add orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventRepository.java \
  orion-event-core/src/test/java/com/orion/event/core/receive/ReceivedEventRepositoryShapeTest.java
git commit -m "feat(2.3-U4): add neutral receipt repository port"
```

### Task 4: Atomically migrate receipt persistence, invoker, starters, and all call sites

**Files:**

- Create: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Create: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerTypeResolver.java`
- Create: `orion-spring/src/test/java/com/orion/spring/event/receive/ReceivedEventHandlerInvokerTest.java`
- Delete: `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java`
- Modify: `orion-jpa/pom.xml`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/config/OrionJpaAutoConfig.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/entity/ReceivedEvent.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/repository/JpaReceivedEventRepository.java`
- Modify: `orion-jpa/src/test/java/com/orion/jpa/config/OrionJpaAutoConfigTest.java`
- Create: `orion-jpa/src/test/java/com/orion/jpa/repository/JpaReceivedEventRepositoryTest.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/integration/IntegrationEventHandlerInvoker.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Modify: `orion-spring-boot-starter-core/src/test/java/com/orion/starter/autoconfigure/StarterCoreAutoConfigurationTest.java`
- Modify: `orion-spring-boot-starter-jpa/src/test/java/com/orion/starter/jpa/StarterJpaAutoConfigurationTest.java`
- Modify: `orion-spring-boot-starter-jpa/src/test/java/com/orion/starter/jpa/ProjectionAutoConfigOptInTest.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/NeutralReceivedEventConcurrencyIT.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/NeutralReceivedEventFixture.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/ReceivedEventIdempotencyTransactionIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/ReceivedEventIdempotencyIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/ProjectionFidelityIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStubIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/RedisReplayIdempotencyIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerManualAckIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerStarterAssemblyTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaDltRecoveryIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaObservationSurfaceIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionConsumeIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionMongoEventualConsistencyIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionMongoIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionOrderingIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionRegistrarTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/InvokerSameTransactionIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/redis/RedisStreamFidelityIT.java`
- Modify: `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaEventBusFidelityIT.java`
- Modify: `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaPublishConsumeLatencyBenchmark.java`
- Modify: `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/StarterKafkaAutoConfigurationTest.java`
- Modify: `orion-spring-boot-starter-redis/src/test/java/com/orion/starter/redis/StarterRedisAutoConfigurationTest.java`

After these edits, `rg -l 'com\.orion\.core\.event\.integration\.ReceivedEventRepository' --glob '*.java'` must return
only the old interface itself before it is deleted, then no results.

- [ ] **Step 1: Write a compiling neutral-invoker shape RED**

Use reflection to require `ReceivedEventHandlerInvoker`, its constructor, consumer method, registration methods, and
consumer ID accessor without importing the absent class.

- [ ] **Step 2: Run shape RED, add a minimal invoker skeleton, and make it GREEN**

```bash
mvn -pl orion-spring -am -Dtest=ReceivedEventHandlerInvokerTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected first run: the test compiles and runs, then fails an assertion because the class is absent. Add only the public skeleton and rerun to
PASS before adding behavior assertions.

- [ ] **Step 3: Write compiling behavioral RED tests and pure-domain MySQL probes**

Test the observable order and behavior:

```text
exists -> save -> shared payload handler -> envelope handler
```

Cover existing receipt skip, no-handler receipt, handler ordering, handler failure propagation, unique-key failure
propagation, exact consumer ID normalization, and the same shared `EventHandlerRegistry` used by local and remote paths.
Add pure `DomainEvent` MySQL cases for same/different consumers and concurrent first-arrival; all compile against the
minimal skeleton and fail behavioral assertions before orchestration exists.

- [ ] **Step 4: Run behavioral RED**

```bash
mvn -pl orion-spring,orion-spring-boot-starter-core,orion-spring-boot-starter-jpa -am \
  -Dtest=ReceivedEventHandlerInvokerTest,StarterCoreAutoConfigurationTest,StarterJpaAutoConfigurationTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then fail on missing receipt/dispatch/starter behavior.

- [ ] **Step 5: Run pure-domain MySQL/concurrency RED**

```bash
mvn -pl orion-integration-test -am \
  -Dtest=ReceivedEventIdempotencyIT,ReceivedEventIdempotencyTransactionIT,NeutralReceivedEventConcurrencyIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute against the minimal invoker skeleton, then fail receipt/dispatch/concurrency
assertions before the atomic migration is implemented.

- [ ] **Step 6: Implement the atomic migration**

Use one `@Transactional(rollbackFor = Exception.class)` method. Do not swallow a `DataIntegrityViolationException` as
a successful transaction; log and rethrow it so broker redelivery can reach the committed `exists` fast path.

`IntegrationEventHandlerInvoker` remains an existing transition type only: it delegates consume to the neutral invoker
and adapts existing `IntegrationHandler` / `IntegrationEventDataHandler` registrations into the shared payload registry
or neutral envelope handler registry. Add no new legacy interface and no `@Deprecated`.

Starter-core owns one `EventHandlerRegistry`; starter-JPA creates the neutral receipt invoker when the repository exists.
Avoid same-auto-configuration `@ConditionalOnBean` traps; use explicit factory dependencies.

Migrate `ReceivedEvent`, `JpaReceivedEventRepository`, `OrionJpaAutoConfig`, every production/test call site, and all
starter factories to the neutral repository. Use `saveAndFlush` so uniqueness is observed before handler side effects.
Only after `rg` proves no old FQN imports remain, delete the old interface. No overload or bridge is permitted.

- [ ] **Step 7: Run GREEN unit/starter tests**

Run the RED command again.

- [ ] **Step 8: Prove real MySQL receipt semantics**

```bash
mvn -pl orion-integration-test -am \
  -Dtest=ReceivedEventIdempotencyIT,ReceivedEventIdempotencyTransactionIT,NeutralReceivedEventConcurrencyIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: same consumer once, different consumers independently, handler failure rollback, and concurrent loser
redelivery behavior all pass using pure `DomainEvent` fixtures.

- [ ] **Step 9: Commit the atomic migration**

```bash
git add orion-spring/src/main/java/com/orion/spring/event/receive \
  orion-spring/src/test/java/com/orion/spring/event/receive \
  orion-spring/src/main/java/com/orion/spring/event/integration/IntegrationEventHandlerInvoker.java \
  orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java \
  orion-jpa/pom.xml orion-jpa/src \
  orion-spring-boot-starter-core/src \
  orion-spring-boot-starter-jpa/src \
  orion-spring-boot-starter-redis/src/test/java/com/orion/starter/redis/StarterRedisAutoConfigurationTest.java \
  orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaEventBusFidelityIT.java \
  orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaPublishConsumeLatencyBenchmark.java \
  orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/StarterKafkaAutoConfigurationTest.java \
  orion-integration-test/src/test/java/com/orion/it
git commit -m "feat(2.3-U4): add neutral receipt-aware invoker"
```

## Chunk 3: Redis canonical receive path

### Task 5: Decode and consume neutral canonical Redis messages

**Files:**

- Create: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializer.java`
- Modify: `orion-event-bus-redis/pom.xml`
- Create: `orion-event-bus-redis/src/test/java/com/orion/eventbus/redis/codec/RedisReceiveShapeTest.java`
- Create: `orion-event-bus-redis/src/test/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializerTest.java`
- Create: `orion-event-bus-redis/src/test/java/com/orion/eventbus/redis/RedisStreamListenerTest.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/IntegrationEventDeserializer.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/ReceivedIntegrationEventData.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedIntegrationEventData.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisStreamListener.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisStreamPendingRecoveryScheduler.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/RedisStreamConsumerAutoConfig.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/redis/RedisStreamFidelityIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/RedisReplayIdempotencyIT.java`

- [ ] **Step 1: Write compiling Redis receive shape RED tests**

Use reflection to require the neutral deserializer class and to assert that listener/recovery constructors depend on
`ReceivedEventConsumer`, without importing the absent deserializer. Add Redis test dependencies first.

- [ ] **Step 2: Run shape RED, add only minimal seams, and make it GREEN**

```bash
mvn -pl orion-event-bus-redis -am -Dtest=RedisReceiveShapeTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected first run: compiling assertion failures for the absent class/old consumer port. Add a minimal deserializer
skeleton and switch constructor port types, then rerun to PASS without implementing decode/ACK behavior.

- [ ] **Step 3: Write canonical behavioral and real-Redis RED tests**

Build the exact JSON emitted by `PublishedEventEnvelope` and prove:

- root `partitionKey` selects canonical decoding and then requires the complete canonical field set;
- root topic/type/version are authoritative;
- `decodeToLatest` may return a pure `DomainEvent`;
- Redis stream key/record ID become the neutral position;
- origin consumer ID is preserved;
- malformed metadata, failed upgrade, non-domain result, ID mismatch, or stream-key/body-topic mismatch returns/throws
  a failed decode that cannot call the legacy resolver;
- an envelope without the canonical `partitionKey` marker remains on the temporary legacy branch;
- legacy normalization derives event type from root-or-payload-FQCN, version from positive root-or-1, topic from
  root-or-payload, and partition key from Kafka record key-or-payload arId-or-payload ID.

Add listener tests proving ACK only follows a successful neutral consumer call and decode/handler failure leaves the
record pending. Extend `RedisStreamFidelityIT` and `RedisReplayIdempotencyIT` with raw U3 canonical pure-domain probes
before implementing decode; they compile against the minimal neutral seams and fail by leaving the record unhandled.

- [ ] **Step 4: Run behavioral RED**

```bash
mvn -pl orion-event-bus-redis,orion-integration-test -am \
  -Dtest=RedisReceivedEventDeserializerTest,RedisStreamListenerTest,RedisStreamFidelityIT,RedisReplayIdempotencyIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then pure `DomainEvent` decode/receipt/ACK assertions fail.

- [ ] **Step 5: Implement strict canonical plus temporary legacy decode**

Parse the root once to choose the branch: root `partitionKey` means canonical; absence means legacy.
Canonical decode uses `codec.decodeToLatest(payloadJson,eventType,version)`, validates `DomainEvent`, verifies the actual
stream key equals the configured key for body topic, and returns `ReceivedEventEnvelope.canonical(...)`. Legacy decode may call the existing logic
but must normalize its result into `ReceivedEventEnvelope.legacy(...)` before listener dispatch.

Switch listener and PEL recovery to `ReceivedEventConsumer`. Preserve `deserialize -> consume -> ACK` and lifecycle
ordering. Add test-scoped JUnit 5, AssertJ, and Mockito dependencies to the Redis adapter and its enforcer allow-list.

- [ ] **Step 6: Run GREEN and Redis module/real gates**

```bash
mvn -pl orion-event-bus-redis,orion-integration-test -am \
  -Dtest=RedisReceivedEventDeserializerTest,RedisStreamListenerTest,RedisStreamFidelityIT,RedisReplayIdempotencyIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] **Step 7: Commit**

```bash
git add orion-event-bus-redis/pom.xml orion-event-bus-redis/src \
  orion-integration-test/src/test/java/com/orion/it/redis/RedisStreamFidelityIT.java \
  orion-integration-test/src/test/java/com/orion/it/event/RedisReplayIdempotencyIT.java
git commit -m "feat(2.3-U4): consume neutral Redis envelopes"
```

## Chunk 4: Kafka canonical receive path and parity

### Task 6: Decode body metadata and consume neutral canonical Kafka messages

**Files:**

- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializer.java`
- Create: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/codec/KafkaReceiveShapeTest.java`
- Create: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializerTest.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaIntegrationEventDeserializer.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedIntegrationEventData.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaIntegrationEventListener.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/KafkaConsumerAutoConfig.java`
- Modify: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/KafkaIntegrationEventListenerTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaRedisDeserializerParityTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerManualAckIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaDltRecoveryIT.java`

- [ ] **Step 1: Write compiling Kafka receive shape RED tests**

Use reflection to require the neutral deserializer and `ReceivedEventConsumer` listener constructor without importing
the absent class.

- [ ] **Step 2: Run shape RED, add only minimal seams, and make it GREEN**

```bash
mvn -pl orion-event-bus-kafka -am -Dtest=KafkaReceiveShapeTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected first run: compiling assertion failures for the absent class/old port. Add the minimal class and switch the
constructor port, then rerun to PASS without decode behavior.

- [ ] **Step 3: Write behavioral and real-Kafka RED tests using headerless U3 canonical records**

The canonical test record has no metadata headers. Assert body metadata, pure `DomainEvent` upgrade, topic-prefix
normalization, partition/offset position, record-topic/body-topic equality, record-key/body-partition-key equality, and
strict no-fallback failures. Preserve separate tests for legacy
header/topic decoding.

Extend the cross-adapter parity test so one canonical JSON produces equal logical fields and adapter-specific positions.
Add pure-domain raw canonical probes to `KafkaConsumerManualAckIT` and `KafkaDltRecoveryIT` before decode implementation.

- [ ] **Step 4: Run behavioral RED**

```bash
mvn -pl orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=KafkaReceivedEventDeserializerTest,KafkaIntegrationEventListenerTest,KafkaRedisDeserializerParityTest,KafkaConsumerManualAckIT,KafkaDltRecoveryIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then pure-domain decode/receipt/ACK or DLT assertions fail.

- [ ] **Step 5: Implement canonical body decoding and neutral listener dispatch**

Use the same `partitionKey` marker and field validation as Redis. Kafka headers are consulted only in the legacy branch.
Fail closed when the logical record topic differs from body topic or the record key differs from body partition key.
`KafkaIntegrationEventListener` calls the neutral consumer and acknowledges only after it returns; all exceptions remain
visible to the configured error handler/DLT.

- [ ] **Step 6: Run GREEN and Kafka module/real gates**

```bash
mvn -pl orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=KafkaReceivedEventDeserializerTest,KafkaIntegrationEventListenerTest,KafkaRedisDeserializerParityTest,KafkaConsumerManualAckIT,KafkaDltRecoveryIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] **Step 7: Commit**

```bash
git add orion-event-bus-kafka/src \
  orion-integration-test/src/test/java/com/orion/it/kafka/KafkaRedisDeserializerParityTest.java \
  orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerManualAckIT.java \
  orion-integration-test/src/test/java/com/orion/it/kafka/KafkaDltRecoveryIT.java
git commit -m "feat(2.3-U4): consume neutral Kafka envelopes"
```

## Chunk 5: Neutral subscriptions, adapter boundary, and projections

### Task 7: Discover pure published event topics and remove adapter core dependencies

**Files:**

- Modify: `orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java`
- Create: `orion-spring/src/test/java/com/orion/spring/event/integration/TopicRegistryNeutralEventTest.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/config/RedisStreamConsumerAutoConfig.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/KafkaConsumerEndpointRegistrar.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/KafkaTopicAdminAutoConfig.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/KafkaTopicProvisioner.java`
- Modify: `orion-event-bus-redis/pom.xml`
- Modify: `orion-event-bus-kafka/pom.xml`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/IntegrationEventDeserializer.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/ReceivedIntegrationEventData.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedIntegrationEventData.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaIntegrationEventDeserializer.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedIntegrationEventData.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/NeutralReceiveBoundaryGuardTest.java`
- Modify: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/config/KafkaConsumerEndpointRegistrarTest.java`
- Modify: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/config/KafkaTopicProvisionerTest.java`

- [ ] **Step 1: Write RED topic and dependency guards**

Prove that scanning finds concrete pure `DomainEvent` classes marked `@Published(DISTRIBUTED|LOCAL_FIRST)`, ignores
LOCAL and blank topics, retains manual topics, and keeps legacy Integration type mapping for U4 only.

Add architecture/POM assertions in `NeutralReceiveBoundaryGuardTest` that Redis/Kafka production no longer depend on
or import `orion-core`, and that no neutral receive production package imports Integration contracts.
The RED scan must include legacy codec/wrapper sources and Javadocs, not only the new canonical classes.

- [ ] **Step 2: Run RED**

```bash
mvn -pl orion-spring,orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=TopicRegistryNeutralEventTest,KafkaConsumerEndpointRegistrarTest,KafkaTopicProvisionerTest,AdapterModulesBoundaryTest,NeutralReceiveBoundaryGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: the pure event topic is missing and adapter boundary assertions find `orion-core` dependencies.

- [ ] **Step 3: Implement neutral topic provisioning and remove dependencies**

Make `TopicRegistry` implement `EventTopicProvider`, scan `DomainEvent`, and derive canonical topics only from
`@Published`. Keep old resolver interfaces solely for the legacy branch. Switch Redis/Kafka configuration to the
neutral provider, remove direct adapter `orion-core` dependencies/imports, and update enforcer/ArchUnit allow-lists.

- [ ] **Step 4: Run GREEN and dependency analysis**

```bash
mvn -pl orion-event-bus-redis,orion-event-bus-kafka -am test
mvn -pl orion-event-bus-redis,orion-event-bus-kafka dependency:tree \
  -Dincludes=com.orion:orion-core
```

Expected: tests pass and dependency tree contains no adapter-to-`orion-core` edge.

- [ ] **Step 5: Commit**

```bash
git add orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java \
  orion-spring/src/test/java/com/orion/spring/event/integration/TopicRegistryNeutralEventTest.java \
  orion-event-bus-redis/pom.xml orion-event-bus-redis/src/main \
  orion-event-bus-kafka/pom.xml orion-event-bus-kafka/src \
  orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java \
  orion-integration-test/src/test/java/com/orion/it/arch/NeutralReceiveBoundaryGuardTest.java
git commit -m "refactor(2.3-U4): neutralize broker subscription boundary"
```

### Task 8: Migrate asynchronous projections to neutral envelopes and positions

**Files:**

- Create: `orion-projection-core/src/main/java/com/orion/projection/ProjectionReceivedEventHandler.java`
- Modify: `orion-projection-core/pom.xml`
- Create: `orion-projection-core/src/test/java/com/orion/projection/ProjectionReceivedEventHandlerTest.java`
- Create: `orion-projection-core/src/test/java/com/orion/projection/ProjectionReceiveShapeTest.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/projection/AsyncProjectionRegistrar.java`
- Create: `orion-spring/src/test/java/com/orion/spring/event/projection/AsyncProjectionRegistrarNeutralTest.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionProjectionAutoConfig.java`
- Modify: `orion-spring-boot-starter-jpa/src/test/java/com/orion/starter/jpa/ProjectionAutoConfigOptInTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionRegistrarTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionConsumeIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/ProjectionRollbackIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/InvokerSameTransactionIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionOrderingIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionAutoConfigIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/redis/ProjectionRedisFidelityIT.java`

- [ ] **Step 1: Add projection-core test dependencies and write a compiling shape RED**

Use reflection to require `ProjectionReceivedEventHandler` and its `ReceivedEventHandler` generic contract without
importing the absent class. Modify existing registrar tests to expect pure published domain registration; those tests
compile against the existing registrar and fail its Integration-only validation.

- [ ] **Step 2: Run shape/registrar RED, add a minimal projection-handler skeleton, and make shape GREEN**

```bash
mvn -pl orion-projection-core,orion-spring,orion-integration-test -am \
  -Dtest=ProjectionReceiveShapeTest,AsyncProjectionRegistrarTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected first run: compiling test execution fails assertions for the absent handler and Integration-only registrar.
Add only the neutral handler skeleton and neutral registrar type acceptance, then require shape/registration PASS.

- [ ] **Step 3: Write compiling behavioral RED projection tests**

Prove that:

- missing/invalid neutral position fails before `Projection#on`;
- projection then checkpoint execute in order;
- concrete pure `@Published(DISTRIBUTED)` events register;
- LOCAL, raw, interface, abstract, and unannotated bindings do not silently register;
- `LOCAL_FIRST` broker-only projection registration is recorded for U6 startup fail-fast rather than treated as a
  shared payload handler;
- receipt/read-model/checkpoint rollback remains atomic on the JPA path.
- `ProjectionRedisFidelityIT` receives a pure canonical Redis event, derives the exact Redis record position, advances
  the checkpoint, and resumes after restart without replaying a committed position.

Use `InvokerSameTransactionIT` as the authoritative three-write rollback proof; `ProjectionRollbackIT` remains an
additional local projection regression and cannot substitute for receipt/read-model/checkpoint atomicity.

- [ ] **Step 4: Run behavioral RED**

```bash
mvn -pl orion-projection-core,orion-spring,orion-spring-boot-starter-jpa,orion-integration-test -am \
  -Dtest=ProjectionReceivedEventHandlerTest,AsyncProjectionRegistrarNeutralTest,ProjectionAutoConfigOptInTest,AsyncProjectionRegistrarTest,AsyncProjectionConsumeIT,InvokerSameTransactionIT,ProjectionRollbackIT,AsyncProjectionOrderingIT,AsyncProjectionAutoConfigIT,ProjectionRedisFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: tests compile and execute, then position/checkpoint/transaction/starter assertions fail.

- [ ] **Step 5: Implement the neutral projection handler and registrar**

`ProjectionReceivedEventHandler<E extends DomainEvent>` implements `ReceivedEventHandler<E>`, validates the neutral
position first, calls the projection, then writes the checkpoint. Update starter-JPA to register it with
`ReceivedEventHandlerInvoker`. Keep the old Integration projection class present but unused until U5. Add test-scoped
JUnit 5, AssertJ, and Mockito dependencies to `orion-projection-core` and its enforcer allow-list.

- [ ] **Step 6: Run GREEN and projection regressions**

Run the RED command again.

- [ ] **Step 7: Commit**

```bash
git add orion-projection-core/pom.xml orion-projection-core/src \
  orion-spring/src/main/java/com/orion/spring/event/projection/AsyncProjectionRegistrar.java \
  orion-spring/src/test/java/com/orion/spring/event/projection/AsyncProjectionRegistrarNeutralTest.java \
  orion-spring-boot-starter-jpa/src \
  orion-integration-test/src/test/java/com/orion/it/projection \
  orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/redis/ProjectionRedisFidelityIT.java
git commit -m "refactor(2.3-U4): migrate async projections to neutral envelopes"
```

## Chunk 6: Fidelity, route isolation, migration, review, and acceptance

### Task 9: Re-run the complete canonical fidelity and receipt matrix

**Files:**

- Modify: `orion-integration-test/src/test/java/com/orion/it/redis/RedisStreamFidelityIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/RedisReplayIdempotencyIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerManualAckIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaDltRecoveryIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionOrderingIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionAutoConfigIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/cqrs/fidelity/redis/ProjectionRedisFidelityIT.java`

- [ ] **Step 1: Confirm all end-to-end probes were observed RED in their owning tasks**

Use pure `DomainEvent` fixtures with `@Published` and `@RegisteredEvent`. Send raw U3 canonical JSON through real Redis
and Kafka listeners and assert typed handler payload, receipt row, ACK/offset, replay behavior, DLT/PEL behavior,
position/checkpoint, and concurrent first-arrival semantics. These probes must already have recorded RED evidence in
Tasks 4-8; do not create post-hoc passing tests here. Keep legacy Integration fidelity cases green in the same suites.

- [ ] **Step 2: Run the consolidated GREEN real gates**

```bash
mvn -pl orion-integration-test -am \
  -Dtest=RedisStreamFidelityIT,RedisReplayIdempotencyIT,KafkaConsumerManualAckIT,KafkaDltRecoveryIT,NeutralReceivedEventConcurrencyIT,AsyncProjectionOrderingIT,AsyncProjectionAutoConfigIT,ProjectionRedisFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: all real gates pass. If one fails, return to its owning task, add/confirm a focused compiling regression RED,
apply the minimal fix, and recommit there; do not patch an unproven behavior in this consolidation task.

### Task 10: Reconcile owner decisions and migration documentation

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/arch/U4DecisionConsistencyGuardTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`
- Modify: `document/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md`
- Modify: `document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md`
- Modify: `docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md`

- [ ] **Step 1: Write a compiling document-consistency RED guard**

Guard these documentation invariants:

- ADR-0006's old `LOCAL_FIRST` asynchronous-projection statement is explicitly superseded by the owner-approved U6
  broker-only-handler fail-fast;
- ADR-0008, umbrella design, execution plan, and migration guide agree on repository FQN, U4/U5 boundary, and the U6
  restriction;
- no document claims U2/V062 or LOCAL_FIRST activation occurred in U4.

- [ ] **Step 2: Run RED, fix only real boundary gaps, then GREEN**

```bash
mvn -pl orion-integration-test -am \
  -Dtest=U4DecisionConsistencyGuardTest,DeprecatedManifestRetirementGuardTest,JpaShimAndContractRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] **Step 3: Update and reconcile the decision documents**

Document:

- `ReceivedEventRepository` FQN/signature break and lack of compatibility bridge;
- `DomainEventHandler` as the single business handler contract;
- neutral receive envelope/consumer/handler/topic/position contracts;
- canonical root metadata and headerless Kafka behavior;
- Integration family deletion in U5;
- `LOCAL_FIRST` plus broker-only envelope handler startup restriction in U6.

Reconcile ADR-0006, ADR-0008, the umbrella design, and the execution plan so that this restriction has one consistent
authoritative meaning.

- [ ] **Step 4: Commit guards and migration**

```bash
git add orion-integration-test/src/test/java/com/orion/it/arch \
  document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md \
  document/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md \
  document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md \
  docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md
git commit -m "docs(2.3-U4): lock neutral receive migration boundary"
```

### Task 11: Run the full gate, review both axes, and write acceptance

**Files:**

- Create: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u4-neutral-consumption-receipts.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`

- [ ] **Step 1: Run focused U4 gates**

Run every command recorded above and capture suite/test counts plus RED/GREEN evidence.

- [ ] **Step 2: Run the full reactor**

```bash
mvn test
```

Expected: every reactor module compiles and every suite selected by each module's default Surefire configuration passes
with zero failures/errors. Starter modules do not select `*IT` by default, so Step 3 runs them explicitly.

- [ ] **Step 3: Run the real-gate subset again**

```bash
mvn -pl orion-integration-test -am \
  -Dtest=RedisStreamFidelityIT,RedisReplayIdempotencyIT,KafkaConsumerManualAckIT,KafkaDltRecoveryIT,NeutralReceivedEventConcurrencyIT,ReceivedEventIdempotencyTransactionIT,AsyncProjectionConsumeIT,InvokerSameTransactionIT,ProjectionRollbackIT,ProjectionRedisFidelityIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Then run starter real gates explicitly:

```bash
mvn -pl orion-spring-boot-starter-redis,orion-spring-boot-starter-kafka -am \
  -Dtest=StarterRedisBootIT,StarterKafkaBootIT,KafkaEventBusFidelityIT,AsyncProjectionCheckpointResumeIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] **Step 4: Perform Standards and Spec reviews**

Use `code-review` against the U3 base commit. Close every actionable finding through `review-followup-closure`; append
follow-up evidence rather than amending completed commits.

- [ ] **Step 5: Write acceptance and update the execution status**

The acceptance matrix must map every U4 requirement to exact tests and command output, include RED/GREEN evidence,
record the U5 legacy deletion inventory, and state that U2/U6 routes remain closed. Update the execution plan status to
`U0、U1、U3、U4 已验收；下一任务 U2`.

- [ ] **Step 6: Commit acceptance**

```bash
git add document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u4-neutral-consumption-receipts.md \
  document/project-refactor-plan/acceptance/README.md \
  document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md
git commit -m "docs(2.3-U4): accept neutral consumption and receipts"
```

## Completion checklist

- [ ] Every new behavior has an observed RED and matching GREEN command.
- [ ] Canonical pure `DomainEvent` Redis and Kafka paths both reach typed handler, receipt, and ACK/commit.
- [ ] Projection/checkpoint position and rollback fidelity are proven on both brokers where applicable.
- [ ] Receipt same/different consumer and concurrent loser-redelivery semantics are proven with real MySQL.
- [ ] Legacy Integration fidelity remains green, but no new legacy API or `@Deprecated` exists.
- [ ] Redis/Kafka adapters have no `orion-core` source or Maven dependency.
- [ ] No U2 route activation, V062, or U6 LOCAL_FIRST activation slipped into U4.
- [ ] Full reactor and focused real gates are green.
- [ ] Standards/Spec review findings are closed and acceptance is committed.
