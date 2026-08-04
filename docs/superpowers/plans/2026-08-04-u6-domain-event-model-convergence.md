# U6 Domain Event Model Convergence Implementation Plan

> **For agentic workers:** REQUIRED: Use the repository's TDD workflow to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove the obsolete generic `Event` and `DomainEventData` layers so the runtime event model has one payload type, `DomainEvent`, and one transitional data envelope, `EventData<T extends DomainEvent>`.

**Architecture:** `DomainEvent` becomes the sole event contract and declares `getId()`/`getRaisedAt()` directly. `EventData` becomes domain-event-only and owns `getArId()`; all dispatch, projection, Outbox, receipt, and persistence APIs migrate to that bound. The existing aggregate-batch type currently named `com.orion.core.event.domain.DomainEventEnvelope` is renamed to `DomainEventBatch` to leave `DomainEventEnvelope` available for the following U6 envelope convergence slice. `EventData` remains temporarily as the compatibility name in this slice; no `LOCAL_FIRST` activation or U5 compatibility deletion is included. To keep every implementation checkpoint buildable, `Event` and `DomainEventData` remain source-compatible bridges until the final cleanup task, after all consumers have migrated.

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Spring Boot auto-configuration, JPA, MySQL Testcontainers.

---

## Scope and guardrails

- Base branch: `main` at the merged U5 commit.
- Implementation branch: `refactor/2x-u6-domain-event-model-convergence`.
- Preserve `U5IntegrationRetirementGuardTest`, `EventBusRetirementGuardTest`, and the U5/U6 deprecated compatibility manifest; these guards must remain green and no retired Integration type may be reintroduced.
- Do not implement in this slice: `LOCAL_FIRST` gate removal, `origin_consumer_id` activation, shared local/broker receipt behavior, broker-only handler startup validation, or the final `EventData` → `DomainEventEnvelope` rename. U5's completed EventBus active-path retirement is not revisited; this slice also does not delete compatibility declarations still assigned to U6.
- Every suggested commit checkpoint must compile. A convergence guard may remain RED while the compatibility bridges are intentionally present, but no checkpoint may introduce compile failures in unmigrated consumers.
- Do not change database schema or Flyway migrations.

## File map

### Public event contracts

- Modify `orion-api/src/main/java/com/orion/api/event/DomainEvent.java`: declare `getId()` and `getRaisedAt()` directly; retain `Event` as a temporary supertype until the final cleanup task.
- Delete `orion-api/src/main/java/com/orion/api/event/Event.java` in the final cleanup task, after all production and test references are migrated.
- Modify `orion-api/src/main/java/com/orion/api/event/data/EventData.java`: bind `T` to `DomainEvent` and add `getArId()`.
- Retain `orion-api/src/main/java/com/orion/api/event/data/DomainEventData.java` as a source-compatible bridge until the final cleanup task; delete it only after all references are migrated.
- Modify `orion-event-core/src/main/java/com/orion/event/core/delivery/DomainEventDataSnapshot.java`: implement `EventData<T>` directly and preserve its existing `arId` value.
- Modify `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventEnvelope.java`: implement the new `getArId()` contract by returning its canonical `partitionKey`.

### Dispatch and processing contracts

- Modify `orion-core/src/main/java/com/orion/core/event/EventStore.java`.
- Modify `orion-core/src/main/java/com/orion/core/event/AbstractEventStore.java`.
- Modify `orion-core/src/main/java/com/orion/core/event/process/AsyncEventProcessingStrategy.java` and `DirectEventProcessingStrategy.java`; remove the `DomainEventData` type check and use `EventData.getArId()` for shard selection.
- Modify `orion-event-core/src/main/java/com/orion/event/core/EventProcessingStrategy.java`.
- Modify `orion-event-core/src/main/java/com/orion/event/core/domain/EventDispatcher.java`, `EventExchange.java`, and `EventHandlerInvoker.java`.
- Modify `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/InMemoryEventBus.java`.

### Aggregate event batch naming

