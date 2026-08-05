# U6 DomainEventEnvelope Convergence Implementation Plan

> **For agentic workers:** REQUIRED: Follow the repository's TDD workflow. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the transitional `EventData<T extends DomainEvent>` API with the canonical `DomainEventEnvelope<T extends DomainEvent>` contract across the Orion reactor.

**Architecture:** Add the pure API contract `com.orion.api.event.data.DomainEventEnvelope`, migrate every production/test signature and implementation to it, then physically delete `EventData`. Keep `ReceivedEventEnvelope`, `PublishedEventEnvelope`, `DomainEventDataSnapshot`, and `GenericDomainEventData` class names and behavior unchanged; only their contract references move. This slice is a source/API convergence only and does not activate `LOCAL_FIRST` or shared receipts.

**命名语义（U6-S2 评审补强）：** 本切片是**命名收敛**而非结构收敛。`DomainEventEnvelope` 定义为「事件 payload + 路由上下文（`arId`）的运行时数据容器」；传输元数据（`eventType`/`schemaVersion`/`topic`/`partitionKey`/`originConsumerId`）仍由 `ReceivedEventEnvelope` 与 `PublishedEventEnvelope` 这两个更具体的 transport envelope 承载。改名后 `DomainEventEnvelope` 本身不新增任何 wire 字段，调用方不得期待在其上读取 `.eventType()`/`.topic()`。

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Spring Boot, JPA, MySQL/Redis/Kafka Testcontainers.

**Design:** [`../specs/2026-08-06-u6-domain-event-envelope-convergence-design.md`](../specs/2026-08-06-u6-domain-event-envelope-convergence-design.md)

**Workflow:** `orion-refactor-workflow` → `brainstorming` approved → `writing-plans` → TDD RED/GREEN → acceptance.

---

## Scope and guardrails

- Base: `cdf6663 docs(2.3-U6): 固化 DomainEventEnvelope 收敛设计` on `refactor/2x-u6-domain-event-model-convergence`.
- Create `orion-api/src/main/java/com/orion/api/event/data/DomainEventEnvelope.java` with the four existing `EventData` methods and `T extends DomainEvent`.
- Delete `orion-api/src/main/java/com/orion/api/event/data/EventData.java` only after all consumers and tests are migrated.
- Keep `DomainEventDataSnapshot`, `GenericDomainEventData`, `ReceivedEventEnvelope`, and `PublishedEventEnvelope` names and runtime behavior unchanged; only their `implements` contract switches to `DomainEventEnvelope`.
- `DomainEventDataSnapshot` 与 `GenericDomainEventData` **类名本次保留不改**，仅切换 `implements` 契约；其重命名（建议 `DomainEventDataSnapshot → DomainEventSnapshot`、`GenericDomainEventData → GsonDomainEventEnvelope`）登记为独立的后续小切片 U6-S2b，避免本次范围过大。
- `PublishedEventEnvelope` 是有意**不** implements `DomainEventEnvelope` 的独立 wire record（wire 消息不含 `arId`，无法满足抽象 `getArId()`）；其与 `ReceivedEventEnvelope` 重叠字段（`eventType`/`schemaVersion`/`topic`/`partitionKey`/`originConsumerId`）的基类抽取登记为后续切片，本切片不宣称完成结构收敛。
- Do not modify database schema/Flyway, Outbox state transitions, `OutboxFindNextRetry`, broker wire fields, EventBus/U5 retirement behavior, `LOCAL_FIRST` gate, `origin_consumer_id`, receipt transactions, or broker-only handler startup rules.
- Preserve `getArId()` as an abstract wrapper method. Snapshot wrappers continue using frozen `arId`/partition key values; no default delegation to payload.
- Every module checkpoint must compile. The old `EventData` file remains temporarily so unmigrated consumers do not create a red commit.

## File map

