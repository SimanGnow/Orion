# SR-4d Final Deprecated Contract Retirement Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove the final seven production `@Deprecated` declarations while preserving the API-based event-data, consumer-aware idempotency, and domain Outbox paths.

**Architecture:** Replace the three core event-data wrappers with the already authoritative API contracts, delete the legacy domain-to-integration converter branch without adding a replacement, and retain only the consumer-aware `ReceivedEventRepository` SPI. The existing AST retirement guard becomes a zero-deprecation and deleted-contract guard; dated SR-4d addenda supersede current seven-entry statements without rewriting historical evidence.

**Tech Stack:** Java 21, Maven multi-module reactor, Spring Boot, JUnit 5, AssertJ, JDK compiler AST, Testcontainers.

---

## File structure and responsibility map

| Area | Files | Responsibility after SR-4d |
| --- | --- | --- |
| Retirement proof | `orion-integration-test/.../DeprecatedManifestRetirementGuardTest.java` | Assert that production source has zero `@Deprecated`, five class FQNs/source files are absent, and two old repository methods are absent. |
| API data contracts | `orion-core` event-store/outbox files, `orion-jpa` event-store files, `orion-spring/EventPublisherListener.java` | Depend directly on `com.orion.api.event.data.*`; `Generic*EventData` remains in its existing core package but implements the API interfaces. |
| Converter retirement | `DomainEventBatchProcessor`, starter-core and starter-JPA configurations | Preserve only domain Outbox/transaction publication; remove the converter Bean, constructor dependency, conversion output, and deprecated types. |
| Compatibility tests | `EventRedlineContractTest`, SR-3a guard, starter tests, converter E2E test | Preserve API/data routing and consumer-aware behavior; remove tests that exist only to prove the deleted converter path. |
| Decision history | ADR-0002/0004/0007, 2.x plan, migration/config/architecture docs, acceptance index | Mark SR-4d as the dated replacement for the prior seven-entry terminal manifest while retaining earlier records as history. |

All Maven commands below use the shared local repository. Prefix commands that need the pinned JDK with:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin
```

## Chunk 1: Code retirement, regression proof, and documentation

### Task 1: Make the zero-deprecation retirement guard fail for the right reasons

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`
- Reference: `docs/superpowers/specs/2026-07-29-sr-4d-final-deprecation-retirement-design.md`

- [ ] **Step 1: Record the unrelated-dirty baseline before changing SR-4d files.**

  Run `git status --short` and retain the output in the implementation notes/acceptance evidence. Treat every pre-existing path as user-owned and out of scope; use the explicit staging lists below so this task never stages it.

- [ ] **Step 2: Change the AST expectation from seven entries to none.**

  Replace the seven-element `EXPECTED` value with `List.of()`, remove `assertExpectedManifestSourcesExist`, and rename the display name/method to state that every production annotation must be absent. Keep the parser-form and duplicate-owner parser fixtures unchanged; they verify the scanner rather than the production budget.

- [ ] **Step 3: Add executable absence assertions for the five deleted types and the two old SPI methods.**

  Add these exact retired source paths and FQNs to the guard:

  ```java
  private static final List<String> RETIRED_SOURCE_FILES = List.of(
          "orion-core/src/main/java/com/orion/core/event/data/EventData.java",
          "orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java",
          "orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java",
          "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java",
          "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java");

  private static final List<String> RETIRED_TYPES = List.of(
          "com.orion.core.event.data.EventData",
          "com.orion.core.event.data.DomainEventData",
          "com.orion.core.event.data.IntegrationEventData",
          "com.orion.core.event.integration.IntegrationEventConverter",
          "com.orion.core.event.integration.IntegrationEventConversionManager");
  ```

  Assert that every source path is absent, each FQN fails `Class.forName`, and `ReceivedEventRepository` has no declared `save(IntegrationEventData<?>)` or `exists(String)` while its two consumer-aware methods still exist. Use `com.orion.api.event.data.IntegrationEventData` in the reflection checks so the guard never depends on a deleted core data type.

- [ ] **Step 4: Add an active-source FQN scan without inspecting historical documentation.**

  Reuse the comment-stripping, exact-FQN pattern style from `JpaShimAndContractRetirementGuardTest`. Scan only `src/main/java`, `src/test/java`, resources, and POMs; exclude the guard itself because it deliberately contains the FQNs as string constants. Fail on any of the five deleted FQNs in active code, resources, or Maven metadata.

