# U6 Outbox Contract Convergence Implementation Plan

> **For agentic workers:** REQUIRED: Follow the repository's TDD workflow. Steps use checkbox (`- [ ]`) syntax for tracking.
>
> **Lifecycle note (2026-08-19):** This file is the immutable pre-implementation execution snapshot. The unchecked
> boxes below are historical and do not describe current delivery status. U6-S1b was implemented and accepted in
> `b021f52`; the authoritative result is recorded in
> [2x-u6-outbox-contract-convergence.md](../../../document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-outbox-contract-convergence.md).

**Goal:** Remove the duplicate `orion-outbox-core` Outbox entity/factory contracts and the unused `OutboxRepository` port while preserving the canonical `com.orion.core.outbox` behavior.

**Architecture:** `com.orion.core.outbox.OutboxEventEntity` and `OutboxEventFactory` remain the only entity/factory contracts. The `orion-outbox-core` port package retains only ports with active consumers. `OutboxFindNextRetry` remains unchanged in `com.orion.outbox.core.service` and is explicitly outside this slice.

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Spring Boot, JPA, MySQL Testcontainers.

**Approved design:** [`../specs/2026-08-05-u6-outbox-contract-convergence-design.md`](../specs/2026-08-05-u6-outbox-contract-convergence-design.md)

---

## Scope and guardrails

- Base: `refactor/2x-u6-domain-event-model-convergence` at `f37072d`.
- Delete only:
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java`
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventFactory.java`
  - `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxRepository.java`
- Keep `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java` and `OutboxEventFactory.java` unchanged in behavior.
- Keep `orion-outbox-core/src/main/java/com/orion/outbox/core/service/OutboxFindNextRetry.java`, `JpaOutboxFindNextRetry`, its bean, and all retry callers unchanged.
- Do not change database schema, JPA mappings, Outbox state transitions, active delivery ports, or the U5/U6 compatibility surface.

## File map

| File | Responsibility in this slice |
| --- | --- |
| `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java` | Guard canonical entity ownership and absence of the port duplicate/source paths. |
| `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxSnapshotContractTest.java` | Verify snapshot defaults against the one canonical entity contract. |
| Three `orion-outbox-core/.../port/*.java` files | Delete duplicate/unused contracts. |
| `orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java` | Confirm its existing retired core `OutboxRepository` manifest remains green; no retry finder change. |
| `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md` | Record the independent U6-S1b slice after implementation. |
| `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-outbox-contract-convergence.md` | Persist exact RED/GREEN and regression evidence. |
| `document/project-refactor-plan/acceptance/README.md` | Add the U6-S1b acceptance index row. |

## Chunk 1: Prove and update the contract guard

### Task 1: Make the retirement assertion fail for the current duplicate contracts

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java`

- [ ] Replace direct references to `com.orion.outbox.core.port.OutboxEventEntity` with string-based absence checks so the guard remains compilable after deletion.
- [ ] Add the port `OutboxEventEntity`, `OutboxEventFactory`, and `OutboxRepository` FQNs and source paths to the retired manifest checked by the guard.
- [ ] Keep the canonical `com.orion.core.outbox.OutboxEventEntity` reflection checks and remove the port event-kind branch.
- [ ] Run the focused guard before deleting any source file:
  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
    mvn -q -pl orion-integration-test -am \
    -Dtest=JpaShimAndContractRetirementGuardTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```
- [ ] Expected RED: the three port source paths exist and the three port FQNs are loadable. This must be an assertion failure, not a compilation or environment failure.

### Task 2: Migrate the historical dual-contract fixture

**Files:**
- Modify: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxSnapshotContractTest.java`

- [ ] Remove the `LegacyPortEntity` fixture and its port event-kind assertions.
- [ ] Keep the canonical entity fixture and all state/snapshot default assertions unchanged.
- [ ] Confirm no source/test reference remains to the deleted entity/factory/repository FQNs except the guard's string-based absence assertions.

## Chunk 2: Delete the dead contracts and prove GREEN

### Task 3: Delete the duplicate and unused port contracts

**Files:**
- Delete: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java`
- Delete: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventFactory.java`
- Delete: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxRepository.java`

- [ ] Delete only the three files listed in the approved scope.
- [ ] Do not rename or modify `OutboxFindNextRetry` or any other `com.orion.outbox.core.port` port.
- [ ] Run the focused guard and snapshot contract tests:
  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
    mvn -q -pl orion-outbox/orion-outbox-jpa,orion-integration-test -am \
    -Dtest=JpaShimAndContractRetirementGuardTest,LockApplicationOutboxShimRetirementGuardTest,OutboxSnapshotContractTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```
- [ ] Expected GREEN: the guard reports no retired paths/FQNs, canonical entity reflection remains valid, the snapshot contract passes, and the existing core `OutboxRepository` retirement guard remains green.

### Task 4: Verify the retry finder is untouched

**Files:**
- Reference: `orion-outbox-core/src/main/java/com/orion/outbox/core/service/OutboxFindNextRetry.java`
- Reference: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxFindNextRetry.java`
- Reference: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/config/OutboxJpaAutoConfig.java`
- Reference: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/compensator/JpaEventCompensator.java`

- [ ] Run `git diff --name-only` and assert no retry finder source or test file is changed.
- [ ] Run `rg -n 'OutboxFindNextRetry|JpaOutboxFindNextRetry' --glob '*.java' --glob '!target/**'` and confirm the pre-existing package/name and callers remain.
- [ ] Include this non-target proof in the acceptance record.

## Chunk 3: Regression and acceptance

### Task 5: Run Outbox/JPA focused regression

**Files:**
- Reference: Outbox JPA entity, mapper, writer, reader, service, processor, and state-machine tests.

- [ ] Run the focused contract and Outbox regression command from Task 3 with the relevant existing Outbox tests if the module test selection requires them.
- [ ] Confirm no `OutboxFindNextRetry` compilation or bean wiring regression appears.
- [ ] Run `git diff --check` and the exact FQN/source-path scans from the acceptance record.

### Task 6: Run the authoritative reactor verification

- [ ] Run with project JDK 21 and no other project's Maven repository:
  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
    mvn -q clean install
  ```
- [ ] Require zero exit code and record the Surefire aggregate plus any environmental warnings separately.

### Task 7: Record acceptance and synchronize the roadmap

**Files:**
- Create: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-outbox-contract-convergence.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`

- [ ] Record this independent slice as U6-S1b, including scope, deleted files, canonical ownership, RED/GREEN commands, test counts, and the unchanged retry finder.
- [ ] Add a roadmap section after U6-S1 and an acceptance index row with the code commit hash.
- [ ] Commit code and documentation separately using Chinese conventional commit messages.
- [ ] Verify the final branch is clean and the two commits are based on `d6638dc` plus the design commit.

## Explicit non-goals

- `OutboxFindNextRetry` → `OutboxRetryFinder` rename.
- Moving retry finder from `service` to `port`.
- Changing `OutboxEventEntity` or `OutboxEventFactory` method signatures/behavior.
- Deleting or renaming any active delivery/worker port in `com.orion.outbox.core.port`.
- Schema, migration, state-machine, delivery, receipt, LOCAL_FIRST, or EventBus compatibility changes.
