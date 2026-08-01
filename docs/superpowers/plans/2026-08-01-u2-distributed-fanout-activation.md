# U2 DISTRIBUTED Fan-out Activation Implementation Plan

> **For agentic workers:** Execute each behavior slice test-first. A Java compilation failure is not RED evidence;
> use reflection/resource/architecture tests when a public type or migration does not yet exist. Inspect staged paths
> before every commit and keep every task atomic.

**Goal:** Activate transactional `@Published(DISTRIBUTED)` delivery from aggregate collection and
`EventBus.publish(E)` through per-channel Outbox snapshots, AFTER_COMMIT/compensation dispatch, Redis/Kafka neutral
wire, and neutral receipts, while `LOCAL_FIRST` remains closed until U6.

**Architecture:** The caller transaction plans and writes immutable `OutboxDelivery` rows, then publishes a
transaction-bound committed event containing only `(eventId, channel)` keys. Both happy path and compensation claim
by that key, reload the persisted snapshot, and use one channel publisher. Target mismatch parks the exact row; no
runtime path re-resolves annotations, topics, or broker targets.

**Tech Stack:** Java 21, Maven reactor, Spring Boot transactions/events, JPA/Hibernate, Flyway/MySQL 8.4, Redis Streams,
Kafka, JUnit 5, AssertJ, Mockito, ArchUnit, Testcontainers.

**Authoritative design:**
[`../specs/2026-08-01-u2-distributed-fanout-activation-design.md`](../specs/2026-08-01-u2-distributed-fanout-activation-design.md)

---

## Execution preconditions

- Work only on `refactor/2x-u2-distributed-fanout-activation`, based on U4 acceptance commit `22771da`.
- Do not modify the user's primary workspace or unrelated changes.
- Do not run V062 against any real/shared database. Migration tests use disposable Testcontainers MySQL only.
- Before production changes, commit this design and plan alone:

```bash
git add docs/superpowers/specs/2026-08-01-u2-distributed-fanout-activation-design.md \
  docs/superpowers/plans/2026-08-01-u2-distributed-fanout-activation.md
git commit -m "docs(2.3-U2): design distributed fan-out activation"
```

- U2 is an irreversible phase. Owner approval is recorded in the design; V062 uses owner option A: preflight rejects
  NULL/blank `event_id`, then the database makes it `NOT NULL` with a permanent nonblank CHECK.
- Every new behavioral assertion must be observed RED before its production change. Record RED/GREEN commands and
  failure reasons for the acceptance report.

## Scope locks

- Only DISTRIBUTED is activated. Any LOCAL_FIRST declaration is a startup violation and any dynamically published
  LOCAL_FIRST event fails before `OutboxDeliveryWriter` I/O.
- `EventBus.publish(E)` and aggregate collection require a caller transaction. Do not create `REQUIRES_NEW`, immediate
  broker fallback, or a no-transaction persistence path.
- Committed events carry keys, never payload snapshots. Listener and compensation must reload the row.
- U2 final state deletes all eventId-only single-row state operations; do not leave overloads that become ambiguous in
  U6. Task 2 may retain a documented compile-only bridge while the dormant legacy listener/compensator are replaced
  in Tasks 7–8. No new U2 path may call that bridge, and Task 8 removes it once the last legacy caller is gone.
- Preserve Integration/dual-bus/legacy codec types until U5, but remove their production call from the aggregate path.
- Do not implement origin-consumer receipts or LOCAL_FIRST handler sharing.
- `PARKED` is excluded from automatic retry. Only target mismatch maps to it in U2.

---

## Chunk 1: Contract migration and per-channel state identity

### Task 1: RED/GREEN the operational preflight and V062 contract

**Files:**

- Create: `orion-outbox/orion-outbox-jpa/src/main/resources/db/operations/u2_outbox_contract_preflight.sql`
- Create: `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_062__outbox_delivery_contract.sql`
- Create: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliveryContractMigrationIT.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/flyway/FlywayBaselineIT.java`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`

- [ ] Write a compiling resource-level RED that requires both SQL resources and asserts the migration contains a
  second null-channel backfill, a preflight guard, `channel NOT NULL`, removal of `idx_event_id`, and a unique
  `(event_id, channel)` index. Run it with the resources absent and capture the assertion failure.
- [ ] Add the operations SQL. It must update null channel only after old writers are stopped, emit the null count,
  emit non-terminal DISTRIBUTED rows with blank topic/target, and contain no generic topic mutation.