- [ ] **Step 5: Run the guard and record the expected RED.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=DeprecatedManifestRetirementGuardTest \
    -Dsurefire.failIfNoSpecifiedTests=false clean test
  ```

  Expected: assertion failures identify the seven current production annotations, the five still-present source/FQN contracts, and the two legacy repository methods. `clean` is required because the class-absence assertions must not see stale compiled `.class` files. A compilation, Docker, or Maven-resolution failure is not a valid RED.

- [ ] **Step 6: Commit the intentional RED guard only.**

  ```bash
  git add orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java
  git commit -m "test(2x-SR-4d): make zero-deprecated guard red"
  ```

### Task 2: Migrate event-data users to API contracts and remove old repository defaults

**Files:**
- Delete: `orion-core/src/main/java/com/orion/core/event/data/EventData.java`
- Delete: `orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java`
- Delete: `orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/data/GenericDomainEventData.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/data/GenericIntegrationEventData.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/EventStore.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/AbstractEventStore.java`
- Modify: `orion-core/src/main/java/com/orion/core/outbox/OutboxEventFactory.java`
- Modify: `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/GenericDomainEventData.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/entity/DomainEventRecord.java`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/store/JpaDomainEventStore.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/integration/IntegrationEventConsumer.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/factory/JpaOutboxEventFactory.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventMapper.java`
- Modify tests: `orion-integration-test/src/test/java/com/orion/it/event/EventRedlineContractTest.java`, `orion-integration-test/src/test/java/com/orion/it/event/EventStoreUpgradeOnReadIT.java`, `orion-integration-test/src/test/java/com/orion/it/event/UpgradeOnReadIT.java`, `orion-integration-test/src/test/java/com/orion/it/outbox/HistoricalEventDeserializationIT.java`, `orion-integration-test/src/test/java/com/orion/it/perf/OutboxCompensationThroughputBenchmark.java`, `orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionRegistrarTest.java`
- Modify tests: `orion-jpa/src/test/java/com/orion/jpa/config/OrionJpaAutoConfigTest.java`, `orion-test-support-core/src/test/java/com/orion/test/eventbus/FakeDomainEventBusTest.java`, `orion-test-support-core/src/test/java/com/orion/test/eventbus/FakeIntegrationEventBusTest.java`, `orion-integration-test/src/test/java/com/orion/it/arch/EventBusShimRetirementGuardTest.java`, `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/service/JpaOutboxEventMapperTest.java`

- [ ] **Step 1: Replace every production wrapper import with its API counterpart.**

  Use `com.orion.api.event.data.EventData`, `DomainEventData`, and `IntegrationEventData` in every listed production file, including `JpaOutboxEventFactory`, `OutboxEvent`, and `JpaOutboxEventMapper` in the nested Outbox JPA module. Do not move `GenericDomainEventData` or `GenericIntegrationEventData`; only change the interfaces they implement. In `EventPublisherListener`, keep the two `instanceof` branches and `getEventId()` behavior exactly as-is, but import API data interfaces.

- [ ] **Step 2: Remove the three core wrapper interfaces after all production imports compile.**

  Delete the three files, not merely their `@Deprecated` annotations. The API hierarchy is the sole data-wrapper hierarchy after this step.

- [ ] **Step 3: Delete only the two legacy default repository methods.**

  In `ReceivedEventRepository`, retain:

  ```java
  void save(IntegrationEventData<?> eventData, String consumerId);
  boolean exists(String consumerId, String eventId);
  ```

  Remove both deprecated one-argument method blocks and rewrite the class Javadoc to describe the mandatory consumer-aware SPI. Do not delete the interface, alter the `(consumer_id, event_id)` semantics, or change `IntegrationEventHandlerInvoker`.

- [ ] **Step 4: Migrate test-only contracts rather than preserving old shims.**

  Replace old imports/FQNs with API data interfaces in the listed tests, including `JpaOutboxEventMapperTest`. Rework `EventRedlineContractTest` into an API-contract test: retain the core base-event assertions, assert the API wrapper sibling/hierarchy properties, and pass an anonymous API `DomainEventData` through `DomainEventBus`. Remove the redundant old one-argument `save` override from `AsyncProjectionRegistrarTest#mockRepo`. Remove the now-invalid `EventData.java` read from `EventBusShimRetirementGuardTest`; that guard must still check the SR-3a retirement set without assuming a new SR-4d deletion target exists.

- [ ] **Step 5: Remove stale compatibility commentary.**

  Delete the no-longer-needed `@SuppressWarnings("deprecation")` and wording in `HistoricalEventDeserializationIT` that claim the deleted wrapper is intentionally exercised. Update `IntegrationEventConsumer` Javadoc so it says the API data contract is the direct dependency rather than describing the removed core wrapper as retained.

