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
| Startup/runtime gates | `PublishedEventContractValidator.java`, `EventTypeRegistryConfig.java`, `DefaultDurableEventPublisher.java`, `OrionJpaStarterDurablePublisherAutoConfig.java` |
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
- [ ] Persist Gate 0 in a review follow-up commit and replace the working-tree marker with its real hash when a commit is requested.

## Chunk 1: U6-S3 shared receipt execution

### Task 1: Specify the shared executor with assertion-level RED

**Files:**
- Create: `orion-event-core/src/main/java/com/orion/event/core/receive/ReceiptAwareEventExecutor.java`
- Create: `orion-spring/src/test/java/com/orion/spring/event/receive/TransactionalReceiptAwareEventExecutorTest.java`
- Create: `orion-spring/src/main/java/com/orion/spring/event/receive/TransactionalReceiptAwareEventExecutor.java`

- [ ] Write tests for `exists -> save -> dispatch`, existing-receipt skip, null/blank identity rejection, and dispatch exception propagation.
- [ ] Run only the new test and observe an assertion-level RED caused by the missing executor behavior.
- [ ] Implement the narrow executor interface and Spring transaction implementation with `REQUIRES_NEW` and `rollbackFor=Exception.class`.
- [ ] Re-run the identical command and record GREEN.

```bash
mvn -q -pl orion-spring -am \
  -Dtest=TransactionalReceiptAwareEventExecutorTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### Task 2: Move broker consumption onto the shared executor

**Files:**
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Modify: `orion-spring/src/test/java/com/orion/spring/event/receive/ReceivedEventHandlerInvokerTest.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Test: existing Redis/Kafka neutral consumer tests under `orion-integration-test`

- [ ] Add a RED proving the invoker delegates receipt ordering and skip behavior to the shared executor while retaining payload-before-envelope handler order.
- [ ] Inject the proxied executor in production starter assembly; keep a direct constructor only for isolated tests/custom assembly.
- [ ] Remove the transaction annotation from the facade invoker once the executor owns the boundary.
- [ ] Re-run invoker, Redis and Kafka receipt tests and record GREEN.

### Task 3: Wrap the complete LOCAL filter chain for LOCAL_FIRST snapshots

**Files:**
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/DefaultOutboxChannelPublisher.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/config/OutboxJpaAutoConfig.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryAfterCommitListenerIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/outbox/CompensationExecutorSnapshotTest.java`

- [ ] Add RED cases proving a LOCAL snapshot with origin uses receipt execution around the complete dispatcher, an existing receipt skips the dispatcher, and ordinary LOCAL remains unchanged.
- [ ] Inject an optional `ReceiptAwareEventExecutor` into `DefaultOutboxChannelPublisher`; use it only for LOCAL + nonblank origin.
- [ ] Reject blank origin on the LOCAL_FIRST path; never compare origin to decide receipt duplication.
- [ ] Verify AFTER_COMMIT and compensation use the same behavior.

### Task 4: Prove transaction rollback and concurrency with MySQL

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstSharedReceiptIT.java`
- Reuse: JPA receipt and Outbox Testcontainers support

- [ ] Add RED for handler failure rolling back receipt and same-datasource side effect while the LOCAL Outbox row becomes FAILED.
- [ ] Add RED for concurrent first arrival: the unique-key loser must not execute the handler; a later retry must skip cleanly.
- [ ] Add local-first fixture snapshots directly without opening production gates.
- [ ] Run on real MySQL and record GREEN.

```bash
mvn -q -pl orion-integration-test -am \
  -Dtest=LocalFirstSharedReceiptIT,OutboxDeliveryAfterCommitListenerIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### Task 5: Keep both U2 gates closed and accept U6-S3

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/PublishedEventContractValidatorIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/DistributedDomainEventOutboxIT.java`
- Create later during acceptance: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md`

- [ ] Prove startup still rejects scanned LOCAL_FIRST with a broker present.
- [ ] Prove dynamic publish still fails before `OutboxDeliveryWriter.appendAll`.
- [ ] Run S3 focused suites and all U4/U5/U6 guards.
- [ ] Do not begin S4a until these two closed-gate assertions are green.

## Chunk 2: U6-S4a fail-closed capability and activation

### Task 6: Model capability and prove the topology matrix

**Files:**
- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/LocalFirstDeliveryCapability.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java`
- Modify: `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/InMemoryEventBus.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstCapabilityAutoConfigIT.java`

- [ ] Add RED contexts for missing broker, repository, receipt executor, valid identity, and shared registry proof.
- [ ] Expose read-only registry identity from the default local and broker dispatch topology; do not expose mutable handler maps.
- [ ] Assemble one immutable capability in starter-JPA. Missing/ambiguous prerequisites produce disabled capability with a precise reason, not eager failure for applications that never declare LOCAL_FIRST.
- [ ] Treat null/blank/`__default__` as invalid only for LOCAL_FIRST; preserve DISTRIBUTED compatibility.
- [ ] Re-run the capability matrix and LOCAL-only/DISTRIBUTED startup regression.

### Task 7: Reject broker-only LOCAL_FIRST bindings deterministically

**Files:**
- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/projection/AsyncProjectionRegistrar.java`
- Modify: `orion-spring/src/test/java/com/orion/spring/event/projection/AsyncProjectionRegistrarNeutralTest.java`
- Modify: `orion-spring/src/test/java/com/orion/spring/event/receive/ReceivedEventHandlerInvokerTest.java`

- [ ] Add RED for direct and projection-based broker-only registration against a LOCAL_FIRST payload.
- [ ] Reject at registration time by inspecting the exact event class `@Published` delivery.
- [ ] Keep DISTRIBUTED envelope handlers and projections green.
- [ ] Do not rely on bean callback order for this safety rule.

### Task 8: Activate startup and runtime gates from the same capability

**Files:**
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/PublishedEventContractValidator.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventTypeRegistryConfig.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterDurablePublisherAutoConfig.java`
- Modify: validator and publisher tests

- [ ] Turn existing startup and dynamic LOCAL_FIRST rejection tests into RED expectations for capability-aware activation.
- [ ] Startup: require enabled capability before accepting a scanned LOCAL_FIRST contract.
- [ ] Runtime: require the same capability before planning and writing any dynamically supplied LOCAL_FIRST event.
- [ ] Permit only the exact `{LOCAL,DISTRIBUTED}` pair for a declared LOCAL_FIRST event; keep arbitrary custom-planner dual rows rejected.
- [ ] Confirm all disabled states fail before SQL.

### Task 9: Persist origin on both snapshots and prove fidelity

**Files:**
- Modify: `orion-event-core/src/main/java/com/orion/event/core/delivery/DefaultDeliveryPlanner.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/delivery/DefaultDeliveryPlannerTest.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriterTest.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/service/JpaOutboxEventMapperTest.java`
- Modify: Redis/Kafka fidelity tests

- [ ] Add RED proving both LOCAL_FIRST rows carry the same exact consumerId while LOCAL and DISTRIBUTED origins remain null.
- [ ] Inject capability identity into the planner and freeze it in both snapshots.
- [ ] Prove JPA write/read and Redis/Kafka wire preserve the value.
- [ ] Add a negative test: matching origin without receipt must still execute the handler.

### Task 10: Run the full LOCAL_FIRST behavior matrix

**Files:**
- Extend: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstSharedReceiptIT.java`
- Create Redis and Kafka LOCAL_FIRST fidelity ITs under `orion-integration-test`

- [ ] Prove atomic two-row write and caller rollback.
- [ ] Prove local-first and broker-first arrival each execute same-consumer payload handlers once.
- [ ] Prove local terminal failure leaves no receipt and remote processing succeeds.
- [ ] Prove a sibling consumerId processes once despite origin from the publishing service.
- [ ] Prove per-channel states remain independent and no parent/child wait exists.
- [ ] Use real MySQL plus real Redis/Kafka; do not mock broker or uniqueness semantics.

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