- [ ] Add a minimal V062 text skeleton and make only the resource shape test GREEN.
- [ ] Add true-MySQL behavioral RED cases incrementally:
  1. a null/blank `event_id` or invalid distributed snapshot prevents contract activation before unique-key replacement;
  2. a clean preflight permits V062;
  3. channel becomes non-null;
  4. the old unique index disappears and the new composite unique index exists;
  5. the same event ID accepts one LOCAL plus one DISTRIBUTED row but rejects duplicate same-channel rows.
- [ ] Implement V062 with a temporary preflight CHECK, then `event_id NOT NULL` plus a permanent nonblank CHECK,
  followed by the composite contract ALTER and temporary CHECK removal.
  Confirm bad-data failure leaves `idx_event_id` in place.
- [ ] Change the entity table index metadata and channel nullability to match V062.
- [ ] Update the migration guide with the executable script path, required audit output, and roll-forward warning.
- [ ] Run:

```bash
mvn -pl orion-integration-test -am \
  -Dtest=OutboxDeliveryContractMigrationIT,OutboxDeliverySnapshotMigrationIT,FlywayBaselineIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] Commit:

```bash
git commit -m "feat(2.3-U2): contract per-channel outbox storage"
```

### Task 2: RED/GREEN `OutboxDeliveryKey` and per-channel state operations

**Files:**

- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/OutboxDeliveryKey.java`
- Create: `orion-event-core/src/test/java/com/orion/event/core/delivery/OutboxDeliveryKeyTest.java`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/OutboxEventService.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/repository/OutboxEventRepository.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventService.java`
- Modify: state-machine unit/integration tests and test-support call sites

- [ ] Write a reflection RED for the missing key record: exact components `eventId/channel`, nonblank/non-null
  validation, and `OutboxDeliveryKey.from(OutboxDelivery)`.
- [ ] Add the smallest key type and make the shape test GREEN; add validation behavior RED/GREEN.
- [ ] Change `OutboxEventService` single-row methods to accept the key:

```java
boolean claim(OutboxDeliveryKey key, String workerId);
boolean claim(OutboxDeliveryKey key, String workerId, Instant leaseExpiredBefore);
boolean markSucceed(OutboxDeliveryKey key, String workerId);
boolean markFailed(OutboxDeliveryKey key, String workerId, String errorMsg);
boolean markParked(OutboxDeliveryKey key, String workerId, String reason);
```

- [ ] Write repository/service RED cases using two rows with the same eventId: claiming or marking one channel must
  leave the sibling untouched; wrong worker and wrong channel affect zero rows.
- [ ] Update every new U2 conditional JPQL statement to match both eventId and channel, and use
  `findByEventIdAndChannel` from all new code and test support. Retain eventId-only repository/service methods only
  as a documented temporary compilation bridge for the pre-U2 listener/compensator: they must have no new U2
  callers and are physically removed in Tasks 7–8 after those callers switch to keys.
- [ ] Add `PARKED` to both currently published `OutboxEventEntity.EventState` declarations and prove retry preparation
  rejects it. `JpaOutboxFindNextRetry` must never select it.
- [ ] Migrate tests/test-support fixtures mechanically to explicit LOCAL keys; add dedicated dual-channel concurrency
  proof rather than relying only on single-row regressions.
- [ ] Run:

```bash
mvn -pl orion-event-core,orion-outbox/orion-outbox-jpa,orion-test-support-jpa,orion-integration-test -am \
  -Dtest=OutboxDeliveryKeyTest,OutboxEventServicePerChannelContractTest,JpaOutboxEventServiceTest,OutboxStateMachineIT,OutboxConcurrencyIT,OutboxLeaseRecoveryIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] Commit:

```bash
git commit -m "refactor(2.3-U2): key outbox state by channel"
```

---

## Chunk 2: Persisted snapshot dispatch capabilities

### Task 3: RED/GREEN snapshot writer identity and persisted snapshot reader

**Files:**

- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxDeliveryWriter.java`
- Create: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxDeliveryReader.java`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/OutboxEventMapper.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/writer/JpaOutboxDeliveryWriter.java`
- Create: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/reader/JpaOutboxDeliveryReader.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventMapper.java`
- Modify/Create: writer, reader, mapper and true-MySQL tests

- [ ] Write reflection RED for `OutboxDeliveryReader.require(OutboxDeliveryKey)` and for the mapper's neutral
  `OutboxDelivery mapToDelivery(Object)` return type.
- [ ] Change writer batch validation from duplicate eventId to duplicate `(eventId, channel)`. Add a RED proving a
  LOCAL+DISTRIBUTED pair reaches repository while two LOCAL copies fail before repository I/O.