- [ ] **Step 6: Compile and run the API/data regression set.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-core,orion-jpa,orion-spring,orion-test-support-core,orion-outbox/orion-outbox-jpa -am test
  ```

  Then run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=EventRedlineContractTest,EventStoreUpgradeOnReadIT,UpgradeOnReadIT,HistoricalEventDeserializationIT,JpaOutboxEventMapperTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: the selected API/data tests compile and pass. The all-zero retirement guard is still expected to fail at this point only because the two converter declarations remain.

- [ ] **Step 7: Commit the data-wrapper and SPI migration.**

  ```bash
  git add \
    orion-core/src/main/java/com/orion/core/event/data/EventData.java \
    orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java \
    orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java \
    orion-core/src/main/java/com/orion/core/event/data/GenericDomainEventData.java \
    orion-core/src/main/java/com/orion/core/event/data/GenericIntegrationEventData.java \
    orion-core/src/main/java/com/orion/core/event/EventStore.java \
    orion-core/src/main/java/com/orion/core/event/AbstractEventStore.java \
    orion-core/src/main/java/com/orion/core/outbox/OutboxEventFactory.java \
    orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java \
    orion-jpa/src/main/java/com/orion/jpa/GenericDomainEventData.java \
    orion-jpa/src/main/java/com/orion/jpa/entity/DomainEventRecord.java \
    orion-jpa/src/main/java/com/orion/jpa/store/JpaDomainEventStore.java \
    orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java \
    orion-event-core/src/main/java/com/orion/event/core/integration/IntegrationEventConsumer.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/factory/JpaOutboxEventFactory.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventMapper.java \
    orion-integration-test/src/test/java/com/orion/it/event/EventRedlineContractTest.java \
    orion-integration-test/src/test/java/com/orion/it/event/EventStoreUpgradeOnReadIT.java \
    orion-integration-test/src/test/java/com/orion/it/event/UpgradeOnReadIT.java \
    orion-integration-test/src/test/java/com/orion/it/outbox/HistoricalEventDeserializationIT.java \
    orion-integration-test/src/test/java/com/orion/it/perf/OutboxCompensationThroughputBenchmark.java \
    orion-integration-test/src/test/java/com/orion/it/projection/AsyncProjectionRegistrarTest.java \
    orion-integration-test/src/test/java/com/orion/it/arch/EventBusShimRetirementGuardTest.java \
    orion-jpa/src/test/java/com/orion/jpa/config/OrionJpaAutoConfigTest.java \
    orion-test-support-core/src/test/java/com/orion/test/eventbus/FakeDomainEventBusTest.java \
    orion-test-support-core/src/test/java/com/orion/test/eventbus/FakeIntegrationEventBusTest.java \
    orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/service/JpaOutboxEventMapperTest.java
  git commit -m "refactor(2x-SR-4d): retire core data and repository defaults"
  ```

### Task 3: Delete the converter pipeline and turn the guard GREEN

**Files:**
- Delete: `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java`
- Delete: `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java`
- Modify: `orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`
- Modify tests: `orion-spring-boot-starter-jpa/src/test/java/com/orion/starter/jpa/StarterJpaAutoConfigurationTest.java`, `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerStarterAssemblyTest.java`, `orion-integration-test/src/test/java/com/orion/it/event/EventE2EPublishChainIT.java`

- [ ] **Step 1: Remove the starter-core compatibility Bean.**

  Delete the manager/converter imports, `Collection` import, Javadoc, and `integrationEventConversionManager(...)` Bean from `CoreEventConfig`. Do not replace it with an empty Bean or a new filter.

- [ ] **Step 2: Make `DomainEventBatchProcessor` domain-only.**

  Remove the manager field and constructor parameter. Change `EventProcessingResult` to contain only `domainEvents` and `outboxEvents`; remove the `isSupported`/`convert` branch and the integration event collection. Change `publishInTransaction` to invoke only `publishDomainEvents`. Preserve transaction propagation, domain Outbox save order, error propagation, and domain transaction event publishing.

- [ ] **Step 3: Remove the manager injection from starter-JPA and its isolated assembly fixtures.**

  Delete the manager import/parameter/suppression in `OrionJpaStarterAutoConfig`. Remove only the matching mock Bean/import from `StarterJpaAutoConfigurationTest` and `KafkaConsumerStarterAssemblyTest`; their assertions must continue to prove the remaining Outbox and consumer-wing assembly.

- [ ] **Step 4: Remove the converter-only E2E branch instead of rewriting it as a replacement feature.**

  In `EventE2EPublishChainIT`, remove the converter import, test-only converter bean, integration event fixture, converter class, converter-specific test, Redis-stream cleanup that exists solely for that test, and Javadoc/assertion bullets that promise automatic conversion. Keep the existing domain Outbox-to-handler end-to-end test and any Redis container/configuration still required by the surviving application context.

- [ ] **Step 5: Delete the two converter source files.**

  Remove both classes only after every active constructor/configuration/test reference has been removed. Do not add `ExternalContractFilter` in this task.

- [ ] **Step 6: Run the GREEN guard and targeted behavioral regressions.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=DeprecatedManifestRetirementGuardTest,EventRedlineContractTest,StarterJpaAutoConfigurationTest,KafkaConsumerStarterAssemblyTest,ReceivedEventIdempotencyTransactionIT,EventE2EPublishChainIT \
    -Dsurefire.failIfNoSpecifiedTests=false clean test
  ```

  Expected: all selected tests pass; the guard reports no production `@Deprecated`, no active retired FQN, no retired source files/classes, and no old repository signatures. `clean` makes the binary-absence checks meaningful.