- Rename `orion-core/src/main/java/com/orion/core/event/domain/DomainEventEnvelope.java` to `DomainEventBatch.java`; this type remains the aggregate collector's multi-event batch and is not the future single-event runtime envelope.
- Modify `orion-core/src/main/java/com/orion/core/event/domain/DomainEventBatchPublisher.java`.
- Modify `orion-spring/src/main/java/com/orion/spring/event/DefaultDomainEventCollector.java`.
- Modify `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java` and its test.
- Modify `orion-spring/src/main/java/com/orion/spring/event/projection/InTransactionProjectionDispatcher.java` and its test.
- Modify `orion-integration-test/src/test/java/com/orion/it/event/NeutralWireEnvelopeParityTest.java` only where the old batch type is referenced; keep wire-envelope terminology unchanged.

### Projection SPI

- Modify `orion-projection-core/src/main/java/com/orion/projection/Projection.java`.
- Modify `orion-projection-core/src/main/java/com/orion/projection/ProjectionRegistrar.java` and `LocalProjectionRegistrar.java`.
- Modify `orion-spring/src/main/java/com/orion/spring/event/domain/DomainProjectionRegistrar.java`.
- Modify `orion-spring/src/main/java/com/orion/spring/event/projection/InTransactionProjectionDispatcher.java` and `AsyncProjectionRegistrar.java`.
- Update projection shape and registration tests under `orion-projection-core/src/test/` and `orion-spring/src/test/`.

### Persistence and Outbox

- Delete `orion-core/src/main/java/com/orion/core/event/data/GenericDomainEventData.java`; this class has no production consumer beyond historical documentation.
- Modify `orion-jpa/src/main/java/com/orion/jpa/GenericDomainEventData.java` to be the sole `GenericDomainEventData` implementation, retain both `fromEvent` and registry-aware `fromRecord`, and implement `EventData<T>`.
- Modify `orion-jpa/src/main/java/com/orion/jpa/entity/DomainEventRecord.java`, `ReceivedEvent.java`, `JpaReceivedEventRepository.java`, and `JpaDomainEventStore.java`.
- Modify `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`, `factory/JpaOutboxEventFactory.java`, `service/JpaOutboxEventMapper.java`, and `event/process/DomainEventBatchProcessor.java`.
- Modify `orion-event-core/src/main/java/com/orion/event/core/delivery/DurableEventPublisher.java`, `DeliveryPlanner.java`, `DefaultDeliveryPlanner.java`, and `OutboxDelivery.java`.
- Modify `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`.
- Update the `GenericDomainEventData` reference in `orion-core/src/main/java/com/orion/core/event/domain/TransactionCommittedEventPublisher.java` Javadoc.

### Verification and acceptance

- Create `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java` for the new type-boundary invariants.
- Update `orion-event-core/src/test/java/com/orion/event/core/receive/ReceivedEventRepositoryShapeTest.java` and `NeutralReceiveContractShapeTest.java`.
- Update model/fixture tests in `orion-core`, `orion-event-core`, `orion-event-bus-inmemory`, `orion-jpa`, `orion-outbox/orion-outbox-jpa`, `orion-spring`, `orion-spring-boot-starter-core`, and `orion-integration-test` to implement `EventData.getArId()` and remove `DomainEventData` implementations.
- Update `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`, the U6 acceptance record, and `document/project-refactor-plan/acceptance/README.md` only after implementation and verification are complete.

## Chunk 1: Lock the type boundary