- [ ] Implement mapper/reader so every snapshot field is copied from the row. Historical Integration payloads may be
  decoded in the U2 window, but `event_kind` must not choose the output channel.
- [ ] Add mutation-sentinel tests: alter the current resolver/broker fixture after persistence and prove reader output
  remains the stored topic/target/type/version/partition key.
- [ ] Add an ArchUnit/source guard that reader/mapper do not depend on `DeliveryPlanner`, `MetadataResolver`, or
  `TopicResolver`.
- [ ] Run:

```bash
mvn -pl orion-outbox/orion-outbox-jpa,orion-integration-test -am \
  -Dtest=JpaOutboxDeliveryWriterTest,JpaOutboxEventMapperTest,JpaOutboxDeliveryReaderTest,OutboxDeliveryWriterTransactionIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

- [ ] Commit:

```bash
git commit -m "feat(2.3-U2): reload immutable outbox snapshots"
```

### Task 4: RED/GREEN one channel publisher and PARKED classification

**Files:**

- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/DomainEventDataSnapshot.java`
- Create: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxChannelPublisher.java`
- Create: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/DefaultOutboxChannelPublisher.java`
- Create: focused unit/shape tests

- [ ] Write a reflection RED for the neutral `DomainEventDataSnapshot` and channel publisher types.
- [ ] Add LOCAL RED: a LOCAL snapshot invokes `DomainEventBus.publish(SYNC, data)` once and never resolves or calls the
  broker.
- [ ] Add DISTRIBUTED RED: a DISTRIBUTED snapshot invokes exactly one `EventBusImplementation.publish(snapshot)` and
  never calls the local bus.
- [ ] Add failure REDs: no broker for DISTRIBUTED, unexpected channel/null snapshot, and target mismatch propagate
  fail-loud; the publisher itself does not retry or change the target.
- [ ] Implement the smallest switch over persisted `Channel` and preserve the exact snapshot object for distributed
  publishing.
- [ ] Run the module tests and U3 Redis/Kafka publisher unit regressions.
- [ ] Commit:

```bash
git commit -m "feat(2.3-U2): dispatch persisted channel snapshots"
```

---

## Chunk 3: Transactional planning and the new public publish entrance

### Task 5: RED/GREEN the durable publisher and `EventBus.publish(E)`

**Files:**

- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/DurableEventPublisher.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/bus/EventBus.java`
- Modify: `orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/SimpleEventBusManager.java`
- Create: `orion-spring/src/main/java/com/orion/spring/event/DefaultDurableEventPublisher.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/domain/TransactionCommittedEventPublisher.java`
- Create/Modify: public shape and transaction unit tests

- [ ] Write a compiling reflection RED for `EventBus.publish(DomainEvent)` and the missing durable publisher port.
- [ ] Add the public shape and a `SimpleEventBusManager` delegation shell; two-argument construction must keep legacy
  accessors usable but make new publish fail-loud when durable capability is absent.
- [ ] Add behavioral REDs for `DefaultDurableEventPublisher` in this order:
  1. no actual caller transaction fails before planner/writer;
  2. LOCAL plans/writes one row and emits one key;
  3. DISTRIBUTED plans/writes one row and emits one key;
  4. LOCAL_FIRST plans but is rejected before writer interaction;
  5. multi-event planning is all-or-nothing and committed signal occurs only after append;
  6. duplicate delivery key fails before repository I/O.
- [ ] Add a neutral `publishDeliveries(source, keys)` method to `TransactionCommittedEventPublisher`; keep the two old
  methods until U5 but do not call them from the new service.
- [ ] Implement `EventBus.publish(event)` by wrapping the API event in `DomainEventDataSnapshot` and delegating.
- [ ] Prove the return only means “joined transaction”: the broker/channel publisher is untouched before commit.
- [ ] Commit:

```bash
git commit -m "feat(2.3-U2): add transactional event publish entrance"
```

### Task 6: Switch aggregate collection to the same durable publisher

**Files:**

- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultDomainEventCollector.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Modify/Create: batch processor, collector, transaction rollback tests

- [ ] Write characterization REDs that expect the processor to call `DurableEventPublisher.publishAll` and never call
  `OutboxEventFactory`, repository save, or legacy domain committed publisher directly.
- [ ] Remove processor-owned JPA creation and its transaction annotation; require the collector's caller transaction.
- [ ] Change the collector's no-transaction path from “open a new transaction and warn” to immediate failure before
  in-transaction projection or Outbox work. Observe the old behavior fail the new assertion first.
- [ ] Preserve beforeCommit order: durable snapshot append first, then in-transaction projection; either failure rolls
  back business data, projection, and Outbox together.
- [ ] Add true-MySQL commit/rollback proof for an unannotated LOCAL event and a DISTRIBUTED event. At this task boundary
  only row creation/committed-key emission is asserted; broker dispatch lands in Task 7.
- [ ] Commit:

```bash
git commit -m "refactor(2.3-U2): plan aggregate events transactionally"
```

---

## Chunk 4: Snapshot-only happy path and compensation

### Task 7: Add the key-only committed event and snapshot listener

**Files:**

- Create: `orion-spring/src/main/java/com/orion/spring/event/OutboxDeliveryTransactionCommittedEvent.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/DefaultTransactionCommittedEventPublisher.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java`
- Modify: starter-JPA wiring and listener tests

- [ ] Write a reflection/shape RED proving the new event holds only `List<OutboxDeliveryKey>` and no EventData/payload.
- [ ] Add listener REDs for exact sequence: claim key → read snapshot → publish channel → mark succeed.
- [ ] Prove claim failure performs no read/publish/mark; reader/publisher failure marks FAILED for the same key; wrong
  sibling channel is untouched.
- [ ] Add target mismatch RED/GREEN: call `markParked`, never `markFailed`, and do not retry/change target.
- [ ] Keep legacy listener overloads only for U5 compilation compatibility; add a production-call graph guard proving
  the new durable publisher emits only the key event.
- [ ] Replace the legacy listener's eventId-only status calls with key calls. The temporary eventId-only service and
  repository bridge remains only if the legacy compensator still compiles against it; no new listener code may use it.
- [ ] Add a real transaction test proving the listener does not run on rollback and runs after commit using the
  persisted snapshot rather than the in-memory event.
- [ ] Commit:

```bash
git commit -m "feat(2.3-U2): dispatch committed delivery snapshots"
```

### Task 8: Make compensation consume the same snapshot and failure classifier

**Files:**

- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/compensator/CompensationExecutor.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/compensator/JpaEventCompensator.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/config/OutboxJpaAutoConfig.java`
- Modify/Create: compensation unit, scheduler, lease and throughput tests

- [ ] Write REDs that expect compensation to derive a key from each selected row, lease-claim that key, map/read the
  stored delivery, call the same `OutboxChannelPublisher`, and mark the same key.
- [ ] Remove `event_kind instanceof` routing and `EventBus.domain()/integration()` calls from compensation.
- [ ] Share target-mismatch classification with the listener: PARKED, not FAILED; confirm retry discovery excludes it.
- [ ] Preserve cursor, retry-count, lease steal, worker ownership, truncation and batch-sleep behavior.
- [ ] Add a mutation-sentinel recovery test proving a failed stored DISTRIBUTED row keeps its stored topic/target even
  after runtime configuration changes.
- [ ] After both listener and compensator use `OutboxDeliveryKey`, delete `findByEventId` and all eventId-only
  claim/succeed/fail overloads, then add a source-shape guard proving the single-row API is key-only.
- [ ] Run focused scheduler/recovery/concurrency/performance correctness suites.
- [ ] Commit:

```bash
git commit -m "refactor(2.3-U2): compensate from delivery snapshots"
```

---

## Chunk 5: Capability gates and production wiring

### Task 9: Wire planner/writer/reader/publisher and close U2 gates

**Files:**

- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/PublishedEventContractValidator.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/config/OutboxJpaAutoConfig.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Modify/Create: starter context and contract-validator tests

- [ ] Add startup REDs:
  1. LOCAL-only + no broker starts;
  2. DISTRIBUTED + no `EventBusImplementation` fails;
  3. DISTRIBUTED + exactly one fake/Redis/Kafka implementation starts;
  4. LOCAL_FIRST always fails in U2;
  5. two broker implementations fail;
  6. legacy `NoOpIntegrationEventBus` alone does not satisfy the neutral capability.
- [ ] Register reader/writer/channel publisher in Outbox JPA and planner/durable publisher/new listener in starter-JPA.
  Resolve transport target from zero-or-one neutral implementation; never from legacy Integration bus.
- [ ] Make starter-core's EventBus delegate new publish through a lazy `ObjectProvider`/JDK supplier so auto-config
  registration order cannot freeze an unavailable fallback before starter-JPA definitions exist.
