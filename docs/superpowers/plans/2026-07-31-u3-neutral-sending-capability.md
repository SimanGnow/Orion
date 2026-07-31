# U3 Neutral Sending Capability Implementation Plan

> **For agentic workers:** Execute every behavior slice test-first. A compilation error is not an accepted RED; use reflection or existing public ports when a production type does not exist yet. Commit only after the corresponding RED has become GREEN.

**Goal:** Deliver the route-closed planning, transactional Outbox snapshot writing, and synchronous Redis/Kafka publishing capabilities required before U2 activates the unified event bus.

**Architecture:** `orion-event-core` owns the pure planner, canonical sending envelope, and neutral broker SPI. `orion-outbox-core/-jpa` own a caller-transaction-bound writer that maps immutable delivery snapshots without activating the current listener or compensation path. The existing Redis/Kafka classes implement the new synchronous SPI alongside the unchanged legacy `IntegrationEventBus` method. No current production publisher invokes the new planner, writer, or broker SPI in U3.

**Tech Stack:** Java 21 records/interfaces, Spring transaction/JPA, Gson behind `EventJsonCodec`, Redis Streams, Spring Kafka, JUnit Jupiter, AssertJ, Mockito, ArchUnit, Maven reactor, Testcontainers MySQL/Redis/Kafka.

---

## Scope Lock and Decisions

- Implement the approved [U3 design supplement](../specs/2026-07-31-u3-neutral-sending-capability-design.md) exactly; it overrides conflicting U3 prose in earlier revisions.
- Do not modify `EventBus`, `SimpleEventBusManager`, `DomainEventBatchProcessor`, committed-event types/publishers, `EventPublisherListener`, or `CompensationExecutor`.
- Do not add V062, a composite Outbox key, per-channel claim/mark, a route flag, a shadow listener, or a compensation fallback.
- `DefaultDeliveryPlanner` returns `LOCAL_FIRST` as ordered `[LOCAL, DISTRIBUTED]`; the U3 writer rejects duplicate event IDs before repository I/O while `UNIQUE(event_id)` remains.
- `EventData.getEventId()` is authoritative and must equal `payload.getId()`; distributed declarations require nonblank topic, `@RegisteredEvent`, and transport target.
- `PublishedEventEnvelope` carries `eventId/timestamp/eventType/schemaVersion/topic/partitionKey/originConsumerId/payload`. Both adapters serialize this type with their existing `EventJsonCodec`; null diagnostic metadata may be omitted by the existing Gson configuration.
- `EventBusImplementation.type()` returns exact lowercase `redis` or `kafka`; `publish(OutboxDelivery)` is synchronous and consumes snapshot values only.
- Target mismatch throws `TransportTargetMismatchException` before codec or broker calls. Durable PARKED state belongs to U2.
- `EventJsonCodec` remains unchanged and Gson-free. README backlog #10/#12 is not part of U3.
- The existing `IntegrationEventBus.publish(IntegrationEventData<?>)`, resolver chain, legacy JSON/header format, consumers, and auto-configuration conditions remain behaviorally unchanged.
- `JpaOutboxDeliveryWriter` is a public capability class but is not registered as a production bean in U3. U2 owns runtime wiring.

## Public Seams Confirmed by Owner

| Seam | Contract tested in U3 |
| --- | --- |
| `DeliveryPlanner.plan(EventData<? extends DomainEvent>)` | Exact route order, immutable snapshot fields, validation and no Spring dependency. |
| `PublishedEventEnvelope.from(OutboxDelivery, transportType)` | Single validation/copy boundary shared by adapters; no annotation/resolver re-read. |
| `EventBusImplementation.type()/publish(OutboxDelivery)` | Exact target match, synchronous success/failure and snapshot-only broker arguments. |
| `OutboxDeliveryWriter.appendAll(List<OutboxDelivery>)` | Caller transaction required, all-or-nothing persistence and pre-I/O duplicate-event guard. |
| U3 route-isolation guard | Existing production publisher/listener/compensation classes have no dependency or call to the new seams. |

## File Structure