- [ ] **Step 7: Run exact source scans outside the guard as a review aid.**

  Run:

  ```bash
  rg -n --glob '**/src/main/java/**/*.java' '^\s*@(?:java\.lang\.)?Deprecated(?:\(|\s|$)' .
  rg -n \
    --glob '**/src/main/java/**/*.java' \
    --glob '**/src/test/java/**/*.java' \
    --glob '!**/DeprecatedManifestRetirementGuardTest.java' \
    'com\.orion\.core\.event\.data\.(EventData|DomainEventData|IntegrationEventData)|IntegrationEventConverter|IntegrationEventConversionManager' .
  ```

  Expected: both commands return no active production/type-reference matches. Historical documents are deliberately outside these commands.

- [ ] **Step 8: Commit the converter retirement.**

  ```bash
  git add \
    orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java \
    orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java \
    orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java \
    orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java \
    orion-spring-boot-starter-jpa/src/test/java/com/orion/starter/jpa/StarterJpaAutoConfigurationTest.java \
    orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerStarterAssemblyTest.java \
    orion-integration-test/src/test/java/com/orion/it/event/EventE2EPublishChainIT.java
  git commit -m "refactor(2x-SR-4d): remove legacy event conversion pipeline"
  ```

### Task 4: Reconcile current decisions and navigation without rewriting historical evidence

**Files:**
- Modify: `document/project-refactor-plan/adr/0007-shim-retirement.md`
- Modify: `document/project-refactor-plan/adr/0002-unified-event-bus-design.md`
- Modify: `document/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md`
- Modify: `document/project-refactor-plan/migration/2.0-ga-upgrade.md`
- Modify: `document/project-refactor-plan/migration/2.0-ga-config-reference.md`
- Modify: `document/project-refactor-plan/02-architecture.md`
- Modify: `document/project-architecture-review-2.1.md`
- Modify: `document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md`

- [ ] **Step 1: Add the dated SR-4d override to ADR-0007.**

  Preserve the original SR-0 and SR-4b-a text as historical decisions, but add a 2026-07-29 SR-4d section that records the user-confirmed zero downstream consumers, deletes the three wrappers/converter pair/two defaults, supersedes the permanent-redline statement for the methods, and changes the current terminal manifest from seven entries to zero. State explicitly that `ReceivedEventRepository` itself and its two consumer-aware methods remain.

- [ ] **Step 2: Reconcile converter language in ADR-0002 and ADR-0004.**

  Add dated addenda rather than editing the P3-1a historical record: the converter/manager are now absent, automatic domain-to-integration conversion is no longer part of the active publishing path, and a future `ExternalContractFilter` remains a separately designed P3-3 concern with no converter SPI revival.

- [ ] **Step 3: Extend the 2.x execution plan with an explicit SR-4d task.**

  Update the old redline/manifest tables to mark the seven entries superseded, then add `SR-4d` with the required five sections: scope, impacted files, acceptance criteria, dependency (`SR-4b-a` frozen baseline; SR-4b-b remains independent), and references. Do not mark SR-4b-b complete or reuse its five-run claim.