| Responsibility | Files |
| --- | --- |
| API contract | `orion-api/src/main/java/com/orion/api/event/data/DomainEventEnvelope.java`, `EventData.java` |
| Convergence guard | `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java` |
| Core/event processing | `orion-core/src/main/java/com/orion/core/event/{EventStore.java,AbstractEventStore.java,domain/TransactionCommittedEventPublisher.java,process/AsyncEventProcessingStrategy.java,process/DirectEventProcessingStrategy.java,outbox/OutboxEventEntity.java,outbox/OutboxEventFactory.java}`; `orion-event-core/src/main/java/com/orion/event/core/{EventProcessingStrategy.java,delivery/DefaultDeliveryPlanner.java,delivery/DeliveryPlanner.java,delivery/DomainEventDataSnapshot.java,delivery/DurableEventPublisher.java,delivery/OutboxDelivery.java,domain/EventDispatcher.java,domain/EventExchange.java,domain/EventHandlerInvoker.java,receive/ReceivedEventEnvelope.java,receive/ReceivedEventRepository.java}` |
| In-memory and Spring bridges | `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/InMemoryEventBus.java`; `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`; `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java` |
| JPA and Outbox adapters | `orion-jpa/src/main/java/com/orion/jpa/GenericDomainEventData.java`, `entity/DomainEventRecord.java`, `entity/ReceivedEvent.java`, `repository/JpaReceivedEventRepository.java`, `store/JpaDomainEventStore.java`; `orion-outbox-core/src/main/java/com/orion/outbox/core/service/{DefaultOutboxChannelPublisher.java,OutboxEventMapper.java}`; `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/{entity/OutboxEvent.java,event/process/DomainEventBatchProcessor.java,factory/JpaOutboxEventFactory.java,service/JpaOutboxEventMapper.java}` |
| Test/support fixtures | `orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeDurableEventPublisher.java`; `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java`; affected tests under `orion-core`, `orion-event-core`, `orion-event-bus-inmemory`, `orion-jpa`, `orion-outbox/orion-outbox-jpa`, `orion-spring`, `orion-spring-boot-starter-core`, `orion-spring-boot-starter-kafka`, and `orion-test-support-core` |
| Integration fixtures/guards | `orion-integration-test/src/test/java/com/orion/it/arch/{ArchitectureRules,DeprecatedManifestRetirementGuardTest,DomainEventModelConvergenceGuardTest,JpaShimAndContractRetirementGuardTest,U4DecisionConsistencyGuardTest,U5IntegrationRetirementGuardTest}.java` plus affected event/delivery/outbox/redis tests |
| Acceptance docs | `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`, `document/project-refactor-plan/acceptance/README.md`, new `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-domain-event-envelope-convergence.md` |

## Chunk 1: Add the new contract boundary

### Task 1: Rewrite the convergence guard for the new boundary

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`
- Reference: `orion-api/src/main/java/com/orion/api/event/data/EventData.java`

- [ ] Remove the direct `EventData` import so the guard remains compilable after the old file is deleted.
- [ ] Add string-based assertions for `com.orion.api.event.data.DomainEventEnvelope`: it must load, be an interface, declare the four methods, and bind its only type variable directly to `DomainEvent`.
- [ ] Assert `com.orion.api.event.data.EventData` is still loadable at this pre-migration checkpoint so the test documents the pending retirement without requiring a compile failure.
- [ ] Keep the existing `Event`/`DomainEventData` retirement and Projection `DomainEvent` bound assertions intact; update only display text from `EventData` to `DomainEventEnvelope` where it describes the target contract.
- [ ] Run the RED command below before adding the new interface.

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected RED: assertion failure because `DomainEventEnvelope` is not loadable. It must not be a compiler, Maven, or environment error.

### Task 2: Add the pure API contract

**Files:**
- Create: `orion-api/src/main/java/com/orion/api/event/data/DomainEventEnvelope.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`

- [ ] Copy only the four public methods from `EventData` into `DomainEventEnvelope<T extends DomainEvent>`.
- [ ] Keep `DomainEventEnvelope` an **interface** (not a record): `ReceivedEventEnvelope`, `DomainEventDataSnapshot`, and `GenericDomainEventData` implement it polymorphically.
- [ ] Keep `getArId()` abstract and document that it is the wrapper's aggregate/partition identity.
- [ ] Do not delete or modify `EventData.java` yet; this checkpoint keeps unmigrated consumers buildable.
- [ ] Run the guard again and confirm the new-contract assertions pass while the old-contract retirement assertion remains the only expected failure.
- [ ] Run `mvn -q -pl orion-api -am -DskipTests package` and confirm API compilation is green.

### Task 3: Migrate event-core and core contract consumers

**Files:**
- Modify: `orion-event-core/src/main/java/com/orion/event/core/EventProcessingStrategy.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/{DefaultDeliveryPlanner.java,DeliveryPlanner.java,DomainEventDataSnapshot.java,DurableEventPublisher.java,OutboxDelivery.java}`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/{EventDispatcher.java,EventExchange.java,EventHandlerInvoker.java}`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/receive/{ReceivedEventEnvelope.java,ReceivedEventRepository.java}`
- Modify: `orion-core/src/main/java/com/orion/core/event/{EventStore.java,AbstractEventStore.java}`
- Modify: `orion-core/src/main/java/com/orion/core/event/domain/TransactionCommittedEventPublisher.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/process/{AsyncEventProcessingStrategy.java,DirectEventProcessingStrategy.java}`
- Modify: `orion-core/src/main/java/com/orion/core/outbox/{OutboxEventEntity.java,OutboxEventFactory.java}`
- Test: `orion-event-core/src/test/java/com/orion/event/core/delivery/OutboxDeliveryKeyTest.java`
- Test: `orion-event-core/src/test/java/com/orion/event/core/receive/{NeutralReceiveContractShapeTest.java,ReceivedEventRepositoryShapeTest.java}`

- [ ] Replace imports, generic arguments, method parameters, return types, Javadocs, and anonymous fixtures from `EventData` to `DomainEventEnvelope`.
- [ ] Make `DomainEventDataSnapshot` and `ReceivedEventEnvelope` implement `DomainEventEnvelope` directly; preserve frozen `arId` and `partitionKey` behavior.
- [ ] Update shape tests to reflect the new FQN and retain the exact `DomainEvent` generic bound.
- [ ] Keep the old `EventData` source file untouched as a temporary compile bridge.
- [ ] Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-event-core,orion-core -am test
```