| File | Action | Responsibility |
| --- | --- | --- |
| `orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java` | Create | Pure metadata resolution and route expansion. |
| `orion-event-core/src/main/java/com/orion/event/core/delivery/PublishedEventEnvelope.java` | Create | Canonical neutral sending JSON shape and shared snapshot validation/copy boundary. |
| `orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java` | Create | Synchronous broker adapter SPI. |
| `orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java` | Create | Dedicated fail-loud target mismatch. |
| `orion-integration-test/src/test/java/com/orion/it/event/NeutralSendingCapabilityShapeTest.java` | Create | Compilation-safe public type/method/record shape RED/GREEN. |
| `orion-integration-test/src/test/java/com/orion/it/delivery/DefaultDeliveryPlannerTest.java` | Create | Route branches, metadata and planner validation RED/GREEN; kept outside the event scan package so invalid fixtures cannot contaminate boot validation. |
| `orion-integration-test/src/test/java/com/orion/it/event/PublishedEventEnvelopeTest.java` | Create | Shared snapshot copy/transport validation RED/GREEN. |
| `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxDeliveryWriter.java` | Create | Caller-transaction-bound snapshot append port. |
| `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java` | Modify | Exact `OutboxDelivery` to entity mapping constructor/factory. |
| `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java` | Create | Transaction guard, duplicate-event preflight and repository append. |
| `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/OutboxDeliveryWriterShapeTest.java` | Create | Compilation-safe writer port/implementation shape RED/GREEN. |
| `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java` | Create | Transaction guard, mapping, duplicate preflight and failure propagation RED/GREEN. |
| `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryWriterTransactionIT.java` | Create | True-MySQL commit/rollback and no independent transaction proof. |
| `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java` | Modify | Implement new SPI without changing legacy publish. |
| `orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherTest.java` | Create | Snapshot-only key/body, validation and zero-I/O mismatch tests. |
| `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaEventBus.java` | Modify | Implement new SPI and synchronously await Kafka ack. |
| `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaNeutralPublisherTest.java` | Create | Record fidelity, ack blocking/failure and zero-I/O mismatch tests. |
| `orion-integration-test/src/test/java/com/orion/it/event/NeutralWireEnvelopeParityTest.java` | Create | Redis/Kafka codec semantic parity for one pure DomainEvent snapshot. |
| `orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherFidelityIT.java` | Create | True Redis Stream send/read proof for the new SPI. |
| `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaNeutralPublisherFidelityIT.java` | Create | Kafka-only true broker send/read and ack proof for the new SPI. |
| `orion-integration-test/src/test/java/com/orion/it/arch/NeutralSendingRouteIsolationTest.java` | Create | Production zero-call-site and unchanged `EventBus` proof. |
| `document/project-refactor-plan/acceptance/2x-u3-neutral-sending-capability.md` | Create | RED/GREEN, real-infrastructure, route-isolation and review evidence. |
| `document/project-refactor-plan/acceptance/README.md` | Modify | Index accepted U3 and hand off U4. |
| `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md` | Modify | Mark U3 accepted only after all gates pass. |

---

## Chunk 1: Pure Neutral Planning and Sending Contracts

### Task 1: RED/GREEN the public shapes without implementing behavior

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/event/NeutralSendingCapabilityShapeTest.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/PublishedEventEnvelope.java`
- Create: `orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java`
- Create: `orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java`

- [ ] Load all four production types by FQN inside AssertJ assertions. Reflectively require the approved planner constructor, exact two-method broker SPI, dedicated runtime exception and exact envelope record components/generic payload bound.
- [ ] Run the focused test while the types are absent. Expected RED: assertion naming the first absent type; zero compilation errors.
- [ ] Add the smallest compilable public shells: the planner and envelope factory deliberately throw `UnsupportedOperationException`; do not add route or validation behavior yet.
- [ ] Re-run and require the public-shape test GREEN.
- [ ] Add an ArchUnit assertion that the new event-core types depend only on `orion-api`/event-core/JDK classes and never on Spring, Gson, JPA, Redis, or Kafka; run it GREEN before proceeding.

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=NeutralSendingCapabilityShapeTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

### Task 2: RED/GREEN planner routes one branch at a time

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/delivery/DefaultDeliveryPlannerTest.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java`