- [ ] Add a dynamic-event RED proving scan bypass cannot write LOCAL_FIRST and distributed-without-broker rows.
- [ ] Run starter-core/JPA/Redis/Kafka context suites and capability mutual-exclusion guards.
- [ ] Commit:

```bash
git commit -m "feat(2.3-U2): activate distributed delivery wiring"
```

---

## Chunk 6: Real end-to-end activation and closure

### Task 10: Prove LOCAL equivalence and Redis/Kafka DISTRIBUTED end to end

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/event/DistributedDomainEventOutboxIT.java`
- Modify/Create: Redis and Kafka starter fidelity fixtures
- Create: U2 route/decision consistency guards

- [ ] True MySQL LOCAL test: unannotated aggregate event writes one LOCAL row, dispatches the local handler once after
  commit, and reaches SUCCEED; rollback produces no handler call and no row.
- [ ] True MySQL + Redis test: `@Published(DISTRIBUTED)` pure DomainEvent travels
  transaction → snapshot row → AFTER_COMMIT → canonical Redis body → typed sibling handler → receipt; Outbox SUCCEED.
- [ ] Repeat the same causal proof with Kafka, including broker ack/offset and receipt; do not reuse an in-memory receipt
  substitute.
- [ ] Replay/ordinary failure: at-least-once retry reaches one same-consumer side effect through receipt idempotency.
- [ ] Target mismatch: stored target differs from active adapter, zero broker write, exact row PARKED, sibling row/state
  untouched.
- [ ] LOCAL_FIRST: startup fixture fails; dynamically published fixture writes zero rows.
- [ ] Add architecture/source guards:
  - listener/compensation do not reference MetadataResolver/TopicResolver;
  - batch processor no longer references Outbox repository/factory or legacy committed methods;
  - no V063/U5 deletion and no U6 origin-consumer activation;
  - no new `@Deprecated`.
- [ ] Run both broker fidelity groups, Outbox lease/concurrency groups, receipts/projections, then all non-container
  reactor tests.
- [ ] Commit:

```bash
git commit -m "test(2.3-U2): verify distributed fan-out activation"
```

### Task 11: Two-axis review and follow-up closure

- [ ] Fix review baseline to the design commit.
- [ ] Run Standards review against repository conventions, dependency direction, comments, deep-module ownership,
  transaction style and test style.
- [ ] Run Spec review against every invariant and acceptance gate in the approved design.
- [ ] Create the review follow-up closure ledger. Track every P0/P1/P2 finding, propagation topology, owner, evidence,
  status, and any approved exception.
- [ ] Resolve all actionable findings with small follow-up commits; re-run impacted tests and both reviews until PASS.
- [ ] No deferred correctness, migration, transaction, snapshot-authority, LOCAL_FIRST-gate or target-mismatch finding may
  be accepted for U5.

### Task 12: Full verification and acceptance

**Files:**

- Create: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u2-distributed-fanout-activation.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`

- [ ] Run `git diff --check`, dependency/tree guards, Integration/Deprecated/V063/U6 activation scans.
- [ ] Run disposable true MySQL V061→preflight→V062 matrix, including the dirty-data refusal case.
- [ ] Run required true MySQL/Redis/Kafka receipt, projection, listener, compensation, concurrency and starter gates.
- [ ] Run full `mvn test`; aggregate Surefire XML counts and require zero failures/errors.
- [ ] Persist RED/GREEN evidence, migration audit, causal E2E results, review closure, known warnings and exact U5 handoff
  inventory in the acceptance record.
- [ ] Mark U2 accepted and U5 next only after every gate is current.
- [ ] Commit:

```bash
git commit -m "docs(2.3-U2): accept distributed fan-out activation"
```

## Final acceptance checklist

- [ ] V062 refuses dirty data and cleanly installs `(event_id, channel)` uniqueness.
- [ ] State transitions and worker arbitration address the exact channel row.
- [ ] Committed event contains only keys; listener and compensation reload stored snapshots.
- [ ] Aggregate and explicit publish share planner/writer and caller-transaction semantics.
- [ ] LOCAL remains broker-optional and behaviorally equivalent in transactional use.
- [ ] Redis and Kafka pure DomainEvent distributed flows reach typed handler + receipt causally.
- [ ] LOCAL_FIRST cannot start or write rows in U2.
- [ ] Target mismatch produces PARKED with zero broker I/O and zero dynamic reroute.
- [ ] Production route contains no legacy fallback and no snapshot re-resolution.
- [ ] Two-axis review PASS, closure ledger complete, full reactor green, acceptance docs current.