Expected: compilation and focused event-core/core tests pass; the convergence guard still reports only the intentional old `EventData` presence.

## Chunk 2: Migrate runtime adapters and support fixtures

### Task 4: Migrate in-memory, Outbox delivery, and Spring publishing paths

**Files:**
- Modify: `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/InMemoryEventBus.java`
- Test: `orion-event-bus-inmemory/src/test/java/com/orion/eventbus/inmemory/InMemoryEventBusTest.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java`
- Test: `orion-spring/src/test/java/com/orion/spring/event/{OutboxDeliveryTransactionCommittedEventTest.java,projection/AsyncProjectionRegistrarNeutralTest.java,receive/ReceivedEventHandlerInvokerTest.java}`
- Test: `orion-spring-boot-starter-core/src/test/java/com/orion/starter/autoconfigure/StarterCoreAutoConfigurationTest.java`
- Modify: `orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeDurableEventPublisher.java`
- Test: `orion-test-support-core/src/test/java/com/orion/test/eventbus/FakeDurableEventPublisherTest.java`

- [ ] Migrate all public publisher, handler, and fake batch types to `DomainEventEnvelope`.
- [ ] Preserve publish batching, transaction checks, delivery planning, and receipt invocation order.
- [ ] Update test records/anonymous classes to implement the new contract and retain explicit `getArId()` implementations.
- [ ] Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-event-bus-inmemory,orion-spring,orion-spring-boot-starter-core,orion-test-support-core -am test
```

### Task 5: Migrate JPA, Outbox, and receipt adapters

**Files:**
- Modify: `orion-jpa/src/main/java/com/orion/jpa/GenericDomainEventData.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/entity/{DomainEventRecord.java,ReceivedEvent.java}`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/repository/JpaReceivedEventRepository.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/store/JpaDomainEventStore.java`
- Test: `orion-jpa/src/test/java/com/orion/jpa/{config/OrionJpaAutoConfigTest.java,repository/JpaReceivedEventRepositoryTest.java}`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/{DefaultOutboxChannelPublisher.java,OutboxEventMapper.java}`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/{entity/OutboxEvent.java,event/process/DomainEventBatchProcessor.java,factory/JpaOutboxEventFactory.java,service/JpaOutboxEventMapper.java}`
- Test: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/{entity/OutboxSnapshotContractTest.java,event/process/DomainEventBatchProcessorTest.java,reader/JpaOutboxDeliveryReaderTest.java,recovery/CompensationStartupRecoveryTest.java,service/JpaOutboxEventMapperTest.java,service/JpaOutboxEventServiceTest.java,writer/JpaOutboxDeliveryWriterTest.java}`
- Modify: `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java`

- [ ] Change factory, entity, mapper, repository, store, and service signatures to `DomainEventEnvelope` without changing persistence columns or state transitions.
- [ ] Keep `GenericDomainEventData.fromEvent/fromRecord` behavior and `DomainEventDataSnapshot.from(OutboxDelivery)` frozen `arId` semantics.
- [ ] Update JPA/Outbox fixture implementations and remove old `EventData` imports from comments/Javadocs in the affected files.
- [ ] Do not touch `OutboxFindNextRetry`, its JPA implementation, or retry configuration.
- [ ] Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-jpa,orion-outbox/orion-outbox-jpa,orion-outbox-core,orion-test-support-jpa -am test
```

Expected: JPA/Outbox unit tests pass; mapper and receipt tests retain existing failure/identity semantics.

### Task 6: Migrate integration and remaining test fixtures

