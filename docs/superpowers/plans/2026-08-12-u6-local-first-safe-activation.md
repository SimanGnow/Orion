# U6 LOCAL_FIRST Safe Activation Implementation Plan

> **For agentic workers:** REQUIRED: Follow `orion-refactor-workflow`, use TDD for every behavior change, and keep the startup/runtime LOCAL_FIRST gates closed until U6-S4a. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver shared local/broker receipts, safely activate `LOCAL_FIRST`, and remove the final U5/U6 EventBus compatibility declarations.

**Architecture:** U6-S3 introduces a transactionally isolated receipt executor shared by broker consumption and LOCAL_FIRST local dispatch while both activation gates remain closed. U6-S4a assembles one fail-closed capability from the real broker/repository/identity/handler topology, uses it for startup and runtime activation, and persists origin metadata. U6-S4b removes compatibility APIs only after the behavior matrix is green.

**Tech Stack:** Java 21, Spring Boot, Spring transactions, JPA, Maven, JUnit 5, AssertJ, MySQL 8.4/Redis 7.2/Kafka Testcontainers.

**Design:** [`../specs/2026-08-12-u6-local-first-safe-activation-design.md`](../specs/2026-08-12-u6-local-first-safe-activation-design.md)

---

## Scope and file map

| Responsibility | Files |
| --- | --- |
| Gate 0 | `orion-integration-test/.../DomainEventModelConvergenceGuardTest.java`; U6-S2 acceptance and closure ledger |
| Shared receipt contract | new `orion-event-core/.../receive/ReceiptAwareEventExecutor.java`; `EventHandlerRegistry`, `EventHandlerInvoker` |
| Transaction implementation | new `orion-spring/.../receive/TransactionalReceiptAwareEventExecutor.java`; `ReceivedEventHandlerInvoker.java` |
| LOCAL dispatch integration | `orion-outbox-core/.../DefaultOutboxChannelPublisher.java`; `orion-outbox-jpa/.../OutboxJpaAutoConfig.java` |
| Capability and identity | new `orion-event-core/.../delivery/LocalFirstDeliveryCapability.java`; `OrionJpaStarterAutoConfig.java`; handler-registry topology accessors |
| Startup/runtime gates | `PublishedEventContractValidator.java`, `DefaultDurableEventPublisher.java`, `OrionJpaStarterDurablePublisherAutoConfig.java` |
| Planning/origin | `DefaultDeliveryPlanner.java`, `OutboxDelivery.java` consumers and mapper/fidelity tests |
| Broker-only guard | `ReceivedEventHandlerInvoker.java`, `AsyncProjectionRegistrar.java` and tests |
| Compatibility retirement | delete `EventBus.java`; modify `EventBusConfig.java`, `EventPublisherListener.java`, retirement guards |
| Authoritative terminology | `document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md`; `document/project-refactor-plan/03-abstractions.md`; `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md` |
| End-to-end verification | new LOCAL_FIRST fixtures and IT under `orion-integration-test`; existing Redis/Kafka/MySQL suites |
| Acceptance | main U6 execution plan, three acceptance records, acceptance index and migration status |

## Chunk 0: Stabilize the U6-S2 baseline