- [ ] Add only the no-annotation/LOCAL route test and run it. Expected RED: the planner shell throws `UnsupportedOperationException`.
- [ ] Implement LOCAL planning with authoritative event ID, FQCN/1 fallback, partition key derivation and null target/topic/origin; rerun GREEN.
- [ ] Add only the DISTRIBUTED happy-path test. Expected RED: the current implementation returns LOCAL or lacks the branch.
- [ ] Implement DISTRIBUTED planning from `MetadataResolver` + `@RegisteredEvent`; rerun GREEN.
- [ ] Add only the LOCAL_FIRST ordered-route test. Expected RED: only one leg exists.
- [ ] Implement immutable `[LOCAL, DISTRIBUTED]` output with null U3 origin; rerun GREEN.
- [ ] Add validation tests incrementally and run each before its production guard: null data/payload/timestamp, blank event ID, envelope/payload ID mismatch, missing/blank transport target, missing/blank topic, missing registration, blank registered type and `version <= 0`. Each new assertion must fail for its intended reason before the corresponding validation is added.
- [ ] Prove annotations/resolver state is read only at planning time and `TopicResolver` is never used.

### Task 3: RED/GREEN the shared envelope copy and transport boundary

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/event/PublishedEventEnvelopeTest.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/PublishedEventEnvelope.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/DeliveryPlannerSkeletonContractTest.java`

- [ ] Add the valid snapshot-copy test and run it. Expected RED: the envelope shell throws `UnsupportedOperationException`.
- [ ] Implement only exact snapshot-to-envelope copying; rerun GREEN.
- [ ] Add target mismatch and exact case-sensitivity tests. Expected RED before adding the dedicated exception branch; implement and rerun GREEN.
- [ ] Add invalid channel/field tests one group at a time, observing RED before adding non-null/nonblank/positive validation.
- [ ] Update the U1 skeleton guard now, before the first external capability consumer lands: retain public-shape assertions and the active-route denial on `DeliveryPlanner`; remove the obsolete blanket ban on delivery-package-external `OutboxDelivery` dependencies. The precise writer/adapter allowlist arrives in Task 13.
- [ ] Run `MetadataResolverTest`, `DeliveryPlannerSkeletonContractTest`, `CoreModulesBoundaryTest` and all three new U3 tests. Expected GREEN.
- [ ] Confirm `EventJsonCodec`, event-core POM and existing `EventBus` are unchanged.
- [ ] Commit with exact paths:

  ```bash
  git add orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java \
    orion-event-core/src/main/java/com/orion/event/core/delivery/PublishedEventEnvelope.java \
    orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java \
    orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java \
    orion-integration-test/src/test/java/com/orion/it/event/NeutralSendingCapabilityShapeTest.java \
    orion-integration-test/src/test/java/com/orion/it/delivery/DefaultDeliveryPlannerTest.java \
    orion-integration-test/src/test/java/com/orion/it/event/PublishedEventEnvelopeTest.java \
    orion-integration-test/src/test/java/com/orion/it/event/DeliveryPlannerSkeletonContractTest.java
  git commit -m "feat(2.3-U3): add neutral delivery planning contracts"
  ```

---

## Chunk 2: Caller-Transaction-Bound Outbox Writer

### Task 4: RED/GREEN the writer public shapes

**Files:**

- Create: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/OutboxDeliveryWriterShapeTest.java`
- Create: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxDeliveryWriter.java`
- Create: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java`

- [ ] Reflectively require the one-method writer port, exact `appendAll(List<OutboxDelivery>)` signature and JPA implementation constructor taking `OutboxEventRepository`. Run before production types exist; expected RED is a missing-type assertion, not compilation failure.
- [ ] Add the smallest compilable port and writer shell. `appendAll` deliberately throws `UnsupportedOperationException`; do not implement guards or mapping.
- [ ] Re-run the shape test GREEN.

### Task 5: RED/GREEN transaction and empty-input guards

**Files:**

- Create: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java`

- [ ] Add the empty-input no-op test first. Expected RED: writer shell throws; implement only empty/null-list no-op and rerun GREEN.
- [ ] Add the non-empty/outside-transaction test. Expected RED: shell still throws the wrong exception contract; implement `TransactionSynchronizationManager.isActualTransactionActive()` guard before mapping/repository access and rerun GREEN.
- [ ] Assert the transaction guard causes zero repository interaction.

### Task 6: RED/GREEN exact entity mapping and failure propagation

**Files:**

- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java`