- [ ] **Step 4: Update migration, configuration, and architecture current-state documents.**

  In the upgrade guide, replace the converter retention and seven-entry instructions with the breaking-change migration: use API data contracts, supply `consumerId`, and do not expect automatic conversion. In the configuration reference, change the guard description from seven entries to zero. In `02-architecture.md` and the architecture review, describe the zero-deprecation guard and the domain-only batch processor while keeping the 2.0/P3 history labeled as historical.

- [ ] **Step 5: Append a supersession note to the SR-4b-a acceptance record.**

  Do not alter its measured SHA, test totals, or seven-entry historical evidence. Append a short dated section that points to SR-4d as the later decision that supersedes that manifest; retain SR-4b-b's frozen-candidate status exactly as recorded.

- [ ] **Step 6: Validate documentation claims against source.**

  Run the two source scans from Task 3, then inspect the changed current-state sections with:

  ```bash
  rg -n 'seven-entry|七项|永久红线|IntegrationEventConversionManager|IntegrationEventConverter' \
    document/project-refactor-plan/adr/0007-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md \
    document/project-refactor-plan/migration/2.0-ga-upgrade.md \
    document/project-refactor-plan/migration/2.0-ga-config-reference.md \
    document/project-refactor-plan/02-architecture.md \
    document/project-architecture-review-2.1.md
  ```

  Expected: any remaining occurrence is explicitly historical or followed by the SR-4d supersession; no current instruction says to retain the deleted types or methods.

- [ ] **Step 7: Commit the decision/document reconciliation.**

  ```bash
  git add \
    document/project-refactor-plan/adr/0007-shim-retirement.md \
    document/project-refactor-plan/adr/0002-unified-event-bus-design.md \
    document/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md \
    document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md \
    document/project-refactor-plan/migration/2.0-ga-upgrade.md \
    document/project-refactor-plan/migration/2.0-ga-config-reference.md \
    document/project-refactor-plan/02-architecture.md \
    document/project-architecture-review-2.1.md \
    document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md
  git commit -m "docs(2x-SR-4d): reconcile final deprecation retirement"
  ```

### Task 5: Establish final evidence and record SR-4d acceptance

**Files:**
- Create: `document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Reference: `docs/superpowers/specs/2026-07-29-sr-4d-final-deprecation-retirement-design.md`
- Reference: `docs/superpowers/plans/2026-07-29-sr-4d-final-deprecation-retirement.md`

- [ ] **Step 1: Run the full frozen command once on the SR-4d candidate.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -Dskip.testcontainers=false clean install
  ```

  Expected: `BUILD SUCCESS`. Capture the actual commit, test totals, failures, errors, skipped count, duration, JDK, Maven, Docker version, and any pre-existing user-owned porcelain paths. Do not infer totals from a single Maven module summary.

- [ ] **Step 2: Write the acceptance record from actual evidence.**

  Record the user authorization, exact deleted contracts, API/data and consumer-aware invariants, RED command/failure causes, GREEN guard result, targeted regression result, source scans, and full Reactor totals. State that SR-4b-b remains a separate 5× gate for `631f97a` and that this SR-4d one-run result does not complete or replace it.

- [ ] **Step 3: Update the acceptance index with current, non-historical status.**

  Add an SR-4d row with real commit hashes and test result. Revise the two open cross-task notes so they distinguish the unchanged SR-4b-b stability gate from SR-4d's later zero-deprecation decision; do not close SR-4b-b by implication.

- [ ] **Step 4: Run final hygiene and review checks.**

  Run:

  ```bash
  git diff --check HEAD -- \
    document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md \
    document/project-refactor-plan/acceptance/README.md
  git status --short
  ```

  Then use `@code-review` against the SR-4d branch base/HEAD for standards and design alignment. Treat unrelated pre-existing user files as out of scope and do not stage them.

- [ ] **Step 5: Commit acceptance only after all evidence is populated.**

  ```bash
  git add \
    document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md \
    document/project-refactor-plan/acceptance/README.md
  git commit -m "docs(2x-SR-4d): record final deprecation retirement acceptance"
  ```

## Completion criteria

- [ ] Production AST scan is empty and the enhanced guard is GREEN.
- [ ] All five removed FQNs/source files and two old SPI method signatures are absent from active code.
- [ ] Domain Outbox publication, API data routing, consumer-aware idempotency, and starter assembly have focused passing evidence.
- [ ] No `ExternalContractFilter`, converter shim, empty compatibility Bean, schema change, or repository behavior change was introduced.
- [ ] Decision docs distinguish historical seven-entry evidence from the SR-4d current zero-deprecation decision.
- [ ] Full Reactor verification and a complete SR-4d acceptance record are committed; SR-4b-b remains accurately pending on its own frozen candidate.
