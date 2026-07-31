# U1 Outbox Snapshot Expand Implementation Plan

> **For agentic workers:** Execute every code slice test-first. A compilation error is not an accepted RED; each RED below must be an assertion failure against the current public/runtime behavior.

**Goal:** Add the nullable Outbox delivery snapshot schema and compatible Java contracts needed by the unified event bus, while preserving the complete 2.2 one-event/one-row topology and eventId-keyed state machine.

**Architecture:** `orion-event-core` gains only the pure-Java delivery vocabulary and planning port. Both currently published Outbox entity interfaces gain default snapshot accessors, while the active JPA entity stores the four nullable V061 fields and falls back from a null channel to the legacy `event_kind` mapping. V061 is an expand-only MySQL migration: it backfills rows present at migration time, leaves the old unique key untouched, and deliberately permits old 2.2 writers to keep inserting rows with null snapshot fields. No planner implementation, Spring wiring, routing, multi-row fan-out, state-key change, or snapshot consumption is introduced in U1.

**Tech Stack:** Java 21 records/interfaces, JPA/Hibernate, Flyway SQL, JUnit Jupiter, AssertJ, ArchUnit, Maven reactor, Testcontainers MySQL.

---

## Scope Lock and Decisions

- `Channel` is the actual planned channel and has exactly `LOCAL` and `DISTRIBUTED`; it is distinct from the business declaration `Delivery`, which also contains `LOCAL_FIRST`.
- `OutboxDelivery` is an immutable record containing `EventData<? extends DomainEvent>` plus `channel`, `transportTarget`, `topic`, `partitionKey`, `eventType`, `schemaVersion`, and `originConsumerId`. Immutability applies to the record's routing snapshot, not deep mutability of its payload.
- `DeliveryPlanner` is only a functional pure-Java port: `List<OutboxDelivery> plan(EventData<? extends DomainEvent> event)`.
- `partitionKey` reuses persisted `stream_id`; V061 does not add a fifth `partition_key` column.
- New-code Outbox construction maps the existing topology only: `DOMAIN -> LOCAL`, `INTEGRATION -> DISTRIBUTED`. It must not inspect `@Published`, `MetadataResolver`, broker presence, or `TopicResolver`.
- `transport_target`, `topic`, and `origin_consumer_id` remain null in U1 production writes. They are reserved for U3/U6.
- The duplicate `com.orion.core.outbox.OutboxEventEntity` and `com.orion.outbox.core.port.OutboxEventEntity` contracts both receive compatible default getters. U1 does not consolidate or delete either contract.
- `idx_event_id(event_id)` remains unique. Repository, claim, success/failure, listener, compensation, and mapper signatures remain keyed by eventId and continue consuming the legacy event-kind model.
- U1 records, but does not prematurely implement, the U2 contract prerequisite: after every 2.2 writer is stopped, backfill any newly inserted `channel IS NULL` rows, assert the null count is zero, then perform the existing non-terminal DISTRIBUTED snapshot preflight.

## File Structure

| File | Action | Responsibility |
| --- | --- | --- |
| `orion-event-core/src/main/java/com/orion/event/core/delivery/Channel.java` | Create | Two-value planned-channel vocabulary. |
| `orion-event-core/src/main/java/com/orion/event/core/delivery/OutboxDelivery.java` | Create | Immutable payload and routing snapshot. |
| `orion-event-core/src/main/java/com/orion/event/core/delivery/DeliveryPlanner.java` | Create | Pure-Java planning port, with no implementation or wiring. |
| `orion-integration-test/src/test/java/com/orion/it/event/DeliveryPlannerSkeletonContractTest.java` | Create | Reflection-safe RED contract plus direct public-shape and no-call-site proof. |
| `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java` | Modify | Compatible default snapshot getters for the active legacy contract. |
| `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java` | Modify | Mirror the compatible defaults on the port copy. |
| `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java` | Modify | Persist the four nullable snapshot columns and provide null-channel fallback. |
| `orion-example/example-bootstrap/src/main/resources/schema.sql` | Modify | Keep the validate-based example baseline aligned with the U1 entity columns. |
| `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxSnapshotContractTest.java` | Create | Legacy implementation compatibility, JPA mapping, constructor mapping, and null fallback. |
| `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java` | Modify | Make new fixture rows explicit DISTRIBUTED rows; no channel-key assertion DSL. |
| `orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java` | Modify | Assert fixture snapshot defaults. |
| `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_061__outbox_delivery_snapshot.sql` | Create | Four-column nullable expand and legacy event-kind backfill; no index change. |
| `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliverySnapshotMigrationIT.java` | Create | True-MySQL expand, mixed-data, old-writer, unique-key, and rollback proof. |
| `orion-integration-test/src/test/java/com/orion/it/flyway/FlywayBaselineIT.java` | Modify | Prove baseline-040 migration order now reaches V061 and remains idempotent. |
| `docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md` | Modify | Resolve `stream_id` reuse and close the mixed-writer U2 preflight gap. |
| `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md` | Modify | Correct the outbox-core path, mark U1 execution facts, and harden U2 preflight. |
| `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md` | Modify | Add the post-mixed-version null-channel backfill and assertion. |
| `document/project-refactor-plan/acceptance/2x-u1-outbox-snapshot-expand.md` | Create | Record RED/GREEN evidence, scope invariants, migration behavior, and U2 handoff. |
| `document/project-refactor-plan/acceptance/README.md` | Modify | Index U1 acceptance and current unified-bus status. |