### Task 1: Add the failing convergence guard

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/arch/U5IntegrationRetirementGuardTest.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusRetirementGuardTest.java`

- [x] Write assertions that `com.orion.api.event.Event` is not loadable, `DomainEvent` directly declares `getId()` and `getRaisedAt()`, `EventData` is bounded by `DomainEvent`, `EventData` declares `getArId()`, `DomainEventData` is not loadable, and all three projection registration contracts use `DomainEvent` as their generic upper bound.
- [x] Run `mvn -pl orion-integration-test -am -Dtest=DomainEventModelConvergenceGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`.
- [x] Record the expected RED failures: the old `Event` and `DomainEventData` types are still loadable, `DomainEvent` still inherits the old methods, and `EventData` has no `getArId()`.

### Task 2: Stage the direct DomainEvent contract

**Files:**
- Modify: `orion-api/src/main/java/com/orion/api/event/DomainEvent.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`

- [x] Declare `String getId()` and `Instant getRaisedAt()` on `DomainEvent` and update its Javadoc to describe the sole runtime event contract.
- [x] Temporarily retain `DomainEvent extends Event` so the direct declarations can land in a compile-green checkpoint while Projection and other consumers still reference `Event`.
- [x] Leave both `Event.java` and `DomainEventData.java` physically present; do not add `@Deprecated` markers solely to bridge this staged migration.
- [x] Run `mvn -pl orion-api -am -DskipTests package` and confirm the checkpoint compiles. The convergence guard is expected to remain RED only for the intentional presence of the compatibility bridges; it must not fail to compile.

### Task 3: Migrate the canonical data implementations

**Files:**
- Modify: `orion-api/src/main/java/com/orion/api/event/data/EventData.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DomainEventDataSnapshot.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventEnvelope.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/process/AsyncEventProcessingStrategy.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/process/DirectEventProcessingStrategy.java`

- [x] Make `DomainEventDataSnapshot` implement `EventData<T>` directly and keep `getArId()` backed by its immutable snapshot field.
- [x] Change `EventData<T extends Event>` to `EventData<T extends DomainEvent>` and add abstract `String getArId()` as the aggregate/shard identity.
- [x] Implement `ReceivedEventEnvelope.getArId()` as `partitionKey`; retain the canonical constructor's non-blank partition-key validation.
- [x] Remove `DomainEventData` branching from async sharding and use `EventData.getArId()`; preserve the existing event-id fallback only if the current null/blank behavior explicitly requires it, and add a test for that decision.
- [x] Update every production and test implementation that directly implements `EventData` in the same migration checkpoint; an abstract `getArId()` must not be introduced ahead of its implementers.
- [x] Run the focused `orion-event-core` and `orion-core` tests and verify the new contract assertions pass; absence assertions for the two compatibility source files remain intentionally pending until Task 10.

### Task 4: Disambiguate aggregate batches from the future event envelope

**Files:**
- Rename: `orion-core/src/main/java/com/orion/core/event/domain/DomainEventEnvelope.java` → `orion-core/src/main/java/com/orion/core/event/domain/DomainEventBatch.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/domain/DomainEventBatchPublisher.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultDomainEventCollector.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/projection/InTransactionProjectionDispatcher.java`
- Test: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessorTest.java`
- Test: `orion-spring/src/test/java/com/orion/spring/event/projection/InTransactionProjectionDispatcherTest.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/event/NeutralWireEnvelopeParityTest.java` only if it imports the aggregate batch type

- [x] Rename the aggregate collector record and every production/test import without changing its fields or batching semantics.
- [x] Keep `DomainEventBatch` as the input to `DomainEventBatchPublisher`; do not add transport metadata or receipt fields to this aggregate-level type.
- [x] Run `mvn -pl orion-outbox/orion-outbox-jpa,orion-spring -am -Dtest=DomainEventBatchProcessorTest,InTransactionProjectionDispatcherTest -Dsurefire.failIfNoSpecifiedTests=false test`.

## Chunk 2: Migrate runtime contracts

### Task 5: Migrate dispatch, filtering, and Outbox contracts

**Files:**
- Modify: `orion-core/src/main/java/com/orion/core/event/EventStore.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/AbstractEventStore.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/EventProcessingStrategy.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/EventDispatcher.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/EventExchange.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java`
- Modify: `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/InMemoryEventBus.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DurableEventPublisher.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DeliveryPlanner.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/OutboxDelivery.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`

- [x] Replace the `DomainEventData` types in the listed dispatch, filtering, and delivery contracts with `EventData`, preserving the existing `T extends DomainEvent` bound.
- [x] Keep `EventData` as the temporary public envelope name in this slice; do not introduce a second parallel `DomainEventEnvelope` implementation here.
- [x] Do not list or modify the inactive `orion-outbox-core/.../port/OutboxEventFactory.java` copy; the active `orion-core/.../outbox/OutboxEventFactory.java` has no semantic change required for this convergence.
- [x] Preserve all U2/U5 behavior: delivery planning, target mismatch parking, transaction requirements, and the `LOCAL_FIRST` rejection gate.
- [x] Run `mvn -pl orion-event-core,orion-core,orion-event-bus-inmemory,orion-outbox-core -am test` and use compilation failures only to locate remaining stale type references.

### Task 6: Migrate Projection bounds to DomainEvent