### Task 0: Close the S2 review gate before stacking S3

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java`
- Modify: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-domain-event-envelope-convergence.md`
- Modify: `docs/superpowers/validation/2026-08-12-u6-s2-spec-p2-review-closure-ledger.md`
- Modify: `docs/superpowers/validation/2026-08-12-u6-s2-spec-p2-consistency.json`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`

- [x] Add assertion-level guard coverage for `DomainEventEnvelope` being an interface, implementation by `ReceivedEventEnvelope`, `DomainEventDataSnapshot`, and `GenericDomainEventData`, retired source-path absence, and active old-FQN absence.
- [x] Run the focused guard and record GREEN; do not characterize compilation failure as RED.
- [x] Amend the append-only S2 follow-up to state that the historical fixture compile failure was not valid TDD evidence. Record a retrospective workflow deviation rather than inventing a RED or claiming prior exception approval.
- [x] Keep the behavior acceptance evidence separate from the process-deviation status.
- [x] Restore the mandatory five-section shape of the master-plan U6-S2 task and cover all Gate 0 surfaces in the consistency sweep.
- [x] Confirm the unrelated `OrionJpaAutoConfig.java` worktree edit remains untouched.
- [x] Persist Gate 0 in review follow-up `9adb4fe` and acceptance synchronization `5312113`.

## Chunk 1: U6-S3 shared receipt execution

### Task 1: Specify the shared executor with assertion-level RED

**Files:**
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceiptAwareEventExecutor.java`
- Create: `orion-spring/src/test/java/com/orion/spring/event/receive/TransactionalReceiptAwareEventExecutorTest.java`
- Create: `orion-spring/src/main/java/com/orion/spring/event/receive/TransactionalReceiptAwareEventExecutor.java`

- [x] Start with a reflection-based shape test so the missing public contract produces an assertion-level RED rather than a compilation error.
- [x] Add typed tests for `exists -> save -> dispatch`, existing-receipt skip, null/blank identity rejection, and dispatch exception propagation.
- [x] Implement the narrow executor interface and pure algorithm without claiming transaction fidelity yet.
- [x] Re-run the identical command and record GREEN.

```bash
mvn -q -pl orion-spring -am \
  -Dtest=TransactionalReceiptAwareEventExecutorTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### Task 1b: Prove transaction isolation before enabling it

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstSharedReceiptIT.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/TransactionalReceiptAwareEventExecutor.java`

- [x] Add a real MySQL RED in which handler failure rolls back the receipt and same-datasource side effect while the caller catches the exception and commits an outer marker.
- [x] Confirm the RED is caused by the missing independent transaction boundary, not Docker, compilation or test setup.
- [x] Add `REQUIRES_NEW` with `rollbackFor=Exception.class` to the executor.
- [x] Re-run the identical MySQL command and record GREEN.

### Task 2: Move broker consumption onto the shared executor

**Files:**
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Modify: `orion-spring/src/test/java/com/orion/spring/event/receive/ReceivedEventHandlerInvokerTest.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionOrderingIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionMongoIT.java`
- Test: existing Redis/Kafka neutral consumer tests under `orion-integration-test`

- [x] Add a RED proving the invoker delegates receipt ordering and skip behavior to the shared executor while retaining payload-before-envelope handler order.
- [x] Inject the proxied executor in production and custom Spring assemblies; keep the repository constructor only for isolated, non-transactional tests.
- [x] Remove the transaction annotation from the facade invoker once the executor owns the boundary.
- [x] Re-run invoker, Redis receipt, and the current Kafka neutral receive-boundary tests and record GREEN.

### Task 3: Wrap the complete LOCAL filter chain for LOCAL_FIRST snapshots

**Files:**
- Modify: `orion-outbox-core/pom.xml`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/DefaultOutboxChannelPublisher.java`
- Create: `orion-outbox-core/src/test/java/com/orion/outbox/core/service/DefaultOutboxChannelPublisherTest.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/config/OutboxJpaAutoConfig.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxStartupAutoConfigIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryAfterCommitListenerIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/CompensationExecutorSnapshotTest.java`

- [x] Add direct RED cases proving a LOCAL snapshot with origin uses receipt execution around the complete dispatcher, an existing receipt skips the dispatcher, missing executor fails closed, and ordinary LOCAL remains unchanged.
- [x] Inject an optional `ReceiptAwareEventExecutor` into `DefaultOutboxChannelPublisher`; use it only for LOCAL + nonblank origin.
- [x] Reject blank origin on the LOCAL_FIRST path; never compare origin to decide receipt duplication.
- [x] Verify AFTER_COMMIT and compensation use the same behavior.

### Task 4: Prove full-path rollback and concurrency with MySQL

**Files:**
- Extend: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstSharedReceiptIT.java`
- Reuse: JPA receipt and Outbox Testcontainers support