## Chunk 1: Pure-Java Delivery Port Skeleton

### Task 1: Establish the missing public contract as an assertion-level RED

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/event/DeliveryPlannerSkeletonContractTest.java`
- Test: `DeliveryPlannerSkeletonContractTest`

- [ ] Add a test that loads the three expected FQNs with `Class.forName` inside AssertJ assertions, so the current absence is reported as an assertion failure rather than a test compilation failure.
- [ ] Assert `Channel` is an enum with exactly `LOCAL`, `DISTRIBUTED`.
- [ ] Assert `OutboxDelivery` is a record with components, in order: `eventData`, `channel`, `transportTarget`, `topic`, `partitionKey`, `eventType`, `schemaVersion`, `originConsumerId`; assert their concrete raw types are `EventData`, `Channel`, five `String` components around primitive `int schemaVersion`, and assert the event-data generic upper bound is `DomainEvent`.
- [ ] Assert `DeliveryPlanner` is an interface annotated `@FunctionalInterface`, has exactly one abstract `plan(EventData)` method, and returns `List<OutboxDelivery>`.
- [ ] Add an ArchUnit assertion that imports production classes with `ImportOption.Predefined.DO_NOT_INCLUDE_TESTS`, confirms the delivery package is non-empty, and proves no production class outside `com.orion.event.core.delivery..` depends on `DeliveryPlanner` or `OutboxDelivery`. Do not ban `Channel`, because the Outbox persistence contracts legitimately expose it in U1.
- [ ] Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=DeliveryPlannerSkeletonContractTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected RED: assertion failure naming the absent delivery contract class; zero compilation errors.

### Task 2: Add the three types and make the contract green

**Files:**

- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/Channel.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/OutboxDelivery.java`
- Create: `orion-event-core/src/main/java/com/orion/event/core/delivery/DeliveryPlanner.java`

- [ ] Add the exact two-value enum.
- [ ] Add the record without Spring, Reactor, JPA, broker, or Outbox-module imports. Do not add channel-specific validation in U1; the expand schema deliberately permits partially populated mixed-version rows.
- [ ] Add the functional planning interface. Do not create a default implementation or bean.
- [ ] Re-run the Task 1 command. Expected GREEN.
- [ ] Run `CoreModulesBoundaryTest` with the same reactor flags. Expected GREEN and no event-core POM change.
- [ ] Commit the independent skeleton and its executable contract:

  ```bash
  git add orion-event-core/src/main/java/com/orion/event/core/delivery \
    orion-integration-test/src/test/java/com/orion/it/event/DeliveryPlannerSkeletonContractTest.java
  git commit -m "feat(2.3-U1): add delivery planning port skeleton"
  ```

## Chunk 2: Compatible Outbox Java Snapshot Surface

### Task 3: Capture port/entity behavior as RED without referring to missing methods at compile time

**Files:**