**Files:**
- Modify: `orion-projection-core/src/main/java/com/orion/projection/Projection.java`
- Modify: `orion-projection-core/src/main/java/com/orion/projection/ProjectionRegistrar.java`
- Modify: `orion-projection-core/src/main/java/com/orion/projection/LocalProjectionRegistrar.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/domain/DomainProjectionRegistrar.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/projection/InTransactionProjectionDispatcher.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/projection/AsyncProjectionRegistrar.java`
- Test: `orion-projection-core/src/test/java/com/orion/projection/ProjectionReceiveShapeTest.java`
- Test: `orion-spring/src/test/java/com/orion/spring/event/projection/AsyncProjectionRegistrarNeutralTest.java`

- [x] Change every Projection SPI and Spring binding generic upper bound from `Event` to `DomainEvent`.
- [x] Remove historical Javadoc links to `IntegrationEvent` and state that projections consume the sole `DomainEvent` contract.
- [x] Preserve the existing `ProjectionDispatchPhase`, `LOCAL`/`DISTRIBUTED` routing, and async checkpoint behavior.
- [x] Run `mvn -pl orion-projection-core,orion-spring -am -Dtest=ProjectionReceiveShapeTest,ProjectionReceivedEventHandlerTest,AsyncProjectionRegistrarNeutralTest -Dsurefire.failIfNoSpecifiedTests=false test`.

## Chunk 3: Consolidate persistence and fixtures

### Task 7: Merge GenericDomainEventData implementations

**Files:**
- Delete: `orion-core/src/main/java/com/orion/core/event/data/GenericDomainEventData.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/GenericDomainEventData.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/store/JpaDomainEventStore.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/entity/DomainEventRecord.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/domain/TransactionCommittedEventPublisher.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/event/UpgradeOnReadIT.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/event/EventStoreUpgradeOnReadIT.java`

- [x] Keep `com.orion.jpa.GenericDomainEventData` as the single implementation because `fromRecord(record, registry)` depends on JPA persistence and `EventTypeRegistry` decoding.
- [x] Change the retained class to implement `EventData<T>`, keep `fromEvent` and both `fromRecord` overloads, and ensure `getArId()` continues to return the payload aggregate id.
- [x] Delete the core duplicate and update only stale documentation/import references; do not move JPA decoding into `orion-core`.
- [x] Run `mvn -pl orion-jpa -am -Dtest=JpaReceivedEventRepositoryTest -Dsurefire.failIfNoSpecifiedTests=false test` plus the two upgrade-on-read ITs.

### Task 8: Migrate JPA/Outbox adapters and receipt fixtures