- [x] Add post-implementation acceptance coverage for handler failure rolling back receipt and same-datasource side effect while the LOCAL Outbox row becomes FAILED; its first run was GREEN, so it is not recorded as RED evidence.
- [x] Add post-implementation real-MySQL concurrency coverage: the losing `DataIntegrityViolationException` cause chain must prove MySQL 1062, SQLState 23000, and `uk_received_consumer_event`; the loser must not execute the handler, and a later retry must skip cleanly. Its first run was GREEN, so it is not recorded as RED evidence.
- [x] Add local-first fixture snapshots directly without opening production gates.
- [x] Run on real MySQL and record GREEN.

```bash
mvn -q -pl orion-integration-test -am \
  -Dtest=LocalFirstSharedReceiptIT,OutboxDeliveryAfterCommitListenerIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### Task 5: Keep both U2 gates closed and record U6-S3 behavior acceptance

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/PublishedEventContractValidatorIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/DistributedDomainEventOutboxIT.java`
- Create later during acceptance: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md`

- [x] Prove startup still rejects scanned LOCAL_FIRST with a broker and shared receipt executor present.
- [x] Prove dynamic publish still fails before `OutboxDeliveryWriter.appendAll` while the production receipt executor is present.
- [x] Run S3 focused suites and all U4/U5/U6 guards.
- [x] Do not begin S4a until these two closed-gate assertions are green.
- [x] Persist the accepted S3 implementation in `40a8c6f` with both LOCAL_FIRST gates still closed.
- [x] Record that two Task 4 scenarios were post-implementation acceptance coverage, so S3 has behavior acceptance but does not satisfy the historical TDD completion gate.
- [x] Record the 2026-08-17 user decision allowing that behavior acceptance to serve as the technical prerequisite for S4a without reconstructing historical RED evidence.

## Chunk 2: U6-S4a fail-closed capability and activation

### Task 6: Model capability and prove the topology matrix

**Files:**
- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/LocalFirstDeliveryCapability.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java`
- Modify: `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/InMemoryEventBus.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Create: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterReceiptInvokerAutoConfig.java`
- Create: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterLocalFirstCapabilityAutoConfig.java`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/DefaultOutboxChannelPublisher.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/config/OutboxJpaAutoConfig.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstCapabilityAutoConfigIT.java`

- [x] Add RED contexts for missing broker, repository, receipt executor, valid identity, and shared registry proof.
- [x] Expose read-only registry identity from the default local and broker dispatch topology; do not expose mutable handler maps.
- [x] Assemble one immutable capability in starter-JPA. Missing/ambiguous prerequisites produce disabled capability with a precise reason, not eager failure for applications that never declare LOCAL_FIRST.
- [x] Treat null/blank/`__default__` as invalid only for LOCAL_FIRST; preserve DISTRIBUTED compatibility.
- [x] Re-run the capability matrix and LOCAL-only/DISTRIBUTED startup regression.

### Task 7: Reject broker-only LOCAL_FIRST bindings deterministically

**Files:**
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/projection/AsyncProjectionRegistrar.java`
- Modify: `orion-spring/src/test/java/com/orion/spring/event/projection/AsyncProjectionRegistrarNeutralTest.java`
- Modify: `orion-spring/src/test/java/com/orion/spring/event/receive/ReceivedEventHandlerInvokerTest.java`

- [x] Add RED for direct and projection-based broker-only registration against a LOCAL_FIRST payload.
- [x] Reject at registration time by inspecting the exact event class `@Published` delivery.
- [x] Keep DISTRIBUTED envelope handlers and projections green.
- [x] Do not rely on bean callback order for this safety rule.

### Task 8: Activate startup and runtime gates from the same capability

**Files:**
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/PublishedEventContractValidator.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterDurablePublisherAutoConfig.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/PublishedEventContractValidatorIT.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstDisabledCapabilityJpaIT.java`
- Create: `orion-spring/src/test/java/com/orion/spring/event/DefaultDurableEventPublisherTest.java`