- [ ] Under an active test transaction, add the one-valid-delivery mapping assertion and a separate repository-sentinel-failure propagation assertion. Expected RED: both reach the writer behavior shell instead of saving/propagating the sentinel.
- [ ] Implement only one-delivery mapping plus one `saveAll` call; assert exact eventId, `eventClass`, payload JSON, raisedAt, DOMAIN event kind, channel, target, topic, stream ID, type/version, origin, `sequenceNo=0`, INIT state, retry defaults and null processing fields. Require the repository's original sentinel failure to escape unchanged.
- [ ] Add a distinct-event batch test before generalizing the mapper. Expected RED if only one delivery is handled; implement full batch mapping and rerun GREEN.
- [ ] Add invalid/null delivery tests before implementing validation; require failure before repository I/O.

### Task 7: RED/GREEN the V061 duplicate-event preflight

**Files:**

- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java`

- [ ] Pass the planner's LOCAL_FIRST two snapshots while a transaction is active. Expected RED: the current writer attempts `saveAll`.
- [ ] Add an in-memory duplicate-event preflight before entity construction/repository I/O and rerun GREEN.
- [ ] Add a mixed batch with a non-adjacent duplicate to ensure the guard is set-based rather than adjacent-only.
- [ ] Re-run the focused writer suite plus `OutboxSnapshotContractTest`, `JpaOutboxEventMapperTest`, and `JpaOutboxEventServiceTest`:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-outbox/orion-outbox-jpa -am \
    -Dtest=OutboxDeliveryWriterShapeTest,JpaOutboxDeliveryWriterTest,OutboxSnapshotContractTest,JpaOutboxEventMapperTest,JpaOutboxEventServiceTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

### Task 8: Prove true transactional commit/rollback

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryWriterTransactionIT.java`

- [ ] Use the shared Testcontainers MySQL fixture, production `OutboxEventRepository`, a directly constructed writer and real Spring `TransactionTemplate`.
- [ ] Commit a batch of distinct event IDs and assert every snapshot column and payload is persisted.
- [ ] Mark a transaction rollback-only after append and assert no rows remain.
- [ ] Make a repository constraint failure in the caller transaction and assert the complete batch rolls back.
- [ ] Assert outside-transaction append fails and leaves the table unchanged.
- [ ] Assert a LOCAL_FIRST duplicate plan fails before Hibernate emits an insert; verify row count stays zero.
- [ ] Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=OutboxDeliveryWriterTransactionIT \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected GREEN; transaction guard, mapping and duplicate behavior already had assertion-level REDs in Tasks 5–7.
- [ ] Commit with exact paths:

  ```bash
  git add orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxDeliveryWriter.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java \
    orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/OutboxDeliveryWriterShapeTest.java \
    orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java \
    orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryWriterTransactionIT.java
  git commit -m "feat(2.3-U3): add transactional outbox delivery writer"
  ```

---

## Chunk 3: Redis Snapshot Publisher

### Task 9: Capture Redis snapshot-only behavior as RED

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherTest.java`

- [ ] Construct the existing `RedisEventBus` with mocked `RedisStreamService`, properties, a recording codec and a resolver provider that throws if touched.
- [ ] Add only the interface/type test. Run it before modifying production; expected RED is “not an `EventBusImplementation`”.
- [ ] Change only the class declaration, add exact `type()`, and add a neutral overload that deliberately throws `UnsupportedOperationException`; rerun the shape test GREEN.
- [ ] Add separate tests for valid snapshot key/body, annotation/resolver disagreement, target mismatch zero-I/O, LOCAL rejection and invalid fields. Run every new test method against the throwing shell and record its assertion-level RED before implementing the body.
- [ ] Re-run the focused command and retain the RED output before Task 10:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=RedisNeutralPublisherTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

### Task 10: Implement Redis's parallel neutral SPI

**Files:**

- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java`

- [ ] Replace only the throwing neutral overload with synchronous `publish(OutboxDelivery)` using `PublishedEventEnvelope.from`.
- [ ] Build only the physical stream prefix from properties; do not use the legacy resolver provider in the new overload.
- [ ] Leave the old constructor signatures and `publish(IntegrationEventData<?>)` implementation unchanged except imports/Javadoc needed for the second interface.
- [ ] Re-run Task 9 plus `PublishedTopicPublishIT` and Redis topic-resolver standalone/starter/stub tests. Expected GREEN.
- [ ] Commit:

  ```bash
  git add orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java \
    orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherTest.java
  git commit -m "feat(2.3-U3): add neutral Redis snapshot publisher"
  ```