**Files:**
- Modify: `orion-spring-boot-starter-kafka/src/test/java/com/orion/starter/kafka/KafkaNeutralPublisherFidelityIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/{ArchitectureRules,DeprecatedManifestRetirementGuardTest,DomainEventModelConvergenceGuardTest,JpaShimAndContractRetirementGuardTest,U4DecisionConsistencyGuardTest,U5IntegrationRetirementGuardTest}.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/delivery/DefaultDeliveryPlannerTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/{DefaultInvokerDispatchIT,DeliveryPlannerSkeletonContractTest,DistributedDomainEventOutboxIT,EventStoreUpgradeOnReadIT,NeutralWireEnvelopeParityTest,PublishedEventEnvelopeTest,UpgradeOnReadIT}.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/{CompensationExecutorSnapshotTest,OutboxDeliveryAfterCommitListenerIT,OutboxDeliveryWriterTransactionIT,OutboxIndexCoverageIT,OutboxLeaseRecoveryIT}.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/redis/RedisNeutralPublisherFidelityIT.java`
- Modify: `orion-event-bus-inmemory/src/test/java/com/orion/eventbus/inmemory/InMemoryEventBusTest.java` if remaining references are fixture-only.

- [ ] Replace all remaining old imports, FQNs, type literals, and fixture names while preserving existing U4/U5 guard intent.
- [ ] Keep `PublishedEventEnvelope` wire parity tests focused on its own record, not on the API contract name.
- [ ] Run the integration module compilation and selected contract tests:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest,U4DecisionConsistencyGuardTest,U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

## Chunk 3: Retire EventData and prove the final boundary

### Task 7: Delete the old API and make the convergence guard GREEN

**Files:**
- Delete: `orion-api/src/main/java/com/orion/api/event/data/EventData.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`
- Modify: every Java source listed by `rg -l 'EventData' --glob '*.java' --glob '!**/target/**'`, excluding only the guard's intentional retired-FQN string.

- [ ] Confirm `rg` finds no active `EventData` import, generic type, method signature, Javadoc link, or implementation before deleting the file.
- [ ] Delete `EventData.java` only after all modules compile against `DomainEventEnvelope`.
- [ ] Change the guard from “old EventData is still loadable” to “old EventData is absent”; add source-path absence and active-FQN checks.
- [ ] Assert `DomainEventEnvelope` remains loadable, directly bounded by `DomainEvent`, and implemented by the canonical receive/snapshot/JPA wrappers.
- [ ] Run the same guard command from Task 6. Expected GREEN: no compile errors, old FQN/path absent, all U5 guards green.

### Task 8: Run boundary and behavior regression

**Files:**
- Reference: all files changed in Tasks 1–7.
- Reference: `orion-event-core/src/test/java/com/orion/event/core/receive/ReceivedEventEnvelopeTest.java`
- Reference: `orion-event-core/src/test/java/com/orion/event/core/receive/NeutralReceiveContractShapeTest.java`
- Reference: `orion-event-core/src/test/java/com/orion/event/core/delivery/OutboxDeliveryKeyTest.java`

- [ ] Run focused tests for envelope, snapshot, receipt, planner, Outbox, JPA, Spring, and in-memory paths.
- [ ] Run exact scans:

```bash
rg -n 'com[.]orion[.]api[.]event[.]data[.]EventData' \
  --glob '*.java' --glob '!**/target/**' \
  --glob '!orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java'
```

Expected: no output for the exact retired API FQN. Separately verify that the old API source path is absent; historical retired-FQN manifests in architecture guards are intentional. Also confirm `rg -n 'DomainEventEnvelope'` covers every former public EventData boundary and `git diff --check` passes.

### Task 9: Authoritative reactor verification

- [ ] Run with project JDK 21 and the default Maven repository:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q clean install
```

- [ ] Require exit code 0 and record the Surefire aggregate; separate existing Mockito agent, Testcontainers, Mongo, Flyway, and SLF4J warnings from failures.
- [ ] Verify `git diff --name-only` contains no LOCAL_FIRST/receipt/schema/retry finder files outside the approved migration set.

## Chunk 4: Acceptance and documentation

### Task 10: Record the independent U6-S2 slice

**Files:**
- Create: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-domain-event-envelope-convergence.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`

- [ ] Record the approved design, exact deleted/retained contracts, RED/GREEN commands, focused/full test counts, old-FQN scans, and the unchanged wrapper class names.
- [ ] Add U6-S2 after U6-S1b in the roadmap and acceptance index; keep U6-S3/S4 reserved for LOCAL_FIRST receipt activation.
- [ ] Link the design spec and implementation plan using repository-relative links.
- [ ] Run `git diff --check`, verify the final branch is clean, and commit code and acceptance documentation separately.