- [x] Turn existing startup and dynamic LOCAL_FIRST rejection tests into RED expectations for capability-aware activation.
- [x] Startup: require enabled capability before accepting a scanned LOCAL_FIRST contract.
- [x] Runtime: require the same capability before planning and writing any dynamically supplied LOCAL_FIRST event.
- [x] Permit only the exact `{LOCAL,DISTRIBUTED}` pair for a declared LOCAL_FIRST event; keep arbitrary custom-planner dual rows rejected.
- [x] Confirm all disabled states fail before SQL.

### Task 9: Persist origin on both snapshots and prove fidelity

**Files:**
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/delivery/DefaultDeliveryPlannerTest.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryWriterTransactionIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/DistributedDomainEventOutboxIT.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/KafkaLocalFirstFidelityIT.java`

- [x] Add RED proving both LOCAL_FIRST rows carry the same exact consumerId while LOCAL and DISTRIBUTED origins remain null.
- [x] Inject capability identity into the planner and freeze it in both snapshots.
- [x] Prove JPA write/read and Redis/Kafka wire preserve the value.
- [x] Add a negative test: matching origin without receipt must still execute the handler.

### Task 10: Run the full LOCAL_FIRST behavior matrix

**Files:**
- Extend: `orion-integration-test/src/test/java/com/orion/it/event/DistributedDomainEventOutboxIT.java` for the MySQL/Redis matrix
- Create: `orion-integration-test/src/test/java/com/orion/it/event/KafkaLocalFirstFidelityIT.java`
- Reuse: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstSharedReceiptIT.java` for the U6-S3 receipt boundary

- [x] Prove atomic two-row write and caller rollback.
- [x] Prove local-first and broker-first arrival each execute same-consumer payload handlers once.
- [x] Prove local terminal failure leaves no receipt and remote processing succeeds.
- [x] Prove a sibling consumerId processes once despite origin from the publishing service.
- [x] Prove per-channel states remain independent and no parent/child wait exists.
- [x] Use real MySQL plus real Redis/Kafka; do not mock broker or uniqueness semantics.

## Chunk 3: U6-S4b compatibility retirement

### Task 11: Retire EventBus with a guard RED

**Files:**
- Delete: `orion-event-core/src/main/java/com/orion/event/bus/EventBus.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusRetirementGuardTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`
- Modify: affected constructor/config tests

- [ ] First change the guards to require old source/FQN/import absence and an empty production Deprecated manifest; run and observe assertion-level RED.
- [ ] Delete the interface, starter facade bean and two compatibility constructors.
- [ ] Remove obsolete imports and tests; keep `EventDispatcher`, `DurableEventPublisher`, `InMemoryEventBus`, and module names.
- [ ] Update ADR-0008, the abstraction catalog, and the 2.3 migration guide so `DurableEventPublisher` is the sole production publish port; preserve the existing transactional Outbox and at-least-once constraints.
- [ ] Re-run identical guards and record GREEN.

### Task 12: Authoritative verification and acceptance

**Files:**
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md`
- Modify: `document/project-refactor-plan/03-abstractions.md`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`
- Create: three U6 acceptance records for S3, S4a and S4b
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`

- [ ] Run focused S3/S4a/S4b tests with exact RED/GREEN evidence preserved.
- [ ] Run Redis, Kafka and MySQL fidelity/receipt suites, U4/U5/U6 architecture guards, and full reactor tests on JDK 21.
- [ ] Verify source/FQN scans for EventBus and production `@Deprecated` are zero.
- [ ] Record that target production databases still require the V062 deployment precondition; test execution does not satisfy that operational gate.
- [ ] Append acceptance/index records only after each slice is green; keep code and acceptance commits separate if commits are requested.

```bash
mvn -q clean install
```

Expected final result: full reactor green; LOCAL_FIRST startup/runtime/receipt matrix green; old EventBus FQN and all production `@Deprecated` declarations absent.