---

## Chunk 4: Kafka Snapshot Publisher

### Task 11: Capture synchronous Kafka snapshot behavior as RED

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaNeutralPublisherTest.java`

- [ ] Construct `KafkaEventBus` with a mocked `KafkaTemplate`, properties, recording codec and fail-on-use resolver provider.
- [ ] Add only the interface/type test. Run it before modifying production; expected RED is “not an `EventBusImplementation`”.
- [ ] Change only the class declaration, add exact `type()`, and add a neutral overload that deliberately throws `UnsupportedOperationException`; rerun the shape test GREEN.
- [ ] Add separate tests for record fidelity, incomplete-future blocking, exceptional ack, interrupted wait, mismatch zero-I/O, LOCAL rejection and invalid fields. Run every method against the throwing shell and retain its assertion-level RED.
- [ ] Run the focused test and record all REDs before Task 12:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=KafkaNeutralPublisherTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

### Task 12: Implement Kafka's parallel neutral SPI

**Files:**

- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaEventBus.java`

- [ ] Replace only the throwing neutral overload: build a `ProducerRecord` from snapshot topic/key and canonical envelope, call `KafkaTemplate.send`, then wait for broker ack before returning.
- [ ] Preserve the interrupt flag when interrupted and throw a failure; never report success without ack.
- [ ] Do not add new type/version derivation or headers to the neutral path; the canonical envelope is the new-path source of truth.
- [ ] Leave the legacy future-returning overload and its resolver/header behavior unchanged.
- [ ] Re-run Task 11 plus `KafkaEventBusPublishTest`. Expected GREEN.
- [ ] Commit:

  ```bash
  git add orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaEventBus.java \
    orion-integration-test/src/test/java/com/orion/it/kafka/KafkaNeutralPublisherTest.java
  git commit -m "feat(2.3-U3): add neutral Kafka snapshot publisher"
  ```

---

## Chunk 5: Cross-Adapter Fidelity and Route Isolation

### Task 13: Add canonical wire parity and production zero-route guards

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/event/NeutralWireEnvelopeParityTest.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/NeutralSendingRouteIsolationTest.java`

- [ ] Encode the same envelope through the Redis and Kafka Gson codecs; compare parsed JSON trees and assert every non-null canonical root field plus typed payload value.
- [ ] Assert `EventJsonCodec` still has only serializer-neutral signatures and event-core has no Gson dependency/import.
- [ ] Import production classes and prove the existing `EventBus`, `SimpleEventBusManager`, batch processor, committed publisher, listener and compensation executor do not depend on or call `DefaultDeliveryPlanner`, `OutboxDeliveryWriter`, `EventBusImplementation`, or `PublishedEventEnvelope`.
- [ ] Prove the only U3 production users of `EventBusImplementation`/envelope are the two broker adapters and the capability's own declaration/factory code.
- [ ] Keep `DeliveryPlannerSkeletonContractTest` aligned: default implementation exists, but no active production route calls `plan`.

### Task 14: Verify true Redis and Kafka broker fidelity

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherFidelityIT.java`
- Create: `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaNeutralPublisherFidelityIT.java`

- [ ] Redis IT: start the shared Redis container, obtain the production `RedisEventBus` bean as `EventBusImplementation`, publish a pure `DomainEvent` snapshot, read the raw stream record, and assert physical key plus canonical envelope fields.
- [ ] Kafka IT: keep it in the Kafka-only starter test module to respect the dual-broker startup guard; reuse the `StarterKafkaBootIT` inline `KafkaContainer + ApplicationContextRunner` pattern, obtain the production adapter, publish, consume the raw record and assert topic/key/body plus ack-complete return.
- [ ] Use unique topics/consumer groups and bounded polling; do not sleep for broker readiness.
- [ ] Re-run existing Redis/Kafka fidelity suites to prove the legacy 2.2 route still publishes, consumes, retries and acknowledges its original format.
- [ ] Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test,orion-spring-boot-starter-kafka -am \
    -Dskip.testcontainers=false \
    -Dtest=OutboxDeliveryWriterTransactionIT,NeutralWireEnvelopeParityTest,NeutralSendingRouteIsolationTest,RedisNeutralPublisherFidelityIT,KafkaNeutralPublisherFidelityIT,RedisStreamFidelityIT,KafkaEventBusFidelityIT \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