- Create: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxSnapshotContractTest.java`
- Modify: `orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java`

- [ ] In the new test, define minimal legacy implementations of both `OutboxEventEntity` interfaces that implement only today's abstract methods. Discover and invoke snapshot getters reflectively so the test compiles before those methods exist.
- [ ] Assert both interfaces expose default `getChannel`, `getTransportTarget`, `getTopic`, and `getOriginConsumerId`. For legacy implementations, channel derives from `eventKind`; the other three values are null.
- [ ] Reflect over `OutboxEvent` fields and JPA annotations to require nullable `channel(16)`, `transport_target(16)`, `topic(255)`, and `origin_consumer_id(255)` mappings.
- [ ] Construct current DOMAIN and INTEGRATION event-data rows and invoke `getChannel` reflectively. Require LOCAL and DISTRIBUTED respectively, while target/topic/origin remain null.
- [ ] Instantiate a no-args row with `eventKind=INTEGRATION` and no persisted channel; require `getChannel` to fall back to DISTRIBUTED. This guards mixed-version reads against a Lombok raw-null getter.
- [ ] Extend the existing fixture test through reflection to require the explicit DISTRIBUTED snapshot while preserving every current state assertion.
- [ ] Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-outbox/orion-outbox-jpa,orion-test-support-jpa -am \
    -Dtest=OutboxSnapshotContractTest,OutboxRowFixturesTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected RED: assertion failures for absent default getters/JPA fields; zero compilation errors.

### Task 4: Add compatible defaults, entity storage, and fixture writes

**Files:**

- Modify: `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`
- Modify: `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java`

- [ ] Add identical compatible defaults to both interfaces. `getChannel()` derives `INTEGRATION -> DISTRIBUTED`, otherwise LOCAL; the three reserved string getters return null.
- [ ] Add the four nullable JPA fields. Keep the `idx_event_id` declaration byte-for-byte semantically unique and do not add any new index.
- [ ] Override `OutboxEvent#getChannel()` manually: return the stored value when non-null, otherwise derive it from `eventKind`. Retain Lombok's setter.
- [ ] In the existing constructor, assign channel only after the legacy `eventKind` branch. Never parse `@Published` or broker configuration.
- [ ] Make `OutboxRowFixtures.rowInState` explicitly set DISTRIBUTED after setting INTEGRATION. Do not add `OutboxAssertions(eventId, channel)` or repository overloads.
- [ ] Re-run Task 3. Expected GREEN.
- [ ] Run the exact focused JPA/fixture regression command below; factory behavior is covered through the entity constructor because no independent `JpaOutboxEventFactoryTest` exists. Inspect the diff to prove repository and state-machine files are untouched.

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-outbox/orion-outbox-jpa,orion-test-support-jpa -am \
    -Dtest=OutboxSnapshotContractTest,JpaOutboxEventMapperTest,JpaOutboxEventServiceTest,OutboxRowFixturesTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```
- [ ] Commit:

  ```bash
  git add orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java \
    orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java \
    orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxSnapshotContractTest.java \
    orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java \
    orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java
  git commit -m "feat(2.3-U1): add compatible outbox snapshot fields"
  ```

## Chunk 3: V061 Expand Migration on Real MySQL

### Task 5: Add the true-MySQL migration contract and capture RED

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliverySnapshotMigrationIT.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/flyway/FlywayBaselineIT.java`

- [ ] Build a post-V052 baseline table containing `event_kind`, `event_type`, `schema_version`, `stream_id`, `sequence_no`, and the existing unique `idx_event_id`, but no delivery snapshot columns.
- [ ] Seed mixed DOMAIN and INTEGRATION rows in different states. Load V061 conditionally: when the production resource is absent, skip script execution and continue to the schema assertions. This produces a valid missing-column assertion RED rather than a resource/environment exception.
- [ ] Assert the four columns exist, remain nullable, and have lengths 16/16/255/255. Assert historical DOMAIN rows become LOCAL and INTEGRATION rows become DISTRIBUTED without changing payload/state/row count.
- [ ] Simulate an old writer after migration by omitting all four columns and assert insertion succeeds with `channel IS NULL`.
- [ ] Prove `idx_event_id` still exists and is unique, a duplicate eventId is rejected, and no `(event_id,channel)` replacement unique key exists.
- [ ] Execute the documented rollback `DROP COLUMN` operations in MySQL; assert all four columns are gone and `idx_event_id` remains unique.
- [ ] Update `FlywayBaselineIT` expectations from five to six migrations, append `2.0.0.061`, and assert the four columns. Keep the second migrate no-op test.
- [ ] Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=OutboxDeliverySnapshotMigrationIT,FlywayBaselineIT \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected RED: missing snapshot-column and migration-count assertion failures; the MySQL container and baseline setup are green.

### Task 6: Implement V061 and make both migration paths green

**Files:**