**Files:**
- Modify: `orion-jpa/src/main/java/com/orion/jpa/entity/ReceivedEvent.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/repository/JpaReceivedEventRepository.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/factory/JpaOutboxEventFactory.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventMapper.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventRepository.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Test: `orion-jpa/src/test/java/com/orion/jpa/repository/JpaReceivedEventRepositoryTest.java`
- Test: `orion-event-core/src/test/java/com/orion/event/core/receive/ReceivedEventRepositoryShapeTest.java`
- Test: `orion-spring/src/test/java/com/orion/spring/event/receive/ReceivedEventHandlerInvokerTest.java`

- [x] Replace all `DomainEventData` parameters, return types, anonymous fixtures, and mapper locals with `EventData`.
- [x] Add `getArId()` to each test `EventData` implementation; use the event aggregate id or the persisted partition key according to the existing fixture semantics.
- [x] Keep receipt repository identity and transaction behavior unchanged; this task is a type migration, not the U6 shared-local-receipt implementation.
- [x] Run focused JPA, Outbox, receipt, and invoker tests and confirm no Integration FQN reappears.

### Task 9: Update remaining test and support fixtures

**Files:**
- Modify: `orion-event-bus-inmemory/src/test/java/com/orion/eventbus/inmemory/InMemoryEventBusTest.java`
- Modify: `orion-spring-boot-starter-core/src/test/java/com/orion/starter/autoconfigure/StarterCoreAutoConfigurationTest.java`
- Modify: `orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeDurableEventPublisher.java`
- Modify: `orion-test-support-core/src/test/java/com/orion/test/eventbus/FakeDurableEventPublisherTest.java`
- Modify: affected `orion-integration-test/src/test/java/com/orion/it/**` fixtures identified by `rg -n 'DomainEventData|implements EventData' --glob '*.java'`.

- [x] Convert anonymous `DomainEventData` fixtures to `EventData` and implement `getArId()` explicitly.
- [x] Remove imports and assertions that treat `Event` as a usable non-domain payload type.
- [x] Keep the U5 retired-file/type manifests unchanged and add no new compatibility alias for `Event` or `DomainEventData`.
- [x] Run `rg -n 'DomainEventData|com\.orion\.api\.event\.Event|extends Event' --glob '*.java' --glob '!target/**'`; at this point only the two intentionally retained API bridges and their planned migration references may remain.

### Task 10: Remove the compatibility bridges after migration

**Files:**
- Modify: `orion-api/src/main/java/com/orion/api/event/DomainEvent.java`
- Delete: `orion-api/src/main/java/com/orion/api/event/Event.java`
- Delete: `orion-api/src/main/java/com/orion/api/event/data/DomainEventData.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`

- [x] Confirm Tasks 3-9 have migrated every production, test, Javadoc, and manifest reference that is in scope for this slice.
- [x] Remove `extends Event` from `DomainEvent`; keep its direct `getId()` and `getRaisedAt()` declarations.
- [x] Delete `Event.java` and `DomainEventData.java` together only after the preceding search is clean. This is the first checkpoint where the guard may require both types to be absent.
- [x] Run the convergence guard and the affected module test suites; any compile failure here indicates an unmigrated consumer and blocks deletion rather than being waived.

## Chunk 4: Verification and handoff

### Task 11: Prove the migration and preserve U5/U2 behavior

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/arch/U5IntegrationRetirementGuardTest.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusRetirementGuardTest.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`

- [x] Run the focused event-model, projection, receipt, JPA, Outbox, and U5 guard suites.
- [x] Run the authoritative cross-module verification with the project JDK 21, without reusing another project's Maven repository: `env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin mvn -q clean install`; require a zero exit code.
- [x] Run `git diff --check` and resolve newly introduced whitespace errors; do not rewrite unrelated historical trailing whitespace.
- [x] Verify `LOCAL_FIRST` remains rejected by both the validator and `DefaultDurableEventPublisher`.
- [x] Verify the U5 retired source/type manifests and the temporary deprecated compatibility manifest remain unchanged and green.

### Task 12: Record acceptance and update the roadmap

**Files:**
- Create: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-domain-event-model-convergence.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`

- [x] Record this as U6-S1, explicitly stating that `EventData` remains a transitional name and `DomainEventEnvelope` finalization is a subsequent slice.
- [x] Include the exact RED/GREEN commands, test counts, guard results, and the decision to retain the JPA `GenericDomainEventData` implementation.
- [x] Record why `EventData.getArId()` is abstract rather than a default payload delegation: snapshot data must preserve its frozen `arId` even when payload metadata differs. Record that `ReceivedEventEnvelope.getArId()` returns its frozen `partitionKey`, matching the sender-side partition-key semantics.
- [x] Register any unrelated existing failures as cross-task residue; do not mark this slice accepted if a new type-boundary or U5 guard fails.
- [x] Commit code and acceptance separately using Chinese conventional commit messages after the plan is approved and implementation is complete.

## Suggested commit checkpoints

1. `test(2.3-U6): add DomainEvent model convergence guard`
2. `refactor(api): declare direct DomainEvent contract`
3. `refactor(event): converge EventData and migrate consumers`
4. `refactor(jpa): merge GenericDomainEventData implementation`
5. `refactor(outbox): migrate adapters to domain-only EventData`
6. `test(2.3-U6): update fixtures and preserve U5 guards`
7. `refactor(api): remove Event compatibility contracts`
8. `docs(2.3-U6): record domain event model convergence acceptance`

## Explicit follow-up slices

- U6-S2: introduce the canonical `DomainEventEnvelope` name and migrate `EventData` callers behind adapters.
- U6-S3: shared local/broker receipt invoker and same-consumer dual-leg idempotency.
- U6-S4: enable `origin_consumer_id`, validate consumer registration/repository at startup, and remove the U5/U6 compatibility surface.
- U7: final zero-`Deprecated`/zero-legacy manifest, adapter fidelity, performance, and frozen API gates.