- [ ] Commit:

  ```bash
  git add orion-integration-test/src/test/java/com/orion/it/event/NeutralWireEnvelopeParityTest.java \
    orion-integration-test/src/test/java/com/orion/it/arch/NeutralSendingRouteIsolationTest.java \
    orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherFidelityIT.java \
    orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaNeutralPublisherFidelityIT.java
  git commit -m "test(2.3-U3): verify neutral publisher fidelity and route isolation"
  ```

---

## Chunk 6: Regression, Review and Acceptance

### Task 15: Run module and architecture regression

- [ ] Preserve the per-slice RED/GREEN logs from Tasks 1–14; those commands are evidence and are not replaced by the final count run.
- [ ] Start the final measurement from one clean report set. Run `clean` exactly once before either final gate; do not run `clean` again between the true-container gate and module verify, because that would delete the Kafka IT XML:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-event-core,orion-outbox-core,orion-outbox/orion-outbox-jpa,orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test,orion-spring-boot-starter-kafka -am clean
  ```

- [ ] From that clean state, run Task 14's true MySQL/Redis/Kafka command first, then run module boundaries and existing publisher regressions without `clean`:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test,orion-spring-boot-starter-kafka -am \
    -Dskip.testcontainers=false \
    -Dtest=OutboxDeliveryWriterTransactionIT,NeutralWireEnvelopeParityTest,NeutralSendingRouteIsolationTest,RedisNeutralPublisherFidelityIT,KafkaNeutralPublisherFidelityIT,RedisStreamFidelityIT,KafkaEventBusFidelityIT \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

- [ ] Without cleaning the reports produced above, run the selected reactor verify:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-event-core,orion-outbox-core,orion-outbox/orion-outbox-jpa,orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test,orion-spring-boot-starter-kafka -am verify
  ```

- [ ] Count Surefire/Failsafe XML only after both commands finish. The report set now contains the explicit Kafka/Redis/MySQL IT plus the subsequent reactor verify; record suites/tests/failures/errors/skipped and do not estimate from console output.
- [ ] Run `mvn dependency:tree`/enforcer evidence sufficient to prove event-core remains Gson/Spring/JPA/broker-free.
- [ ] Use `rg` plus the route-isolation test to prove no U3 production call site exists outside the two adapters and writer implementation.
- [ ] Confirm no migration beyond V061, no state-key signature change, no new `@Deprecated`, and no changes to the Integration consumer path.

### Task 16: Double-axis review and acceptance closure

**Files:**

- Create: `document/project-refactor-plan/acceptance/2x-u3-neutral-sending-capability.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`

- [ ] Review Standards axis: API depth, validation centralization, synchronous failure semantics, transaction boundaries, no dependency leaks, test determinism and absence of unrelated edits.
- [ ] Review Spec axis against ADR-0008 plus the approved U3 supplement. Any P0/P1 must be fixed and re-reviewed; unresolved P2 must be explicitly recorded.
- [ ] Write acceptance with exact RED/GREEN commands and results, true MySQL/Redis/Kafka evidence, Kafka ack failure proof, target mismatch zero-I/O proof, legacy behavior proof and route-isolation call-site inventory.
- [ ] Mark U3 accepted and U4 next only after every gate passes; do not claim U2 activation or distributed DomainEvent end-to-end consumption.
- [ ] Run `git diff --check`, inspect staged files, and preserve all pre-existing unrelated workspace changes.
- [ ] Commit without a co-author trailer:

  ```bash
  git add document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md \
    document/project-refactor-plan/acceptance/2x-u3-neutral-sending-capability.md \
    document/project-refactor-plan/acceptance/README.md
  git commit -m "docs(2.3-U3): accept neutral sending capability"
  ```

## Final Non-Goals Check

- No active `EventBus.publish(E)` and no aggregate/planner connection.
- No committed-event/listener/compensation unification.
- No V062, `(event_id, channel)` state machine or LOCAL_FIRST persistence/activation.
- No U4 consumer/receipt/typed-dispatch work and no U5 Integration retirement.
- No `JsonElement` or Gson dependency in event-core; no opportunistic #10/#12 cleanup.
- No dynamic target fallback, multi-broker routing or broker-switch reconciliation.
- No new production route flag, shim, `@Deprecated`, or temporary dual-dispatch path.