- Create: `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_061__outbox_delivery_snapshot.sql`

- [ ] Add exactly four nullable columns: `channel VARCHAR(16)`, `transport_target VARCHAR(16)`, `topic VARCHAR(255)`, `origin_consumer_id VARCHAR(255)`.
- [ ] Backfill rows present at migration time using `CASE WHEN event_kind='INTEGRATION' THEN 'DISTRIBUTED' ELSE 'LOCAL' END WHERE channel IS NULL`.
- [ ] Add rollback comments naming the four `DROP COLUMN` operations. Do not modify, drop, or recreate an index.
- [ ] Re-run Task 5. Expected GREEN, including mixed data, old-writer compatibility, uniqueness, rollback, Flyway ordering, and no-op rerun.
- [ ] Commit SQL and MySQL proof:

  ```bash
  git add orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_061__outbox_delivery_snapshot.sql \
    orion-integration-test/src/test/java/com/orion/it/outbox/OutboxDeliverySnapshotMigrationIT.java \
    orion-integration-test/src/test/java/com/orion/it/flyway/FlywayBaselineIT.java
  git commit -m "feat(2.3-U1): expand outbox delivery snapshot schema"
  ```

## Chunk 4: U1 Decision Closure, Review, and Acceptance

### Task 7: Close the two U1 design details and the mixed-version handoff

**Files:**

- Modify: `docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`

- [ ] Replace the remaining “reuse or separate column left to U1” wording with the U1 decision: `partitionKey` reuses `stream_id`, so no extra column/second truth source is introduced.
- [ ] Correct the U1 impact path from `orion-outbox/orion-outbox-core` to root `orion-outbox-core`.
- [ ] Explain that V061 backfills only rows present when it runs; old writers may legally add null-channel rows throughout U1-U4.
- [ ] Strengthen U2 preflight in all three authoritative locations: after old-writer shutdown, rerun the event-kind channel backfill; require `channel IS NULL = 0`; only then evaluate non-terminal DISTRIBUTED topic/target completeness and execute V062.
- [ ] Do not claim the backfill/preflight has run in U1 and do not add V062 or routing code.

### Task 8: Run regression, architecture review, and acceptance closure

**Files:**

- Create: `document/project-refactor-plan/acceptance/2x-u1-outbox-snapshot-expand.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`

- [ ] Run the focused pure-Java, JPA, fixture, architecture, MySQL migration, and Flyway tests from Tasks 2, 4, and 6.
- [ ] Run the relevant module reactor verify:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-event-core,orion-outbox-core,orion-outbox/orion-outbox-jpa,orion-test-support-jpa,orion-integration-test -am verify
  ```

- [ ] Audit with `rg`/ArchUnit that `DeliveryPlanner` and `OutboxDelivery` have no production call sites outside their declaration package; `MetadataResolver`, repositories, state-machine keys, listeners, and compensation remain unchanged.
- [ ] Review the diff against ADR-0008 and this scope lock. Any P0/P1 finding must be fixed and re-reviewed before acceptance; unresolved P2 must be explicitly recorded.
- [ ] Write acceptance with exact RED and GREEN command results, test counts, migration/index evidence, unchanged-topology proof, rollback result, and the U2 null-channel handoff.
- [ ] Mark U1 accepted in the execution-plan status only after every gate passes. Keep U3/U4/U2 unstarted.
- [ ] Run `git diff --check` and inspect `git status --short`; stage only U1 files, excluding all pre-existing unrelated workspace files.
- [ ] Commit the reviewed plan/acceptance closure without a co-author trailer:

  ```bash
  git add docs/superpowers/plans/2026-07-31-u1-outbox-snapshot-expand.md \
    docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md \
    document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md \
    document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md \
    document/project-refactor-plan/acceptance/2x-u1-outbox-snapshot-expand.md \
    document/project-refactor-plan/acceptance/README.md
  git commit -m "docs(2.3-U1): accept outbox snapshot expand"
  ```

## Final Non-Goals Check

- No `V2_0_0_062`, composite unique key, per-channel claim API, or double-row insert.
- No planner implementation, Spring bean, route activation, committed-event rewiring, or snapshot-based compensation.
- No `@Published` contract validation, broker capability gate, topic resolution, or target-mismatch parking.
- No Integration API deletion and no LOCAL_FIRST activation.
- No consolidation of the duplicate Outbox contracts and no unrelated repository cleanup.
